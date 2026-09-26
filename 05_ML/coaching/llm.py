# -*- coding: utf-8 -*-
"""판정 LLM 중계 — ollama.

프로토타입에서 그대로 옮겼다. **프롬프트는 한 글자도 바꾸지 않았다.**
실측으로 3/12 -> 11/12 까지 끌어올린 것이라 손대면 되돌아간다.

세 가지가 핵심이고, 전부 실패에서 배운 것이다.

1. **코드에만 있고 프롬프트에 안 보내던 데이터가 셋이었다** (D11)
   `KNOWN_HARD.hints`(한국어 힌트) · `VAGUE_KO`(막연한 표현) · askback 스키마.
   영어 키 이름만 주니 모델이 `text` 를 「텍스처」로 오해해
   「재질이 플라스틱 같아요」를 못 고치는 영역으로 오판했다.

2. **강조는 서로 간섭한다.** `hard_limit` 을 「반드시」로 강조하니
   `lighting`·`material` 같은 없는 키를 발명했다. 막은 건 **허용 값 열거**다.

3. **프롬프트로 못 막는 건 코드로 막는다.** 아래 교차 검증들이 그것이다.
"""
import asyncio
import json
import re
import unicodedata
from typing import Any, Dict, List, Optional, Tuple

import httpx

import config

from . import taxonomy as T
from .assemble import axes_for, options_for

HANGUL = re.compile(r"[가-힣]")
NEGATIVE = re.compile(r"\bno\b|without", re.I)


class LlmError(RuntimeError):
    pass


# ── 프롬프트 재료 ────────────────────────────────────────────
def dict_for_prompt() -> str:
    """사전을 프롬프트에 넣는다. ko 를 함께 줘야 한국어 매칭이 된다.
    clause 는 넣지 않는다 — 조립할 때 코드가 사전에서 꺼낸다."""
    return "\n".join(
        ax + "\n" + "\n".join("  %s -> %s" % (e["ko"], e["term"]) for e in es)
        for ax, es in T.DICT.items())


def hard_for_prompt() -> str:
    """알려진 한계를 **한국어 힌트와 함께** 보낸다.
    영어 키 이름만 주면 모델이 뜻을 추측한다."""
    return "\n".join("  %s = %s (이런 말이 나오면: %s)"
                     % (k, v["ko"], ", ".join(v["hints"]))
                     for k, v in T.KNOWN_HARD.items())


def vague_for_prompt() -> str:
    return " · ".join("「%s」" % v for v in T.VAGUE_KO)


# ── 호출 ─────────────────────────────────────────────────────
async def ollama_json(sys_prompt: str, user: str) -> Tuple[dict, dict]:
    """JSON 을 강제해 한 번 부른다. (결과, 계측) 을 돌려준다.

    ollama 가 스스로 잰 시간을 나노초로 준다. 버리지 않는다 —
    **모델 로딩과 실제 추론이 분리돼야** 「느린 게 무엇 때문인지」를 말할 수 있다.
    """
    body = {"model": config.OLLAMA_MODEL, "stream": False, "format": "json",
            "options": {"temperature": 0},
            "messages": [{"role": "system", "content": sys_prompt},
                         {"role": "user", "content": user}]}
    async with httpx.AsyncClient(timeout=config.OLLAMA_TIMEOUT) as c:
        try:
            r = await c.post(config.OLLAMA_URL.rstrip("/") + "/api/chat", json=body)
            r.raise_for_status()
        except httpx.HTTPError as e:
            raise LlmError("ollama 호출 실패: %s" % e)
        j = r.json()

    ns = lambda v: (v / 1e6 if isinstance(v, (int, float)) else None)  # noqa: E731
    meter = {"total_ms": ns(j.get("total_duration")),
             "load_ms": ns(j.get("load_duration")),
             "prompt_eval_ms": ns(j.get("prompt_eval_duration")),
             "eval_ms": ns(j.get("eval_duration")),
             "prompt_tokens": j.get("prompt_eval_count"),
             "eval_tokens": j.get("eval_count"),
             "model": config.OLLAMA_MODEL}
    try:
        return json.loads((j.get("message") or {}).get("content") or "{}"), meter
    except json.JSONDecodeError:
        raise LlmError("JSON 파싱 실패")


# ── A~D 네 갈래 판정 ─────────────────────────────────────────
CLASSIFY_SYS = (
    '너는 한국어 이미지 프롬프트를 영어로 옮기는 판정기다.\n\n'
    '# 검증된 표현 사전 (기준별 「한국어 -> 영어」)\n{dict}'
    '\n\n# 알려진 한계 — 프롬프트로 고치기 어려운 것들\n{hard}'
    '\n\nhard_limit 에 쓸 수 있는 값은 위 네 개({keys}) 뿐이다. '
    '**다른 값을 만들어 쓰면 버려진다.** 기준 이름을 넣어서도 안 된다.\n'
    '**힌트에 적힌 낱말이 입력 문장에 글자 그대로 들어 있을 때만** hard_limit 을 쓴다. '
    '뜻이 비슷해 보이는 것으로는 쓰지 않는다 — 예를 들어 「재질」은 text 가 아니다.\n'
    'hard_limit 을 쓸 때는 extra 를 비운다 — 번역하지 않는다.\n'
    '힌트에 없는 말이면 hard_limit 은 null 이다. '
    '재질 · 사물 · 날씨 · 배경은 여기 해당하지 않는다 — 그건 문장으로 잘 고쳐진다.\n'
    '\n# 주관적인 말도 그냥 옮긴다\n'
    '「예쁘게」·「분위기 있게」·「고화질로」처럼 막연한 말도 **되묻지 말고** 영어로 옮긴다.\n'
    '되물어 봐야 고를 답이 없다는 것을 화면에서 확인했다 — 색감 선택지를 내놓고 '
    '「어느 쪽이냐」고 물으니 사용자가 말한 「분위기」에 맞는 답이 목록에 없었다.\n'
    '\n# 출력 필드\n'
    'hard_limit : 위 목록의 키 하나, 아니면 null\n'
    'axis       : 어느 기준인지. 사전에 있는 기준 이름, 아니면 null\n'
    'term       : **위 사전 목록에 있는 값을 글자 그대로 복사한다.** 목록에 없는 영어를 '
    '여기 쓰면 버려진다. 맞는 것이 없으면 null 이고, 그 내용은 extra 로 보낸다\n'
    'extra      : 사전에 없는 정보를 **영어로 옮긴 것.** 사전에 없는 표현은 전부 여기로 온다\n'
    'direction  : 원하는 방향이 담겨 있으면 true, 막연하면 false\n'
    'askback    : direction=false 일 때만 객체. 아니면 null\n'
    '\n# extra 규칙 (가장 자주 틀리는 곳)\n'
    '**extra 에 한국어를 쓰면 전부 버려진다. 반드시 영어로 옮겨 적는다.**\n'
    '원문을 그대로 복사하지 말고 번역한다. 사전에 없어도 영어로 옮기면 쓸 수 있다.\n'
    '  「카페」              -> extra: "in a cafe"\n'
    '  「재질이 플라스틱 같아요」 -> extra: "made of matte plastic"\n'
    '  「비 온 뒤 젖은 아스팔트」 -> extra: "wet asphalt after rain"\n'
    '  「가을 느낌」           -> extra: "autumn atmosphere with warm foliage"\n'
    '\n# 출력 예시 — 이 형태를 그대로 지킨다\n'
    '사전에 있는 경우\n'
    '{{"hard_limit":null,"axis":"lighting","term":"golden hour","extra":"","direction":true,"askback":null}}\n'
    '사전에 없어 번역한 경우\n'
    '{{"hard_limit":null,"axis":"environment","term":null,"extra":"in a cafe","direction":true,"askback":null}}\n'
    '고치기 어려운 경우 — extra 를 채우지 않는다\n'
    '{{"hard_limit":"hands","axis":null,"term":null,"extra":"","direction":true,"askback":null}}\n'
    '「글자가 깨져요」처럼 글자 문제도 같다 — distorted text 로 번역하지 않는다\n'
    '{{"hard_limit":"text","axis":null,"term":null,"extra":"","direction":true,"askback":null}}\n'
    '막연해서 되묻는 경우 — askback 은 **객체**다. 문자열로 쓰면 버려진다\n'
    '{{"hard_limit":null,"axis":"mood","term":null,"extra":"","direction":false,'
    '"askback":{{"question":"어떤 느낌으로 예쁘게 할까요?","options":['
    '{{"ko":"차분하게","en":"muted"}},{{"ko":"쨍하게","en":"vibrant"}},'
    '{{"ko":"부드럽게","en":"soft diffused light"}}]}}}}\n'
    '\n# askback 규칙\n'
    'options 는 3~6개다. **3개 미만이면 되묻기 전체가 버려진다.** 반드시 3개 이상 만든다.\n'
    '각 항목에 ko(한국어)와 en(영어)을 둔다. **en 에 한국어를 쓰면 버려진다.**\n'
    '「없음」·「빼기」 같은 부정형은 쓰지 않는다. 주체(사람·사물)를 새로 늘리지 않는다.\n'
    '\nJSON 만 출력한다. 설명을 덧붙이지 않는다.')


def _classify_sys() -> str:
    return CLASSIFY_SYS.format(dict=dict_for_prompt(), hard=hard_for_prompt(),
                               keys=" / ".join(T.KNOWN_HARD))


