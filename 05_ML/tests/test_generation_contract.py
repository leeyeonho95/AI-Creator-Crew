# -*- coding: utf-8 -*-
"""생성 경로의 **BE 계약**. `worker/README.md` 2·4·5절이 정본이다.

생성은 HTTP 가 아니라 큐를 탄다. 그래서 어긋나도 400 이 화면에 뜨지 않고,
잡이 조용히 FAILED 로 굳고 토큰 홀드만 남는다. **여기서 잡아야 한다.**

돌리는 것은 BE 가 실제로 보내는 봉투다. `AmqpGpuJobPublisher` 가 만드는 모양을
그대로 두고, `worker/consume.py` 가 하는 매핑을 거쳐 `/generate` 에 넣는다.
모델은 쓰지 않는다 (GEN_BACKEND=mock) — 여기서 보는 것은 계약이지 그림이 아니다.
"""
import base64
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


# ── GMS — 우리 GPU 와 나란히 ──────────────────────────────────
#
# SDXL 은 CLIP 을 텍스트 인코더로 써서 지시가 열 개쯤 되면 작은 것부터 밀린다.
# 같은 시드로 다섯 번 뽑아 확인했다 — 짧게 주면 픽셀 아트도 나오고 밥도 먹는데,
# 길어지면 둘 다 사라졌다 (2026-09-26 실측). GMS 는 LLM 기반 인코더라 따라간다.

def test_the_model_picks_the_backend(monkeypatch):
    """**전에는 전역으로 하나만 골랐다.**

    둘을 스튜디오에 같이 올리면서 요청마다 갈라야 해졌다 — 목록에 둘 다 뜨는데
    한쪽으로만 보내면 고른 모델과 다른 데서 그려지고, 그건 **조용한 오답**이다.
    """
    from generation import backends as B

    monkeypatch.setattr(config, "GEN_BACKEND", "a1111")
    assert B.backend_for("gms-image").name == "gms"
    assert B.backend_for("juggernaut-xl").name != "gms"
    assert B.backend_for("").name != "gms", "모델을 모르면 기본 백엔드다"


def test_mock_mode_never_calls_the_paid_api():
    """**연동만 볼 때 외부 과금이 나가면 안 된다.**

    테스트도 이 경로로 돈다 (`conftest` 가 mock 으로 세운다).
    """
    from generation import backends as B

    assert config.GEN_BACKEND == "mock", "테스트는 mock 이어야 한다"
    assert B.backend_for("gms-image").name == "mock"


def test_gms_maps_our_five_aspects_onto_its_three_sizes():
    """GMS 는 정사각·가로·세로 셋뿐이다. **가장 가까운 것**으로 요청한다.

    돌아온 그림은 라우터가 우리 치수로 되맞추므로 **사용자가 고른 비율이 그대로**
    나온다. 안쪽에서 조금 늘어나지만 눈에 안 띈다.
    """
    from generation import backends as B
    from generation import registry as R

    got = {a: B.gms_size(*R.LATENT[a]) for a in R.ASPECTS}
    assert got["1:1"] == "1024x1024"
    assert got["3:2"] == got["16:9"] == "1536x1024", "가로는 가로로"
    assert got["4:5"] == got["9:16"] == "1024x1536", "세로는 세로로"


def test_gms_tells_the_screen_what_it_cannot_do():
    """**시드·네거티브·스텝·cfg 가 없다.**

    조용히 무시하면 「시드를 줬는데 왜 다른 그림이지」로 하루를 쓴다.
    화면은 이 값을 보고 슬라이더를 잠근다.
    """
    from generation import registry as R

    res = R.resolve("gms-image", {"prompt": "x", "aspect": "3:2", "resolution": 1024,
                                  "seed": 7, "steps": 40, "negative_prompt": "bad"})
    for k in ("seed", "steps", "negative_prompt"):
        assert k in res["overridden"], "%s 를 무시했다고 알려야 한다" % k
    assert res["warnings"]


def test_asking_to_edit_a_model_that_cannot_is_rejected(client):
    """**「고쳐줘」와 「새로 그려줘」는 다른 요청이다.**

    못 고치는데 새 그림을 주면 화면은 「기준 그림에서 고쳤어요」라고 적어 둔 채
    딴 그림을 보여준다. 전에는 경고만 달았는데 **화면이 `warnings` 를 안 읽어서**
    사실상 말없이 새로 그리는 것과 같았다 (2026-09-26 확인).

    400 이어야 워커가 `BAD_REQUEST` 로 옮겨 재시도를 안 한다.
    """
    msg = envelope()
    msg["payload"]["model_id"] = "sdxl-base"          # 편집을 못 하는 쪽
    msg["payload"]["init_b64"] = base64.b64encode(b"not-a-real-png").decode()
    r = client.post("/generate", json=to_payload(msg), headers={KEY: config.INTERNAL_KEY})

    assert r.status_code == 400
    assert "고치지 못합니다" in r.json().get("detail", "")


def test_gms_is_off_without_a_key():
    """키가 없으면 **목록에서 빠진다.** 고르자마자 실패하는 것보다 낫다."""
    from generation.backends import GmsBackend

    be = GmsBackend()
    if not (config.GMS_BASE and config.GMS_KEY):
        assert be.ready("gms-image") is False
    else:
        assert be.ready("gms-image") is True
