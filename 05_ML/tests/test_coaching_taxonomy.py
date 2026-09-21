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
    assert len(T.QUESTIONS) == 15
    # 108 -> 100. 화풍을 17 -> 9 로 줄였다 (2026-09-21)
    assert sum(len(v) for v in T.DICT.values()) == 100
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
