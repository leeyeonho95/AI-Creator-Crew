# -*- coding: utf-8 -*-
"""축 추출 — **이미 말한 것은 다시 묻지 않는다.**

「병원에서 주사맞는 아이」라고 써놓고 「어디에서 찍은 장면인가요?」를 다시 받으면
되묻기가 도움이 아니라 방해가 된다. 그게 이 파일이 막으려는 것이다.

원인이 둘이었고 둘 다 고쳤다 (2026-09-23 실측).

  ① `PARSE_SYS` 하나가 주제·축 15개·category 를 한꺼번에 시켜서 축을 빠뜨렸다
     -> 축 전용 호출(`AXES_SYS`)을 `gather` 로 함께 부른다. 재현 22% -> 94%
  ② 사전에 없는 값(「병원」)을 버리고 다시 물었다
     -> 영어(`value_en`)가 있으면 살린다

**LLM 은 타지 않는다.** 대부분 순수 함수이고, 맨 아래 재시도만 호출을 가짜로 세운다.
"""
import asyncio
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


# ── 주인공 되묻기는 동작을 버리지 않는다 ─────────────────────

def test_subject_ask_examples_keep_the_action():
    """**예시가 곧 지침이다.**

    전에는 선택지 예시가 전부 `a siamese cat` 처럼 동작 없는 형태였다. 7B 는
    「원래 동작을 살린다」는 지침보다 **예시를 따라갔고**, 「주사 맞는 아이」가
    `an infant`·`a child` 로 나와 **동작이 통째로 사라졌다** (2026-09-26 실측).

    그러면 조립할 때 주제에 동작이 없어서, 「밥 먹는 고양이」를 골라도
    먹는 장면이 안 나온다.

    동작이 든 예시를 지우면 같은 회귀가 돌아온다. 그걸 여기서 막는다.
    """
    sys_prompt = llm.SUBJECT_ASK_SYS
    assert "동작·상태는 **그대로 살린다.**" in sys_prompt, "지침이 사라졌다"
    # 동작이 붙은 선택지 예시가 적어도 둘은 있어야 한다
    assert sys_prompt.count("receiving an injection") >= 2, "동작이 든 예시가 필요하다"


def test_subject_ask_drops_a_short_option_list():
    """3개 미만이면 통째로 버린다 — 둘 중에 고르라는 건 고르라는 게 아니다"""
    got = llm.verify_subject_ask({
        "needed": True, "question": "어떤 아이인가요?",
        "options": [{"ko": "유아", "en": "a toddler"}, {"ko": "청소년", "en": "a teenager"}],
    })
    assert got["needed"] is False


def test_subject_ask_drops_korean_left_in_english():
    """한국어가 섞인 영어는 프롬프트에 그대로 실려 나간다"""
    got = llm.verify_subject_ask({
        "needed": True, "question": "어떤 아이인가요?",
        "options": [{"ko": "유아", "en": "유아 toddler"},
                    {"ko": "초등학생", "en": "a schoolchild"},
                    {"ko": "청소년", "en": "a teenager"}],
    })
    assert [o["en"] for o in got["options"]] == ["a schoolchild", "a teenager"] or not got["needed"]


def test_subject_ask_drops_options_of_the_wrong_kind():
    """**예시를 베낀 선택지를 막는다.**

    동작이 든 예시를 넣었더니(「주사 맞는 아이」 → 유아·초등학생·청소년) 모델이
    그걸 통째로 베껴서 **「어떤 고양이인가요?」에 유아·초등학생·청소년**이 나왔다
    (2026-09-26). 예시를 또 바꾸면 반대쪽으로 샐 뿐이라 코드가 막는다.

    엉뚱한 걸 묻느니 **안 묻는 쪽이 낫다** — 3개 미만이면 통째로 버려진다.
    """
    leaked = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "유아", "en": "a toddler receiving an injection"},
                    {"ko": "초등학생", "en": "a schoolchild receiving an injection"},
                    {"ko": "청소년", "en": "a teenager receiving an injection"}],
    }
    assert llm.verify_subject_ask(leaked, "animal")["needed"] is False
    # 사람 주제에는 같은 선택지가 정상이다
    assert llm.verify_subject_ask(leaked, "person")["needed"] is True