# 조사·어미는 **꼬리에서만** 뗀다. 아무 데서나 지우면 「한복 입은 여자」가
# 「복입여자」가 되고, 짧은 낱말은 통째로 사라져 엉뚱하게 되묻게 된다.
KO_TAIL = re.compile(r"[으로도만요은는이가에의하게한]+$")


def only_vague(text: str) -> bool:
    """막연한 낱말**만** 있고 구체적인 내용이 없는가.

    「고화질로」  -> 막연어 제거 -> "로"     -> 남은 게 없다 -> True
    「예쁜 고양이」 -> 막연어 제거 -> "고양이" -> 남았다      -> False

    **좁게 건다.** 「막연한 낱말이 들어 있으면」으로 하면 「예쁜 고양이」도 되묻게 된다.
    프롬프트의 원래 규칙도 「아래 말만 있고 구체적인 방향이 없으면」이다.
    """
    if not any(v in text for v in T.VAGUE_KO):
        return False
    rest = text
    for v in T.VAGUE_KO:
        rest = rest.replace(v, "")
    rest = re.sub(r"\s+", "", rest)
    return len(KO_TAIL.sub("", rest)) <= 1


def askback_from_dict(axis: Optional[str]) -> Optional[dict]:
    """되묻기 선택지를 **우리 사전에서** 만든다.

    모델이 지어낸 선택지보다 낫다 — 검증된 표현이고 verified 배지가 정직해진다.
    모델은 axis 만 맞히면 된다. 그것도 못 맞히면 자유 입력으로 떨어진다.
    """
    opts = [{"ko": e["ko"], "en": e["term"]} for e in T.DICT.get(axis or "", [])][:6]
    if len(opts) < 3:
        return None
    q = (T.QUESTIONS.get(axis) or {}).get("q0") or "어떤 쪽으로 할까요?"
    return {"label": T.AXIS_KO.get(axis, axis), "question": q, "options": opts,
            "source": "dict"}


def verify_classify(out: dict, text: str, asked_axis: Optional[str],
                    allow_askback: bool) -> dict:
    """모델 출력을 **코드로 교차 검증**한다. 프롬프트로 못 막는 것들이다.

    버린 이유는 `notes` 에 남긴다 — 조용히 버리면 품질이 나빠져도 모른다.
    """
    notes: List[str] = []
    r: Dict[str, Any] = {"hard_limit": None, "axis": None, "entry": None,
                         "extra": "", "direction": True, "askback": None,
                         "original": text, "notes": notes}
    out = out or {}

    # 한계 키 교정 — 모델이 `counting` 을 `count` 로 줄여 쓴다.
    # 기준 이름에 count(개수)가 있어 생긴 혼동이고, 이름이 겹치는 건 우리 문제다.
    # **접두사가 맞을 때만** 교정한다 — material 처럼 다른 말은 무시해야 한다.
    hl = out.get("hard_limit")
    if isinstance(hl, str) and hl not in T.KNOWN_HARD:
        raw = hl.strip().lower()
        hit = next((k for k in T.KNOWN_HARD
                    if k.startswith(raw) or raw.startswith(k)), None)
        if hit:
            notes.append("한계 키 교정 %s -> %s" % (raw, hit))
            out["hard_limit"] = hl = hit
        else:
            # 없는 키를 발명했다. 무시하되 **기록은 남긴다** —
            # 안 남기면 모델이 무엇을 자주 지어내는지 영영 모른다
            notes.append("한계 키 발명 무시 -> %s" % raw)
            out["hard_limit"] = hl = None

    if hl and hl in T.KNOWN_HARD:
        # 힌트 낱말이 입력에 하나도 없으면 오판으로 보고 버린다.
        # 「재질이 플라스틱 같아요」를 text 로 판정하는 일이 반복돼서 넣었다.
        # **고칠 수 있는 것을 「못 고친다」고 말하는 쪽이 그 반대보다 해롭다.**
        if any(h in text for h in T.KNOWN_HARD[hl].get("hints", [])):
            r["hard_limit"] = hl
            return r
        notes.append("한계 오판 폐기 -> %s (입력에 힌트 낱말이 없다)" % hl)

    ax = out.get("axis") if out.get("axis") in T.DICT else (asked_axis or None)
    r["axis"] = ax

    salvaged = ""
    term = out.get("term")
    if term and ax:
        r["entry"] = next((e for e in T.DICT.get(ax, []) if e["term"] == term), None)
        if not r["entry"]:
            # 사전에 없어도 영어면 extra 로 구제한다. 버리면 「옮기지 못함」이 되는데,
            # 같은 값이 extra 칸에 왔으면 통과했을 것이다 — 칸 때문에 버릴 이유가 없다.
            # **다만 entry 로는 올리지 않는다.** 검증 안 된 표현에 「검증됨」을 붙이면
            # 거짓말이 된다.
            t = str(term).strip()
            if t and not HANGUL.search(t):
                salvaged = t
                notes.append("사전 밖 term -> extra 로 구제 (%s)" % t)
            else:
                notes.append("사전 밖 term 폐기 -> %s (영어가 아니다)" % t)

    extra = out.get("extra")
    extra = extra.strip() if isinstance(extra, str) else ""
    if HANGUL.search(extra):
        notes.append("extra 에 한국어 -> 폐기 (%s)" % extra[:30])
        extra = ""
    # 구제한 값은 extra 가 비어 있을 때만 쓴다. 이어 붙이면 같은 뜻이 두 번 들어간다
    if not extra and salvaged:
        extra = salvaged
    r["extra"] = extra
    r["direction"] = out.get("direction") is not False

    # ⛔ 전에는 여기서 **막연한 말을 되묻기로 되돌렸다.** 지웠다 (2026-09-21).
    #
    # 「분위기 있는 여자」로 실제 화면을 보고 내린 결정이다. 되묻기는 제대로 떴는데
    # **고를 게 없었다** — 색감 선택지(차분한·쨍한·흑백)를 내놓고 「어느 쪽이냐」고
    # 물으니, 사용자가 말한 「분위기」에 대응하는 답이 목록에 없었다.
    # **답이 없는 질문은 묻지 않는 게 낫다.**
    #
    # 그래서 그냥 번역해서 넣는다. 사용자가 쓴 말이 사라지지 않고, 되묻는 왕복도 없다.
    #
    # 대신 잃은 것 — 설계 문서(§1-3)는 품질 지시(`8k`·`masterpiece`)를
    # 「모델에 따라 효과가 갈린다」며 기각했다. 이제 「고화질로」가 그대로 옮겨진다.
    # 되돌리려면 `only_vague()` 를 다시 걸면 된다.

    if not r["direction"] and allow_askback:
        ab = out.get("askback") or {}
        # 기준을 알면 **선택지는 사전에서** 쓴다. 모델이 지어낸 것보다 낫다 —
        # 검증됐고, 어휘가 우리 것이고, 실측에서 「在线咨询(live chat)」 같은
        # 엉뚱한 항목이 섞여 나왔다. 질문은 모델 것이 더 맥락에 맞으므로 그건 살린다.
        fallback = askback_from_dict(ax)
        if fallback:
            # 질문은 모델 것이 맥락에 맞다. 다만 **한국어일 때만** 쓴다 —
            # 모델이 영어로 답할 때가 있고("How would you like it to be stylish?"),
            # 화면이 한국어라 그대로 내보내면 어색하다. 그때는 기준의 기본 질문을 쓴다
            if ab.get("question") and HANGUL.search(ab["question"]):
                fallback["question"] = ab["question"]      # 질문은 모델, 선택지는 사전
            notes.append("askback 선택지를 사전에서 씀 (%s)" % ax)
            r["askback"] = fallback
        else:
            opts = [o for o in (ab.get("options") or [])
                    if isinstance(o, dict) and o.get("ko") and o.get("en")
                    and HANGUL.search(o["ko"])          # 한글 없는 라벨은 화면에 못 쓴다
                    and not HANGUL.search(o["en"]) and not NEGATIVE.search(o["en"])][:12]
            if ab.get("question") and len(opts) >= 3:
                r["askback"] = {"label": ab.get("label", ""),
                                "question": ab["question"], "options": opts,
                                "source": "llm"}
            else:
                notes.append("askback 스키마 위반 -> 자유 입력만")

    if not r["hard_limit"] and not r["entry"] and r["direction"]:
        notes.append("미등록 표현: %s" % text)
    return r


async def classify(text: str, asked_axis: Optional[str] = None,
                   allow_askback: bool = True) -> Tuple[dict, dict]:
    out, meter = await ollama_json(_classify_sys(), text)
    return verify_classify(out, text, asked_axis, allow_askback), meter


