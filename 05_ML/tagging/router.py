# -*- coding: utf-8 -*-
"""자동 태깅 — 엔드포인트.

Spring 이 Artwork 등록 뒤에 부른다. 이미지 한 장을 받아 화풍·주제 태그와
유해 판정을 돌려준다. 경계는 **HTTP 응답 한 줄**이고, 저장·재시도·상태 관리는 BE 다.
"""
import time
from typing import Optional

import httpx
from fastapi import APIRouter, Depends, File, Form, HTTPException, Query, UploadFile

import config
from auth import require_key

from . import taxonomy as T
from .clip import ClipTagger, MockTagger
from .schema import AnalysisResult, Moderation, Tagging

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
    """유해 판별.

    **직접 학습하지 않는다.** 외부 API(AWS Rekognition)에 맡긴다 — 틀렸을 때 대가가
    큰 영역이라 검증된 걸 쓴다. 아직 안 붙였으므로 지금은 실패로 응답한다.

    ⚠️ 판별이 실패했을 때 **통과시키면 안 된다.** 티켓의 「AI 오류가 등록을 막지 않는다」를
       여기 그대로 적용하면 판별이 죽은 동안 유해물이 그대로 공개된다.
       다만 차단까지 갈 일은 아니다 — 1차 모델 · 2차 관리자 구조이므로
       **관리자 검토 대기(review)** 가 맞는 자리다.
    """
    return Moderation(status="failed", decision="review",
                      error="moderator not configured")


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
):
    t0 = time.time()
    if _delay_ms:
        time.sleep(_delay_ms / 1000)

    # 이미지 가져오기 — 여기서 실패하면 태깅도 유해도 못 한다
    try:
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
    else:
        try:
            tg = tagger()
            tags = tg(data)
            tagging = Tagging(status="ok")
            tagger_name = getattr(tg, "name", config.BACKEND)
        except Exception as e:
            tags = {n: [] for n in T.AXIS_ORDER}
            tagging = Tagging(status="failed", error=str(e)[:200])
            tagger_name = "n/a"

    mod = (Moderation(status="failed", decision="review", error="forced")
           if _fail == "moderation" else moderate(data))

    return AnalysisResult(
        artwork_id=artwork_id, tags=tags, tagging=tagging, moderation=mod,
        model={"tagger": tagger_name, "moderator": "none"},
        elapsed_ms=int((time.time() - t0) * 1000),
        mock=(config.BACKEND == "mock"),
    )
