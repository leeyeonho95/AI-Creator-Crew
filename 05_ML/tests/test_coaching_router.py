# -*- coding: utf-8 -*-
"""`/coach/taxonomy` 응답 계약.

**화면이 이 모양에 묶여 있다.** 키 하나가 빠지거나 이름이 바뀌면 화면이
조용히 그 정보를 못 쓰게 된다 — 실제로 그런 일이 두 번 있었다.

  · `q1` 을 안 내보내서 화면이 되묻기 문구를 **따로 지어 썼다.** 사전에 있는
    말을 두고 두 벌이 생긴 것이다
  · `group` 을 안 내보내서 화면이 `priority` 순으로 그냥 잘랐고, 한 턴에
    자세(장면)와 앵글(구도)이 섞여 「지금 무엇을 정하는 중인지」가 흐려졌다

LLM 은 안 탄다. 사전을 읽어 내놓을 뿐이라 CI 에서 돌려도 된다.
"""
import os
import sys

# 경로와 MODEL_BACKEND 는 conftest.py 가 먼저 잡는다
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from fastapi.testclient import TestClient  # noqa: E402

from app import app  # noqa: E402

client = TestClient(app)


def axes_of(category="person"):
    r = client.get("/coach/taxonomy", params={"category": category})
    assert r.status_code == 200
    return {a["name"]: a for a in r.json()["axes"]}


def test_axis_carries_everything_the_screen_needs():
    a = axes_of()["mood"]
    assert a["ko"] == "색 · 분위기"
    assert a["question"], "q0 — 처음 묻는 문구"
    assert a["why"], "왜 묻는지. 없으면 되묻기가 잔소리로 읽힌다"
    assert isinstance(a["priority"], int)
    assert a["options"], "선택지가 없으면 물어봐야 소용이 없다"


def test_vague_question_comes_from_the_dictionary():
    """막연한 답(level 1)에 되비추는 문구.

    **화면이 지어 쓰면 안 된다.** 사전을 고쳐도 화면이 안 따라온다.
    """
    a = axes_of()["mood"]
    assert a["question_vague"], "q1 이 비었다"
    assert "{value}" in a["question_vague"], "사용자가 한 말이 들어갈 자리가 있어야 한다"
    assert a["question_vague"] != a["question"], "막연할 때는 다르게 물어야 한다"


def test_group_lets_the_screen_ask_similar_things_together():
    """성격이 비슷한 기준끼리의 묶음. 1 장면 · 2 구도 · 3 분위기."""
    axes = axes_of()
    assert axes["environment"]["group"] == 1, "배경은 장면"
    assert axes["composition_angle"]["group"] == 2, "앵글은 구도"
    assert axes["mood"]["group"] == 3, "분위기"
    # 한 턴에 섞이면 안 되는 두 기준이 실제로 다른 묶음인지
    assert axes["pose"]["group"] != axes["composition_angle"]["group"]


def test_category_changes_both_questions_and_options():
    """거르는 층이 둘이다 — 질문 자체와 선택지."""
    person, land = axes_of("person"), axes_of("landscape")

    assert "expression" in person and "expression" not in land, "표정은 인물만"
    assert "weather" in land and "weather" not in person, "날씨는 풍경만"

    ko = {o["ko"] for o in land["lighting"]["options"]}
    assert "하이키" not in ko, "인물 전용 조명이 풍경에 새면 안 된다"


def test_subject_ask_drops_a_thin_or_dirty_answer():
    """모델 출력을 코드로 거른다. **되묻기와 같은 규칙** — 3개 미만이면 버린다.

    둘 중에 고르라는 건 고르라는 게 아니다. 그리고 영어에 한글이 섞이면
    프롬프트에 그대로 실려 나간다.
    """
    from coaching.llm import verify_subject_ask

    ok = verify_subject_ask({
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "샴", "en": "a siamese cat"},
                    {"ko": "턱시도", "en": "a tuxedo cat"},
                    {"ko": "검은 고양이", "en": "a black cat"}]})
    assert ok["needed"] and len(ok["options"]) == 3

    thin = verify_subject_ask({
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "샴", "en": "a siamese cat"},
                    {"ko": "턱시도", "en": "a tuxedo cat"}]})
    assert thin["needed"] is False, "2개는 고르라는 게 아니다"

    dirty = verify_subject_ask({
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "샴", "en": "샴 고양이"},          # 영어가 아니다
                    {"ko": "턱시도", "en": "a tuxedo cat"},
                    {"ko": "검은", "en": "a black cat"}]})
    assert dirty["needed"] is False, "한글 섞인 en 을 빼면 2개만 남는다"


def test_subject_ask_drops_duplicates_that_only_differ_by_label():
    """라벨만 다르고 결과가 같으면 고를 이유가 없다."""
    from coaching.llm import verify_subject_ask

    got = verify_subject_ask({
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "샴", "en": "a siamese cat"},
                    {"ko": "샴고양이", "en": "A SIAMESE CAT"},
                    {"ko": "턱시도", "en": "a tuxedo cat"},
                    {"ko": "검은 고양이", "en": "a black cat"}]})
    assert [o["ko"] for o in got["options"]] == ["샴", "턱시도", "검은 고양이"]


def test_subject_ask_stays_quiet_when_already_specific():
    from coaching.llm import verify_subject_ask

    got = verify_subject_ask({"needed": False, "question": "", "options": []})
    assert got == {"needed": False, "question": "", "options": []}
