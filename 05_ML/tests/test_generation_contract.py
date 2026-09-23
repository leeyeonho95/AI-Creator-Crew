# -*- coding: utf-8 -*-
"""생성 경로의 **BE 계약**. `worker/README.md` 2·4·5절이 정본이다.

생성은 HTTP 가 아니라 큐를 탄다. 그래서 어긋나도 400 이 화면에 뜨지 않고,
잡이 조용히 FAILED 로 굳고 토큰 홀드만 남는다. **여기서 잡아야 한다.**

돌리는 것은 BE 가 실제로 보내는 봉투다. `AmqpGpuJobPublisher` 가 만드는 모양을
그대로 두고, `worker/consume.py` 가 하는 매핑을 거쳐 `/generate` 에 넣는다.
모델은 쓰지 않는다 (GEN_BACKEND=mock) — 여기서 보는 것은 계약이지 그림이 아니다.
"""
import time
import uuid

import pytest

# 환경변수는 tests/conftest.py 가 넣는다. 여기서 넣으면 늦는다 —
# 알파벳 순으로 앞선 모듈이 config 를 이미 읽어버린다.
import config          # noqa: E402
import storage         # noqa: E402
from worker.routes import ROUTES   # noqa: E402

pytestmark = pytest.mark.skipif(
    not config.ENABLE_GENERATION,
    reason="생성 라우터가 꺼져 있다 (ENABLE_GENERATION=1 로 켠다)")

KEY = "X-Internal-Key"


@pytest.fixture
def client(monkeypatch):
    """MinIO 를 흉내 낸다. 올린 것을 그대로 들고 있어 저장 여부를 확인할 수 있다."""
    put = {}
    monkeypatch.setattr(storage, "configured", lambda: True)
    monkeypatch.setattr(storage, "put_bytes",
                        lambda k, b, ct=None: put.__setitem__(k, b))
    monkeypatch.setattr(storage, "presigned_url",
                        lambda k, ttl=None: "http://127.0.0.1:9010/%s?sig=x" % k)

    from fastapi.testclient import TestClient
    import app as appmod
    c = TestClient(appmod.app)
    c.put_store = put
    return c


def envelope(**over):
    """`AmqpGpuJobPublisher.publishGenerate` 가 만드는 봉투 그대로."""
    job_id = str(uuid.uuid4())
    body = {
        "job_id": job_id,
        "type": "image.generate",
        "deadline_at": int((time.time() + 90) * 1000),
        "output_key": "works/42/%s.png" % job_id,
        "payload": {
            "prompt": "a watercolor cat, soft light",
            "negative_prompt": "",
            "model_id": "sdxl-base",
            "aspect": "16:9",
            "resolution": 1024,
            # BE 는 항상 -1 을 보낸다 (StudioGenerateService.RANDOM_SEED).
            "seed": -1,
        },
    }
    body.update(over)
    return body


def to_payload(msg):
    """`worker/consume.py` 의 `_work` 가 하는 매핑. **바꾸면 여기도 바꾼다.**

    BE 는 `output_key` 를 봉투 최상위에 두는데 `/generate` 는 payload 안의
    `object_key` 로 받는다. 이 세 줄이 그 둘을 잇는다.
    """
    payload = dict(msg.get("payload") or {})
    if msg.get("output_key") and not payload.get("object_key"):
        payload["object_key"] = msg["output_key"]
    payload.setdefault("job_id", str(msg.get("job_id") or ""))
    return payload


def test_worker_route_table_has_generate():
    """BE 의 `GpuJobType.GENERATE` 와 같은 문자열이어야 한다."""
    assert "image.generate" in ROUTES
    assert ROUTES["image.generate"] == ("POST", "/generate", "json")


def test_generate_accepts_the_envelope_the_backend_publishes(client):
    """BE 가 실제로 보내는 값으로 한 바퀴 돈다."""
    msg = envelope()
    r = client.post("/generate", json=to_payload(msg), headers={KEY: config.INTERNAL_KEY})
    assert r.status_code == 200, r.text
    out = r.json()

    # 워커는 stored 가 false 면 STORAGE_FAILED 로 회신하고 잡이 실패한다.
    assert out["stored"] is True
    assert msg["output_key"] in client.put_store, "BE 가 정한 키에 저장해야 멱등하다"


def test_result_carries_every_field_the_backend_reads(client):
    """`StudioResultListener.parse` 와 `StudioResultService.apply` 가 읽는 것들."""
    msg = envelope()
    out = client.post("/generate", json=to_payload(msg),
                      headers={KEY: config.INTERNAL_KEY}).json()

    image = out["images"][0]
    assert image["object_key"] == msg["output_key"], \
        "BE 는 자기가 정한 키를 믿는다. 다르면 경고가 찍힌다"
    assert isinstance(image["seed"], int) and image["seed"] >= 0, \
        "seed 는 실제로 쓴 값이다. 그대로 넣으면 재현된다"
    # BE 는 없으면 0 으로 넘기지만, 있으면 작품 치수로 그대로 들어간다.
    assert image["width"] > 0 and image["height"] > 0


def test_url_is_never_filled(client):
    """**presigned URL 을 결과에 싣지 않는다** (worker/README.md 5절).

    하나, 서명에 host 가 들어가는데 GPU 는 MinIO 를 터널로 봐서 그 주소로 서명하면
    받는 쪽에서 안 열린다. 둘, presigned URL 은 그 객체에 대한 접근 권한 그 자체라
    큐 메시지와 로그에 남길 값이 아니다. URL 은 Spring 이 만든다.
    """
    out = client.post("/generate", json=to_payload(envelope()),
                      headers={KEY: config.INTERNAL_KEY}).json()
    assert out["images"][0]["url"] == ""


def test_aspect_16_9_is_wider_than_tall(client):
    """비율이 실제로 반영되는지. 늘리기 단계가 빠지면 정사각형이 나온다."""
    out = client.post("/generate", json=to_payload(envelope()),
                      headers={KEY: config.INTERNAL_KEY}).json()
    image = out["images"][0]
    assert image["width"] > image["height"]


@pytest.mark.parametrize("over, why", [
    ({"model_id": "sdxl-turbo"}, "레지스트리에 없는 모델"),
    ({"aspect": "21:9"}, "모델이 지원하지 않는 비율"),
    ({"resolution": 2048}, "모델이 지원하지 않는 해상도"),
])
def test_unknown_options_are_rejected_as_bad_request(client, over, why):
    """400 이어야 워커가 `BAD_REQUEST` 로 옮긴다.

    500 이면 `SD_ERROR` 가 되고 BE 가 **재시도 가능**으로 분류해 GPU 를 또 태운다.
    고치기 전에는 몇 번을 해도 같은 결과라 그게 더 나쁘다.
    """
    msg = envelope()
    msg["payload"].update(over)
    r = client.post("/generate", json=to_payload(msg), headers={KEY: config.INTERNAL_KEY})
    assert r.status_code == 400, "%s 는 400 이어야 한다 (받은 값: %d)" % (why, r.status_code)


def test_object_key_outside_works_is_rejected(client):
    """큐는 우리 것이지만 그 앞단은 아니다. 버킷 아무 데나 쓰게 두지 않는다."""
    r = client.post("/generate", json=to_payload(envelope(output_key="tmp/x.png")),
                    headers={KEY: config.INTERNAL_KEY})
    assert r.status_code == 400
