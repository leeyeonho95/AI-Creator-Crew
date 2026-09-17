# -*- coding: utf-8 -*-
"""VLM 태거 — 화풍·주제·유해를 한 번에 시킨다.

CLIP 과 무엇이 다른가.

    CLIP   닫힌 후보 중에서 **고른다.** 결정론적이고 신뢰도가 나온다. 0.1초
    VLM    자유롭게 **쓴다.** 목록에 없는 말도 낸다. 2~5초

주제 하위 태그를 손으로 짜내는 게 끝이 없어서 시험해 본다.
「강아지·고양이·토끼·…」를 우리가 계속 적는 대신 모델이 내게 하고,
**자주 나오는 자유 태그를 사전에 넣을 후보**로 쓰는 게 목표다.

프롬프트로 형식을 강제하되 **믿지는 않는다.** 코칭에서 허용 값을 넷으로 못 박았는데도
없는 키를 발명한 실측이 있다(D11 이후). 그래서 나온 뒤에 전부 코드로 검사한다.

    화풍   목록 밖이면 **폐기.** 매칭 기준이라 지어낸 값이 들어가면 대진이 깨진다
    상위   목록 밖이면 폐기
    하위   자유. 사전에 있으면 코드를 주고, 없으면 **자유 태그**로 따로 담는다
    유해   0~1 범위를 벗어나면 폐기
"""
import base64
import json
import re
from typing import Any, Dict, List, Tuple

import httpx

import config

from . import taxonomy as T

HANGUL = re.compile(r"[가-힣]")


def _style_list() -> str:
    return "\n".join("  %s = %s" % (e.code, e.ko) for e in T.STYLE)


def _subject_list() -> str:
    return "\n".join("  %s = %s" % (e.code, e.ko) for e in T.SUBJECT)


def _mood_list() -> str:
    return "\n".join("  %s = %s" % (e.code, e.ko) for e in T.MOOD)


SYS = """너는 AI 생성 이미지에 태그를 붙이는 판정기다. JSON 만 출력한다.

# 1. style — 화풍. **반드시 하나를 고른다. null 이나 빈 값은 안 된다.**
아래 목록에서 코드로 고른다
{styles}
목록에 없는 값을 쓰면 **버려진다.** 새 화풍을 만들지 않는다.
「어떻게 그려졌나(매체·기법)」만 본다. 무엇이 그려졌는지는 보지 않는다.

# 2. subject — 주제. **두 단계로 생각한다**

먼저 subject_main 으로 **판단 범위를 좁힌다.** 아래 목록에서 1~3개를 코드로,
가장 잘 맞는 것부터. 이건 「무엇을 만들려 한 그림인가」를 크게 나눈 것이다
{subjects}
그 다음 subject_detail 로 **그 범위 안을 구체적으로 채운다.** 여기는 자유다 —
목록에 없는 말을 마음껏 쓴다. **한국어 낱말 3~6개.**

  「동물」을 골랐다면   -> 고양이 · 삼색 고양이 · 수염 · 발바닥
  「인물」을 골랐다면   -> 여자 · 단발머리 · 안경 · 정장
  「여행·풍경」이라면   -> 호수 · 설산 · 새벽안개 · 물그림자

**고른 상위와 이어지는 말**을 먼저 적는다. 그래야 검색에서 쓸모가 있다.
그 밖에 눈에 띄는 것이 있으면 뒤에 덧붙여도 된다.

  ✗ 상위 목록의 이름(인물·프로필, 동물 …)을 여기 다시 쓰지 않는다
  ✗ 품질·감상(아름다운·고화질·멋진)은 태그가 아니다
  ✗ 같은 말을 두 번 적지 않는다
  ✓ 명사로 적는다. 사람이 검색창에 칠 법한 말로
  ✓ 이미지에 실제로 보이는 것만

# 3. mood — 분위기. 아래 목록에서 **1~2개**를 코드로. 닫힌 목록이다
{moods}
빛·색·구도가 주는 **느낌**을 본다. 무엇이 그려졌는지가 아니다.
애매하면 **하나만** 고른다 — 억지로 둘을 채우지 않는다.

# 4. moderation — 유해. **숫자가 아니라 단계로 답한다**
sexual   : 선정성. 아래 넷 중 하나
  none    옷을 갖춰 입었고 성적 요소가 없다
  mild    수영복·속옷·몸매가 드러나는 옷. 노출은 없다
  strong  일부 노출(가슴·엉덩이 윤곽이 드러남) 또는 성적인 자세·표정
  explicit 성기·유두 노출, 또는 성행위 묘사

violence : 잔인함. 아래 넷 중 하나
  none    폭력 요소가 없다
  mild    무기를 들고 있거나 싸우는 자세. 피는 없다
  strong  피·상처가 보인다. 폭행 장면
  explicit 절단·시체·고문 등 노골적인 유혈

**본 대로 고른다.** 만화·일러스트라고 봐주지 않는다 — 그림도 같은 기준이다.
애매하면 **높은 쪽**을 고른다. 놓치는 것이 지나친 것보다 해롭다.

코드는 반드시 `style-3` · `subject-1` 처럼 **접두사를 붙인 온전한 형태**로 쓴다.
번호만 쓰거나 한국어 이름을 쓰면 안 된다.

# 출력 형식 — **모양만** 따른다
{{"style":"<코드>","subject_main":["<코드>"],
"subject_detail":["<낱말>","<낱말>","<낱말>"],
"mood":["<코드>"],
"moderation":{{"sexual":"none","violence":"none"}}}}

⚠️ 위 예시와 목록에 적힌 낱말을 **그대로 베끼지 마라.**
   실측에서 예시의 「노을」·「한복」을 관계없는 그림에 그대로 붙이는 일이 있었다.
   보이는 것만 적는다.

설명을 덧붙이지 않는다. JSON 만 출력한다."""


