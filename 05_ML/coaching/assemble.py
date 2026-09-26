# -*- coding: utf-8 -*-
"""고른 표현들을 영어 프롬프트로 엮는다.

**LLM 이 필요 없는 순수 함수다.** 같은 입력이면 항상 같은 문장이 나온다.
그래서 프로토타입(JS)과 결과를 대조해 이식이 맞는지 확인할 수 있다.

서버는 **무상태**다. 지금까지 고른 것을 통째로 받아 문장을 돌려준다.
세션은 BE 가 DB 에 들고 있으면 되고, 그래야 서버를 여러 대로 늘려도 된다.

두 가지 방식이 있다.
    narrative  서술형. 사람이 읽는 문장. SLOT 대로 다섯 문장에 나눠 담는다
    keyword    쉼표로 이은 낱말. 구형 모델용

입력 모양 (프로토타입의 axes 와 같다)
    {
      "subject":  {"value_ko": "산책하는 강아지", "value_en": "a dog on a walk"},
      "style":    {"entry": {"term": "...", "clause": "An anime illustration"}},
      "lighting": {"entry": {...}, "extra": ""},
      "mood":     {"skipped": True},
    }
"""
import re
from typing import Any, Dict, List, Optional

from . import taxonomy as T


def _cap(t: str) -> str:
    """clause 는 전부 소문자로 쓰여 있다. 문장 첫 글자만 올린다."""
    return t[:1].upper() + t[1:] if t else t


def _live(a: Optional[dict]) -> bool:
    return bool(a) and not a.get("skipped")


def assemble(axes: Dict[str, Any], prompt_style: str = "narrative") -> dict:
    """프롬프트를 만든다.

    반환 — {"prompt": str, "parts": {기준: {term, clause, extra}}, "style": entry|None}
    `parts` 는 「무엇이 문장의 어디에 반영됐는지」를 화면에 보여줄 때 쓴다.
    """
    parts: Dict[str, dict] = {}

    # 화풍은 좌측 셀렉터가 아니라 **되묻기에서 고른 기준**에서 읽는다.
    # 두 곳에 두면 무엇이 반영됐는지 알 수 없다
    sa = axes.get("style")
    style = sa.get("entry") if _live(sa) else None

    narrative = prompt_style == "narrative"
    sa_subject = axes.get("subject") or {}
    #: 지금까지 문장에 들어간 말. 뒤에 오는 기준이 같은 말을 또 넣는 것을 막는다.
    #  주제로 시작한다 — 주제가 제일 먼저 나가고, 겹침도 거기서 가장 많이 난다
    sofar = (sa_subject.get("value_en") or "") if not sa_subject.get("skipped") else ""

    for ax in T.ORDER:
        if ax == "style":
            continue                       # 문장 머리에서 따로 쓴다
        a = axes.get(ax)
        if not _live(a):
            continue

        if ax == "subject":
            # 번역이 없으면 <한국어> 로 남겨 **빠진 걸 눈에 보이게** 한다
            en = a.get("value_en") or ("<%s>" % a.get("value_ko", ""))
            parts[ax] = {"term": en, "clause": en, "extra": ""}
            continue

        entry, extra = a.get("entry"), a.get("extra") or ""
        if not entry and not extra:
            continue
        cl = (entry or {}).get("clause") or ""
        # clause 가 빈 기준(개수)은 서술형 문장에 넣지 않는다 — 주어가 이미 말한다
        if narrative and not cl and not extra:
            continue
        # **이미 나온 말은 두 번 넣지 않는다.** 주제뿐 아니라 앞선 기준까지 본다
        if narrative and (_said_already(sofar, cl) or _said_already(sofar, extra)):
            continue
        parts[ax] = {"term": (entry or {}).get("term") or "", "clause": cl, "extra": extra}
        # 붙인 것은 「이미 나온 말」에 더한다. T.ORDER 가 문장 순서와 같아서
        # 앞에서 말한 것이 뒤를 거른다
        sofar = "%s %s %s" % (sofar, cl, extra)

    if narrative:
        prompt, unslotted = _narrative(parts, style)
    else:
        prompt, unslotted = _keyword(parts, style), []

    return {"prompt": prompt, "parts": parts, "style": style,
            "unslotted": unslotted}


