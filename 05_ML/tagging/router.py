# -*- coding: utf-8 -*-
"""자동 태깅 — 엔드포인트.

Spring 이 Artwork 등록 뒤에 부른다. 이미지 한 장을 받아 화풍·주제 태그와
유해 판정을 돌려준다. 경계는 **HTTP 응답 한 줄**이고, 저장·재시도·상태 관리는 BE 다.
"""
import time
from typing import Dict, List, Optional

import httpx
from fastapi import APIRouter, Depends, File, Form, HTTPException, Query, UploadFile

import config
from auth import require_key

from . import taxonomy as T
from .clip import ClipTagger, MockTagger
from .schema import AnalysisResult, Moderation, Tag, Tagging

router = APIRouter(tags=["tagging"])

TAGGER = None


def tagger():
    """첫 요청 때 올린다. 뜰 때 올리면 모델이 없을 때 서버가 아예 못 뜬다."""
    global TAGGER
    if TAGGER is None:
        TAGGER = MockTagger() if config.BACKEND == "mock" else ClipTagger(config.CLIP_MODEL)
    return TAGGER


def loaded() -> bool:
    return TAGGER is not None


def moderate(data: bytes) -> Moderation:
    """유해 판별기가 **없을 때** 부르는 자리. `engine=clip` 이 여기로 온다.

    유해 판정은 **VLM 이 한다** (`vlm.ask_mod`). 단계로 물어 코드가 점수로 환산하고,
    라벨 30장 실측에서 선정성 8/10 · 유혈 4/5 · 정상 오탐 0 이었다.
    그래서 `engine=hybrid` 에서는 실제 판정이 나온다.

    CLIP 은 유해를 판정하지 않는다 — 태그 분류기다. `engine=clip` 은 VLM 을 올릴 수
    없는 환경(ml 컨테이너, 메모리 2GB)을 위한 축소 모드이고, 그때 유해가 없다.
    **기능이 미완인 게 아니라 그 모드에 판정기가 없는 것이다.**

    ⚠️ 그럴 때 **통과시키면 안 된다.** 티켓의 「AI 오류가 등록을 막지 않는다」를
       여기 그대로 적용하면 판별이 없는 동안 유해물이 그대로 공개된다.
       다만 차단까지 갈 일은 아니다 — 1차 모델 · 2차 관리자 구조이므로
       **관리자 검토 대기(review)** 가 맞는 자리다.

    ⚠️ `clip` 으로 운영하면 **모든 등록이 review 로 쌓인다.** 관리자 검토 화면 없이
       열면 아무것도 공개되지 않는다. AI 서버에 VLM 을 올리는 일과 공개 정책을
       같이 정해야 한다.

    (AWS Rekognition 을 쓰려던 계획은 폐기했다 — VLM 단계형으로 충분했고
     외부 의존과 비용이 줄었다.)
    """
    if config.MOD_FALLBACK == "allow":
        return Moderation(status="ok", decision="allow",
                          error="no moderator in this engine (MOD_FALLBACK=allow)")
    return Moderation(status="failed", decision="review",
                      error="no moderator in this engine (use engine=hybrid)")


KO_SUBJECT = {e.code: e.ko for e in T.SUBJECT}


class Clock:
    """단계별 소요를 담는다. `with clock("clip"):` 로 감싼다.

    합계(elapsed_ms)만 보면 **어디가 느린지 모른다.** 혼합 엔진은 CLIP 0.1초와
    VLM 3초가 섞여 있어서, 느려졌을 때 어느 쪽인지 바로 보여야 한다.
    """

    def __init__(self):
        self.ms: Dict[str, int] = {}
        self._k = None
        self._t = 0.0

    def __call__(self, key: str):
        self._k, self._t = key, time.time()
        return self

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        self.ms[self._k] = int((time.time() - self._t) * 1000)
        return False


def _mod_from(scores: Dict[str, float]) -> Moderation:
    """유해 — VLM 은 단계만 낸다. **임계값과 판정은 우리가 정한다.**
    모델이 판정까지 하게 두면 기준이 두 곳으로 흩어진다."""
    from . import vlm
    return Moderation(
        status="ok" if scores else "failed",
        decision=vlm.decide(scores) if scores else "review",
        scores=scores,
        flags=[k for k, x in scores.items() if x >= T.MOD_REVIEW_THRESHOLD],
        error=None if scores else "VLM 이 유해 단계를 안 냈다")


