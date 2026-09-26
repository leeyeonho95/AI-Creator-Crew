# -*- coding: utf-8 -*-
"""기본 네거티브 프롬프트.

**비워 두면 안 된다.** 확산 모델에서 네거티브는 선택이 아니라 위생에 가깝다.
비운 채로 내보냈더니 팔·손이 무너지고 소재가 엉뚱한 데로 새는 그림이 나왔다
(2026-09-23 배포 확인).

화면은 「빼고 싶은 것」을 고급 설정에서만 받고 대부분 안 적고 넘어간다.
그래서 **안 적어도 늘 붙어야** 한다.

여기서 지키는 것은 둘이다.

  ① 안 적어도 붙는다
  ② **적은 것을 지우지 않는다** — 사용자 말을 덮으면 「내 말이 안 먹혔다」가
     되고, 그건 우리가 없애려던 것이다

`resolve()` 는 순수 함수다. 모델도 큐도 안 탄다.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from generation import registry as R  # noqa: E402

BASE = {"aspect": "1:1", "resolution": 1024}


def neg(model_id: str, **req) -> str:
    return R.resolve(model_id, {**BASE, **req})["applied"].get("negative_prompt", "")


def test_high_quality_gets_a_negative_even_when_none_was_asked_for():
    got = neg("sdxl-base")
    assert got, "비어 있으면 아무 방어 없이 나간다"
    assert "bad anatomy" in got
    assert "deformed hands" in got


def test_user_words_are_added_not_replaced():
    """**덮어쓰지 않는다.** 적은 말이 사라지면 안 먹힌 것으로 읽힌다"""
    got = neg("sdxl-base", negative_prompt="흐릿함, 워터마크")
    assert "흐릿함, 워터마크" in got
    assert "bad anatomy" in got, "기본값도 같이 남아야 한다"


def test_the_base_comes_first_so_user_words_survive_truncation():
    """CLIP 은 77토큰에서 끊는다. 뒤가 잘릴 때 사용자 말이 남아야 한다"""
    got = neg("sdxl-base", negative_prompt="ZZZ")
    assert got.endswith("ZZZ")
    assert got.startswith("deformed hands")


def test_empty_user_input_does_not_leave_a_dangling_comma():
    for value in ("", "   ", None):
        got = neg("sdxl-base", negative_prompt=value)
        assert not got.endswith(","), got
        assert ", ," not in got, got


def test_fast_mode_gets_none_because_cfg_zero_ignores_it():
    """`sdxl-lightning-4` 는 cfg 0 이라 CFG 자체가 없다 — 네거티브가 아예 안 탄다.
    붙여봐야 토큰만 쓰고 아무 일도 안 일어난다"""
    assert neg("sdxl-lightning-4") == ""
    assert neg("sdxl-lightning-4", negative_prompt="흐릿함") == ""


def test_fast_mode_still_says_it_was_ignored():
    """조용히 버리지 않는다. 화면이 「효과가 없습니다」를 띄울 수 있어야 한다"""
    res = R.resolve("sdxl-lightning-4", {**BASE, "negative_prompt": "흐릿함"})
    assert "negative_prompt" in res["overridden"]
    assert any("효과가 없습니다" in w for w in res["warnings"])


def test_it_does_not_promise_to_fix_hands():
    """사전(`known_hard.hands`)이 「문장으로 고치기 어렵다」고 적어 둔 것과
    어긋나면 안 된다. 여기서 하는 일은 **빈도를 줄이는 것**뿐이다 —
    이 테스트는 그 경계를 문서로 남겨 둔다"""
    from coaching import taxonomy as T

    for key in ("hands", "anatomy"):
        assert "어려" in T.KNOWN_HARD[key]["msg"], key