def test_subject_ask_drops_options_that_lost_the_object():
    """**동작의 대상이 사라진 선택지를 막는다.**

    7B 는 입력이 길어지면 목적어를 떨어뜨린다. 「밥 먹는 고양이」는
    `eating rice` 를 지키는데 「골목에서 밥 먹는 고양이」는
    `a white cat eating in an alley` 가 됐다 (2026-09-26 실측).
    무엇을 먹는지가 없으면 그림에 먹이가 안 나온다.

    `parse` 가 이미 `a cat eating food` 를 만들어 뒀으므로 대조로 잡힌다.
    """
    lost = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "흰색", "en": "a white cat eating in an alley"},
                    {"ko": "노란색", "en": "a yellow cat eating in an alley"},
                    {"ko": "검은색", "en": "a black cat eating in an alley"}],
    }
    assert llm.verify_subject_ask(lost, "animal",
                                  "a cat eating food in an alley")["needed"] is False
    # value_en 을 안 보내면 대조할 게 없다. 예전처럼 통과한다
    assert llm.verify_subject_ask(lost, "animal")["needed"] is True


def test_a_label_is_washed_not_discarded():
    """**`ko` 는 화면 버튼에만 쓰인다.** 기호 하나로 멀쩡한 선택지를 버리지 않는다.

    화면에 「#흰색 턱시도 고양이」·「🥇백색 고양이」가 떴다 (2026-09-26 확인).
    `en` 이 멀쩡하면 기호만 떼고 쓴다.
    """
    assert llm.clean_ko("#흰색 턱시도 고양이") == "흰색 턱시도 고양이"
    assert llm.clean_ko("🥇백색 고양이") == "백색 고양이"
    # **글자는 안 지운다.** 한자는 살아남아 `ko_lang` 으로 걸려야 한다 —
    # 지워서 비우면 「기호를 쓰지 마라」는 엉뚱한 말을 다시 묻게 된다
    assert llm.clean_ko("黑白相间的猫") == "黑白相间的猫"
    assert llm.option_fault("黑白相间的猫", "a black and white cat") == "ko_lang"


def test_a_label_with_roman_letters_is_dropped():
    """**씻고 남은 찌꺼기는 글자라 못 씻는다.** 그건 버린다.

    `#ab` 에서 기호만 떼면 「ab된 고양이」가 되는데, 한글이 섞여 있어 예전
    검사를 통과해 화면에 그대로 떴다 (2026-09-26 확인). 뜻이 없어 고를 수 없다.
    """
    assert llm.option_fault("ab된 고양이", "a tabby cat") == "ko_lang"
    assert llm.option_fault("Siamese 고양이", "a siamese cat") == "ko_lang"
    # 숫자는 멀쩡하다. 로마자만 막는다
    assert llm.option_fault("3살 고양이", "a three-year-old cat") is None
    assert llm.option_fault("치즈 태비", "an orange tabby cat") is None

    washed = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "#흰색 턱시도 고양이", "en": "a white tuxedo cat"},
                    {"ko": "🥇노르웨이 고양이", "en": "a norwegian forest cat"},
                    {"ko": "#샴 고양이", "en": "a siamese cat"}],
    }
    got = llm.verify_subject_ask(washed, "animal")
    assert got["needed"] is True
    assert [o["ko"] for o in got["options"]] == ["흰색 턱시도 고양이", "노르웨이 고양이", "샴 고양이"]