# ── 첫 입력 분석 ─────────────────────────────────────────────
PARSE_SYS = (
    '너는 한국어 이미지 요청을 분석해 영어 프롬프트의 재료를 뽑는다.\n\n'
    '# 판정할 기준\n'
    'subject, {axes}\n'
    'level 은 0=언급 없음, 2=구체적. **1 은 쓰지 않는다.**\n\n'
    '# 문장에 나온 것은 그 기준에도 채운다\n'
    '**level 2 면 value_ko 를 반드시 채운다.** 사용자가 쓴 말을 그대로 옮긴다.\n'
    '주제에 들어간 말이라도 기준에 해당하면 **양쪽 다** 채운다 — 주제에서 빼지 않는다.\n'
    '  「비 온 뒤 골목을 걷는 여자」\n'
    '    subject     a woman walking in an alley after the rain\n'
    '    environment level 2 · value_ko "골목"\n'
    '    pose        level 2 · value_ko "걷는"\n'
    '  「잠자는 고양이」\n'
    '    subject     a sleeping cat\n'
    '    pose        level 2 · value_ko "자는"\n'
    '문장에 없는 것은 **지어내지 않는다.** level 0 으로 두고 value_ko 는 비운다.\n\n'
    '# 주관적인 말은 subject 에 넣어 옮긴다\n'
    '「분위기 있는」·「예쁜」·「고화질로」처럼 막연한 말도 **되묻지 않는다.**\n'
    '**그 말을 빼지 말고 subject 안에서 영어로 옮긴다.** 기준(axis)에는 넣지 않는다.\n'
    '  「분위기 있는 여자」 -> subject "a woman with a moody atmosphere" · mood level 0\n'
    '  「예쁜 고양이」     -> subject "a pretty cat"                    · mood level 0\n'
    '  「고화질로 산」     -> subject "a mountain in high detail"\n'
    '되물어 봐야 고를 답이 없다는 것을 화면에서 확인했다. 물어보는 것보다 낫다.\n\n'
    '# subject 가 가장 중요하다\n'
    '**value_en 은 반드시 영어 명사구로 채운다. 비워두거나 한국어를 쓰면 안 된다.**\n'
    '사용자가 무엇을 그리려는지가 여기 담기고, 이 값이 없으면 프롬프트가 성립하지 않는다.\n'
    '관사를 붙이고, 동작이나 상태가 있으면 함께 옮긴다.\n'
    '  「졸고있는 고양이」      -> value_en: "a dozing cat"\n'
    '  「비 오는 밤 도시 골목」  -> value_en: "a city alley on a rainy night"\n'
    '  「커피잔」             -> value_en: "a coffee cup"\n'
    '  「한복 입은 여자」       -> value_en: "a woman wearing hanbok"\n'
    'subject_count 는 화면에 보일 주체의 수(정수). 모르면 1.\n\n'
    '# category\n'
    'person|animal|object|landscape|architecture 중 하나. 애매하면 null.\n\n'
    '# 출력 예시 — 「분위기 있는, 비 온 뒤 골목을 걷는 여자」\n'
    '{{"subject":{{"value_ko":"비 온 뒤 골목을 걷는 여자",'
    '"value_en":"a woman walking in an alley after the rain","subject_count":1}},'
    '"category":"person","environment":{{"level":2,"value_ko":"골목"}},'
    '"pose":{{"level":2,"value_ko":"걷는"}},'
    '"lighting":{{"level":0}}}}\n\n'
    'JSON 만 출력한다.')

# ── 축 추출 — **따로 부른다** ────────────────────────────────
#
# `PARSE_SYS` 가 주제·축 15개·category 를 한꺼번에 시키는데, 7B 는 그러면
# **주제만 답하고 축을 통째로 빠뜨린다.** 실측(2026-09-23, 문장 10개 / 축 18개):
#
#     PARSE_SYS 한 번에            4개 (22%)
#     따로 부르기, 축 이름만       17개 (94%)
#     따로 부르기 + 대표 선택지    18개 (100%)
#
# 이 파일 첫머리의 교훈 그대로다 — 집중된 프롬프트가 훨씬 잘 듣는다.
#
# **대표 선택지를 함께 준다.** 이름만 주면 「밤」을 장소로 넣는다.
# 「시간대 = 낮·밤·노을」이라고 보여주면 제자리를 찾는다.
AXES_SYS = (
    '한국어 문장에서 **문장에 실제로 나온** 기준만 뽑는다.\n\n'
    '# 기준 (이 이름만 쓴다)\n{axes}\n\n'
    '# 규칙\n'
    '- 문장에 없는 기준은 **넣지 않는다.** 지어내지 않는다\n'
    '- ko 는 사용자가 쓴 말 그대로, en 은 영어로 옮긴 것\n'
    '- 주제에 섞여 있어도 뽑는다. 「숲에서 자는 고양이」의 「숲」은 장소다\n'
    '- **한 낱말은 한 기준에만 넣는다.** 「밤」은 시간대이지 장소가 아니다\n'
    '- **한 구절을 쪼개지 않는다.** 「밥 먹는」은 자세 하나다 —\n'
    '  「밥」을 따로 떼어 의상이나 재질에 넣지 않는다\n'
    '- **의상은 몸에 걸치는 것만이다.** 음식·도구·탈것은 의상이 아니다\n'
    '- **주제를 꾸미는 말은 기준이 아니다.** 「검은 고양이」의 「검은」, 「우산 든\n'
    '  노인」의 「우산」은 주제에 붙은 것이라 그대로 둔다 — 기준으로 빼내지 않는다\n\n'
    # ⚠️ 여기에 「문장의 주인공은 기준이 아니다」를 적었더니 **재현율이 떨어졌다**
    #    (88% -> 82%, 「병원에서 주사맞는 아이」의 장소를 놓쳤다). 주인공을 의식하게
    #    만들면 멀쩡한 것까지 안 뽑는다. 그 거르기는 `_head_noun` 이 코드로 한다.

    '# 예\n'
    '  「눈 내리는 밤 벤치에 앉은 남자」\n'
    '  {{"environment":{{"ko":"벤치","en":"on a bench"}},'
    '"weather":{{"ko":"눈 내리는","en":"snowing"}},'
    '"time_of_day":{{"ko":"밤","en":"at night"}},'
    '"pose":{{"ko":"앉은","en":"sitting"}}}}\n'
    '  「빨간 사과」\n'
    '  {{}}\n\n'
    'JSON 만 출력한다.')


def _axes_for_prompt() -> str:
    """기준 이름 + 대표 선택지 다섯. **선택지가 오분류를 막는다** (위 주석)."""
    out = []
    for k in T.QUESTIONS:
        ex = " · ".join(e["ko"] for e in T.DICT.get(k, [])[:5])
        out.append("  %s = %s%s" % (k, T.AXIS_KO.get(k, k), " (예: %s)" % ex if ex else ""))
    return "\n".join(out)


def _said_it(ko: str, text: str) -> bool:
    """사용자가 **실제로 쓴 말**인가. 지어낸 값을 막는다.

    조사·어미가 붙어 있으므로(「숲에서」·「걷는」) 뒤에서부터 줄여가며 본다.

    두 글자 이상 겹치면 어디에 있든 인정한다. 한 글자까지 줄어들면 **어절의 첫
    글자일 때만** 인정한다 — 이 한 줄이 두 경우를 정확히 가른다.

      「웃는」  ← 문장은 「**웃**고 있는 할머니」. 어절 「웃고」가 「웃」으로 시작 → 인정
      「화풍」  ← 문장은 「수채**화**로 그린 산」. 「화」로 시작하는 어절이 없다 → 버림

    ⚠️ 한 글자를 아무 데서나 찾게 두면 「화풍」이 「수채화」에 걸려 통과하고,
       아예 막으면 「웃고」→「웃는」 같은 **어미 변형**이 전부 버려진다. 둘 다 겪었다.
    """
    k = re.sub(r"\s+", "", ko or "")
    t = re.sub(r"\s+", "", text or "")
    if not k:
        return False
    if any(k[:n] in t for n in range(len(k), 1, -1)):
        return True
    return any(w.startswith(k[:1]) for w in (text or "").split())


# 마지막 어절에서 조사·서술어미를 떼어낸다. 「아이를」 -> 「아이」
_TAIL_JOSA = re.compile(r"[을를이가은는의에서와과도만로으]+$")


def _head_forms(text: str) -> set:
    """문장의 **주인공**을 부를 수 있는 꼴들. 한국어는 핵심 명사가 끝에 온다.

    「병원에서 주사맞는 **아이**」 · 「웃고 있는 할머니 **얼굴**」 · 「수채화로 그린 **산**」
    이것들을 모델이 자꾸 `outfit` 에 넣는다. 주인공은 `subject` 지 기준이 아니다.

    ⚠️ **조사를 뗀 것만 보면 안 된다.** 「아이」의 끝 「이」가 주격조사와 같아서
       「아」로 깎였다. 그래서 뗀 것과 안 뗀 것을 **둘 다** 들고 비교한다.
    """
    words = (text or "").strip().split()
    if not words:
        return set()
    last = words[-1]
    return {last, _TAIL_JOSA.sub("", last)} - {""}


async def _axes_call(sys_prompt: str, text: str) -> Tuple[dict, Optional[dict]]:
    """축 호출. **실패해도 던지지 않는다.**

    이건 있으면 좋은 보강이지 필수가 아니다. 여기서 예외가 올라가면 되묻기 전체가
    죽는데, 그러느니 예전처럼 `PARSE_SYS` 결과만 쓰고 몇 개 더 묻는 편이 낫다.
    """
    try:
        return await ollama_json(sys_prompt, text)
    except LlmError:
        return {}, None