# 넓게 잡는 구도들. **이때는 문장 머리를 다시 짠다** (아래 `_narrative` 참고)
#
# 값은 (장소를 어떻게 볼까, 주제를 얼마나 작게 둘까) 다.
# ⚠️ **셋을 같은 문장으로 쓰면 안 된다.** 처음에 하나로 뭉쳤더니 「넓게」와
#    「아주 넓게」가 글자까지 똑같아져서 고르는 의미가 사라졌다.
WIDE_SHOTS = {
    "extreme wide shot": ("seen from far across the space", "tiny and distant in it"),
    "wide shot": ("seen from a distance", "small within it"),
    "tiny": ("vast and open", "a tiny figure within it"),
}

#: 장소 절 앞의 전치사. 주어로 올릴 때만 뗀다 — `in a narrow alley` -> `a narrow alley`
_PREP = re.compile(r"^(?:in|on|at|by|along|against|inside|around)\s+", re.I)

#: 절 앞머리의 전치사·관사. **겹치는지 볼 때만** 뗀다 (아래 `_in_subject`)
_LEAD = re.compile(
    r"^(?:in|on|at|by|with|among|amid|amidst|around|near|inside|beside|against|"
    r"along|during|under|over|through|a|an|the)\s+", re.I)


def _bare(text: str) -> str:
    """앞머리의 전치사·관사를 다 뗀다. `in a narrow alley` -> `narrow alley`"""
    t = (text or "").strip().lower()
    prev = None
    while t and t != prev:
        prev, t = t, _LEAD.sub("", t)
    return t


def _said_already(sofar: str, clause: str) -> bool:
    """그 절이 **이미 나온 말인가.**

    7B 는 같은 말을 주제에도 기준에도 넣는다.

      「사람들 사이에서 밥 먹는 고양이」
        주제 `a cat eating food among people` + `environment: among people`
        -> `... among people. Among people, ...`                (2026-09-26 실측)

      「밥 먹는 고양이」
        주제 `a cat eating cat food` + 어느 축의 `the food`
        -> `a cat eating cat food, curled up, the food, ...`
        그림에 **밥 무더기가 둘** 나왔다                          (2026-09-26 화면 확인)

    ⚠️ **주제만 보면 안 된다.** 두 번째 예가 그렇다 — 어느 축이 들고 있든 앞에서
       이미 말한 것이면 빼야 한다. 그래서 `sofar` 는 지금까지 붙인 문장 전부다.

    ⚠️ **여기서 막지, `parse` 에서 막지 않는다.** 거기서 값을 비우면 그 기준이
       「아직 안 정해진 것」이 되어 **다시 묻는다** — 「병원에서 주사맞는 아이」에
       장소를 또 묻던 그 문제로 되돌아간다. 묻는 것과 문장에 넣는 것은 다른 일이다.
    """
    t = _bare(clause)
    return bool(t) and t in (sofar or "").lower()