def test_subject_ask_drops_placeholder_marks_in_english():
    """**자리표시자가 프롬프트에 실리는 걸 막는다.**

    `en` 은 그대로 프롬프트로 나가므로 씻지 않고 버린다 — 짧은 입력에서 7B 가
    흔들릴 때 `a cat with a #ab pattern` 이 나온다 (2026-09-26 실측).
    """
    junk = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "무늬", "en": "a cat with a #ab pattern"},
                    {"ko": "색", "en": "a cat with a #color pattern"},
                    {"ko": "치즈", "en": "a cat eating #cheese"}],
    }
    assert llm.verify_subject_ask(junk, "animal")["needed"] is False
    # 하이픈·아포스트로피는 영어에 정상이다. 막으면 안 된다
    ok = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "장모", "en": "a long-haired cat"},
                    {"ko": "단모", "en": "a short-haired cat"},
                    {"ko": "새끼", "en": "a kitten by its mother's side"}],
    }
    assert llm.verify_subject_ask(ok, "animal")["needed"] is True


def test_subject_ask_drops_options_without_a_subject():
    """**주체가 없는 조각을 막는다.**

    선택지의 `en` 은 조립에서 **그대로 주어가 된다.** 「밥 먹는 고양이」에
    `eating bread` 가 오면 프롬프트가 `A photograph of eating bread` 가 되고
    고양이가 사라진다 (2026-09-26 실측).

    목적어를 살리라는 예시를 조각으로 적었더니 모델이 그걸 베낀 것이다.
    예시는 고쳤지만, 예시 누출은 이 파일에서만 네 번째라 코드로도 막는다.
    """
    frag = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "사료", "en": "eating food from a bowl"},
                    {"ko": "우유", "en": "drinking milk"},
                    {"ko": "빵", "en": "eating bread"}],
    }
    assert llm.verify_subject_ask(frag, "animal", "a cat eating food")["needed"] is False


def test_subject_ask_allows_a_different_object_word():
    """**낱말이 같은지는 보지 않는다.** 있기만 하면 통과다.

    parse 는 「밥」을 `food` 로 옮기는데 선택지는 `rice` 로 나온다.
    맞추라고 하면 멀쩡한 선택지를 전부 버린다.
    """
    ok = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "태비", "en": "a tabby cat eating rice"},
                    {"ko": "흰색", "en": "a white cat eating rice"},
                    {"ko": "검은색", "en": "a black cat eating kibble"}],
    }
    assert llm.verify_subject_ask(ok, "animal", "a cat eating food")["needed"] is True


def test_subject_ask_keeps_an_intransitive_verb():
    """**자동사까지 막으면 안 된다.** 앉는 것에는 목적어가 없다.

    `a cat sitting in a chair` 를 목적어 탈락으로 보면 멀쩡한 주제가 통째로
    되묻기를 잃는다.
    """
    ok = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "샴", "en": "a siamese cat sitting in a chair"},
                    {"ko": "턱시도", "en": "a tuxedo cat sitting in a chair"},
                    {"ko": "치즈 태비", "en": "an orange tabby cat sitting in a chair"}],
    }
    assert llm.verify_subject_ask(ok, "animal",
                                  "a cat sitting in a chair")["needed"] is True


def test_subject_ask_keeps_animal_options_for_an_animal():
    ok = {
        "needed": True, "question": "어떤 고양이인가요?",
        "options": [{"ko": "샴", "en": "a siamese cat"},
                    {"ko": "턱시도", "en": "a tuxedo cat"},
                    {"ko": "치즈 태비", "en": "an orange tabby cat"}],
    }
    assert llm.verify_subject_ask(ok, "animal")["needed"] is True
    # 사람 주제에 고양이가 나오면 그것도 베낀 것이다
    assert llm.verify_subject_ask(ok, "person")["needed"] is False


def test_subject_ask_without_a_category_does_not_filter():
    """분류를 모르면 거를 근거가 없다. 막지 않는다"""
    ok = {
        "needed": True, "question": "어떤 아이인가요?",
        "options": [{"ko": "유아", "en": "a toddler"},
                    {"ko": "초등학생", "en": "a schoolchild"},
                    {"ko": "청소년", "en": "a teenager"}],
    }
    assert llm.verify_subject_ask(ok)["needed"] is True