def verify_axes(raw: dict, text: str) -> Tuple[Dict[str, dict], List[str]]:
    """모델이 뽑은 축을 **코드로 거른다.** 프롬프트로 못 막는 것들이다.

    돌려주는 것은 ({축: {value_ko, value_en}}, 버린 이유) 다.
    """
    notes: List[str] = []
    heads = _head_forms(text)
    got: Dict[str, dict] = {}

    for ax, v in (raw or {}).items():
        if ax not in T.QUESTIONS or not isinstance(v, dict):
            continue
        ko = (v.get("ko") or "").strip()
        en = (v.get("en") or "").strip()
        if not ko:
            continue
        if not _said_it(ko, text):
            notes.append("%s: 「%s」 문장에 없는 말 -> 버림" % (ax, ko))
            continue
        if heads & {ko, _TAIL_JOSA.sub("", ko)}:
            notes.append("%s: 「%s」 는 주인공이다 -> 버림" % (ax, ko))
            continue
        if en and HANGUL.search(en):
            notes.append("%s: en 에 한국어 -> 영어를 버림 (%s)" % (ax, en))
            en = ""
        got[ax] = {"value_ko": ko, "value_en": en or None}
    return got, notes


TRANSLATE_SYS = (
    '한국어를 영어 명사구 하나로 옮긴다. 관사를 붙이고 동작·상태도 함께 옮긴다.\n'
    '  「졸고있는 고양이」 -> {"en":"a dozing cat"}\n'
    '  「커피잔」        -> {"en":"a coffee cup"}\n'
    '설명 없이 {"en":"..."} 만 출력한다. 한국어를 쓰면 안 된다.')

COUNT_SYS = (
    '한국어 주제를 **개수에 맞춘** 영어 명사구 하나로 옮긴다.\n'
    '복수면 수사를 앞에 붙이고 명사를 복수형으로 만든다. 관사 a/an 은 쓰지 않는다.\n'
    '  「산책하는 강아지」 · 셋   -> {"en":"three dogs on a walk"}\n'
    '  「커피잔」 · 둘          -> {"en":"two coffee cups"}\n'
    '  「웃는 노인」 · 여럿      -> {"en":"several elderly people laughing"}\n'
    '  「고양이」 · 하나        -> {"en":"a cat"}\n'
    '설명 없이 {"en":"..."} 만 출력한다. 한국어를 쓰면 안 된다.')


def snap_to_dict(axis: str, value_ko: str, category: Optional[str]) -> Optional[str]:
    """모델이 쓴 말을 **그 기준의 사전 표현으로** 옮긴다. 못 찾으면 None.

    ⚠️ **이게 없으면 한국어가 영어 프롬프트에 실려 나간다.**
    모델은 사용자가 쓴 말을 그대로 준다 — 「골목」. 사전에는 「좁은 골목」으로
    있어서 화면이 못 찾고 `extra: "골목"` 으로 두는데, 조립은 `extra` 를 그대로
    문장에 넣는다. 그래서 여기서 사전 표현으로 맞춰 돌려준다.

    **한쪽이 다른 쪽에 들어 있으면 같은 것으로 본다** — 「골목」⊂「좁은 골목」.
    이미 기준이 정해진 뒤라 축을 넘나드는 오탐은 없다.

    ⚠️ **후보가 둘 이상이면 고르지 않는다.** 「털」은 깃털·짧은 털·부드러운 털에
       다 걸린다. 짧은 것을 집으면 「깃털」이 되어 **틀린 걸 맞다고 우기는** 꼴이다.
       애매하면 None 을 돌려 되묻게 한다 — 놓치는 것보다 틀린 단정이 나쁘다.
    """
    want = (value_ko or "").strip()
    if not want:
        return None
    opts = [e["ko"] for e in options_for(axis, category)]
    if want in opts:
        return want
    near = [ko for ko in opts if want in ko or ko in want]
    return near[0] if len(near) == 1 else None


#: 동작처럼 보이지만 아닌 `-ing` 낱말. **명사이거나 늘 붙어 다니는 수식어다.**
#  이걸 안 빼면 「건물」(building)만 써도 「멀리서는 동작이 안 보인다」고 말한다.
_NOT_ACTION = {
    "building", "painting", "drawing", "lighting", "clothing", "ceiling",
    "morning", "evening", "spring", "string", "ring", "king", "thing",
    "everything", "something", "nothing", "during", "wedding", "setting",
    "surrounding", "surroundings", "glowing", "shining", "stunning",
}


def has_action(subject_en: str, axes: Optional[dict] = None) -> bool:
    """이 그림에 **동작이 들어 있나.**

    동작은 얼굴과 손 사이 같은 **작은 영역**에서 일어난다. 그래서 멀리서 잡으면
    물리적으로 안 보인다 — 「밥 먹는 고양이」를 중간 거리로 뽑으면 밥그릇은
    그려지는데 먹지는 않는다 (2026-09-26 화면 확인). 클로즈업에서는 뚜렷했다.

    화면이 이 값으로 **거리를 고를 때 미리 알린다.** 고르지 못하게 막지는
    않는다 — 넓게 찍고 싶을 수도 있다.
    """
    for m in re.finditer(r"\b(\w+ing)\b", subject_en or "", re.I):
        if m.group(1).lower() not in _NOT_ACTION:
            return True
    # 주제에서 못 찾아도 자세 기준이 잡혔으면 동작이다
    pose = (axes or {}).get("pose") or {}
    return bool(pose.get("value_ko")) and pose.get("level") == 2


def _ko_owner() -> Dict[str, str]:
    """사전 낱말 -> 그 낱말이 속한 기준. 겹치는 낱말은 **하나도 없다**
    (100개 전수 확인, 2026-09-26). 그래서 옮길 곳이 모호하지 않다."""
    if not getattr(_ko_owner, "_cache", None):
        m = {}
        for ax, entries in T.DICT.items():
            for e in entries:
                m.setdefault(e["ko"], ax)
        _ko_owner._cache = m
    return _ko_owner._cache


def rehome_axes(src: dict, category: Optional[str] = None,
                notes: Optional[List[str]] = None) -> dict:
    """**사전에 있는 낱말이 엉뚱한 기준에 실렸으면 제자리로 옮긴다.**

    「혼자 있는 고양이」의 「혼자」가 `environment` 로 왔다 (2026-09-26 실측).
    그대로 두면 장소 문장이 `In alone` 이 되고, 정작 주변 사람 기준은 비어서
    **이미 말한 것을 다시 묻는다.** 이 파일이 없애려던 바로 그 경험이다.

    ⚠️ **옮길 자리가 이미 차 있으면 두고 본다.** 덮어쓰면 사용자가 말한 다른
       것이 조용히 사라진다.
    """
    if not isinstance(src, dict):
        return src
    owner = _ko_owner()
    moved = dict(src)
    for ax in list(src):
        if ax not in T.QUESTIONS:
            continue                       # category·subject 같은 건 건드리지 않는다
        v = src.get(ax)
        if not isinstance(v, dict):
            continue
        ko = (v.get("value_ko") or v.get("ko") or "").strip()
        if not ko or snap_to_dict(ax, ko, category):
            continue                       # 제 사전에 있으면 제자리다
        home = owner.get(ko)
        if not home or home == ax or not snap_to_dict(home, ko, category):
            continue                       # 갈 곳이 없거나 그 주제엔 안 맞는다
        if (moved.get(home) or {}).get("value_ko") or (moved.get(home) or {}).get("ko"):
            continue                       # 이미 차 있으면 덮지 않는다
        moved[home] = moved.pop(ax)
        if notes is not None:
            notes.append("「%s」 는 %s 가 아니라 %s 다 -> 옮긴다" % (ko, ax, home))
    return moved


