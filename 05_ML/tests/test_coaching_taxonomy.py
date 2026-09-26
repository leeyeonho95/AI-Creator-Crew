# -*- coding: utf-8 -*-
"""코칭 사전이 온전한지 본다.

`tools/port_coaching.py` 가 프로토타입에서 옮겨온 결과다.
**옮기다 잃어도 티가 안 나는 종류**라 개수를 못 박아 둔다 —
전에 정규식 하나 때문에 기준 6개가 조용히 사라진 적이 있다.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from coaching import taxonomy as T  # noqa: E402


def test_axis_and_entry_counts():
    assert len(T.QUESTIONS) == 16      # 15 -> 16 (주변 사람 `crowd` 신설)
    # 108 -> 100 (화풍 17->9) -> 98 (조명 11->9) -> 97 (배경에서 「책상 위」 뺌)
    #     -> 100 (`crowd` 3개)
    assert sum(len(v) for v in T.DICT.values()) == 100
    # 조명은 **보기 이미지로 설명할 수 있는 것만** 남긴다.
    # 렘브란트·버터플라이는 사람 얼굴 음영이 정의라 마스코트로 못 보여준다
    assert len(T.DICT["lighting"]) == 9
    assert len(T.CATEGORIES) == 5


def test_style_covers_every_tagging_bucket():
    """화풍은 **월드컵 매칭 단위**다.

    코칭이 내놓지 않는 화풍은 코칭으로 만든 그림이 영영 못 가는 칸이 된다.
    태깅(`05_ML/tagging/taxonomy.py`)의 7칸이 전부 차 있어야 한다 —
    style-1 사실적 · 2 일러스트 · 3 애니메이션풍 · 4 3D 렌더 ·
    5 수채·회화 · 6 미니멀·그래픽 · 9 픽셀 아트.

    **이름으로 대응을 확인한다.** CLIP 이 실제로 어디에 넣을지는 별개지만,
    선택지가 아예 없으면 그 칸은 확실히 빈다.
    """
    ko = {e["ko"] for e in T.DICT["style"]}
    assert len(ko) == 9
    for need in ("사실적", "일러스트", "애니메이션", "3D 렌더",
                 "수채화", "미니멀 · 그래픽", "픽셀 아트"):
        assert need in ko, "태깅 칸 하나가 비었다: %s" % need


def test_slot_and_order_have_known_axes():
    """여기 오타가 있으면 **서술형 프롬프트에서 조용히 빠진다.**
    전에는 assemble() 안에 하드코딩돼 있어서 새 기준이 안 들어갔다."""
    known = set(T.QUESTIONS) | {"subject"}
    assert set(T.ORDER) <= known
    assert set(T.SLOT) <= known


def test_style_is_not_in_slot():
    """style·subject 는 문장 맨 앞에 들어간다. SLOT 에 넣으면 두 번 나온다."""
    assert "style" not in T.SLOT


def test_every_entry_has_ko_term_clause():
    for ax, items in T.DICT.items():
        for e in items:
            assert e.get("ko") and e.get("term"), "%s: %r" % (ax, e)
            assert "clause" in e, "%s/%s" % (ax, e["ko"])


def test_category_values_are_known():
    for ax, items in T.DICT.items():
        for e in items:
            for c in e.get("categories", []):
                assert c in T.CATEGORIES, "%s/%s -> %s" % (ax, e["ko"], c)


def test_known_hard_has_korean_hints():
    """힌트를 판정 프롬프트에 **같이 보내야** 한다.
    코드에만 두고 LLM 에 안 보내서 「재질이 플라스틱 같아요」를
    못 고치는 영역으로 오판한 적이 있다 (D11)."""
    assert T.KNOWN_HARD
    for k, v in T.KNOWN_HARD.items():
        assert v.get("hints"), "%s 에 hints 가 없다" % k


def test_korean_text_is_intact():
    import json
    import re
    blob = json.dumps(T.DICT, ensure_ascii=False)
    assert re.search(r"[가-힣]", blob)
    assert not re.search(r"[ÃÂìíîï][\x80-\xbf]", blob), "mojibake"


def test_snap_to_dict_maps_user_words_to_dictionary():
    """모델이 쓴 말을 **사전 표현으로** 옮긴다.

    ⚠️ **이게 없으면 한국어가 영어 프롬프트에 실려 나간다.**
    모델은 사용자가 쓴 말을 그대로 준다 — 「골목」. 사전에는 「좁은 골목」으로
    있어서 화면이 못 찾고 `extra: "골목"` 으로 두는데, 조립은 `extra` 를 그대로
    문장에 넣는다.
    """
    from coaching.llm import snap_to_dict

    assert snap_to_dict("environment", "골목", "person") == "좁은 골목"
    assert snap_to_dict("lighting", "노을", "person") == "노을빛"
    assert snap_to_dict("pose", "자는", "animal") == "자는"      # 완전 일치
    assert snap_to_dict("environment", "숲", "landscape") == "숲"


def test_snap_to_dict_refuses_when_ambiguous():
    """**후보가 둘 이상이면 고르지 않는다.**

    「털」은 깃털·짧은 털·부드러운 털에 다 걸린다. 하나를 집으면 틀린 것을
    맞다고 우기는 꼴이다. 놓치는 것보다 틀린 단정이 나쁘다.
    """
    from coaching.llm import snap_to_dict

    assert snap_to_dict("material", "털", "animal") is None
    assert snap_to_dict("material", "깃털", "animal") == "깃털"  # 이건 하나뿐
    # 사전에 아예 없는 말도 되묻는 쪽으로 보낸다
    assert snap_to_dict("environment", "카페", "person") is None


def test_a_value_already_in_the_subject_is_not_asked_again():
    """**주제가 이미 말한 것은 묻지도, 문장에 넣지도 않는다.**

    전에는 사전에 없으면 `level 0` 으로 내려 다시 물었다. 그런데 「카페의 여자」라고
    써놓고 배경을 또 묻는 것이 바로 없애려던 경험이었고, 반대로 그냥 채우면
    주제 영어(`a woman in a cafe`)에 이미 든 말이 문장에 두 번 나갔다.

    그래서 **`level 2` 로 남기되 `in_subject` 를 단다** — 화면은 「정해둠」으로
    보여주고, 조립은 건너뛴다 (2026-09-26).
    """
    from coaching.llm import normalize_parsed

    got = normalize_parsed(
        {"category": "person",
         "subject": {"value_ko": "카페의 여자", "value_en": "a woman in a cafe"},
         "environment": {"level": 2, "value_ko": "카페"}},
        "카페의 여자")

    env = got["axes"]["environment"]
    assert env["level"] == 2, "다시 묻지 않는다"
    assert env["in_subject"] is True, "문장에는 안 넣는다"
    assert "value_en" not in env, "프롬프트로 나갈 값이 없어야 한다"
    assert any("카페" in n for n in got["notes"])


def test_an_axis_the_category_never_asks_is_not_filled():
    """**안 묻는 축은 채우지도 않는다.**

    「밥 먹는 고양이」는 동물이라 의상을 묻지 않는데, 채우기는 16개를 다 돌아서
    의상에 「밥」이 들어갔다. 화면에는 안 뜨고 프롬프트에만 실렸다 —
    사용자가 고른 적 없는 값이 그림을 바꿨다 (2026-09-26 화면 확인).
    """
    from coaching.llm import normalize_parsed

    got = normalize_parsed(
        {"category": "animal",
         "subject": {"value_ko": "고양이", "value_en": "a cat"},
         "outfit": {"level": 2, "value_ko": "밥"}},
        "고양이")

    assert got["axes"]["outfit"] == {"level": 0, "value_ko": None}
    assert any("의상" in n or "outfit" in n for n in got["notes"])


def test_parse_snaps_axis_values_it_can_place():
    from coaching.llm import normalize_parsed

    got = normalize_parsed(
        {"category": "person",
         "subject": {"value_ko": "골목을 걷는 여자",
                     "value_en": "a woman walking in an alley"},
         "environment": {"level": 2, "value_ko": "골목"},
         "pose": {"level": 2, "value_ko": "걷는"}},
        "골목을 걷는 여자")

    # 둘 다 주제 「골목을 걷는 여자」 안에 있는 말이다. 사전으로 맞춰 봐야
    # 주제 영어가 이미 담고 있어서 문장에 두 번 나갈 뿐이다
    assert got["axes"]["environment"]["in_subject"] is True
    assert got["axes"]["pose"]["in_subject"] is True
    assert got["axes"]["environment"]["level"] == 2, "다시 묻지 않는다"