# ── 동작이 있나 (거리 안내의 근거) ───────────────────────────

def test_an_action_in_the_subject_is_detected():
    """**동작은 작은 영역에서 일어난다.** 멀리 잡으면 물리적으로 안 보인다.

    「밥 먹는 고양이」를 중간 거리로 뽑으면 밥그릇은 그려지는데 먹지는 않았다.
    클로즈업에서는 뚜렷했다 (2026-09-26 화면 확인). 화면이 이 값으로 거리를
    고르기 전에 알린다.
    """
    assert llm.has_action("a cat eating cat food") is True
    assert llm.has_action("a child reading a book") is True
    assert llm.has_action("a cat sitting on a chair") is True
    assert llm.has_action("a cat") is False


def test_nouns_that_end_in_ing_are_not_actions():
    """**`-ing` 로 끝나는 명사를 동작으로 보면 안 된다.**

    「건물」만 써도 「멀리서는 동작이 안 보인다」고 말하게 된다.
    """
    assert llm.has_action("a building in a city") is False
    assert llm.has_action("a wooden chair by a window in the morning") is False


def test_a_chosen_pose_counts_as_an_action():
    """주제에 없어도 **자세 기준이 잡혔으면** 동작이다."""
    axes = {"pose": {"level": 2, "value_ko": "걷는"}}
    assert llm.has_action("a woman", axes) is True
    assert llm.has_action("a woman", {"pose": {"level": 0, "value_ko": None}}) is False


# ── 주제가 이미 말한 것 ──────────────────────────────────────

def test_an_action_in_the_subject_is_not_asked_again():
    """**「주제에 있다」와 「아직 안 정했다」는 다르다.**

    전에는 자세가 주제에 있으면 `level 0` 으로 뺐는데, 그건 「안 정함」이라 화면이
    **다시 묻는다.** 「밥 먹는 고양이」라고 써놓고 자세를 또 물어서, 사용자가
    「웅크린」을 고르면 `a cat eating ..., curled up` 으로 **먹는 것과 부딪혔다**
    (2026-09-26 화면 확인).
    """
    got = llm.normalize_parsed(
        {"category": "animal",
         "subject": {"value_ko": "밥 먹는 고양이", "value_en": "a cat eating cat food"},
         "pose": {"level": 2, "value_ko": "밥 먹는"}},
        "밥 먹는 고양이")

    pose = got["axes"]["pose"]
    assert pose["level"] == 2, "다시 묻지 않는다"
    assert pose["in_subject"] is True, "문장에는 안 넣는다"


def test_korean_is_what_we_compare():
    """**영어로 대조하면 샌다.**

    7B 는 같은 「밥」을 주제에서는 `cat food`, 다른 축에서는 `food for cats` 로
    달리 옮긴다. 글자가 달라 영어 대조를 빠져나가고, 프롬프트에 먹이가 두 번
    실려 **그림에 밥 무더기가 둘** 나왔다 (2026-09-26 화면 확인).
    """
    got = llm.normalize_parsed(
        {"category": "animal",
         "subject": {"value_ko": "밥 먹는 고양이", "value_en": "a cat eating cat food"},
         "material": {"level": 2, "value_ko": "밥", "value_en": "food for cats"}},
        "밥 먹는 고양이")

    assert got["axes"]["material"]["in_subject"] is True
    assert "value_en" not in got["axes"]["material"], "프롬프트로 나갈 값이 없어야 한다"


def test_a_value_not_in_the_subject_is_untouched():
    """**주제 밖의 값은 그대로 쓴다.** 안 그러면 되묻기가 아무 일도 못 한다."""
    got = llm.normalize_parsed(
        {"category": "animal",
         "subject": {"value_ko": "고양이", "value_en": "a cat"},
         "environment": {"level": 2, "value_ko": "좁은 골목"}},
        "고양이")

    env = got["axes"]["environment"]
    assert env["value_ko"] == "좁은 골목"
    assert not env.get("in_subject")