def normalize_parsed(out: dict, text: str, extra: Optional[Dict[str, dict]] = None) -> dict:
    """모델 출력을 화면이 쓸 모양으로 고친다.

    `extra` 는 **축 전용 호출**(`verify_axes`)이 뽑아 온 것이다. 같은 축을 둘 다
    채웠으면 그쪽을 쓴다 — 집중된 프롬프트가 훨씬 정확하다(`AXES_SYS` 주석).
    """
    axes: Dict[str, Any] = {}
    notes: List[str] = []
    out = out or {}
    extra = extra or {}
    cat0 = out.get("category")
    cat0 = cat0 if cat0 in T.CATEGORIES else None
    out = rehome_axes(out, cat0, notes)
    extra = rehome_axes(extra, cat0, notes)
    # ⚠️ **안 묻는 축은 채우지도 않는다.**
    #
    # 「밥 먹는 고양이」는 동물이라 의상을 **묻지 않는데**, 채우기는 카테고리와
    # 무관하게 16개를 다 돌아서 의상에 「밥」이 들어갔다. 화면에는 안 뜨고
    # 프롬프트에만 `food for cats` 로 조용히 실렸다 (2026-09-26 화면 확인).
    #
    # 사용자가 고른 적 없는 값이 그림을 바꾸는 것이라, 묻는 것과 같은 기준으로
    # 거른다. 카테고리를 못 정했으면(`None`) 예전처럼 전부 채운다.
    askable = set(axes_for(cat0)) if cat0 else set(T.QUESTIONS)
    #: 주제의 한국어. 축 값이 여기 들어 있으면 주제에서 떼어낸 조각이다
    subj_ko = ((out.get("subject") or {}).get("value_ko") or "").strip()

    for ax in T.QUESTIONS:
        v = out.get(ax) or {}
        lv = v.get("level") if v.get("level") in (0, 1, 2) else 0
        ko = v.get("value_ko") or None
        en = None

        if ax not in askable:
            if lv == 2 and ko:
                notes.append("%s: 「%s」 %s 에는 안 묻는 기준 -> 뺀다" % (ax, ko, cat0))
            axes[ax] = {"level": 0, "value_ko": None}
            continue

        # 축 전용 호출이 잡은 것이 우선이다
        e = extra.get(ax)
        if e:
            lv, ko, en = 2, e["value_ko"], e.get("value_en")

        # ⚠️ **「주제에 이미 있다」와 「아직 안 정했다」는 다른 것이다.**
        #
        # 전에는 자세가 주제에 있으면 `level 0` 으로 뺐다. 그런데 그건 「안 정함」이라
        # **화면이 다시 묻는다** — 「밥 먹는 고양이」라고 써놓고 자세를 또 물어서,
        # 사용자가 「웅크린」을 고르면 「먹는」과 부딪혔다 (2026-09-26 화면 확인).
        #
        # **한국어로 대조한다.** 7B 가 「밥」을 주제에서는 `cat food`, 다른 축에서는
        # `food for cats` 로 달리 옮겨서 영어 대조는 빠져나간다.
        #
        # 축이 맞는 자리인지는 **안 본다.** 의상에 「밥」이 들어갔든 자세에 「밥 먹는」이
        # 들어갔든, 주제가 이미 말한 것이면 문장에 또 넣을 이유가 없다.
        if lv == 2 and ko and subj_ko and ko in subj_ko:
            notes.append("%s: 「%s」 주제에 이미 있다 -> 묻지 않고 문장에도 안 넣는다" % (ax, ko))
            axes[ax] = {"level": 2, "value_ko": ko, "in_subject": True}
            continue

        if lv == 2 and ko:
            snapped = snap_to_dict(ax, ko, cat0)
            if snapped:
                if snapped != ko:
                    notes.append("%s: 「%s」 -> 사전 「%s」" % (ax, ko, snapped))
                ko, en = snapped, None       # 사전에 있으면 절은 사전에서 꺼낸다
            elif en:
                # **사전에 없어도 버리지 않는다.**
                #
                # 전에는 여기서 level 을 0 으로 되돌렸다. 그래서 「병원에서 주사맞는
                # 아이」라고 **이미 말했는데도** 장소를 다시 물었다 — 그건 우리가
                # 없애려던 바로 그 경험이다.
                #
                # 버렸던 이유는 「한국어가 프롬프트에 실린다」였는데, 축 전용 호출이
                # 영어(`value_en`)를 같이 주므로 그 걱정이 사라졌다.
                notes.append("%s: 「%s」 사전 밖 -> 영어 「%s」 로 쓴다" % (ax, ko, en))
            else:
                # 영어가 없으면 쓸 수가 없다. 이때만 되묻는다
                notes.append("%s: 「%s」 사전에 없고 영어도 없다 -> 다시 묻는다" % (ax, ko))
                lv, ko = 0, None
        elif lv == 2 and not ko:
            # level 만 2 이고 값이 없으면 화면이 쓸 수가 없다
            notes.append("%s: level 2 인데 value_ko 가 비었다 -> 0" % ax)
            lv = 0

        axes[ax] = {"level": lv, "value_ko": ko}
        if en:
            axes[ax]["value_en"] = en

    s = out.get("subject") or {}
    ven = s.get("value_en")
    ven = ven.strip() if isinstance(ven, str) else ""
    # 주제에 한국어가 남으면 프롬프트에 그대로 실려 나간다. 다른 기준보다 치명적이다
    if ven and HANGUL.search(ven):
        notes.append("주제 value_en 에 한국어 -> 폐기 (%s)" % ven)
        ven = ""
    cnt = s.get("subject_count")
    axes["subject"] = {"level": 2, "value_ko": s.get("value_ko") or text.strip(),
                       "value_en": ven or None,
                       "subject_count": cnt if isinstance(cnt, int) else 1}

    # ── 주제가 이미 동작을 담고 있으면 자세를 빼낸다 ─────────────
    #
    # 「밥 먹는 고양이」는 주제가 `a cat eating` 이고 자세도 `eating food` 다.
    # 둘 다 실으면 `a cat eating …, eating food` 가 되어 같은 말이 두 번 나간다.
    #
    # ⚠️ **한국어 대조가 못 잡는 경우만 남는다.** 위에서 `ko in subj_ko` 로 거르는데,
    #    7B 가 주제에 없는 말로 자세를 지어내면(「있는」 -> `sitting`) 안 걸린다.
    #    그때는 영어 머리낱말이 주제에 들어 있는지로 한 번 더 본다.
    pose = axes.get("pose") or {}
    if ven and pose.get("level") == 2 and not pose.get("in_subject"):
        head = ((pose.get("value_en") or "").strip().lower().split() or [""])[0]
        if head and head in ven.lower():
            notes.append("pose: 「%s」 주제에 이미 있다 -> 묻지 않고 문장에도 안 넣는다"
                         % pose.get("value_ko"))
            pose["in_subject"] = True
            pose.pop("value_en", None)

    cat = out.get("category")
    return {"axes": axes, "category": cat if cat in T.CATEGORIES else None,
            "has_action": has_action(ven, axes), "notes": notes}


async def _en_only(sys_prompt: str, user: str) -> Tuple[Optional[str], dict]:
    """{"en": "..."} 하나만 받는 작은 호출.

    **큰 프롬프트가 여러 일을 동시에 시키면 한두 개를 빠뜨린다.**
    집중된 프롬프트가 훨씬 잘 듣는다는 것을 classify 에서 확인했다.
    """
    o, meter = await ollama_json(sys_prompt, user)
    en = o.get("en") if isinstance(o, dict) else None
    en = en.strip() if isinstance(en, str) else ""
    return (en if en and not HANGUL.search(en) else None), meter


# ── 주제 되묻기 ──────────────────────────────────────────────
#
# **주인공을 안 묻고 있었다.** 「고양이」라고만 써도 주제는 확정으로 치고
# 조명·배경을 아홉 개나 물었는데, 정작 품종·색·나이가 그림을 제일 크게 바꾼다.
#
# 축과 달리 **사전을 만들 수 없다.** 고양이면 품종, 사람이면 나이·머리,
# 건물이면 양식 — 주제마다 물어볼 게 다르다. 그래서 모델이 그때그때 만든다.
#
# ⚠️ **선택지의 `en` 은 조각이 아니라 완성된 주제다.**
#    「샴」이 아니라 `a siamese cat`. 조각으로 받으면 고른 뒤에 합치려고
#    LLM 을 한 번 더 불러야 하고, 「a cat」+「siamese」를 코드로 잇는 건 틀린다.
SUBJECT_ASK_SYS = (
    '너는 이미지 주제를 더 또렷하게 만드는 도우미다.\n\n'
    '사용자가 그리려는 것이 **무엇인지는 정해졌지만 어떤 것인지 안 정해졌으면** '
    '고를 거리를 만들어 준다.\n'
    '이미 충분히 구체적이면 needed=false 로 두고 options 를 비운다.\n\n'
    '# needed 판단\n'
    '  「고양이」            -> true   어떤 고양이인지 안 정해졌다\n'
    '  「여자」              -> true   나이도 차림도 안 정해졌다\n'
    '  「창가에 앉은 샴 고양이」 -> false  이미 또렷하다\n'
    '  「빨간 우산을 든 노인」  -> false\n\n'
    '# options\n'
    '**3~6개.** 서로 확실히 달라야 한다. 비슷한 것을 늘리지 않는다.\n'
    'ko 는 한국어 한두 낱말. **en 은 조각이 아니라 주제 전체를 다시 쓴 영어 명사구다.**\n'
    '관사를 붙이고, 원래 문장에 있던 동작·상태는 **그대로 살린다.**\n'
    # ⚠️ 「동작을 살린다」만으로는 **대상이 떨어져 나간다.** 「골목에서 밥 먹는
    #    고양이」가 `a white cat eating in an alley` 로 나와 「밥」이 사라졌고,
    #    그러면 그림에 먹이가 안 나온다 (2026-09-26 실측).
    # ⚠️ **예시를 조각으로 적으면 안 된다.** 처음에 `eating food` 라고만 썼더니
    #    「밥 먹는 고양이」의 선택지가 `eating bread`·`drinking milk` 로 나와
    #    **고양이가 통째로 사라졌다** (2026-09-26 실측). 예시가 곧 지침이다 —
    #    그래서 여기 예시는 전부 관사로 시작하는 완성된 명사구다.
    '**동작의 대상까지 함께 옮긴다.** 「밥 먹는 고양이」는 `a cat eating food` 이지 '
    '`a cat eating` 도 `eating food` 도 아니다.\n'
    '「책 읽는 아이」는 `a child reading a book` 이다.\n'
    '  「고양이」 + 샴        -> en: "a siamese cat"\n'
    '  「잠자는 고양이」 + 턱시도 -> en: "a sleeping tuxedo cat"\n'
    '**en 에 한국어를 쓰면 버려진다.**\n\n'
    '# 출력 예시\n'
    # ⚠️ **예시에 동작을 남겨 둔다.** 전에는 네 선택지가 전부 `a siamese cat` 처럼
    #    동작 없는 형태였는데, 7B 가 지침보다 **예시를 따라갔다.**
    #    「주사 맞는 아이」가 `an infant`·`a child` 로 나와 동작이 통째로 사라졌다
    #    (2026-09-26 실측). 예시가 곧 지침이다.
    '「주사 맞는 아이」처럼 **동작이 있는 주제**는 선택지마다 그 동작을 다시 쓴다\n'
    '{"needed":true,"question":"어떤 아이인가요?","options":['
    '{"ko":"유아","en":"a toddler receiving an injection"},'
    '{"ko":"초등학생","en":"a schoolchild receiving an injection"},'
    '{"ko":"청소년","en":"a teenager receiving an injection"}]}\n'
    '동작이 없으면 그대로 둔다\n'
    '{"needed":true,"question":"어떤 고양이인가요?","options":['
    '{"ko":"샴","en":"a siamese cat"},'
    '{"ko":"턱시도","en":"a tuxedo cat"},'
    '{"ko":"치즈 태비","en":"an orange tabby cat"}]}\n'
    '구체적인 경우\n'
    '{"needed":false,"question":"","options":[]}\n\n'
    'JSON 만 출력한다.')