async def run_hybrid(data: bytes, clock: "Clock"):
    """CLIP 이 세 축을 정하고, **그 상위 주제를 범위로** VLM 이 하위를 채운다.

    축마다 잘하는 쪽에 맡긴다 (2026-09-17 실측) — 닫힌 목록에서 고르는 일은
    CLIP 이, 자유롭게 쓰는 일은 VLM 이 낫다.

    하위 계층의 **주인은 하나여야 한다.** 평시엔 VLM 이 갖고, VLM 이 죽으면
    CLIP 의 하위가 그대로 남는다 — 이미 계산돼 있으니 대체가 공짜다.

    ⚠️ VLM 이 낸 하위의 confidence 1.0 은 **확신이 아니다.** VLM 은 확신을
       계산해서 내지 않는다. 화면에서 CLIP 의 숫자와 같이 읽으면 안 된다.
    """
    from . import vlm

    with clock("clip"):
        tg = tagger()
        tags = tg(data)                  # CLIP 3축 + 하위(VLM 실패 시 대체용)
    name = getattr(tg, "name", config.BACKEND)
    mains = [t for t in tags.get("subject", []) if t.parent is None]
    top = mains[0].code if mains else None

    try:
        with clock("vlm"):
            raw, meter = await vlm.ask(data, KO_SUBJECT.get(top))
        _note_load(clock, meter)
        # VLM 은 **영어로** 써야 쓸 만한 태그가 나온다. 옮기는 건 글 모델이 낫다
        with clock("translate"):
            raw, _ = await vlm.to_korean(raw)
        # 유해는 **따로 묻는다.** 한 프롬프트에 같이 넣으면 뒤쪽 유해 절이 흐려진다 —
        # 실측(30장): 선정성 5/10 -> 8/10, 빈 응답 6회 -> 0회. 프롬프트가 짧아져
        # 두 번 불러도 합계는 같았다(8.5초 -> 8초). 안전 판정은 흐려지면 안 되는 칸이다
        # 여기서 터져도 **태그는 살린다.** 한 호출에 묶어두면 유해가 죽을 때
        # 잘 받아둔 태그까지 같이 버려진다 — 유해는 못 내면 review 로 가면 된다
        try:
            with clock("vlm_mod"):
                mraw, _ = await vlm.ask_mod(data)
            raw["moderation"] = mraw.get("moderation") or {}
        except Exception:
            raw["moderation"] = {}    # -> _mod_from 이 failed + review 로 만든다
        v = vlm.verify(raw, top)
    except Exception as e:
        # 하위는 CLIP 것이 남고 유해는 못 낸다. **등록은 막지 않는다**
        return tags, [], None, top, "%s (VLM 실패: %s)" % (name, str(e)[:60]), []

    if v["known_detail"] or v["free_detail"]:
        kids = [Tag(code=e.code, confidence=1.0, parent=e.parent)
                for e in v["known_detail"]]
        tags["subject"] = mains[:1] + kids + mains[1:]

    return (tags, v["free_detail"], _mod_from(v["moderation"]), top,
            "%s + %s" % (name, meter.get("model") or "vlm"), v.get("en") or [])


def _note_load(clock: "Clock", meter: dict) -> None:
    """모델을 올리는 데 쓴 시간을 따로 남긴다.

    첫 호출은 6GB 를 올리느라 수십 초가 걸린다. 합계에만 묻히면 **매번 이렇게
    느리다**고 읽히는데, 두 번째부터는 그 몫이 사라진다.
    """
    load = meter.get("load_ms")
    if isinstance(load, (int, float)) and load >= 1000:
        clock.ms["vlm_load"] = int(load)


async def run_vlm(data: bytes, clock: "Clock"):
    """수확 모드 — **범위 없이** 돌려 사전 밖 낱말을 모은다.

    서비스 경로가 아니다. 축 태그가 안 나오고 하위만 나온다.
    범위를 주면 수확물이 기존 분류 안쪽으로만 모이므로, 사전을 넓힐 때는
    조건 없이 한 번 돌려 본다.
    """
    from . import vlm

    with clock("vlm"):
        raw, meter = await vlm.ask(data)
    _note_load(clock, meter)
    with clock("translate"):
        raw, _ = await vlm.to_korean(raw)
    v = vlm.verify(raw)
    tags: Dict[str, List[Tag]] = {n: [] for n in T.AXIS_ORDER}
    tags["subject"] = [Tag(code=e.code, confidence=1.0, parent=e.parent)
                       for e in v["known_detail"]]
    return (tags, v["free_detail"], _mod_from(v["moderation"]), None,
            meter.get("model") or "vlm", v.get("en") or [])


