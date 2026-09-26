# -*- coding: utf-8 -*-
"""이미지 생성 — 엔드포인트.

    POST /generate     프롬프트 -> 그림 -> MinIO 업로드 -> object_key 회신

**본문으로 이미지를 돌려주지 않는 것이 기본이다.** 큐를 거쳐 오는 요청이라
응답이 그대로 메시지가 된다. base64 를 실으면 브로커가 메가바이트를 나른다.
`return_base64=true` 는 붙여보는 동안에만 쓴다.

GPU 는 한 장뿐인 자원이라 SD 서버가 이미 줄을 세운다(LOCK). 여기서 또 세면
두 겹이 되어 타임아웃 원인을 못 찾는다 — 줄은 한 곳에서만 선다.
"""
import base64
import io
import time
import uuid
from typing import Optional

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field

import config
import storage
from auth import require_key

from . import registry as R
from .backends import GenError, backend, backend_for

router = APIRouter(tags=["generation"])


def _upscale(png: bytes, w: int, h: int) -> bytes:
    """그린 그림을 목표 크기로 늘린다. 이미 그 크기면 그대로 돌려준다.

    SDXL 은 1024² 근방에서 학습됐다. 그보다 크게 **그리면** 인물이 둘로 갈라지므로
    registry 는 「크게 뽑지 않고 크게 키운다」를 택했다 — latent 크기로 그리고 여기서 늘린다.
    이 단계가 없으면 resolution 1024 와 1536 이 **같은 크기를 내놓는다** (2026-09-21 실제로 그랬다).

    단순 리샘플이다. 없던 디테일이 생기지는 않는다 —
    초해상 모델(Real-ESRGAN 등)을 붙이려면 **이 함수만** 바꾸면 된다.
    """
    from PIL import Image          # 생성 경로에서만 쓴다 (backends.MockBackend 와 같은 방식)

    im = Image.open(io.BytesIO(png))
    if im.size == (w, h):
        return png
    im = im.convert("RGB").resize((w, h), Image.LANCZOS)
    buf = io.BytesIO()
    im.save(buf, format="PNG")
    return buf.getvalue()


def _init_bytes(body) -> bytes:
    """고쳐가기의 기준 그림을 꺼내 온다. 없으면 빈 값.

    **키가 먼저다.** 배포에서는 그림이 이미 MinIO 에 있어 키만 오가면 되고,
    b64 로 주고받으면 큐와 BE 가 수 MB 를 나른다. `init_b64` 는 저장소가 없는
    로컬 확인용 뒷길이다.
    """
    if body.init_key:
        try:
            return storage.get_bytes(body.init_key)
        except Exception as e:
            raise HTTPException(502, "기준 그림을 못 읽었습니다: %s" % str(e)[:160])
    if body.init_b64:
        raw = body.init_b64
        if "," in raw[:64] and raw.lstrip().startswith("data:"):
            raw = raw.split(",", 1)[1]      # `data:image/png;base64,...` 도 받아준다
        try:
            return base64.b64decode(raw)
        except Exception:
            raise HTTPException(400, "init_b64 를 읽지 못했습니다")
    return b""


def _keep(job_id: str, i: int, png: bytes) -> str:
    """업로드가 실패했을 때 그림을 디스크에 남긴다.

    30초 걸려 만든 걸 버리지 않는다. MinIO 가 돌아오면 이 파일만 다시 올리면 되고,
    그동안 메시지는 작게 유지된다.
    """
    import pathlib
    try:
        d = pathlib.Path(config.GEN_LOCAL_DIR).expanduser() / job_id
        d.mkdir(parents=True, exist_ok=True)
        f = d / ("%d.png" % i)
        f.write_bytes(png)
        return str(f)
    except Exception:
        return ""


class GenerateIn(BaseModel):
    """FE 가 고르는 것은 **모델·비율·해상도 셋**이다.

    치수 표와 모델별 고정값은 `generation/registry.py` 가 소유한다. BE 는 FE 선택을
    그대로 넘기기만 하면 된다 — 같은 표가 `GET /models` 로도 나가므로 두 곳이
    어긋날 일이 없다.

    `width`/`height`/`steps`/`cfg_scale` 은 **원시 덮어쓰기**다. 시험용으로 남겨 둔다.
    """
    prompt: str = Field(..., min_length=1, description="영어 프롬프트. 한국어는 /coach 가 먼저 옮긴다")
    negative_prompt: str = ""
    model_id: str = Field("", description="비우면 width/height 를 그대로 쓴다 (시험용)")
    aspect: str = Field("1:1", description="1:1 · 4:5 · 3:2 · 16:9 · 9:16")
    resolution: int = Field(1024, description="1024 · 1536 · 2048")
    steps: Optional[int] = Field(None, ge=1, le=150)
    cfg_scale: Optional[float] = Field(None, ge=0.0, le=30.0)
    width: Optional[int] = Field(None, ge=64, le=2048)
    height: Optional[int] = Field(None, ge=64, le=2048)
    seed: int = Field(-1, description="-1 이면 무작위. 재현하려면 응답의 seed 를 그대로 넣는다")
    job_id: str = Field("", description="BE 의 작업 id. 저장 경로에 쓴다")
    object_key: str = Field("", description="저장 위치. BE 가 정한다. works/ 로 시작해야 한다")
    # ── 고쳐가기 — 기준 그림에서 고친다 ──────────────────────
    #
    # 하나라도 오면 **편집**이다. 새로 그리지 않고 그 그림을 고친다.
    # 시드 고정으로는 구도가 안 남았다 — 화풍만 바꿔도 통째로 달라졌다
    # (2026-09-26 실측). 그림이 연속성을 들고 있으면 그 문제가 사라진다.
    #
    # ⚠️ **둘 다 받는 이유가 있다.** 배포는 그림이 MinIO 에 있어 `init_key` 로
    #    키만 오가면 되고, 로컬 확인은 저장소 없이 `data:` URL 로 도니 `init_b64`
    #    가 필요하다. 키가 있으면 키를 먼저 쓴다.
    init_key: str = Field("", description="기준 그림의 저장 키. 05_ML 이 직접 꺼내 온다")
    init_b64: str = Field("", description="기준 그림 자체. 저장소가 없는 로컬 확인용")
    return_base64: bool = Field(False, description="개발용. 켜면 응답이 커진다")


