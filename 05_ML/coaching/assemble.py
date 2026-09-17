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
        parts[ax] = {"term": (entry or {}).get("term") or "", "clause": cl, "extra": extra}

    if narrative:
        prompt, unslotted = _narrative(parts, style)
    else:
        prompt, unslotted = _keyword(parts, style), []

    return {"prompt": prompt, "parts": parts, "style": style,
            "unslotted": unslotted}


def _narrative(parts: Dict[str, dict], style: Optional[dict]):
    """SLOT 선언대로 문장을 모은다. **기준이 늘어도 이 함수는 안 바뀐다.**

    전에는 배치가 하드코딩돼 있어서 새 기준이 조용히 빠졌다.
    """
    def joined(ax):
        v = parts.get(ax)
        if not v:
            return None
        # strip 이 없으면 clause 가 빈 기준(extra 만 있는 것)에서 앞에 공백이 붙고,
        # 그 공백 때문에 **대문자화가 헛돈다** — "...night.  wet asphalt" 처럼 나왔다.
        # 원본 JS 에도 있던 결함이라 골든 기대값도 같이 고쳤다.
        return (v["clause"] + " " + v["extra"]).strip()

    buckets: Dict[int, List[str]] = {}
    unslotted: List[str] = []
    for ax in T.ORDER:
        if ax in ("subject", "style") or ax not in parts:
            continue
        slot = T.SLOT.get(ax)
        if not slot:
            # SLOT 에 없으면 **문장에서 사라진다.** 조용히 넘기지 않고 알린다
            unslotted.append(ax)
            continue
        buckets.setdefault(slot, []).append(joined(ax))

    head = ((style["clause"] + " of ") if style else "") + \
           (parts["subject"]["clause"] if "subject" in parts else "an image")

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
