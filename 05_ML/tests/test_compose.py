# -*- coding: utf-8 -*-
"""`/coach/compose` — 대화형 스튜디오의 지시 합치기.

**여기서 지키려는 것은 「죽지 않는 것」이다.** 모델이 이상한 답을 줘도 대화 한
턴이 통째로 날아가면 안 된다. 사용자는 앞에서 쌓은 맥락을 잃고 처음부터 다시
적어야 하는데, 그건 모델이 헛소리한 것보다 나쁘다.

그래서 `verify_compose` 는 예외를 내지 않고 **이전 프롬프트로 물러선다.**
아래 테스트는 그 물러섬이 실제로 도는지만 본다 — LLM 은 안 탄다.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

import pytest  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from app import app  # noqa: E402
from coaching import llm  # noqa: E402

client = TestClient(app)

PREV = "A photograph of a woman walking in an alley at sunset."


# ── verify_compose — 모델 출력을 거른다 ──────────────────────

def test_accepts_a_plain_english_prompt():
    p, notes = llm.verify_compose({"prompt": "A bright photograph of a cat."}, PREV)
    assert p == "A bright photograph of a cat."
    assert notes == []


@pytest.mark.parametrize("out", [
    {},                      # 키 자체가 없다
    {"prompt": ""},          # 빈 문자열
    {"prompt": "   "},       # 공백뿐
    {"prompt": 42},          # 문자열이 아니다
    None,                    # 응답이 통째로 없다
])
def test_falls_back_to_previous_prompt_when_output_is_unusable(out):
    """**예외를 내지 않는다.** 이전 프롬프트로 한 장 더 그리는 편이 낫다."""
    p, notes = llm.verify_compose(out, PREV)
    assert p == PREV
    assert notes, "왜 버렸는지 남아야 한다 — 조용히 버리면 품질이 나빠져도 모른다"


def test_rejects_korean_leaking_into_the_prompt():
    """한국어가 남으면 SDXL 이 그대로 토큰으로 먹고 그림이 망가진다."""
    p, notes = llm.verify_compose({"prompt": "A photograph of 여자"}, PREV)
    assert p == PREV
    assert any("영어" in n for n in notes)


def test_collapses_whitespace():
    p, _ = llm.verify_compose({"prompt": "A  bright\n photograph."}, PREV)
    assert p == "A bright photograph."


def test_truncates_a_runaway_prompt():
    p, notes = llm.verify_compose({"prompt": "a " * 900}, PREV)
    assert len(p) <= llm.COMPOSE_MAX
    assert any("잘랐다" in n for n in notes)


def test_first_turn_has_no_previous_prompt_to_fall_back_to():
    """첫 턴은 물러설 곳이 없다. 빈 문자열이 나가고 화면이 그때 막는다."""
    p, notes = llm.verify_compose({"prompt": ""}, "")
    assert p == ""
    assert notes


# ── 엔드포인트 계약 ──────────────────────────────────────────

def test_endpoint_returns_prompt_notes_and_meter(monkeypatch):
    """**화면이 이 세 키에 묶여 있다.** 이름이 바뀌면 조용히 못 쓰게 된다."""
    async def fake(instruction_ko, prev_prompt="", prev_facts=None):
        assert instruction_ko == "좀 더 밝게"
        assert prev_prompt == PREV
        assert prev_facts is None, "1단계에서는 늘 비어 온다"
        return "A brightly lit photograph.", [], {"total_ms": 1.0}

    monkeypatch.setattr(llm, "compose", fake)
    r = client.post("/coach/compose",
                    json={"instruction_ko": "좀 더 밝게", "prev_prompt": PREV})
    assert r.status_code == 200
    body = r.json()
    assert body["prompt"] == "A brightly lit photograph."
    assert body["notes"] == []
    assert body["meter"]["total_ms"] == 1.0


def test_endpoint_defaults_previous_prompt_to_empty(monkeypatch):
    """첫 턴은 `prev_prompt` 를 안 보낸다. 그때는 순수 번역이다."""
    seen = {}

    async def fake(instruction_ko, prev_prompt="", prev_facts=None):
        seen["prev"] = prev_prompt
        return "A photograph of a cat.", [], {}

    monkeypatch.setattr(llm, "compose", fake)
    r = client.post("/coach/compose", json={"instruction_ko": "고양이"})
    assert r.status_code == 200
    assert seen["prev"] == ""


def test_endpoint_turns_an_unreachable_model_into_502(monkeypatch):
    """Ollama 에 못 닿은 것은 **모델이 이상한 답을 준 것과 다르다.**
    앞은 서버 문제라 알려야 하고, 뒤는 물러서면 된다."""
    async def boom(instruction_ko, prev_prompt="", prev_facts=None):
        raise llm.LlmError("ollama 호출 실패")

    monkeypatch.setattr(llm, "compose", boom)
    r = client.post("/coach/compose", json={"instruction_ko": "좀 더 밝게"})
    assert r.status_code == 502


def test_endpoint_rejects_a_missing_instruction():
    r = client.post("/coach/compose", json={"prev_prompt": PREV})
    assert r.status_code == 422
