# -*- coding: utf-8 -*-
"""`worker/routes.py` 의 표가 실제 FastAPI 경로와 맞는지.

**이 표가 곧 타입 레지스트리다.** 여기 없는 타입은 워커가 `UNSUPPORTED_TYPE` 으로
회신하고, 여기 있는데 서버에 없는 경로는 404 가 되어 BE 가 503 을 올린다.

둘 다 실제로 겪었다 — `coach.compose` 와 `coach.subject_ask` 가 FastAPI 에는 있는데
표에는 없어서, BE 가 큐로 부르면 「모르는 작업 종류」로 되돌아왔다.
"""

import pytest

import config                      # noqa: E402
from worker.routes import ROUTES   # noqa: E402


@pytest.fixture(scope="module")
def paths():
    """서버가 실제로 여는 (메서드, 경로) 전부."""
    os_paths = set()
    from fastapi.testclient import TestClient
    import app as appmod

    TestClient(appmod.app)  # 라우터를 다 붙인 뒤에 읽는다
    for route in appmod.app.routes:
        for method in getattr(route, "methods", []) or []:
            os_paths.add((method, route.path))
    return os_paths


def test_every_route_exists_on_the_server(paths):
    """표에 적힌 경로가 전부 실제로 열려 있어야 한다."""
    missing = [
        (kind, method, path)
        for kind, (method, path, _) in ((k, v) for k, v in ROUTES.items())
        if (method, path) not in paths
    ]
    # 생성은 GPU 서버에서만 켠다(ENABLE_GENERATION). 꺼져 있으면 /generate 가 없는 게 정상이다.
    if not config.ENABLE_GENERATION:
        missing = [m for m in missing if m[2] != "/generate"]
    assert not missing, "표에 있는데 서버에 없는 경로: %r" % missing


def test_every_coach_endpoint_is_reachable_through_the_queue(paths):
    """**FastAPI 에 연 `/coach/*` 는 큐로도 부를 수 있어야 한다.**

    BE 는 EC2 에서 GPU 로 HTTP 를 못 쓴다(교육망이 막았다). 큐가 유일한 길이라
    표에 빠진 경로는 <b>영영 못 부르는 기능</b>이 된다. 실제로 compose 가 그랬다.
    """
    served = {path for method, path in paths if path.startswith("/coach/") and method == "POST"}
    routed = {path for _, (method, path, _) in ROUTES.items() if method == "POST"}
    assert served - routed == set(), "큐로 부를 수 없는 coach 경로: %r" % (served - routed)


def test_kinds_are_known():
    """`kind` 는 호출 방식이다. 오타가 나면 본문을 엉뚱한 자리에 싣는다."""
    for job_type, (_, _, kind) in ROUTES.items():
        assert kind in {"json", "form", "params"}, "%s 의 kind 가 이상하다: %r" % (job_type, kind)


def test_type_names_use_underscores_not_hyphens():
    """경로는 하이픈, 타입은 밑줄이다 — `subject-count` 와 `coach.subject_count`.

    섞으면 BE 가 보낸 타입을 워커가 못 찾는다. 눈으로는 잘 안 보이는 차이라 못 박아 둔다.
    """
    for job_type in ROUTES:
        assert "-" not in job_type, "타입 이름에 하이픈이 있다: %s" % job_type


def test_no_route_points_outside_the_known_prefixes():
    """표가 이 서버 안의 아무 주소나 부르지 못하게 한다.

    큐는 우리 것이지만 그 앞단은 아니다 — 메시지가 경로를 직접 들고 오게 하지 않는 이유와
    같다(`routes.py` 머리말).
    """
    allowed = ("/coach/", "/analyze", "/generate", "/models", "/vocabulary", "/health")
    for job_type, (_, path, _) in ROUTES.items():
        assert path.startswith(allowed), "%s 가 낯선 경로를 가리킨다: %s" % (job_type, path)