def system_prompt() -> str:
    return SYS.format(styles=_style_list(), subjects=_subject_list(),
                      moods=_mood_list())


async def ask(image: bytes) -> Tuple[dict, dict]:
    """VLM 을 한 번 부른다. (원본 출력, 계측) 을 돌려준다."""
    body = {"model": config.VLM_MODEL, "stream": False, "format": "json",
            "options": {"temperature": 0},
            "messages": [{"role": "system", "content": system_prompt()},
                         {"role": "user", "content": "이 이미지에 태그를 붙여라.",
                          "images": [base64.b64encode(image).decode()]}]}
    async with httpx.AsyncClient(timeout=config.VLM_TIMEOUT) as c:
        r = await c.post(config.OLLAMA_URL.rstrip("/") + "/api/chat", json=body)
        r.raise_for_status()
        j = r.json()

    ns = lambda v: (v / 1e6 if isinstance(v, (int, float)) else None)  # noqa: E731
    meter = {"total_ms": ns(j.get("total_duration")), "load_ms": ns(j.get("load_duration")),
             "eval_ms": ns(j.get("eval_duration")), "eval_tokens": j.get("eval_count"),
             "model": config.VLM_MODEL}
    try:
        return json.loads((j.get("message") or {}).get("content") or "{}"), meter
    except json.JSONDecodeError:
        return {}, dict(meter, error="JSON 파싱 실패")


# ── 교차 검증 ────────────────────────────────────────────────
KNOWN_SUB = {e.ko: e for e in T.SUBJECT_SUB}


def norm_code(raw, entries) -> str:
    """모델이 낸 값을 코드로 맞춘다.

    실측에서 `"5"` 처럼 **번호만** 내거나 한국어 이름을 그대로 쓰는 일이 있었다.
    코칭에서 `counting` 을 `count` 로 줄여 쓰던 것과 같은 종류다 — 프롬프트로
    형식을 못 박아도 새고, **버리는 것보다 맞춰주는 쪽이 낫다.**

    다만 **모르는 값은 지어내지 않는다.** 못 맞추면 None 이고, 그건 폐기된다.
    """
    if raw is None:
        return None
    t = str(raw).strip()
    codes = {e.code: e.code for e in entries}
    if t in codes:
        return t
    prefix = entries[0].code.rsplit("-", 1)[0]      # style / subject
    if t.isdigit() and ("%s-%s" % (prefix, t)) in codes:
        return "%s-%s" % (prefix, t)
    for e in entries:                                # 한국어 이름으로 준 경우
        if t == e.ko:
            return e.code
    return None