class GeneratedImage(BaseModel):
    object_key: str = ""
    width: int = 0
    height: int = 0
    url: str = ""
    b64: str = ""
    local_path: str = Field("", description="업로드가 실패했을 때만 찬다. 이 서버 안의 경로")
    bytes: int = 0
    seed: int = -1


class GenerateOut(BaseModel):
    job_id: str
    images: list[GeneratedImage]
    model: str
    model_id: str = ""
    stored: bool
    elapsed_ms: int
    mock: bool
    warning: str = ""
    # 무엇을 실제로 썼고, 요청 중 무엇을 무시했는지. **조용히 고치지 않는다** —
    # 알려주지 않으면 BE 가 「steps 20 을 보냈는데 왜 4 가 오지」로 하루를 쓴다
    applied: dict = {}
    overridden: dict = {}
    warnings: list[str] = []


def _safe_key(key: str) -> str:
    """BE 가 준 저장 위치를 검증한다.

    큐 메시지가 버킷 아무 데나 쓰게 두면 안 된다 — 큐는 우리 것이지만 그 앞단은 아니다.
    기존 업로드 규약과 같은 `works/` 아래만 받는다.
    """
    k = (key or "").strip().lstrip("/")
    if not k:
        return ""
    if ".." in k or not k.startswith("works/"):
        raise HTTPException(400, "object_key 는 works/ 로 시작해야 합니다: %s" % key[:80])
    return k


@router.get("/models")
def models():
    """FE 카탈로그. **가중치가 실제로 있는 모델만 isActive 다.**

    없는 모델을 켜두면 첫 요청이 7GB 를 받다가 데드라인을 넘긴다.
    """
    return R.catalog(lambda mid: backend_for(mid).ready(mid))


@router.post("/generate", response_model=GenerateOut,
             dependencies=[Depends(require_key)])
