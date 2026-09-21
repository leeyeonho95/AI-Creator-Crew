# -*- coding: utf-8 -*-
"""이미지 생성 — 엔드포인트.

    POST /generate     프롬프트 -> 그림 -> MinIO 업로드 -> object_key 회신

**본문으로 이미지를 돌려주지 않는 것이 기본이다.** 큐를 거쳐 오는 요청이라
응답이 그대로 메시지가 된다. base64 를 실으면 브로커가 메가바이트를 나른다.
`return_base64=true` 는 붙여보는 동안에만 쓴다.

GPU 는 한 장뿐인 자원이라 SD 서버가 이미 줄을 세운다(LOCK). 여기서 또 세면
두 겹이 되어 타임아웃 원인을 못 찾는다 — 줄은 한 곳에서만 선다.
"""
import time
import uuid
from typing import Optional

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field

import config
import storage
from auth import require_key

from . import registry as R
from .backends import GenError, backend

router = APIRouter(tags=["generation"])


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
    return R.catalog(lambda mid: backend().ready(mid))


@router.post("/generate", response_model=GenerateOut,
             dependencies=[Depends(require_key)])
def generate(body: GenerateIn):
    t0 = time.time()
    job_id = body.job_id or uuid.uuid4().hex[:12]
    be = backend()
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
    else:
        req["width"] = body.width or 1024
        req["height"] = body.height or 1024
        req["steps"] = body.steps or 20
        req["cfg_scale"] = body.cfg_scale if body.cfg_scale is not None else 7.0
        applied = {k: req[k] for k in ("width", "height", "steps", "cfg_scale")}

    try:
        images, info = be.txt2img(req)
    except GenError as e:
        raise HTTPException(502, str(e))
    except Exception as e:
        raise HTTPException(500, "생성 실패: %s" % str(e)[:200])

    seed = int(info.get("seed", body.seed))
    out, warning, stored = [], "", False

    for i, png in enumerate(images):
        item = GeneratedImage(bytes=len(png), seed=seed,
                              width=int(applied.get("width", 0)),
                              height=int(applied.get("height", 0)))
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
                item.url = storage.presigned_url(key)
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
