# -*- coding: utf-8 -*-
"""AI 코칭 — 엔드포인트.

**서버는 무상태다.** 매 요청에 지금까지 고른 것을 통째로 받아 처리하고 돌려준다.
세션은 BE 가 DB 에 들고 있으면 되고, 그래야
    - 서버를 여러 대로 늘려도 되고
    - 브라우저를 새로고침해도 살아남고
    - 이어서 하기가 공짜다

지금 프로토타입은 브라우저가 상태와 **API 키까지** 들고 있어 서비스로 낼 수 없다.
누구나 개발자 도구로 키를 꺼낸다. 그래서 여기가 중계 서버이기도 하다.
"""
from typing import Any, Dict, List, Optional

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field

from auth import require_key

from . import llm, taxonomy as T
from .assemble import assemble, axes_for, options_for

router = APIRouter(prefix="/coach", tags=["coaching"])


# ── 스키마 ───────────────────────────────────────────────────
class ParseIn(BaseModel):
    text: str = Field(..., description="사용자가 처음 적은 한국어 한 줄")


class ClassifyIn(BaseModel):
    text: str
    asked_axis: Optional[str] = Field(None, description="방금 물어본 기준")
    allow_askback: bool = True


class AssembleIn(BaseModel):
    axes: Dict[str, Any] = Field(..., description="지금까지 고른 것")
    prompt_style: str = Field("narrative", pattern="^(narrative|keyword)$")


class CountIn(BaseModel):
    value_ko: str = Field(..., description="주제의 한국어")
    count_ko: str = Field(..., description="개수 표현. 「셋」 「여럿 (대략)」")


class SubjectAskIn(BaseModel):
    value_ko: str = Field(..., description="주제의 한국어. 「고양이」")
    category: Optional[str] = Field(None, description="person|animal|object|landscape|architecture")
    # `parse` 가 이미 옮긴 주제. 선택지가 동작의 대상을 흘렸는지 **대조하는 데만**
    # 쓴다 — 모델에는 안 보낸다. 안 보내도 되지만, 보내면 목적어 탈락을 막는다
    value_en: str = Field("", description="parse 가 옮긴 영어 주제. 검증용")


class ComposeIn(BaseModel):
    """대화형 스튜디오의 한 턴.

    **서버는 대화를 기억하지 않는다.** 이력 대신 `prev_prompt` 한 줄을 받는다 —
    누적된 프롬프트라 지금까지 말한 것이 이미 다 녹아 있다.
    """
    instruction_ko: str = Field(..., description="사용자가 한국어로 쓴 지시")
    prev_prompt: str = Field("", description="직전 턴의 영어 프롬프트. 첫 턴이면 비운다")
    prev_facts: Optional[Dict[str, Any]] = Field(
        None, description="직전 그림에서 VLM 이 읽은 사실. **지금은 늘 null** — 다음 단계용")