def generate(body: GenerateIn):
    t0 = time.time()
    job_id = body.job_id or uuid.uuid4().hex[:12]
    # **모델이 백엔드를 고른다.** 우리 GPU 와 GMS 가 목록에 같이 올라 있어서,
    # 전역으로 하나만 고르면 고른 모델과 다른 데서 그려진다
    be = backend_for(body.model_id or "")
    req = body.model_dump()
    key_base = _safe_key(body.object_key)

    # 모델을 지정하면 레지스트리가 치수·스텝·cfg 를 정한다. 안 하면 원시 값 그대로(시험용)
    applied, overridden, warnings, model_id = {}, {}, [], ""
    if body.model_id:
        try:
            res = R.resolve(body.model_id, req)
        except ValueError as e:
            raise HTTPException(400, str(e))
        applied, overridden = res["applied"], res["overridden"]
        warnings, model_id = res["warnings"], res["model_id"]
        req.update(applied)
        req["checkpoint"] = res["spec"].get("repo", "")
        req["upscale"] = res["dim"]["upscale"]
        out_w, out_h = res["dim"]["out_width"], res["dim"]["out_height"]
    else:
        out_w = out_h = 0          # model_id 없는 시험 경로는 원시 크기 그대로 둔다
        req["width"] = body.width or 1024
        req["height"] = body.height or 1024
        req["steps"] = body.steps or 20
        req["cfg_scale"] = body.cfg_scale if body.cfg_scale is not None else 7.0
        applied = {k: req[k] for k in ("width", "height", "steps", "cfg_scale")}

    # ── 기준 그림이 오면 **고친다.** 새로 안 그린다 ───────────
    #
    # 키가 먼저다 — 배포는 그림이 MinIO 에 있어 키만 오가면 되고, 저장소가 없는
    # 로컬 확인에서만 b64 가 온다.
    init = _init_bytes(body)
    edit = bool(init) and hasattr(be, "img2img")
    if init and not edit:
        # ⚠️ **거절한다. 새로 그려서 돌려주지 않는다.**
        #
        # 「고쳐줘」와 「새로 그려줘」는 다른 요청이다. 못 고치는데 새 그림을 주면
        # 화면은 「기준 그림에서 고쳤어요」라고 적어 둔 채 **딴 그림을 보여준다.**
        #
        # 전에는 경고만 달았는데, **화면이 `warnings` 를 안 읽는다.** 그래서
        # 사실상 말없이 새로 그리는 것과 같았다 (2026-09-26 확인).
        #
        # 400 이어야 워커가 `BAD_REQUEST` 로 옮겨 **재시도를 안 한다** — 같은
        # 요청을 다시 보내봐야 결과가 같다 (`test_generation_contract.py` 의 규칙).
        raise HTTPException(
            400, "%s 는 기준 그림에서 고치지 못합니다. 고치려면 그 기능을 지원하는 "
                 "모델을 고르세요" % (model_id or "이 모델"))

    try:
        images, info = be.img2img(req, init) if edit else be.txt2img(req)
    except GenError as e:
        raise HTTPException(502, str(e))
    except Exception as e:
        raise HTTPException(500, "생성 실패: %s" % str(e)[:200])

    seed = int(info.get("seed", body.seed))

    # 저장하기 **전에** 늘린다. MinIO 에도, BE 가 받는 크기에도 같은 그림이 가야 한다.
    if out_w and out_h:
        try:
            images = [_upscale(png, out_w, out_h) for png in images]
        except Exception as e:
            # 늘리다 실패해도 그림 자체는 살아 있다. 원본 크기로 내보내고 알린다.
            warnings.append("업스케일 실패(원본 크기로 내보냅니다): %s" % str(e)[:120])
            out_w = out_h = 0

    out, warning, stored = [], "", False

    for i, png in enumerate(images):
        # **실제로 나간 크기**를 보고한다. applied 는 파이프라인에 준 값이라 늘리기 전 크기다.
        item = GeneratedImage(bytes=len(png), seed=seed,
                              width=int(out_w or applied.get("width", 0)),
                              height=int(out_h or applied.get("height", 0)))
        if storage.configured():
            # BE 가 키를 줬으면 **그 자리에 쓴다.** 재배달돼도 같은 키를 덮어써 멱등하다.
            # 여러 장이면 뒤에 번호를 붙인다.
            if key_base:
                key = key_base if len(images) == 1 else "%s.%d%s" % (
                    key_base.rsplit(".", 1)[0], i, "." + key_base.rsplit(".", 1)[-1])
            else:
                key = "%s/%s/%d.png" % (config.MINIO_PREFIX.strip("/"), job_id, i)
            try:
                storage.put_bytes(key, png, "image/png")
                item.object_key = key
                # **url 은 채우지 않는다.** worker/README.md 5절의 계약이고 이유가 둘이다.
                #
                # 하나, presigned URL 은 서명에 host 가 들어간다. GPU 서버는 MinIO 를
                # 터널(127.0.0.1:9010)로 보므로 그 주소로 서명하면 받는 쪽에서 안 열린다.
                # 열리지 않는 주소를 주느니 키만 주는 편이 낫다 — URL 은 화면 수명을
                # 아는 Spring 이 만든다(StudioPresignedImageUrlAdapter).
                #
                # 둘, presigned URL 은 **그 객체에 대한 접근 권한 그 자체**다. 결과
                # 메시지는 큐에 남고 로그에도 찍히는데 거기에 실을 값이 아니다.
                #
                # BE 는 object_key 만 읽는다(GpuJobResult). 채워도 쓰이지 않았다.
                stored = True
            except Exception as e:
                warning = "업로드 실패: %s" % str(e)[:160]
                item.local_path = _keep(job_id, i, png)
        else:
            warning = "MinIO 설정이 없어 저장하지 않았습니다"
            item.local_path = _keep(job_id, i, png)

        # base64 는 **달라고 했을 때만** 싣는다.
        # 업로드가 깨졌다고 자동으로 실어 보내면, MinIO 가 죽은 동안 모든 메시지가
        # 2.7MB 짜리가 되어 브로커까지 같이 넘어간다. 그림은 위에서 디스크에 남겼다.
        if body.return_base64:
            import base64 as _b64
            item.b64 = _b64.b64encode(png).decode("ascii")
        out.append(item)

    return GenerateOut(
        job_id=job_id, images=out, model=info.get("sd_model_name", be.model()),
        model_id=model_id, stored=stored,
        elapsed_ms=int((time.time() - t0) * 1000),
        mock=(config.GEN_BACKEND == "mock"), warning=warning,
        applied=applied, overridden=overridden, warnings=warnings,
    )


@router.get("/generate/health")
def generate_health():
    """생성 경로만 따로 본다 — SD 서버와 MinIO 중 어느 쪽이 죽었는지 가른다."""
    be = backend()
    return {"backend": config.GEN_BACKEND, "name": be.name,
            "model": be.model(), "sd_url": config.SD_URL,
            "storage": storage.health()}
