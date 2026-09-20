# -*- coding: utf-8 -*-
"""생성 백엔드 — 「어디서 그리는가」만 다르고 결과 모양은 같다.

    a1111  이미 떠 있는 SD 서버(7860)에 넘긴다. **기본값.**
    mock   모델 없이 같은 모양의 답을 낸다. BE 연동만 먼저 할 때.

왜 프록시가 기본인가 — 이 서버에는 SDXL 이 이미 떠 있다. 같은 프로세스에서
파이프라인을 또 올리면 VRAM 에 같은 모델이 두 벌 올라가고, 뜨는 데 수십 초가 더 든다.
`tagging/clip.py` 가 MockTagger/ClipTagger 를 고르는 것과 같은 구조다.

나중에 in-process 로 옮기고 싶으면 여기 클래스를 하나 더 넣으면 된다.
라우터와 워커는 안 바뀐다.
"""
import base64
import hashlib
import io
import json
import time

import httpx

import config


class GenError(RuntimeError):
    """생성 실패. 라우터가 502 로 바꾼다."""


class A1111Backend:
    """A1111 호환 `/sdapi/v1/txt2img` 를 부른다."""

    name = "a1111-proxy"

    def __init__(self, url: str, token: str = ""):
        self.url = url.rstrip("/")
        self.token = token

    def model(self) -> str:
        try:
            r = httpx.get(self.url + "/health", timeout=5)
            return (r.json() or {}).get("model", "unknown")
        except Exception:
            return "unreachable"

    def ready(self, model_id: str) -> bool:
        """이 백엔드가 그 모델을 **지금** 그릴 수 있나.

        sd-server 는 뜰 때 받은 체크포인트 하나만 들고 있고 바꾸지 못한다.
        그래서 거기 올라간 모델 하나만 켠다 — 나머지는 `GET /models` 에서 빠지고,
        FE 선택지에도 안 나온다. (함대 백엔드가 붙으면 여기만 바뀐다.)
        """
        from . import registry as R
        spec = R.MODELS.get(model_id) or {}
        repo = spec.get("repo", "")
        return bool(repo) and repo == self.model()

    def txt2img(self, req: dict) -> list:
        """PNG 바이트 목록을 돌려준다. seed 는 info 에서 되받는다."""
        headers = {"X-Token": self.token} if self.token else {}
        body = {
            "prompt": req["prompt"],
            "negative_prompt": req.get("negative_prompt") or "",
            "steps": req.get("steps", 20),
            "width": req.get("width", 1024),
            "height": req.get("height", 1024),
            "cfg_scale": req.get("cfg_scale", 7.0),
            "seed": req.get("seed", -1),
        }
        try:
            r = httpx.post(self.url + "/sdapi/v1/txt2img", json=body,
                           headers=headers, timeout=config.GEN_TIMEOUT)
        except Exception as e:
            raise GenError("SD 서버에 못 붙었습니다 (%s): %s" % (self.url, e))
        if r.status_code != 200:
            raise GenError("SD 서버 %d: %s" % (r.status_code, r.text[:200]))

        data = r.json()
        info = {}
        try:
            info = json.loads(data.get("info") or "{}")
        except Exception:
            pass
        images = [base64.b64decode(b) for b in (data.get("images") or [])]
        if not images:
            raise GenError("SD 서버가 이미지를 주지 않았습니다")
        return images, info


class MockBackend:
    """모델 없이. **같은 프롬프트면 항상 같은 그림**이다.

    무작위로 만들면 두 번 불러 다른 게 왔을 때 연동이 틀린 건지 mock 이 그런 건지
    구분할 수 없다 — `tagging/clip.py` 의 MockTagger 와 같은 이유다.
    """

    name = "mock"

    def model(self) -> str:
        return "mock"

    def ready(self, model_id: str) -> bool:
        from . import registry as R
        return model_id in R.MODELS

    def txt2img(self, req: dict):
        from PIL import Image

        w = int(req.get("width", 1024)) or 1024
        h = int(req.get("height", 1024)) or 1024
        seed = req.get("seed", -1)
        digest = hashlib.sha256(
            (req["prompt"] + "|" + str(seed)).encode("utf-8")).digest()
        color = (digest[0], digest[1], digest[2])
        img = Image.new("RGB", (w, h), color)
        buf = io.BytesIO()
        img.save(buf, format="PNG")
        info = {"seed": seed if seed >= 0 else int.from_bytes(digest[:4], "big"),
                "sd_model_name": "mock", "took_sec": 0.0}
        return [buf.getvalue()], info


_BACKEND = None


def backend():
    """첫 요청 때 고른다."""
    global _BACKEND
    if _BACKEND is None:
        if config.GEN_BACKEND == "mock":
            _BACKEND = MockBackend()
        else:
            _BACKEND = A1111Backend(config.SD_URL, config.SD_TOKEN)
    return _BACKEND