# ── 엉뚱한 기준에 실린 것 옮기기 ─────────────────────────────

def test_dictionary_words_are_unique_across_axes():
    """**옮기기가 성립하는 근거다.** 한 낱말이 두 기준에 있으면 어디로 옮길지
    정할 수 없다. 사전을 고칠 때 이 단언이 먼저 깨지게 둔다."""
    seen = {}
    for ax, entries in T.DICT.items():
        for e in entries:
            assert e["ko"] not in seen, \
                "「%s」 가 %s 와 %s 에 함께 있다" % (e["ko"], seen.get(e["ko"]), ax)
            seen[e["ko"]] = ax


def test_a_misfiled_word_moves_to_its_own_axis():
    """「혼자 있는 고양이」의 「혼자」가 `environment` 로 왔다 (2026-09-26 실측).

    그대로 두면 장소 문장이 `In alone` 이 되고, 정작 주변 사람은 비어서
    **이미 말한 것을 다시 묻는다.**
    """
    notes = []
    got = llm.rehome_axes({"environment": {"value_ko": "혼자", "value_en": "alone"}},
                          "animal", notes)
    assert "environment" not in got
    assert got["crowd"]["value_ko"] == "혼자"
    assert notes and "옮긴다" in notes[0]


def test_a_word_that_belongs_where_it_is_stays():
    """제 사전에 있으면 건드리지 않는다."""
    got = llm.rehome_axes({"environment": {"value_ko": "좁은 골목"}}, "animal")
    assert got["environment"]["value_ko"] == "좁은 골목"


def test_a_word_outside_every_dictionary_stays():
    """사전 어디에도 없으면 갈 곳이 없다. 그대로 둔다 — 영어가 있으면 쓴다."""
    src = {"environment": {"value_ko": "사람들 사이", "value_en": "among people"}}
    assert llm.rehome_axes(src, "animal") == src


def test_it_does_not_overwrite_an_axis_that_is_already_filled():
    """**덮어쓰면 사용자가 말한 다른 것이 조용히 사라진다.**"""
    src = {"environment": {"value_ko": "혼자"},
           "crowd": {"value_ko": "붐비게"}}
    got = llm.rehome_axes(src, "person")
    assert got["crowd"]["value_ko"] == "붐비게"
    assert got["environment"]["value_ko"] == "혼자", "옮기지 못했으면 그대로 둔다"


# ── 주인공 수와 주변 사람은 다른 것이다 ──────────────────────

def test_count_and_crowd_work_in_different_places():
    """**두 축이 건드리는 곳이 다르다.**

    「병원에서 주사 맞는 아이」에 「여럿」을 고른 사용자는 **주변에 사람이 여럿**
    있기를 뜻했는데, `count` 가 주어를 복수로 바꿔 **주사 맞는 아이가 여럿**인
    그림이 나왔다 (2026-09-26).

    `count` 는 clause 가 비어 있어 문장에 안 실리고 주어를 고쳐서 일한다.
    `crowd` 는 반대로 주어를 그대로 두고 장소 문장에 한 구절을 더한다.
    """
    assert all(not e["clause"] for e in T.DICT["count"])
    assert all(e["clause"] for e in T.DICT["crowd"])
    assert T.SLOT["crowd"] == 2, "장소 문장에 붙는다"
    # 풍경·건축에는 주인공이 없어 「혼자」가 어색하다
    assert "landscape" not in T.QUESTIONS["crowd"]["categories"]
    assert T.QUESTIONS["crowd"]["categories"] == T.QUESTIONS["count"]["categories"]


# ── 되묻기 재시도 ────────────────────────────────────────────
#
# 여기만 호출을 가짜로 세운다. 「몇 번 불렀나」와 「언제 다시 부르나」가
# 규칙이라, 순수 함수로는 못 잡는다.