# ── 사전 ─────────────────────────────────────────────────────
@router.get("/taxonomy")
def taxonomy(category: Optional[str] = None):
    """기준과 표현 전체. 화면은 이걸 받아 그린다.

    **어휘를 화면에 박아두면 서버와 어긋난다.** 태깅의 /vocabulary 와 같은 이유다.

    `category` 를 주면 그 주제에 맞는 것만 남긴다. 거르는 층이 둘이다 —
        기준의 categories   질문 자체를 뺀다 (표정은 인물에만 묻는다)
        표현의 categories   선택지를 뺀다 (렘브란트 조명은 인물에만 보인다)
    """
    if category and category not in T.CATEGORIES:
        raise HTTPException(400, "모르는 카테고리: %s" % category)
    order = axes_for(category)
    return {
        "categories": T.CATEGORIES,
        "axis_ko": T.AXIS_KO,
        "order": order,
        "axes": [{
            "name": ax,
            "ko": T.AXIS_KO.get(ax, ax),
            "question": T.QUESTIONS[ax].get("q0"),
            # 막연한 답(level 1)을 **되비추는** 질문. `{value}` 자리에 사용자가
            # 한 말이 들어간다 — 「지금은 분위기 있게 라고만 적혀 있어요」.
            #
            # 안 내보내던 동안 화면이 문구를 지어 썼다. 사전에 있는 말을 두고
            # 화면이 따로 지으면 **두 벌이 되어 서로 어긋난다**
            "question_vague": T.QUESTIONS[ax].get("q1"),
            "why": T.QUESTIONS[ax].get("why"),
            "priority": T.QUESTIONS[ax].get("priority"),
            # 성격이 비슷한 기준끼리의 묶음. 1 장면 · 2 구도 · 3 분위기.
            #
            # 화면이 한 턴에 몇 개씩 펼칠 때 쓴다. 안 내보내던 동안에는
            # `priority` 순으로 그냥 잘라서, 한 턴에 **자세(1)와 앵글(2)이
            # 섞여** 「지금 무엇을 정하는 중인지」가 흐려졌다
            "group": T.QUESTIONS[ax].get("group"),
            "options": options_for(ax, category),
        } for ax in order],
        "known_hard": T.KNOWN_HARD,
        "vague_ko": T.VAGUE_KO,
    }


@router.get("/dictionary")
def dictionary():
    """상수를 **프로토타입이 쓰던 모양 그대로** 내준다.

    화면 쪽 코드를 안 고치려고 일부러 원본 이름·구조를 유지한다.
    프로토타입은 이걸 받아 자기 상수에 덮어쓰기만 하면 된다 —
    그러면 사전이 두 벌이 되지 않고 **서버가 정본**이 된다.

    /taxonomy 는 화면이 그리기 좋게 가공한 것이고, 이쪽은 날것이다.
    """
    return {"DICT": T.DICT, "QUESTIONS": T.QUESTIONS, "ORDER": T.ORDER,
            "SLOT": T.SLOT, "KNOWN_HARD": T.KNOWN_HARD, "VAGUE_KO": T.VAGUE_KO,
            "CATEGORIES": T.CATEGORIES, "AXIS_KO": T.AXIS_KO}


# ── LLM ──────────────────────────────────────────────────────
@router.post("/parse", dependencies=[Depends(require_key)])
async def parse(body: ParseIn):
    """첫 입력을 뜯어 기준별 수준과 주제를 뽑는다.

    **주제(subject)가 가장 중요하다.** 여기가 비면 프롬프트가 성립하지 않는다.
    한 번에 못 뽑으면 주제만 다시 묻는 작은 호출을 한 번 더 한다 —
    큰 프롬프트가 여러 일을 시키면 한두 개를 빠뜨린다.
    """
    try:
        parsed, meters = await llm.parse_axes(body.text)
    except llm.LlmError as e:
        raise HTTPException(502, str(e))
    return {**parsed, "meters": meters}


@router.post("/classify", dependencies=[Depends(require_key)])
async def classify(body: ClassifyIn):
    """답변 한 줄을 네 갈래로 가른다.

        A 알려진 한계  손·글자처럼 프롬프트로 못 고치는 것 -> 되묻지 않고 알린다
        B 사전 매칭    검증된 표현 -> entry
        C 번역        사전에 없지만 방향이 있는 말 -> extra
        D 되묻기 생성  막연한 말 -> askback

    모델 출력은 **코드로 교차 검증**한다. 버린 이유는 `notes` 에 남는다 —
    조용히 버리면 품질이 나빠져도 모른다.
    """
    try:
        r, meter = await llm.classify(body.text, body.asked_axis, body.allow_askback)
    except llm.LlmError as e:
        raise HTTPException(502, str(e))
    return {**r, "meter": meter}


