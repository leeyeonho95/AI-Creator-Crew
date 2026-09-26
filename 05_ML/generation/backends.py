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

    def __init__(self, urls, token: str = ""):
        if isinstance(urls, str):
            urls = [urls]
        self.urls = [u.rstrip("/") for u in urls if u]
        self.url = self.urls[0] if self.urls else ""
        self.token = token
        self._fleet_at, self._fleet_map = 0.0, {}

    def _fleet(self) -> dict:
        """repo -> url 표. 서버마다 `/health` 를 물어 만든다.

        sd-server 는 뜰 때 받은 체크포인트 하나만 들고 있고 바꾸지 못한다.
        그래서 모델을 늘리려면 **서버를 늘린다.** 여기서 어느 서버가 무엇을
        들고 있는지 모아 두고, `txt2img` 이 checkpoint 로 골라 보낸다.

        매 요청마다 묻지 않는다 — `GET /models` 를 BE 가 자주 부를 수 있다.
        같은 repo 를 둘이 들고 있으면 **먼저 적힌 쪽**을 쓴다.
        """
        now = time.time()
        if self._fleet_map and now - self._fleet_at < config.SD_FLEET_TTL:
            return self._fleet_map
        fleet = {}
        for u in self.urls:
            try:
                r = httpx.get(u + "/health", timeout=5)
                m = ((r.json() or {}).get("model") or "").strip()
            except Exception:
                continue
            if m:
                fleet.setdefault(m, u)
        if fleet:                      # 전부 실패하면 옛 표를 남겨 둔다
            self._fleet_at, self._fleet_map = now, fleet
        return fleet

    def model(self) -> str:
        f = self._fleet()
        return ", ".join(sorted(f)) if f else "unreachable"

    def ready(self, model_id: str) -> bool:
        """이 백엔드가 그 모델을 **지금** 그릴 수 있나.

        함대 안 어느 서버든 그 repo 를 들고 있으면 켠다. 없으면 `GET /models` 에서
        빠지고 FE 선택지에도 안 나온다 — 첫 요청 때 7GB 를 받는 일을 막는다.
        """
        from . import registry as R
        spec = R.MODELS.get(model_id) or {}
        repo = spec.get("repo", "")
        return bool(repo) and repo in self._fleet()

    def txt2img(self, req: dict) -> list:
        """PNG 바이트 목록을 돌려준다. seed 는 info 에서 되받는다."""
        # 레지스트리가 넣어 준 checkpoint 로 담당 서버를 고른다.
        #
        # ⚠️ **폴백하지 않는다.** 표에 없다고 첫 서버로 보내면 sdxl-lightning-4 요청이
        #    base 서버에서 4스텝·cfg0 으로 그려져 **형체 없는 그림이 조용히 나온다.**
        #    (2026-09-21 실제로 당했다 — 틀린 그림이 에러 없이 MinIO 까지 올라갔다.)
        #    표가 낡았을 수 있으니 한 번만 다시 묻고, 그래도 없으면 **실패로 알린다.**
        want = (req.get("checkpoint") or "").strip()
        if want:
            url = self._fleet().get(want)
            if not url:
                self._fleet_at = 0.0          # 캐시 무효화 후 재조회
                url = self._fleet().get(want)
            if not url:
                raise GenError(
                    "이 모델을 든 SD 서버가 없습니다: %s (함대: %s)"
                    % (want, ", ".join(self.urls) or "없음"))
        else:
            url = self.url                    # model_id 없이 원시 인자로 부르는 시험 경로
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
            r = httpx.post(url + "/sdapi/v1/txt2img", json=body,
                           headers=headers, timeout=config.GEN_TIMEOUT)
        except Exception as e:
            raise GenError("SD 서버에 못 붙었습니다 (%s): %s" % (url, e))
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


#: GMS 가 받는 크기 세 가지. 우리 비율은 다섯이라 **가장 가까운 것으로 맞춘다.**
#
# 정확한 비가 아니어도 된다 — 응답의 실제 크기를 그대로 내보내므로 화면 레이아웃은
# 안 깨진다. 다만 **사용자가 고른 비율과 다를 수 있어** 라우터가 경고로 알린다.
_GMS_SIZES = ((1024, 1024), (1536, 1024), (1024, 1536))


def gms_size(width: int, height: int) -> str:
    """우리 치수 -> GMS 크기 문자열. 세로비가 가장 가까운 것을 고른다."""
    want = (height or 1024) / float(width or 1024)
    best = min(_GMS_SIZES, key=lambda s: abs(s[1] / float(s[0]) - want))
    return "%dx%d" % best