#: 선택지가 **주제와 다른 종류**인지 보는 낱말들.
#
# 예시를 고치면 모델이 그 예시를 베낀다 — compose 에서 겪은 그대로다.
# 「어떤 고양이인가요?」에 **유아·초등학생·청소년**이 나왔다 (2026-09-26).
# 예시를 또 바꾸면 반대쪽으로 샐 뿐이라, 종류가 어긋나는 것을 코드가 막는다.
_HUMAN_WORD = re.compile(
    r"\b(toddler|child|schoolchild|teenager|infant|baby|person|people|man|men|woman|women|"
    r"boy|girl|elderly|adult|student)\b", re.I)
_ANIMAL_WORD = re.compile(
    r"\b(cat|kitten|dog|puppy|bird|rabbit|fox|horse|tiger|lion)\b", re.I)


#: 동사 뒤에 이게 오면 **목적어가 아니다.**
_PREPS = {
    "in", "on", "at", "by", "with", "from", "to", "into", "onto", "under",
    "over", "near", "beside", "against", "inside", "outside", "around",
    "through", "during", "for", "of", "off", "up", "down", "across", "and",
}


#: 검증에 걸려 선택지가 모자랄 때 **덧붙여 다시 묻는 말.**
#
# 그냥 한 번 더 부르면 소용이 없다 — `ollama_json` 은 `temperature: 0` 이라
# 같은 입력에 같은 답이 온다. 실측에서도 「밥 먹는 고양이」 세 번이 사실상
# 같았다 (2026-09-26). 그래서 **무엇이 틀렸는지 짚어서** 입력을 바꿔 부른다.
#
# ⚠️ **틀린 예를 그대로 적지 않는다.** 이 파일에서 예시 누출을 네 번 겪었다 —
#    「이렇게 쓰지 마라」고 적은 문자열을 7B 가 베낀다. 규칙만 말한다.
SUBJECT_ASK_RETRY_HEAD = (
    '\n\n# 다시 만든다\n'
    '앞서 만든 선택지가 아래를 어겨 버려졌다. 그것만 고쳐 처음부터 다시 만든다.\n')
SUBJECT_ASK_RETRY_TAIL = (
    '- 서로 다른 선택지가 **3개 이상**이어야 한다. 모자라면 통째로 못 쓴다.\n')


def subject_ask_retry(faults) -> str:
    """걸린 이유들로 재시도 지침을 짓는다. 이유가 없으면 빈 문자열."""
    lines = [FAULT_HINT[f] for f in FAULT_HINT if f in set(faults or ())]
    if not lines:
        return ""
    return (SUBJECT_ASK_RETRY_HEAD
            + "".join("- %s\n" % t for t in lines) + SUBJECT_ASK_RETRY_TAIL)

#: 한국어 라벨에 섞인 로마자. 품종도 「러시안 블루」처럼 한글로 적는다
_LATIN = re.compile(r"[A-Za-z]")

#: 영어 선택지에 있으면 안 되는 기호. **자리표시자가 새어 나온다.**
#
# 「밥 먹는 고양이」에 `a cat with a #ab pattern`·`a cat eating #cheese` 가 나왔다
# (2026-09-26 실측). 짧은 입력에서 7B 가 흔들릴 때 나오는데, 그대로 두면
# 프롬프트에 `#` 이 실린다. 하이픈·아포스트로피는 영어에 정상이라 남긴다.
_JUNK_MARK = re.compile(r"[#{}<>\[\]|\\*]")

#: 동사로 **시작하는** 선택지 — 주체가 없는 조각이다.
#
# 선택지의 `en` 은 조립에서 그대로 주어가 된다. `eating bread` 가 오면
# 프롬프트가 `A photograph of eating bread` 가 되고 고양이가 사라진다
# (2026-09-26 실측). 예시를 고쳐도 또 샐 수 있어 코드로도 막는다.
_STARTS_GERUND = re.compile(r"^\s*\w+ing\b", re.I)


def _verbs_with_object(en: str) -> set:
    """`parse` 가 옮긴 주제에서 **목적어를 데리고 있는 동사**를 모은다.

    `a cat eating food in an alley` -> {"eating"}
    `a cat sitting in a chair`      -> set()   앉는 건 목적어가 없다

    자동사까지 넣으면 안 된다 — 아래 대조가 멀쩡한 선택지를 버린다.
    """
    got = set()
    for m in re.finditer(r"\b(\w+ing)\b\s+(\w+)", en or "", re.I):
        if m.group(2).lower() not in _PREPS:
            got.add(m.group(1).lower())
    return got


def _object_lost(en: str, verb: str) -> bool:
    """선택지에서 그 동사가 **목적어를 잃었나.**

    `a white cat eating in an alley` + eating -> True   「밥」이 없다
    `a tabby cat eating rice`        + eating -> False

    ⚠️ **낱말이 같은지는 보지 않는다.** parse 는 `eating food` 를 주는데 좋은
       선택지는 `eating rice` 로 나온다 — 맞추라고 하면 멀쩡한 걸 버린다.
       목적어가 **있기만** 하면 통과다.
    """
    for m in re.finditer(r"\b%s\b\s*(\w+)?" % re.escape(verb), en or "", re.I):
        nxt = (m.group(1) or "").lower()
        if not nxt or nxt in _PREPS:
            return True
    return False


#: 버리는 이유 -> 다시 부를 때 덧붙일 말. **이유 하나에 문장 하나다.**
#
# 뭉뚱그린 지침 하나를 주면 7B 가 한쪽을 고치고 다른 쪽으로 샌다 —
# 「기호를 쓰지 마라」를 en 에만 말했더니 ko 가 `#ab` 로 나왔고, ko 를 고치자
# en 이 목적어를 흘렸다 (2026-09-26 실측). 그래서 **걸린 것만** 짚는다.
FAULT_HINT = {
    "ko_lang": "ko 는 한국어로만 쓴다. 한자나 로마자가 한 글자라도 섞이면 버려진다. "
               "품종도 「러시안 블루」처럼 한글로 옮겨 적는다.",
    "mark": "en 에 기호나 빈칸 메우개를 쓰지 않는다. 낱말만 쓴다.",
    "en_lang": "en 은 영어로만 쓴다.",
    "kind": "선택지는 주제와 **같은 종류**여야 한다. 사람 주제에 동물을, "
            "동물 주제에 사람을 내면 버려진다.",
    "fragment": "en 은 관사로 시작하는 완성된 명사구다. 동사로 시작하면 버려진다.",
    "object_lost": "en 은 원래 문장의 동작과 **그 대상**을 함께 담는다. "
                   "무엇을 하는지만 남기고 무엇을 상대로 하는지를 빼면 버려진다.",
}


def clean_ko(ko) -> str:
    """라벨에서 기호를 **씻어낸다. 버리지 않는다.**

    `ko` 는 화면 버튼에만 쓰이고 프롬프트에는 안 실린다. 그래서 `#` 하나 때문에
    멀쩡한 선택지를 버릴 이유가 없다 — 「#흰색 턱시도 고양이」는 기호만 떼면
    그대로 쓸 수 있다 (2026-09-26 화면 확인).

    `en` 은 반대다. 그건 프롬프트로 나가므로 기호가 있으면 버린다.

    ⚠️ **글자는 지우지 않는다.** 한자 라벨(「黑白相间的猫」)은 여기서 살아남아
       `ko_lang` 으로 걸려야 한다 — 지워서 빈 문자열로 만들면 「기호를 쓰지
       마라」는 엉뚱한 말을 다시 물게 된다. 그래서 기호(So·Sk·Sm·Sc)만 뗀다.
    """
    if not isinstance(ko, str):
        return ""
    got = "".join(c for c in ko
                  if unicodedata.category(c) not in ("So", "Sk", "Sm", "Sc"))
    return _JUNK_MARK.sub("", got).strip()