@router.get("/vocabulary")
def vocabulary():
    """닫힌 어휘 전체 + 축별 용도·편집 권한·상한.

    BE 는 이걸로 Tag 테이블을 채우고 편집 화면을 그린다.
    **editable=false 인 축은 편집 화면에 띄우면 안 된다** — 화풍은 매칭 기준이라
    사용자가 바꾸면 유리한 칸으로 옮길 수 있다.
    """
    return T.vocabulary()


async def fetch_image(url: str) -> bytes:
    """MinIO 등에서 이미지를 내려받는다.

    compose 가 MINIO_ENDPOINT 를 주므로 **주소를 받아 우리가 가져오는** 방식이다.
    업로드로 받으면 같은 이미지가 망을 두 번 흐른다.
    """
    async with httpx.AsyncClient(timeout=config.DOWNLOAD_TIMEOUT) as c:
        r = await c.get(url)
        r.raise_for_status()
        return r.content


@router.post("/analyze", response_model=AnalysisResult,
             dependencies=[Depends(require_key)])
async def analyze(
    file: Optional[UploadFile] = File(None),
    image_url: Optional[str] = Form(None, description="MinIO 등의 이미지 주소"),
    artwork_id: Optional[str] = Form(None),
    _fail: Optional[str] = Query(None, pattern="^(tagging|moderation)$",
                                 description="실패를 강제한다. BE 오류 경로 테스트용"),
    _delay_ms: int = Query(0, ge=0, le=60000),
    engine: Optional[str] = Query(None, pattern="^(clip|vlm|hybrid)$",
                                  description="hybrid=CLIP 축 + VLM 하위 · "
                                              "clip=CLIP 만 · vlm=범위 없는 수확용. "
                                              "생략하면 서버 기본값(TAG_ENGINE)"),
):
    engine = engine or config.TAG_ENGINE
    t0 = time.time()
    clock = Clock()
    free: List[str] = []
    vmod = None
    free_parent = None
    free_en: List[str] = []
    if _delay_ms:
        time.sleep(_delay_ms / 1000)

    # 이미지 가져오기 — 여기서 실패하면 태깅도 유해도 못 한다
    try:
        with clock("fetch"):
            if file is not None:
                data = await file.read()
            elif image_url:
                data = await fetch_image(image_url)
            else:
                raise HTTPException(400, "file 또는 image_url 중 하나가 필요합니다")
        if not data:
            raise HTTPException(400, "빈 이미지입니다")
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(502, "이미지를 가져오지 못했습니다: %s" % e)

    # 태그 실패 -> 등록은 통과시킨다. 나중에 다시 붙이면 된다
    if _fail == "tagging":
        tags = {n: [] for n in T.AXIS_ORDER}
        tagging = Tagging(status="failed", error="tagger unavailable (forced)")
        tagger_name = "n/a"
    elif engine in ("vlm", "hybrid"):
        run = run_hybrid if engine == "hybrid" else run_vlm
        try:
            tags, free, vmod, free_parent, tagger_name, free_en = await run(data, clock)
            tagging = Tagging(status="ok")
        except Exception as e:
            tags, free, vmod = {n: [] for n in T.AXIS_ORDER}, [], None
            tagging = Tagging(status="failed", error=str(e)[:200])
            tagger_name = "n/a"
    else:
        try:
            with clock("clip"):
                tg = tagger()
                tags = tg(data)
            tagging = Tagging(status="ok")
            tagger_name = getattr(tg, "name", config.BACKEND)
        except Exception as e:
            tags = {n: [] for n in T.AXIS_ORDER}
            tagging = Tagging(status="failed", error=str(e)[:200])
            tagger_name = "n/a"

    if _fail == "moderation":
        mod = Moderation(status="failed", decision="review", error="forced")
    elif vmod is not None:
        mod = vmod
    else:
        mod = moderate(data)

    return AnalysisResult(
        artwork_id=artwork_id, tags=tags, tagging=tagging, moderation=mod,
        model={"tagger": tagger_name,
               "moderator": config.VLM_MODEL if vmod is not None else "none"},
        free_tags=free, free_parent=free_parent, free_tags_en=free_en,
        elapsed_ms=int((time.time() - t0) * 1000), timings=clock.ms,
        mock=(config.BACKEND == "mock"),
    )
