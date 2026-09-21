# -*- coding: utf-8 -*-
"""판정 결과의 **교차 검증**을 본다.

`verify_classify` 는 LLM 출력을 받아 코드로 거르는 순수 함수다.
모델이 필요 없으므로 CI 에서 돌릴 수 있다 — 여기가 「프롬프트로 못 막는 것」을
막는 자리라, 조용히 되돌아가면 판정 품질이 그대로 나빠진다.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from coaching.llm import askback_from_dict, only_vague, verify_classify  # noqa: E402


def V(out, text="입력", axis=None, askback=True):
    return verify_classify(out, text, axis, askback)


# ── 알려진 한계 ──────────────────────────────────────────────
def test_hard_limit_needs_hint_word():
    """「재질이 플라스틱 같아요」를 text 로 판정하는 일이 반복돼서 넣었다.
    **고칠 수 있는 것을 「못 고친다」고 말하는 쪽이 그 반대보다 해롭다.**"""
    out = {"hard_limit": "text", "term": None, "extra": ""}
    assert V(out, "글자가 깨져요")["hard_limit"] == "text"
    r = V(out, "재질이 플라스틱 같아요")
    assert r["hard_limit"] is None
    assert any("한계 오판 폐기" in n for n in r["notes"])


def test_hard_limit_key_prefix_repair():
    """모델이 counting 을 count 로 줄여 쓴다. 기준 이름과 겹쳐서 생긴 혼동이다."""
    assert V({"hard_limit": "count"}, "두 개가 안 맞아요")["notes"]
    r = V({"hard_limit": "counting"}, "개수가 안 맞아요")
    assert r["hard_limit"] == "counting"


def test_invented_hard_limit_is_noted():
    """안 남기면 모델이 무엇을 자주 지어내는지 영영 모른다."""
    r = V({"hard_limit": "material"}, "재질이 플라스틱 같아요")
    assert r["hard_limit"] is None
    assert any("발명 무시" in n for n in r["notes"])


# ── term / extra ─────────────────────────────────────────────
def test_dictionary_hit_becomes_entry():
    r = V({"axis": "lighting", "term": "golden hour"}, "노을빛")
    assert r["entry"]["ko"] == "노을빛"


def test_unknown_term_salvaged_as_extra_not_entry():
    """검증 안 된 표현에 「검증됨」 배지를 붙이면 거짓말이 된다."""
    r = V({"axis": "lighting", "term": "candlelit"}, "촛불")
    assert r["entry"] is None and r["extra"] == "candlelit"
    assert any("구제" in n for n in r["notes"])


def test_korean_term_is_discarded():
    r = V({"axis": "lighting", "term": "촛불빛"}, "촛불")
    assert r["extra"] == ""
    assert any("영어가 아니다" in n for n in r["notes"])


def test_korean_extra_is_discarded():
    r = V({"extra": "카페에서"}, "카페에서")
    assert r["extra"] == ""


# ── 막연한 표현 ──────────────────────────────────────────────
def test_only_vague_is_narrow():
    """「막연한 낱말이 들어 있으면」으로 하면 「예쁜 고양이」도 되묻게 된다."""
    for t in ("고화질로", "분위기 있게", "좀 예쁘게", "퀄리티 좋게"):
        assert only_vague(t), t
    for t in ("예쁜 고양이", "멋진 한복 입은 여자", "예쁘게 웃는 아이",
              "분위기 있게 찍은 카페 사진", "노을빛으로"):
        assert not only_vague(t), t


def test_translated_vague_word_is_reverted():
    """「고화질로」를 high resolution 으로 옮기면 매뉴얼 §6 이 기각한
    **품질 지시**를 우리가 만들어 넣는 셈이다. 정확도가 아니라 결정 위반이다."""
    r = V({"axis": "mood", "extra": "high resolution", "direction": True}, "고화질로")
    assert r["direction"] is False
    assert r["extra"] == ""
    assert any("되묻기로 되돌림" in n for n in r["notes"])


def test_concrete_input_is_untouched():
    r = V({"axis": "environment", "extra": "in a cafe", "direction": True},
          "분위기 있게 찍은 카페 사진")
    assert r["direction"] is True and r["extra"] == "in a cafe"


# ── 되묻기 ───────────────────────────────────────────────────
def test_thin_llm_askback_is_replaced():
    out = {"axis": "mood", "direction": False,
           "askback": {"question": "?", "options": [{"ko": "a", "en": "a"}]}}
    r = V(out, "좀 예쁘게")
    # 사전에서 채워지므로 자유 입력으로 떨어지지 않는다
    assert r["askback"]["source"] == "dict"


def test_option_with_korean_en_is_filtered():
    out = {"axis": "mood", "direction": False, "askback": {
        "question": "?", "options": [{"ko": "차분", "en": "muted"},
                                     {"ko": "쨍", "en": "쨍하게"},
                                     {"ko": "부드", "en": "soft"}]}}
    r = V(out, "좀 예쁘게")
    assert all("쨍하게" != o["en"] for o in r["askback"]["options"])


def test_askback_built_from_dictionary():
    """모델이 선택지를 못 만들어도 우리 사전이 있다.
    지어낸 선택지보다 낫다 — 검증된 표현이라 배지가 정직해진다."""
    ab = askback_from_dict("mood")
    assert ab and len(ab["options"]) >= 3 and ab["source"] == "dict"
    assert askback_from_dict(None) is None
    # 선택지가 3개 미만인 기준은 되묻기를 만들지 않는다 — 고를 게 없으면 묻는 의미가 없다
    assert askback_from_dict("nosuch") is None


def test_unknown_axis_falls_back_to_free_text():
    r = V({"axis": None, "direction": False, "askback": None}, "고화질로")
    assert r["askback"] is None
    assert any("자유 입력" in n for n in r["notes"])
