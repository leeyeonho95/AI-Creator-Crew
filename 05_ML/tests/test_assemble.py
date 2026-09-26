# -*- coding: utf-8 -*-
"""조립이 프로토타입(JS)과 **같은 문장**을 내는지 본다.

`golden_assemble.json` 의 기대값은 손으로 쓴 게 아니라
**원본 JS 를 node 로 돌려 받은 출력**이다. 그래서 「내가 생각한 정답」이 아니라
「원래 돌아가던 것」과 대조한다.

이식은 이렇게 검증해야 한다. 눈으로 코드를 비교하면 반드시 놓친다.
"""
import json
import os
import sys

import pytest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from coaching import taxonomy as T  # noqa: E402
from coaching.assemble import assemble, axes_for, entry_of, options_for  # noqa: E402

GOLDEN = json.load(open(os.path.join(os.path.dirname(__file__),
                                     "golden_assemble.json"), encoding="utf-8"))


@pytest.mark.parametrize("case", GOLDEN, ids=range(len(GOLDEN)))
def test_matches_prototype_output(case):
    assert assemble(case["axes"], case["style"])["prompt"] == case["want"]


def test_style_leads_the_sentence():
    got = assemble({"subject": {"value_ko": "고양이", "value_en": "a cat"},
                    "style": {"entry": entry_of("style", "수채화")}})
    assert got["prompt"].startswith("A watercolor painting of a cat")


def test_untranslated_subject_stays_visible():
    """조용히 빼면 **빠진 걸 아무도 모른다.** 꺾쇠로 눈에 보이게 남긴다."""
    got = assemble({"subject": {"value_ko": "졸고있는 고양이"}})
    assert got["prompt"] == "<졸고있는 고양이>."


def test_skipped_axis_is_ignored():
    got = assemble({"subject": {"value_ko": "산", "value_en": "a mountain"},
                    "lighting": {"entry": entry_of("lighting", "역광"), "skipped": True}})
    assert "backlit" not in got["prompt"]


def test_count_is_absent_from_narrative():
    """주어가 이미 말한다. 별도 문장을 두면
    「a dog … There are three of them」 처럼 모순이 된다 (D15)."""
    got = assemble({"subject": {"value_ko": "강아지", "value_en": "three dogs on a walk"},
                    "count": {"entry": entry_of("count", "셋")}})
    assert got["prompt"] == "Three dogs on a walk."


def test_unslotted_axis_is_reported():
    """조용히 사라지면 「왜 반영이 안 되지」를 영영 못 찾는다."""
    fake = {"ko": "가짜", "term": "fake", "clause": "in a fake way"}
    got = assemble({"subject": {"value_ko": "x", "value_en": "a thing"},
                    "nosuch": {"entry": fake}})
    # ORDER 에도 없으므로 애초에 안 들어간다 — 그래도 프롬프트는 멀쩡해야 한다
    assert got["prompt"] == "A thing."


def test_options_for_filters_by_category():
    """표현의 categories 는 **선택지**를 거른다.

    예시를 「하이키」로 둔다 — 전에는 「렘브란트 조명」이었는데 그 항목을 뺐다
    (마스코트 보기 이미지로 설명할 수 없는 조명이라, 2026-09-21).
    """
    person = {e["ko"] for e in options_for("lighting", "person")}
    land = {e["ko"] for e in options_for("lighting", "landscape")}
    assert "하이키" in person and "하이키" not in land


def test_axes_for_is_priority_ordered():
    """기준의 categories 는 **질문 자체**를 뺀다. 선택지 필터와 다른 층이다."""
    order = axes_for("landscape")
    assert order[0] == "style", "화풍이 1순위다"
    assert "expression" not in order, "표정은 인물 전용"
    assert set(order) <= set(T.QUESTIONS)


# ── 넓은 구도 — 주어를 공간으로 바꾼다 ──────────────────────
#
# **문장의 주어가 카메라 거리를 정한다.** 주어가 인물이면 카메라가 인물로 당겨지고,
# 뒤에 `in an extreme wide shot` 을 붙여도 이긴다. 실측으로 확인했다 (2026-09-26):
# 앞에 둬도, 서술형으로 바꿔도 안 됐고 **공간을 주어로 세웠을 때만** 물러났다.

def _axes(shot_ko: str, env_ko: str | None = None) -> dict:
    ax = {
        "subject": {"value_en": "a child receiving an injection", "value_ko": "주사맞는 아이"},
        "style": {"entry": entry_of("style", "사실적")},
        "composition_shot": {"entry": entry_of("composition_shot", shot_ko)},
    }
    if env_ko:
        ax["environment"] = {"entry": entry_of("environment", env_ko)}
    return ax


def test_a_wide_shot_makes_the_place_the_subject():
    got = assemble(_axes("아주 넓게", "좁은 골목"))["prompt"]
    assert "a narrow alley seen from far across the space" in got
    assert "a child receiving an injection, tiny and distant in it" in got


def test_the_place_keeps_its_article():
    """⚠️ `term` 은 관사가 없다(`narrow alley`). `clause` 에서 전치사만 뗀다"""
    got = assemble(_axes("아주 넓게", "좁은 골목"))["prompt"]
    assert "of a narrow alley" in got
    assert "of narrow alley" not in got


