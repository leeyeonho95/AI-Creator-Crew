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


def test_기준과_표현_개수():
    assert len(T.QUESTIONS) == 15
    assert sum(len(v) for v in T.DICT.values()) == 108
    assert len(T.CATEGORIES) == 5


def test_SLOT_과_ORDER_에_모르는_기준이_없다():
    """여기 오타가 있으면 **서술형 프롬프트에서 조용히 빠진다.**
    전에는 assemble() 안에 하드코딩돼 있어서 새 기준이 안 들어갔다."""
    known = set(T.QUESTIONS) | {"subject"}
    assert set(T.ORDER) <= known
    assert set(T.SLOT) <= known


def test_화풍과_주제는_문장_머리라_SLOT_에_없다():
    """style·subject 는 문장 맨 앞에 들어간다. SLOT 에 넣으면 두 번 나온다."""
    assert "style" not in T.SLOT


def test_모든_표현에_ko_term_clause():
    for ax, items in T.DICT.items():
        for e in items:
            assert e.get("ko") and e.get("term"), "%s: %r" % (ax, e)
            assert "clause" in e, "%s/%s" % (ax, e["ko"])


def test_카테고리_값이_목록_안에_있다():
    for ax, items in T.DICT.items():
        for e in items:
            for c in e.get("categories", []):
                assert c in T.CATEGORIES, "%s/%s -> %s" % (ax, e["ko"], c)


def test_알려진_한계에_한국어_힌트가_있다():
    """힌트를 판정 프롬프트에 **같이 보내야** 한다.
    코드에만 두고 LLM 에 안 보내서 「재질이 플라스틱 같아요」를
    못 고치는 영역으로 오판한 적이 있다 (D11)."""
    assert T.KNOWN_HARD
    for k, v in T.KNOWN_HARD.items():
        assert v.get("hints"), "%s 에 hints 가 없다" % k


def test_한글이_깨지지_않았다():
    import json
    import re
    blob = json.dumps(T.DICT, ensure_ascii=False)
    assert re.search(r"[가-힣]", blob)
    assert not re.search(r"[ÃÂìíîï][\x80-\xbf]", blob), "mojibake"