def option_fault(ko, en, category: Optional[str] = None,
                 want_object: Optional[set] = None) -> Optional[str]:
    """선택지 하나를 본다. 괜찮으면 None, 아니면 `FAULT_HINT` 의 열쇠.

    **왜 버렸는지가 곧 다시 물을 말이다.** 그래서 판정과 이유를 한자리에 둔다.
    `ko` 는 `clean_ko` 를 거친 것으로 본다.
    """
    if not (isinstance(ko, str) and isinstance(en, str) and ko.strip() and en.strip()):
        return "mark"
    en = en.strip()
    if _JUNK_MARK.search(en):       # 프롬프트로 나가는 쪽만 엄격하게 본다
        return "mark"
    # 한자·영어 라벨은 화면에 그대로 뜬다.
    #
    # ⚠️ **로마자가 한 글자라도 섞이면 버린다.** 한글이 섞여 있는지만 보던 때
    #    「ab된 고양이」가 통과해 화면에 떴다 (2026-09-26 확인). `#ab` 에서 기호만
    #    씻기고 남은 찌꺼기인데, 뜻이 없는 말이라 고를 수가 없다.
    #    숫자는 남긴다 — 「3살 고양이」는 멀쩡하다.
    if not HANGUL.search(ko) or _LATIN.search(ko):
        return "ko_lang"
    if HANGUL.search(en) or NEGATIVE.search(en):
        return "en_lang"                # 한글이 섞인 영어는 프롬프트에 실려 나간다
    # **종류가 어긋나면 버린다.** 동물 주제에 사람 선택지가 나오는 건 예시를
    # 베낀 것이지 답이 아니다. 반대도 같다
    if category == "animal" and _HUMAN_WORD.search(en):
        return "kind"
    if category == "person" and _ANIMAL_WORD.search(en):
        return "kind"
    # **주체가 없는 조각은 버린다.** 조립에서 그대로 주어가 되는 자리다
    if _STARTS_GERUND.match(en):
        return "fragment"
    # **동작의 대상을 흘린 것은 버린다.** 동사를 통째로 뺀 것은 여기서 안
    # 걸린다 — 그건 예시가 맡는다. 여기서는 옮기다 떨어뜨린 것만 본다
    for v in (want_object or ()):
        if re.search(r"\b%s\b" % re.escape(v), en, re.I) and _object_lost(en, v):
            return "object_lost"
    return None


def verify_subject_ask(out: dict, category: Optional[str] = None,
                       value_en: str = "") -> dict:
    """모델 출력을 코드로 거른다. **되묻기와 같은 규칙이다** —
    3개 미만이면 통째로 버린다. 둘 중에 고르라는 건 고르라는 게 아니다.

    `value_en` 은 `parse_axes` 가 옮긴 주제다. **정답을 이미 갖고 있으므로**
    선택지가 거기 있던 목적어를 흘렸는지 대조할 수 있다 (아래 참고).
    """
    out = out or {}
    if not out.get("needed"):
        return {"needed": False, "question": "", "options": []}

    # ⚠️ **7B 는 입력이 길어지면 목적어를 떨어뜨린다.** 「밥 먹는 고양이」는
    #    `eating rice` 를 지키는데, 「골목에서 밥 먹는 고양이」는
    #    `a white cat eating in an alley` 가 됐다 — 「밥」이 사라져서 그림에
    #    먹이가 안 나온다 (2026-09-26 실측). 지침은 넣었지만 지침만으로 멈춘
    #    적이 없어서, `parse` 가 이미 만들어 둔 답과 대조해 여기서도 막는다.
    want_object = _verbs_with_object(value_en)

    opts, seen = [], set()
    for o in (out.get("options") or []):
        if not isinstance(o, dict):
            continue
        ko, en = clean_ko(o.get("ko")), o.get("en")
        if option_fault(ko, en, category, want_object):
            continue
        en = en.strip()
        if en.lower() in seen:      # 라벨만 다르고 결과가 같으면 고를 이유가 없다
            continue
        seen.add(en.lower())
        opts.append({"ko": ko, "en": en})

    q = out.get("question")
    if not (isinstance(q, str) and HANGUL.search(q)) or len(opts) < 3:
        return {"needed": False, "question": "", "options": []}
    return {"needed": True, "question": q, "options": opts[:6]}


async def subject_ask(value_ko: str, category: Optional[str] = None,
                      value_en: str = "") -> Tuple[dict, dict]:
    """주제를 더 또렷하게 할 선택지를 만든다.

    화면은 이걸 **첫 턴을 띄운 뒤 뒤에서** 부른다. 사용자가 화풍·조명을 고르는
    동안 받아두면 대기가 0 이 된다 — 주제가 중요하다고 맨 앞에서 기다리게 하면
    첫 화면이 그만큼 늦어진다.

    ## 검증에 걸리면 한 번만 다시 묻는다

    7B 는 애매한 입력에서 라벨을 한자로 쓰거나 `#` 을 섞는다 — 「밥 먹는
    고양이」가 3회 중 3회 그랬다 (2026-09-26 실측). 검증이 그걸 걸러내면
    선택지가 3개 미만이 되어 **되묻기가 통째로 사라진다.**

    ⚠️ **모델이 스스로 `needed: false` 라고 한 것은 다시 묻지 않는다.** 그건
       이미 구체적이라는 판단이지 실패가 아니다. 다시 부르면 없어도 될 질문을
       억지로 만들어 낸다.

    뒤에서 도는 호출이라 한 번 더 불러도 사용자 대기는 그대로다.
    """
    user = value_ko if not category else "%s (주제 분류: %s)" % (value_ko, category)
    out, meter = await ollama_json(SUBJECT_ASK_SYS, user)
    got = verify_subject_ask(out, category, value_en)
    if got["needed"] or not (out or {}).get("needed"):
        return got, meter

    # **걸린 것만 짚어서** 다시 부른다. 모든 규칙을 한꺼번에 읽히면 7B 가
    # 한쪽을 고치고 다른 쪽으로 샌다 (`FAULT_HINT` 주석의 실측)
    want_object = _verbs_with_object(value_en)
    faults = {option_fault(clean_ko(o.get("ko")), o.get("en"), category, want_object)
              for o in ((out or {}).get("options") or []) if isinstance(o, dict)}
    hint = subject_ask_retry(faults - {None})
    if not hint:
        return got, meter        # 선택지 수가 모자란 것뿐이면 다시 물을 말이 없다

    out2, meter2 = await ollama_json(SUBJECT_ASK_SYS + hint, user)
    got2 = verify_subject_ask(out2, category, value_en)
    # 계측은 **두 번 합쳐서** 준다. 한 번치만 주면 「왜 두 배 걸렸지」를 못 푼다
    meter2 = dict(meter2)
    meter2["retried"] = True
    for k in ("total_ms", "load_ms", "prompt_eval_ms", "eval_ms",
              "prompt_tokens", "eval_tokens"):
        a, b = meter.get(k), meter2.get(k)
        if isinstance(a, (int, float)) and isinstance(b, (int, float)):
            meter2[k] = a + b
    return got2, meter2


async def parse_axes(text: str) -> Tuple[dict, List[dict]]:
    """주제와 기준을 뽑는다. **두 번 부르고, 동시에 부른다.**

    한 프롬프트에 다 시키면 7B 가 축을 통째로 빠뜨린다(`AXES_SYS` 주석의 실측).
    나눠 부르되 `gather` 로 겹쳐서, 되묻기 첫 화면이 늦어지지 않게 한다 —
    순서대로 부르면 1~2초가 그대로 더해진다.
    """
    sys_prompt = PARSE_SYS.format(axes=", ".join(T.QUESTIONS))
    axes_prompt = AXES_SYS.format(axes=_axes_for_prompt())

    (out, meter), axes_res = await asyncio.gather(
        ollama_json(sys_prompt, text),
        _axes_call(axes_prompt, text),
    )
    raw_axes, m_ax = axes_res
    meters = [meter]
    if m_ax:
        meters.append(m_ax)

    extra, ax_notes = verify_axes(raw_axes, text)
    parsed = normalize_parsed(out, text, extra)
    parsed["notes"].extend(ax_notes)
    # 주제를 못 옮겼으면 그것만 다시 묻는다. 여기서 실패하면 프롬프트에 한국어가 남는다
    if not parsed["axes"]["subject"]["value_en"]:
        parsed["notes"].append("주제 value_en 이 비었다 -> 재번역 시도")
        try:
            en, m2 = await _en_only(TRANSLATE_SYS, text)
            meters.append(m2)
            parsed["axes"]["subject"]["value_en"] = en
            if not en:
                parsed["notes"].append("재번역도 실패")
        except LlmError as e:
            parsed["notes"].append("재번역 호출 실패: %s" % e)
    return parsed, meters


# ── 주제 되묻기 ──────────────────────────────────────────────
#
# **주인공을 안 묻고 있었다.** 「고양이」라고만 써도 주제는 확정으로 치고
# 조명·배경을 아홉 개나 물었는데, 정작 품종·색·나이가 그림을 제일 크게 바꾼다.
#
# 축과 달리 **사전을 만들 수 없다.** 고양이면 품종, 사람이면 나이·머리,
# 건물이면 양식 — 주제마다 물어볼 게 다르다. 그래서 모델이 그때그때 만든다.
#
# ⚠️ **선택지의 `en` 은 조각이 아니라 완성된 주제다.**
#    「샴」이 아니라 `a siamese cat`. 조각으로 받으면 고른 뒤에 합치려고
async def subject_with_count(ko: str, count_ko: str) -> Tuple[Optional[str], dict]:
    """주어를 개수에 맞춰 다시 옮긴다. 「산책하는 강아지」 + 셋 -> three dogs on a walk

    복수형이 불규칙해서(person/people, sheep/sheep) 코드로는 틀린다.
    개수를 별도 문장으로 두면 「a dog … There are three of them」 처럼
    모순이 되고, **모델은 주어를 따른다** (D15).
    """
    return await _en_only(COUNT_SYS, "%s · %s" % (ko, count_ko))