def test_a_wide_shot_without_a_place_still_pulls_back():
    """장소를 안 골랐어도 카메라는 물러나야 한다"""
    got = assemble(_axes("아주 넓게"))["prompt"]
    assert "a wide open space seen from far across the space" in got


def test_the_moved_axes_are_not_repeated():
    """머리로 올린 것을 뒤에 또 넣으면 문장이 겹치고 토큰만 먹는다"""
    got = assemble(_axes("아주 넓게", "좁은 골목"))["prompt"]
    assert "in an extreme wide shot" not in got.lower()
    assert got.lower().count("narrow alley") == 1


def test_a_close_up_keeps_the_subject_first():
    """**넓은 구도만 예외다.** 나머지는 전과 같아야 한다"""
    got = assemble(_axes("얼굴 클로즈업", "좁은 골목"))["prompt"]
    assert got.startswith("A photorealistic photograph of a child receiving an injection")
    assert "In a narrow alley" in got
    assert "in a close-up" in got.lower()


def test_the_three_wide_shots_are_not_the_same_sentence():
    """처음에 하나로 뭉쳤더니 「넓게」와 「아주 넓게」가 **글자까지 같아졌다.**
    고를 수는 있는데 결과가 같으면 고른 뜻이 없다"""
    made = {ko: assemble(_axes(ko, "좁은 골목"))["prompt"]
            for ko in ("아주 넓게", "넓게", "아주 작게")}
    assert len(set(made.values())) == 3, made


# ── 주제가 이미 말한 것은 두 번 안 넣는다 ────────────────────

_ST = {"entry": entry_of("style", "사실적")}


def _with_subject(subject_en, **axes):
    got = {"subject": {"value_ko": "x", "value_en": subject_en}, "style": _ST}
    got.update(axes)
    return assemble(got)["prompt"]


def test_a_clause_already_in_the_subject_is_dropped():
    """7B 는 주제에 있는 말을 기준에도 한 번 더 넣는다.

    「사람들 사이에서 밥 먹는 고양이」가 주제 `a cat eating food among people` 에
    `environment: among people` 까지 얹어서 장소 문장이
    `Among people, eating rice.` 가 됐다 (2026-09-26 실측).
    """
    got = _with_subject(
        "a cat eating food among people",
        environment={"entry": {"ko": "사람들 사이", "term": "among people",
                               "clause": "among people"}})
    assert got.lower().count("among people") == 1
    assert "Among people." not in got


def test_the_same_place_said_twice_appears_once():
    """사전에 있는 장소도 마찬가지다. 「병원」이 주제에도 기준에도 있으면 한 번만."""
    got = _with_subject(
        "a child receiving an injection in a hospital",
        environment={"entry": {"ko": "병원", "term": "hospital",
                               "clause": "in a hospital"}})
    assert got.lower().count("hospital") == 1


def test_a_word_repeated_by_a_later_axis_is_dropped():
    """**주제만 보면 안 된다.** 앞선 기준이 말한 것도 다시 넣지 않는다.

    「밥 먹는 고양이」의 주제가 `a cat eating cat food` 인데 어느 축이 `the food` 를
    또 들고 있었다. 프롬프트에 먹이가 두 번 실려 **그림에 밥 무더기가 둘** 나왔다
    (2026-09-26 화면 확인).
    """
    got = _with_subject(
        "a cat eating cat food",
        pose={"entry": {"ko": "웅크린", "term": "curled up", "clause": "curled up"}},
        outfit={"entry": {"ko": "밥", "term": "the food", "clause": "the food"}},
    )
    assert got.lower().count("food") == 1
    assert "curled up" in got, "겹치지 않는 기준은 남는다"


def test_extra_text_is_checked_too():
    """`extra`(직접 적은 말)도 본다. clause 만 보면 새어 나간다."""
    got = _with_subject(
        "a cat eating cat food",
        outfit={"entry": {"ko": "밥", "term": "", "clause": ""}, "extra": "cat food"},
    )
    assert got.lower().count("food") == 1


def test_a_different_place_is_kept():
    """**겹칠 때만 뺀다.** 주제가 공원을 말해도 사용자가 숲을 골랐으면 숲이다."""
    got = _with_subject("a child reading a book in a park",
                        environment={"entry": entry_of("environment", "숲")})
    assert "In a forest" in got


def test_an_unrelated_axis_is_kept():
    """주변 사람은 주제에 없다. 앞머리 전치사만 보고 지우면 안 된다."""
    got = _with_subject("a child receiving an injection",
                        crowd={"entry": entry_of("crowd", "몇 명 더")})
    assert "with a few other people around in the background" in got.lower()


def test_a_wide_shot_does_not_lift_a_place_the_subject_already_has():
    """**넓은 구도는 장소를 문장 머리로 올린다.** 그 장소가 주제에도 있으면
    올리는 것 자체가 중복이라, 주제에 남겨 두고 머리는 빈 공간으로 둔다."""
    got = _with_subject(
        "a child receiving an injection in a hospital",
        composition_shot={"entry": entry_of("composition_shot", "아주 넓게")},
        environment={"entry": {"ko": "병원", "term": "hospital",
                               "clause": "in a hospital"}})
    assert got.lower().count("hospital") == 1
    assert "seen from far across the space" in got, "카메라는 그래도 물러난다"