def _narrative(parts: Dict[str, dict], style: Optional[dict]):
    """SLOT 선언대로 문장을 모은다. **기준이 늘어도 이 함수는 안 바뀐다.**

    전에는 배치가 하드코딩돼 있어서 새 기준이 조용히 빠졌다.

    ## 넓은 구도만 예외다 — 주어를 공간으로 바꾼다

    **문장의 주어가 카메라 거리를 정한다.** 주어가 인물이면 카메라가 인물로
    당겨지고, 뒤에 `in an extreme wide shot` 을 붙여도 이긴다. 실측(2026-09-26):

        X  A photograph of a child receiving an injection, ... In an extreme wide shot.
        X  In an extreme wide shot. A photograph of a child ...        (앞에 둬도 안 된다)
        X  Seen from far across the space, ... A photograph of a child ...  (서술형도 안 된다)
        O  A wide clinic room seen from across the space, the child small and distant in it.

    그래서 넓은 구도일 때는 **장소를 주어로 세우고 주제를 그 안에 넣는다.**
    장소는 `environment` 의 term 을 쓰고, 안 골랐으면 빈 공간으로 둔다.

    ⚠️ 머리에서 쓴 `environment`·`composition_shot` 은 **뒤에서 또 넣지 않는다.**
       두 번 나오면 문장이 겹치고 토큰만 먹는다.
    """
    def joined(ax):
        v = parts.get(ax)
        if not v:
            return None
        # strip 이 없으면 clause 가 빈 기준(extra 만 있는 것)에서 앞에 공백이 붙고,
        # 그 공백 때문에 **대문자화가 헛돈다** — "...night.  wet asphalt" 처럼 나왔다.
        # 원본 JS 에도 있던 결함이라 골든 기대값도 같이 고쳤다.
        return (v["clause"] + " " + v["extra"]).strip()

    shot_term = (parts.get("composition_shot") or {}).get("term", "")
    wide = shot_term in WIDE_SHOTS and "subject" in parts
    # 머리로 올라간 것들. 뒤에서 또 넣지 않는다
    moved = {"composition_shot", "environment"} if wide else set()

    buckets: Dict[int, List[str]] = {}
    unslotted: List[str] = []
    for ax in T.ORDER:
        if ax in ("subject", "style") or ax not in parts or ax in moved:
            continue
        slot = T.SLOT.get(ax)
        if not slot:
            # SLOT 에 없으면 **문장에서 사라진다.** 조용히 넘기지 않고 알린다
            unslotted.append(ax)
            continue
        buckets.setdefault(slot, []).append(joined(ax))

    subj = parts["subject"]["clause"] if "subject" in parts else "an image"
    if wide:
        # ⚠️ **`term` 이 아니라 `clause` 에서 전치사를 뗀다.** term 에는 관사가
        #    없어서(`narrow alley`) 「of narrow alley」가 된다. clause 는
        #    `in a narrow alley` 라 앞의 전치사만 떼면 관사가 살아 있다.
        #    장소를 안 골랐으면 빈 공간으로 둔다 — 그래도 카메라는 물러난다
        place = _PREP.sub("", (parts.get("environment") or {}).get("clause") or "")
        place = place or "a wide open space"
        view, size = WIDE_SHOTS[shot_term]
        # ⚠️ 주제와 크기 사이에 **쉼표를 넣는다.** 없으면 동작이 든 주제에서
        #    `a cat eating small within it` 처럼 붙어 「먹으면서 작은」으로 읽힌다
        subj = "%s %s, with %s, %s" % (place, view, subj, size)
    head = ((style["clause"] + " of ") if style else "") + subj

    sents = [_cap(", ".join([head] + [c for c in buckets.get(1, []) if c])) + "."]
    for slot in (2, 3, 4):
        got = [c for c in buckets.get(slot, []) if c]
        if got:
            sents.append(_cap(", ".join(got)) + ".")
    # 개수는 이미 완결된 문장이라 그대로 붙인다
    for c in buckets.get(5, []):
        if c:
            sents.append(_cap(c))

    return " ".join(sents), unslotted


def _keyword(parts: Dict[str, dict], style: Optional[dict]) -> str:
    items: List[str] = []
    if style:
        items.append(style["term"])
    for ax in T.ORDER:
        v = parts.get(ax)
        if not v:
            continue
        if v["term"]:
            items.append(v["term"])
        if v["extra"]:
            items.append(v["extra"])
    return ", ".join(items)


# ── 도우미 ───────────────────────────────────────────────────
def entry_of(axis: str, ko: str) -> Optional[dict]:
    """한글 이름으로 표현을 찾는다. 프로토타입이 보내는 게 이름일 때 쓴다."""
    for e in T.DICT.get(axis, []):
        if e["ko"] == ko:
            return e
    return None


def options_for(axis: str, category: Optional[str] = None) -> List[dict]:
    """그 기준의 선택지. 카테고리가 주어지면 맞는 것만 남긴다.

    표현에 categories 가 없으면 **모든 주제에 쓴다**는 뜻이다.
    """
    out = []
    for e in T.DICT.get(axis, []):
        cats = e.get("categories")
        if cats and category and category not in cats:
            continue
        out.append(e)
    return out


def axes_for(category: Optional[str] = None) -> List[str]:
    """그 카테고리에서 물을 기준을 우선순위대로.

    기준 자체에 categories 가 붙은 것이 있다 (표정·의상은 인물에만).
    선택지의 categories 와는 **다른 층이다** — 이쪽은 질문을 통째로 빼는 것.
    """
    got = []
    for ax, q in T.QUESTIONS.items():
        cats = q.get("categories")
        if cats and category and category not in cats:
            continue
        got.append((q.get("priority", 99), ax))
    return [ax for _, ax in sorted(got)]