_JUNK = {
    "needed": True, "question": "어떤 고양이인가요?",
    "options": [{"ko": "노랑", "en": "a yellow cat"},
                {"ko": "검정", "en": "a black cat"},
                {"ko": "黑白猫", "en": "a black and white cat"}],   # 한자 -> 버려진다
}
_GOOD = {
    "needed": True, "question": "어떤 고양이인가요?",
    "options": [{"ko": "노랑", "en": "a yellow cat"},
                {"ko": "검정", "en": "a black cat"},
                {"ko": "삼색", "en": "a calico cat"}],
}


def _stub(monkeypatch, *answers):
    """부를 때마다 하나씩 내준다. 받은 시스템 프롬프트를 모아 돌려준다."""
    seen = []

    async def fake(sys_prompt, user):
        seen.append(sys_prompt)
        return answers[min(len(seen) - 1, len(answers) - 1)], {"total_ms": 10.0}

    monkeypatch.setattr(llm, "ollama_json", fake)
    return seen


def test_subject_ask_retries_once_when_verification_empties_it(monkeypatch):
    """**검증에 걸려 비면 한 번 더 부른다.**

    7B 는 애매한 입력에서 라벨을 한자로 쓴다. 셋 중 하나가 버려지면 3개 미만이
    되어 되묻기가 통째로 사라진다 (2026-09-26 실측).

    그냥 다시 부르면 소용없다 — `temperature: 0` 이라 같은 답이 온다. 그래서
    **무엇이 틀렸는지 덧붙여** 입력을 바꿔 부른다.
    """
    seen = _stub(monkeypatch, _JUNK, _GOOD)
    got, meter = asyncio.run(llm.subject_ask("밥 먹는 고양이", "animal"))

    assert got["needed"] is True
    assert len(seen) == 2, "한 번 더 불러야 한다"
    assert llm.SUBJECT_ASK_RETRY_HEAD in seen[1], "두 번째는 이유를 짚어서 부른다"
    assert llm.SUBJECT_ASK_RETRY_HEAD not in seen[0], "첫 번째는 그대로다"
    # **걸린 것만** 말한다. 한자 라벨에 걸렸으니 그 말만 나가야 한다
    assert llm.FAULT_HINT["ko_lang"] in seen[1]
    assert llm.FAULT_HINT["object_lost"] not in seen[1], "안 걸린 규칙은 말하지 않는다"
    assert meter["retried"] is True
    assert meter["total_ms"] == 20.0, "두 번치를 합쳐서 준다"


def test_subject_ask_does_not_retry_when_the_model_says_its_specific(monkeypatch):
    """**`needed: false` 는 실패가 아니다.**

    「창가에 앉은 샴 고양이」처럼 이미 또렷하면 모델이 안 묻겠다고 한다.
    그걸 다시 부르면 없어도 될 질문을 억지로 만들어 낸다.
    """
    seen = _stub(monkeypatch, {"needed": False, "question": "", "options": []})
    got, _ = asyncio.run(llm.subject_ask("창가에 앉은 샴 고양이", "animal"))

    assert got["needed"] is False
    assert len(seen) == 1, "다시 부르면 안 된다"


def test_subject_ask_gives_up_after_the_second_try(monkeypatch):
    """**두 번이면 끝이다.** 안 묻는 게 엉뚱한 걸 묻는 것보다 낫다."""
    seen = _stub(monkeypatch, _JUNK)
    got, _ = asyncio.run(llm.subject_ask("밥 먹는 고양이", "animal"))

    assert got["needed"] is False
    assert len(seen) == 2


def test_subject_ask_does_not_retry_when_the_first_try_is_fine(monkeypatch):
    """멀쩡하면 한 번으로 끝난다. 늘 두 번 부르면 GPU 만 먹는다."""
    seen = _stub(monkeypatch, _GOOD)
    got, meter = asyncio.run(llm.subject_ask("밥 먹는 고양이", "animal"))

    assert got["needed"] is True
    assert len(seen) == 1
    assert "retried" not in meter
