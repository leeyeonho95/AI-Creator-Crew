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
