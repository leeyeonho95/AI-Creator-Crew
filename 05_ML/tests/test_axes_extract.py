# -*- coding: utf-8 -*-
"""축 추출 — **이미 말한 것은 다시 묻지 않는다.**

「병원에서 주사맞는 아이」라고 써놓고 「어디에서 찍은 장면인가요?」를 다시 받으면
되묻기가 도움이 아니라 방해가 된다. 그게 이 파일이 막으려는 것이다.

원인이 둘이었고 둘 다 고쳤다 (2026-09-23 실측).

  ① `PARSE_SYS` 하나가 주제·축 15개·category 를 한꺼번에 시켜서 축을 빠뜨렸다
     -> 축 전용 호출(`AXES_SYS`)을 `gather` 로 함께 부른다. 재현 22% -> 94%
  ② 사전에 없는 값(「병원」)을 버리고 다시 물었다
     -> 영어(`value_en`)가 있으면 살린다

**LLM 은 타지 않는다.** 아래는 전부 순수 함수다.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from coaching import llm  # noqa: E402
from coaching import taxonomy as T  # noqa: E402


# ── 사용자가 실제로 쓴 말인가 ────────────────────────────────

def test_it_accepts_a_word_the_user_actually_wrote():
    assert llm._said_it("병원", "병원에서 주사맞는 아이")
    assert llm._said_it("숲", "숲에서 자는 고양이")


def test_it_accepts_an_inflected_form():
    """모델은 「웃고」를 「웃는」으로 바꿔 낸다. 한국어 어미는 이렇게 흔들린다"""
    assert llm._said_it("웃는", "웃고 있는 할머니 얼굴")
    assert llm._said_it("돌아보는", "한복 입은 여자가 돌아본다")


def test_it_rejects_a_word_the_user_never_wrote():
    """**지어낸 값을 막는다.** 안 쓴 말이 축에 박히면 안 말한 것이 그림에 들어간다"""
    assert not llm._said_it("상반신", "카페에서 책 읽는 남자")
    assert not llm._said_it("앉은", "병원에서 주사맞는 아이")


def test_a_single_letter_must_start_a_word():
    """⚠️ 한 글자를 아무 데서나 찾게 두면 **「화풍」이 「수채화」에 걸려** 통과한다.
    문장에 없는 말인데 한 글자가 우연히 겹친 것이다"""
    assert not llm._said_it("화풍", "수채화로 그린 산")
    # 그렇다고 아예 막으면 한 글자짜리 정상 값이 죽는다
    assert llm._said_it("밤", "밤에 뛰는 강아지")


# ── 주인공은 축이 아니다 ─────────────────────────────────────

def test_the_head_noun_is_the_subject_not_an_axis():
    """모델이 「아이」·「얼굴」을 자꾸 **옷**에 넣는다. 한국어는 핵심 명사가 끝에 온다"""
    assert "아이" in llm._head_forms("병원에서 주사맞는 아이")
    assert "얼굴" in llm._head_forms("웃고 있는 할머니 얼굴")
    assert "산" in llm._head_forms("수채화로 그린 산")


def test_head_forms_keep_both_shapes():
    """⚠️ 조사를 뗀 것만 들면 「아이」가 「아」로 깎인다 — 끝 「이」가 주격조사와 같다.
    그래서 뗀 것과 안 뗀 것을 **둘 다** 들고 비교한다"""
    assert llm._head_forms("골목을 걷는 여자가") == {"여자가", "여자"}
    assert "아이" in llm._head_forms("병원에서 주사맞는 아이")


# ── verify_axes ─────────────────────────────────────────────

def test_verify_keeps_what_was_said_and_drops_what_was_not():
    raw = {
        "environment": {"ko": "병원", "en": "in a hospital"},
        "outfit": {"ko": "아이", "en": "a child"},        # 주인공이다
        "composition_shot": {"ko": "상반신", "en": "waist-up"},  # 안 쓴 말
    }
    got, notes = llm.verify_axes(raw, "병원에서 주사맞는 아이")
    assert set(got) == {"environment"}
    assert got["environment"] == {"value_ko": "병원", "value_en": "in a hospital"}
    assert any("주인공" in n for n in notes)
    assert any("문장에 없는" in n for n in notes)


def test_verify_ignores_unknown_axis_names():
    """모델이 없는 기준을 지어내도 조용히 흘린다"""
    got, _ = llm.verify_axes({"vibe": {"ko": "병원"}}, "병원에서 주사맞는 아이")
    assert got == {}


def test_verify_drops_korean_left_in_the_english_field():
    """한국어가 프롬프트에 실리면 SDXL 이 그대로 토큰으로 먹는다"""
    got, notes = llm.verify_axes(
        {"environment": {"ko": "병원", "en": "병원 안"}}, "병원에서 주사맞는 아이")
    assert got["environment"]["value_en"] is None
    assert any("한국어" in n for n in notes)


# ── normalize_parsed — 사전 밖 값을 버리지 않는다 ─────────────

BASE = {"subject": {"value_ko": "x", "value_en": "a thing", "subject_count": 1},
        "category": "person"}


def test_a_value_outside_the_dictionary_survives_with_its_english():
    """**이것이 이번 수정의 핵심이다.**

    전에는 사전에 없으면 level 을 0 으로 되돌려 다시 물었다. 「병원」은 사전에 없다"""
    extra = {"environment": {"value_ko": "병원", "value_en": "in a hospital"}}
    r = llm.normalize_parsed(dict(BASE), "병원에서 주사맞는 아이", extra)
    ax = r["axes"]["environment"]
    assert ax["level"] == 2
    assert ax["value_ko"] == "병원"
    assert ax["value_en"] == "in a hospital"


def test_a_value_in_the_dictionary_is_snapped_and_needs_no_english():
    """사전에 있으면 절(clause)을 사전에서 꺼내므로 영어를 따로 안 쓴다"""
    entry = T.DICT["environment"][0]["ko"]        # 예: 「좁은 골목」
    extra = {"environment": {"value_ko": entry, "value_en": "somewhere"}}
    r = llm.normalize_parsed(dict(BASE), entry + "을 걷는 여자", extra)
    ax = r["axes"]["environment"]
    assert ax["level"] == 2
    assert ax["value_ko"] == entry
    assert ax.get("value_en") is None


def test_it_still_asks_when_there_is_no_english_to_fall_back_on():
    """사전에도 없고 영어도 없으면 쓸 방법이 없다. 그때만 되묻는다"""
    extra = {"environment": {"value_ko": "병원", "value_en": None}}
    r = llm.normalize_parsed(dict(BASE), "병원에서 주사맞는 아이", extra)
    assert r["axes"]["environment"]["level"] == 0


def test_the_axis_call_wins_over_the_combined_one():
    """같은 축을 둘 다 채웠으면 **집중된 호출**을 믿는다 (실측 22% vs 94%)"""
    out = dict(BASE, environment={"level": 2, "value_ko": "숲"})
    extra = {"environment": {"value_ko": "병원", "value_en": "in a hospital"}}
    r = llm.normalize_parsed(out, "병원에서 주사맞는 아이", extra)
    assert r["axes"]["environment"]["value_ko"] == "병원"


def test_nothing_extra_means_the_old_behaviour():
    """축 호출이 실패하면 `extra` 가 비어 온다. 그때도 죽지 않는다"""
    r = llm.normalize_parsed(dict(BASE), "빨간 사과", None)
    assert r["axes"]["subject"]["value_en"] == "a thing"
    assert all(r["axes"][a]["level"] == 0 for a in T.QUESTIONS)