class GmsBackend:
    """OpenAI 호환 게이트웨이(`/images/generations`) 를 부른다.

    **우리 GPU 와 나란히 둔다.** SDXL 은 CLIP 을 텍스트 인코더로 써서 지시가 열 개쯤
    되면 작은 것부터 밀린다 — 화풍·동작·주변 사람이 사라졌다 (2026-09-26 실측).
    이쪽은 LLM 기반 인코더라 긴 문장을 따라간다.

    ⚠️ **시드가 없다.** 같은 입력으로 같은 그림을 다시 못 뽑는다. 레지스트리가
       `ignored` 로 알리고, 화면은 슬라이더를 잠근다. `info["seed"]` 는 -1 이다.

    ⚠️ **네거티브도 없다.** 손·글자를 막던 `BASE_NEGATIVE` 가 안 탄다.
    """

    name = "gms"

    def model(self) -> str:
        return config.GMS_MODEL if config.GMS_KEY else "gms(키 없음)"

    def ready(self, model_id: str) -> bool:
        """키와 주소가 있으면 켠다. **가중치를 받을 필요가 없다** — 원격이다."""
        return bool(config.GMS_BASE and config.GMS_KEY)

    def _ask(self, path: str, size: str, t0: float, **kw):
        """생성과 편집이 같은 응답 모양이라 뒤처리를 한자리에 둔다."""
        if not (config.GMS_BASE and config.GMS_KEY):
            raise GenError("GMS 주소나 키가 없습니다. GMS_BASE·GMS_KEY 를 넣어주세요")
        try:
            r = httpx.post(config.GMS_BASE + path,
                           headers={"Authorization": "Bearer " + config.GMS_KEY},
                           timeout=config.GMS_TIMEOUT, **kw)
        except httpx.HTTPError as e:
            raise GenError("GMS 호출 실패: %s" % e)
        if r.status_code != 200:
            # **본문을 잘라서 남긴다.** 쿼터·모델명 오류가 여기에만 적혀 온다
            raise GenError("GMS %s: %s" % (r.status_code, r.text[:300]))
        try:
            item = (r.json().get("data") or [{}])[0]
        except json.JSONDecodeError:
            raise GenError("GMS 응답을 읽지 못했습니다")
        b64 = item.get("b64_json")
        if not b64:
            raise GenError("GMS 가 그림을 안 줬습니다")
        info = {"seed": -1, "sd_model_name": config.GMS_MODEL,
                "took_sec": round(time.time() - t0, 2)}
        return [base64.b64decode(b64)], info

    def txt2img(self, req: dict):
        size = gms_size(int(req.get("width") or 1024), int(req.get("height") or 1024))
        return self._ask("/images/generations", size, time.time(), json={
            "model": config.GMS_MODEL,
            "prompt": req["prompt"],
            "n": 1,
            "size": size,
            "quality": config.GMS_QUALITY,
        })

    def img2img(self, req: dict, init: bytes):
        """**기준 그림에서 고친다.** 새로 그리지 않는다.

        시드 고정으로는 구도가 안 남았다 — 화풍만 바꿔도 통째로 달라졌다.
        그림이 연속성을 들고 있으면 그 문제가 사라진다. 실측(2026-09-26):

            화풍만 만화로   -> 고양이·밥그릇·골목·벽등이 그대로 남았다
            조명만 한낮으로 -> 사진 화풍과 구도를 지킨 채 빛만 바뀌었다

        ⚠️ **multipart 다.** 생성은 JSON 인데 여기는 파일을 올린다.
        """
        size = gms_size(int(req.get("width") or 1024), int(req.get("height") or 1024))
        return self._ask(
            "/images/edits", size, time.time(),
            files={"image": ("base.png", init, "image/png")},
            data={"model": config.GMS_MODEL, "prompt": req["prompt"],
                  "n": "1", "size": size, "quality": config.GMS_QUALITY})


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


_GMS = None


def backend():
    """기본 백엔드. **모델을 모를 때만** 쓴다 (원시 시험 경로·상태 조회)."""
    global _BACKEND
    if _BACKEND is None:
        if config.GEN_BACKEND == "mock":
            _BACKEND = MockBackend()
        else:
            _BACKEND = A1111Backend(config.SD_URLS, config.SD_TOKEN)
    return _BACKEND


def gms():
    global _GMS
    if _GMS is None:
        _GMS = GmsBackend()
    return _GMS


def backend_for(model_id: str):
    """**모델이 백엔드를 고른다.**

    전에는 전역으로 하나만 골랐다. 우리 GPU 와 GMS 를 스튜디오에 **나란히** 올리면서
    요청마다 갈라야 해졌다 — 목록에 둘 다 뜨는데 한쪽으로만 보내면, 고른 모델과
    다른 데서 그려지고 그건 조용한 오답이 된다.

    `mock` 일 때는 전부 mock 이다. 연동만 먼저 볼 때 외부 과금이 나가면 안 된다.
    """
    if config.GEN_BACKEND == "mock":
        return backend()
    from . import registry as R
    if (R.MODELS.get(model_id) or {}).get("backend") == "gms":
        return gms()
    return backend()