@router.post("/subject-count", dependencies=[Depends(require_key)])
async def subject_count(body: CountIn):
    """주어를 개수에 맞춰 다시 옮긴다.

    「a dog … There are three of them」 처럼 모순된 문장을 보내면
    **모델은 주어를 따라 한 마리를 그린다** (D15). 그래서 주어 자체를 복수로 만든다.
    복수형이 불규칙해서(person/people, sheep/sheep) 코드로는 틀린다.
    """
    try:
        en, meter = await llm.subject_with_count(body.value_ko, body.count_ko)
    except llm.LlmError as e:
        raise HTTPException(502, str(e))
    return {"en": en, "meter": meter}


@router.post("/subject-ask", dependencies=[Depends(require_key)])
async def subject_ask(body: SubjectAskIn):
    """주제를 더 또렷하게 할 선택지를 만든다.

    **주인공을 안 묻고 있었다.** 「고양이」라고만 써도 주제는 확정으로 치고
    조명·배경을 아홉 개나 물었는데, 품종·색·나이가 그림을 제일 크게 바꾼다.

    축과 달리 사전을 못 만든다 — 주제마다 물어볼 게 다르다. 그래서 모델이
    그때그때 만들고, **3개 미만이면 통째로 버린다**(`verify_subject_ask`).
    둘 중에 고르라는 건 고르라는 게 아니다.

    선택지의 `en` 은 **조각이 아니라 완성된 주제**다 — 「샴」이 아니라
    `a siamese cat`. 고른 뒤에 합치려고 LLM 을 또 부르지 않아도 된다.

    이미 구체적이면 `needed: false` 다. 화면은 그때 아무것도 안 띄운다.
    """
    try:
        r, meter = await llm.subject_ask(body.value_ko, body.category, body.value_en)
    except llm.LlmError as e:
        raise HTTPException(502, str(e))
    return {**r, "meter": meter}


# ── 대화형 스튜디오 ──────────────────────────────────────────
@router.post("/compose", dependencies=[Depends(require_key)])
async def compose(body: ComposeIn):
    """지시를 이전 프롬프트에 **녹여서** 새 프롬프트 하나를 만든다.

    **되묻지 않는다.** AI 가이드와 성격이 정반대다 — 여기서는 사용자가 한 말을
    그대로 그림으로 옮기기만 한다. 응답에 질문이나 선택지가 없는 이유다.

    덧붙이지 않는 것이 핵심이다. 「좀 더 밝게」를 뒤에 이으면
    `A photograph of a woman at sunset, brighter.` 가 되는데, 모델이 앞뒤를
    따로 읽어 「brighter」 가 어디에 걸리는지 모른다.

    **실패해도 502 를 내지 않는다.** 모델이 한국어를 뱉거나 빈 값을 주면
    `verify_compose` 가 이전 프롬프트를 그대로 돌려주고 `notes` 에 이유를 적는다 —
    대화 한 턴이 통째로 죽는 것보다 한 장 더 그리는 편이 낫다. Ollama 자체에
    못 닿은 경우만 502 다.
    """
    try:
        prompt, notes, meter = await llm.compose(
            body.instruction_ko, body.prev_prompt, body.prev_facts)
    except llm.LlmError as e:
        raise HTTPException(502, str(e))
    return {"prompt": prompt, "notes": notes, "meter": meter}


# ── 조립 ─────────────────────────────────────────────────────
@router.post("/assemble")
def build(body: AssembleIn):
    """문장을 만든다. **LLM 을 부르지 않는다** — 순수 함수라 빠르고 늘 같은 답이다.

    인증을 걸지 않는다. 사전과 규칙만 쓰고 외부 자원을 안 쓴다.
    """
    got = assemble(body.axes, body.prompt_style)
    if got["unslotted"]:
        # SLOT 에 없으면 **문장에서 조용히 사라진다.** 알려야 한다
        got["warnings"] = ["SLOT 미등록 기준: %s" % ", ".join(got["unslotted"])]
    return got