# ── 대화형 스튜디오 — 지시 합치기 ───────────────────────────
#
# AI 가이드와 **성격이 정반대다.** 가이드는 빠진 것을 되묻지만 여기서는 묻지 않는다.
# 사용자가 한 말을 그대로 받아 그림으로 옮기는 일만 한다.
#
# 핵심은 **덧붙이지 않고 녹이는 것**이다. 「좀 더 밝게」를 뒤에 이으면
#     A photograph of a woman at sunset, brighter.
# 가 되는데, 모델이 앞뒤를 따로 읽어 「brighter」 가 어디에 걸리는지 모른다.
#
# **누적 프롬프트가 곧 대화 기억이다.** 서버는 이력을 갖지 않는다 —
# 직전 프롬프트 한 줄에 지금까지 말한 것이 다 녹아 있다.
#
# ⚠️ **가이드의 막연어 정책을 여기로 가져오지 않는다.** 가이드는 「고화질로」를
#    버리는데, 그건 *되묻기 대상이 아니라서*다. 여기서는 사용자가 직접 그렇게
#    요구한 것이라 버리면 「내 말이 안 먹혔다」가 된다 — 우리가 풀려던 페인이
#    바로 그것이다. 2026-09-22 실측에서 모델이 `high-quality` 를 넣었고,
#    지침을 고친 쪽은 사람이다.

COMPOSE_SYS = (
    '너는 한국어 지시를 영어 이미지 프롬프트로 옮기는 번역기다.\n'
    '**되묻지 않는다.** 무엇을 그릴지는 사용자가 정한다.\n\n'
    '# 이전 프롬프트가 있을 때\n'
    '지시를 **뒤에 붙이지 말고 문장 안에 녹인다.** 고칠 곳만 고치고 나머지는 그대로 둔다.\n'
    '  이전: "A photograph of a wooden chair by a window."\n'
    '  지시: 좀 더 밝게\n'
    '  -> "A brightly lit photograph of a wooden chair by a window."\n\n'
    '  이전: "A painting of a harbor at dawn."\n'
    '  지시: 배도 한 척\n'
    '  -> "A painting of a harbor at dawn, with a boat."\n\n'
    '**사용자가 안 건드린 것은 바꾸지 않는다.** 밝기를 물었는데 의자가 탁자가 되면 안 된다.\n'
    '**단 하나 예외가 있다. 하이픈 합성 형용사는 늘 풀어 쓴다.**\n'
    '지시와 상관없는 자리에 있어도 푼다. 뜻은 그대로 두고 형태만 바꾸는 것이라\n'
    '「안 건드린 것」에 해당하지 않는다.\n'
    '  이전: "A photograph of a yellow-eared mouse."\n'
    '  지시: 배경은 숲으로\n'
    '  -> "A photograph of a mouse with yellow ears, in a forest."\n\n'
    '  이전: "A photograph of a blue-eyed cat."\n'
    '  지시: 좀 더 밝게\n'
    '  -> "A brightly lit photograph of a cat with blue eyes."\n\n'
    '# 이전 프롬프트가 없을 때\n'
    '지시를 영어 프롬프트로 옮기기만 한다. **짧은 지시는 짧은 프롬프트가 된다.**\n'
    '  「빨간 사과」 -> "A red apple."\n'
    '  「눈 내리는 숲의 여우」 -> "A fox in a snowy forest."\n\n'
    '# 지키는 것\n'
    '- 영어만 쓴다. 한국어가 섞이면 버려진다\n'
    '- 한 문장이나 두 문장. 길게 늘이지 않는다\n'
    '- 없는 것을 지어내지 않는다. 화풍·조명을 안 말했으면 안 넣는다\n'
    '- **위 예시의 낱말을 가져다 쓰지 않는다.** 의자·항구·배·사과·여우는\n'
    '  형식을 보이려고 든 것이지 그릴 것이 아니다. 지시에 없으면 넣지 않는다\n'
    '- **사용자가 말한 것은 버리지 않는다.** 「고화질로」도 옮긴다\n'
    '- **색은 말한 그대로 옮긴다.** 검은색을 갈색으로 바꾸지 않는다\n'
    '- **부위의 특징은 `with` 로 풀어 쓴다. 하이픈으로 붙이지 않는다.**\n'
    '  「노란 귀를 가진 쥐」\n'
    '    X "a yellow-eared mouse"      (그림에 반영되지 않는다)\n'
    '    O "a mouse with yellow ears"\n'
    '  「파란 눈의 고양이, 긴 꼬리」\n'
    '    X "a blue-eyed long-tailed cat"\n'
    '    O "a cat with blue eyes and a long tail"\n'
    '- 설명하지 않는다. 프롬프트만 낸다\n\n'
    '# 출력\n'
    '{"prompt":"..."}\n'
    'JSON 만 출력한다.')

#: 화면 입력 상한과 같다 (`PROMPT_MAX`). 모델이 늘어놓기 시작하면 여기서 끊는다
COMPOSE_MAX = 800

#: 누출을 잡는 **구절**. 위 `COMPOSE_SYS` 예시에서 따왔다.
#
# ⚠️ **낱말 하나로 막으면 안 된다.** `fox` 나 `apple` 을 막으면 「눈 속의 여우」를
#    진짜로 그리려는 사람이 막힌다. 그래서 짧고 흔한 예시("A red apple.")는
#    아예 넣지 않고, **네 낱말 이상의 구절**만 본다 — 우연히 일치할 일이 없다.
#
# 그래도 거짓 양성은 남는다. 「창가의 나무 의자」를 그리려는 사람은 막힌다.
# 그 편을 택한 이유: 막히면 화면이 「알아듣지 못했어요」를 띄우고 다시 쓰면
# 되지만, 안 막으면 **말하지도 않은 장면**이 그려지고 왜 그런지 알 길이 없다.
#
# `alley at sunset` 은 고치기 전의 예시다. 지워도 되지만, 남겨두면 이 회귀가
# 다시 일어났을 때 바로 걸린다.
EXAMPLE_PHRASES = (
    "wooden chair by a window",
    "harbor at dawn",
    "alley at sunset",
)


def verify_compose(out: dict, prev_prompt: str) -> Tuple[str, List[str]]:
    """모델 출력을 코드로 거른다.

    **실패해도 예외를 내지 않는다.** 대화 한 턴이 통째로 죽는 것보다,
    이전 프롬프트로 한 장 더 그리는 편이 사용자에게 낫다. 첫 턴이라
    이전 프롬프트마저 없으면 빈 문자열이 나가고 화면이 그때 막는다.

    돌려주는 것은 (프롬프트, 버린 이유) 다 — 조용히 버리면 품질이 나빠져도 모른다.
    """
    notes: List[str] = []
    p = (out or {}).get("prompt")

    if not isinstance(p, str) or not p.strip():
        notes.append("prompt 가 비었다 -> 이전 프롬프트 유지")
        return prev_prompt, notes

    p = " ".join(p.split())

    # 한국어가 남으면 SDXL 이 그대로 토큰으로 먹고 그림이 망가진다
    if HANGUL.search(p):
        notes.append("영어가 아니다 -> 이전 프롬프트 유지")
        return prev_prompt, notes

    # 예시 누출. **프롬프트만 고치고 끝내지 않는다** — 모델을 바꾸면 또 샌다.
    #
    # 7B 는 짧은 지시를 받으면 시스템 프롬프트에서 마지막으로 본 완성 문장을
    # 베끼고 거기에 지시만 끼워 넣는다. 「빨간 사과」가
    # "A brightly lit photograph of a woman walking in an alley at sunset with a
    # red apple." 로 나왔다 (2026-09-23 실측). 사용자가 말하지도 않은 장면이
    # 그림의 대부분을 차지하는데, 화면에는 그럴듯한 영어로 보여서 알아채기 어렵다.
    if prev_prompt.strip() == "":
        leaked = [w for w in EXAMPLE_PHRASES if w in p.lower()]
        if leaked:
            notes.append("예시가 새어 들어갔다(%s) -> 버렸다" % ", ".join(leaked))
            return "", notes

    if len(p) > COMPOSE_MAX:
        notes.append("%d자를 넘겼다 -> 잘랐다" % COMPOSE_MAX)
        p = p[:COMPOSE_MAX].rstrip()

    return p, notes


async def compose(instruction_ko: str, prev_prompt: str = "",
                  prev_facts: Optional[dict] = None) -> Tuple[str, List[str], dict]:
    """지시를 이전 프롬프트에 녹여 새 프롬프트 하나를 만든다.

    `prev_facts` 는 **직전 그림에서 읽어낸 사실**이다 (밝기·대상·구도).
    지금은 화면이 늘 `None` 을 보낸다 — VLM 판독은 다음 단계다. 필드를 미리
    열어두면 켤 때 ML·BE·FE 계약을 다시 안 건드린다.

    ⚠️ **compose 는 `qwen2.5` 로 둔다.** VLM(`qwen2.5vl`)이 겸할 수 있지만 2초쯤
       느리다. 4스텝짜리 「빠른 모드」는 생성이 2초라, 그러면 글자 옮기는 시간이
       그림 그리는 시간보다 길어진다.
    """
    prev_prompt = (prev_prompt or "").strip()

    lines = []
    if prev_prompt:
        lines.append("이전 프롬프트: %s" % prev_prompt)
    if prev_facts:
        # 모델이 쓴 문장이 아니라 **구조화된 값**만 넣는다. 지어낸 말이 섞이면
        # 프롬프트가 오염되는데, 문장으로 받으면 무엇이 지어낸 것인지 못 가른다
        lines.append("직전 그림에서 읽은 것: %s" % json.dumps(prev_facts, ensure_ascii=False))
    lines.append("지시: %s" % instruction_ko.strip())

    out, meter = await ollama_json(COMPOSE_SYS, "\n".join(lines))
    prompt, notes = verify_compose(out, prev_prompt)
    return prompt, notes, meter