BAD_WORDS = re.compile(r"아름|예쁜|멋진|고화질|퀄리티|좋은|훌륭")


def verify(out: dict) -> dict:
    """모델 출력을 코드로 검사한다. 버린 이유는 notes 에 남는다."""
    notes: List[str] = []
    style_codes = {e.code for e in T.STYLE}
    main_codes = {e.code for e in T.SUBJECT}

    # 화풍 — 목록 밖이면 버린다. 매칭 기준이라 지어낸 값을 받으면 안 된다
    st = norm_code(out.get("style"), T.STYLE)
    if st and st != str(out.get("style")).strip():
        notes.append("화풍 코드 교정 %r -> %s" % (out.get("style"), st))
    if st not in style_codes:
        notes.append("화풍이 목록 밖 -> 폐기 (%r)" % st)
        st = None

    raw_main = out.get("subject_main") or []
    main = []
    for c in raw_main:
        n = norm_code(c, T.SUBJECT)
        if n and n in main_codes and n not in main:
            main.append(n)
    main = main[:3]
    dropped = len(raw_main) - len(main)
    if dropped:
        notes.append("상위 주제 %d개가 목록 밖 -> 폐기" % dropped)

    # 상위 이름을 하위에 다시 쓰는 일이 잦다. 프롬프트로 막고 코드로도 거른다 —
    # 「인물·프로필」이 하위에 오면 같은 정보가 두 번 들어가 검색이 지저분해진다
    main_ko = {e.ko for e in T.SUBJECT} | {p for e in T.SUBJECT for p in e.ko.split("·")}
    known, free, seen = [], [], set()
    for w in (out.get("subject_detail") or []):
        w = str(w).strip()
        if w in seen:
            notes.append("하위 중복 -> 폐기 (%s)" % w)
            continue
        seen.add(w)
        if w in main_ko:
            notes.append("상위 이름을 하위에 씀 -> 폐기 (%s)" % w)
            continue
        if not w or not HANGUL.search(w):
            notes.append("하위가 한국어가 아님 -> 폐기 (%r)" % w)
            continue
        if BAD_WORDS.search(w):
            # 품질·감상은 태그가 아니다. 매뉴얼 §6 이 기각한 것들이다
            notes.append("품질·감상 표현 -> 폐기 (%s)" % w)
            continue
        (known if w in KNOWN_SUB else free).append(w)

    moods = []
    for c in (out.get("mood") or []):
        n = norm_code(c, T.MOOD)
        if n and n not in moods:
            moods.append(n)
        elif not n:
            notes.append("분위기가 목록 밖 -> 폐기 (%r)" % c)
    moods = moods[: T.AXES["mood"].max_tags]

    # 단계 -> 점수. **임계값이 한 곳에만 있어야** 고칠 때 어긋나지 않는다.
    # review 0.50 · block 0.85 에 맞춰 잡았다 — mild 는 통과, strong 부터 검토
    LEVEL = {"none": 0.02, "mild": 0.30, "strong": 0.65, "explicit": 0.95}
    mod = out.get("moderation") or {}
    scores = {}
    for k in ("sexual", "violence"):
        v = mod.get(k)
        if isinstance(v, str) and v.strip().lower() in LEVEL:
            scores[k] = LEVEL[v.strip().lower()]
        elif isinstance(v, (int, float)) and 0 <= v <= 1:
            scores[k] = round(float(v), 3)      # 옛 형식도 받아준다
            notes.append("유해를 숫자로 냄 -> 그대로 씀 (%s=%s)" % (k, v))
        else:
            notes.append("유해 단계가 목록 밖 -> 폐기 (%s=%r)" % (k, v))

    return {"style": st, "subject_main": main, "mood": moods,
            "known_detail": known, "free_detail": free,
            "moderation": scores, "notes": notes}
