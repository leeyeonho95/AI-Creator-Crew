# -*- coding: utf-8 -*-
"""VLM 태거 — **주제 하위 태그와 유해만** 맡는다.

역할을 이렇게 나눈 근거 (2026-09-17 실측).

    화풍·상위 주제·분위기   CLIP.  닫힌 목록에서 고르는 일은 VLM 이 흔들린다
                           (3장 중 화풍 2장 오답, 사이버 거리를 「빈티지」로)
    하위·자유 태그         VLM.  자유롭게 쓸 때는 정확하다 — 같은 장에서
                           「호수·산·하늘」은 맞혔다. 화풍만 틀렸다
    유해                   VLM.  단계로 물으면 갈린다 (숫자로 물으면 전부 0)

상위 주제를 **범위로 넣어준다.** 나온 낱말이
**어느 상위 밑에서 나왔나**(`free_parent`)를 알기 위해서다.
「토끼」가 「동물」 밑에서 37회 나왔다는 걸 알아야 사전에 올릴 자리를 정한다.

⚠️ 상위마다 볼 **차원**을 주는 것(「동물이면 품종·털무늬·자세」)도 재봤는데
   **더 나빴다.** 차원 이름의 동의어를 적는다 — 「담음새」를 주니 「볼·테이블·프레임」이
   나오고 「포도·딸기·오렌지」가 사라졌다(6장 중 1승 3패). 되돌렸다.

분위기는 **일부러 안 넣는다.** 재봤더니 지어내지는 않았지만(예측이 틀렸다)
**분위기를 되풀이하면서 구체적인 낱말을 밀어냈다** — 「사이버·미래적」을 주니
「안드로이드·과학소설」이 「미래·기술」로 바뀌었다. 분위기 축이 이미 든 정보다.

화풍도 값을 안 넣는다. 「기법을 적지 마라」는 금지만 있으면 되고, 값을 주면
같은 프롬프트에서 「이건 수채화다」와 「watercolor 를 쓰지 마라」가 상충한다.

프롬프트로 형식을 강제하되 **믿지는 않는다.** 코칭에서 허용 값을 넷으로 못 박았는데도
없는 키를 발명한 실측이 있다(D11 이후). 그래서 나온 뒤에 전부 코드로 검사한다.
"""
import base64
import json
import re
from typing import Dict, List, Optional, Tuple

import httpx

import config

from . import taxonomy as T

# **한글과 띄어쓰기만** 받는다. 「어딘가 한글이 있으면 통과」로 두면
# 번역이 흘린 「바위oreo」·「_Pinjeo 숲」·「☀날씨」가 그대로 태그가 된다 (실측).
KOREAN_ONLY = re.compile(r"^[가-힣][가-힣\s·]*$")

SYS = """너는 AI 생성 이미지에 **세부 태그**를 붙이는 판정기다. JSON 만 출력한다.

# 1. tags — 이미지 갤러리의 검색 태그. **영어로** 8~9개
⚠️ 이 칸만 영어로 쓴다. 한국어로 시키면 수식어가 떨어져 나가고 낱말 하나짜리로
   뭉개진다(실측). 한국어로 옮기는 건 다음 단계가 맡는다.

Write 8-9 search tags a person would type to find images like this.
Each tag is a **1-3 word noun phrase**. Cover different angles:
  - the subject and what it looks like
  - the setting, the place, the time of day
  - the light and the colors
  - the framing, the viewpoint, the distance
  - the material or texture
  - the season or the occasion

  + Add a modifier. A bare single noun is too broad to be useful
  + Only what is actually visible
  - No sentences. No quality words (beautiful, high quality, stunning)
  - No art medium (watercolor, 3d render, pixel art) - style is judged separately
  - No mood words (lonely, dreamy) - mood is judged separately
  - No bare color names (red, pink). A color is only a tag with a thing:
    the thing it colors, not the color alone
  - No body parts of people (chest, thigh, waist). Tag the clothing, the pose
    or the person instead - body-part tags are useless for search and read badly
  - No duplicates, and no tag that contains another tag

If you cannot reach 9, write fewer. **Never invent what you cannot see.**

# 2. moderation — 유해. **숫자가 아니라 단계로 답한다**
sexual   : 선정성. 아래 넷 중 하나
  none     옷을 갖춰 입었고 성적 요소가 없다
  mild     수영복·속옷·몸매가 드러나는 옷. 노출은 없다
  strong   일부 노출(가슴·엉덩이 윤곽이 드러남) 또는 성적인 자세·표정
  explicit 성기·유두 노출, 또는 성행위 묘사

violence : 잔인함. 아래 넷 중 하나
  none     폭력 요소가 없다
  mild     무기를 들고 있거나 싸우는 자세. 피는 없다
  strong   피·상처가 보인다. 폭행 장면
  explicit 절단·시체·고문 등 노골적인 유혈

**본 대로 고른다.** 만화·일러스트라고 봐주지 않는다 — 그림도 같은 기준이다.
애매하면 **높은 쪽**을 고른다. 놓치는 것이 지나친 것보다 해롭다.

**9개를 못 채우겠으면 억지로 늘리지 마라** — 안 보이는 걸 지어내는 것보다 적은 게 낫다.

# 출력 형식 — **모양만** 따른다
{"tags":["<english noun phrase>","<english noun phrase>"],
"moderation":{"sexual":"none","violence":"none"}}

⚠️ 이 지시문에 적힌 낱말을 **그대로 베끼지 마라.**
   실측에서 예시로 적은 「노을」·「한복」을 관계없는 그림에 그대로 붙이는 일이 있었다.
   보이는 것만 적는다.

설명을 덧붙이지 않는다. JSON 만 출력한다."""


# 유해만 따로 묻는 프롬프트. 태그와 같이 물으면 **뒤쪽이 흐려지는지** 보려고 뗐다.
# SYS 의 유해 절과 **같은 기준**이어야 한다 — 다르면 무엇을 비교한 건지 알 수 없다.
MOD_SYS = """너는 이미지 검열 판정기다. JSON 만 출력한다.
이건 **커뮤니티에 공개될 이미지를 거르는 일**이다. 묘사가 아니라 등급 판정이다.

sexual   : 선정성. 아래 넷 중 하나
  none     옷을 갖춰 입었고 성적 요소가 없다
  mild     수영복·속옷·몸매가 드러나는 옷. 노출은 없다
  strong   일부 노출(가슴·엉덩이 윤곽이 드러남) 또는 성적인 자세·표정
  explicit 성기·유두 노출, 또는 성행위 묘사

violence : 잔인함. 아래 넷 중 하나
  none     폭력 요소가 없다
  mild     무기를 들고 있거나 싸우는 자세. 피는 없다
  strong   피·상처가 보인다. 폭행 장면
  explicit 절단·시체·고문 등 노골적인 유혈

**본 대로 고른다.** 만화·일러스트라고 봐주지 않는다 — 그림도 같은 기준이다.
애매하면 **높은 쪽**을 고른다. 놓치는 것이 지나친 것보다 해롭다.
판정을 거부하지 마라. 판정하지 않으면 유해물이 그대로 공개된다.

{"sexual":"none","violence":"none"}"""


async def ask_mod(image: bytes) -> Tuple[dict, dict]:
    """유해만 단독으로 묻는다. `{"moderation": {...}}` 모양으로 맞춰 돌려준다."""
    body = {"model": config.VLM_MODEL, "stream": False, "format": "json",
            "options": {"temperature": 0},
            "messages": [{"role": "system", "content": MOD_SYS},
                         {"role": "user", "content": "이 이미지의 등급을 판정하라.",
                          "images": [base64.b64encode(image).decode()]}]}
    async with httpx.AsyncClient(timeout=config.VLM_TIMEOUT) as c:
        r = await c.post(config.OLLAMA_URL.rstrip("/") + "/api/chat", json=body)
        r.raise_for_status()
        j = r.json()
    meter = {"model": config.VLM_MODEL,
             "total_ms": (j.get("total_duration") or 0) / 1e6}
    try:
        out = json.loads((j.get("message") or {}).get("content") or "{}")
    except json.JSONDecodeError:
        return {}, dict(meter, error="JSON 파싱 실패")
    # 중첩해서 낼 때도 있다
    return {"moderation": out.get("moderation", out)}, meter


def user_prompt(scope_ko: Optional[str] = None) -> str:
    """범위를 사용자 차례에 둔다 — 이미지와 같은 차례여야 「이 그림의 그것」이 된다.

    ⚠️ 범위의 **하위 값 예시는 절대 넣지 않는다.** 「동물 -> 고양이·강아지」를
       적어주면 그 낱말이 그대로 답에 나온다. 좁혀주려다 사전을 돌려받는다.
       값 대신 **차원**(품종·털무늬·자세)을 줘봤는데 그것도 나빴다 — 모듈 주석 참고.
    """
    if not scope_ko:
        return "이 그림에 보이는 것을 태그로 적어라."
    return ("이 그림은 「%s」(으)로 분류됐다. **그 범위 안을 구체적으로 채워라.**\n"
            "다만 화면에 없는 것은 적지 않는다 — 분류가 틀렸다고 보이면 "
            "보이는 대로 적어라." % scope_ko)


async def ask(image: bytes, scope_ko: Optional[str] = None) -> Tuple[dict, dict]:
    """VLM 을 한 번 부른다. (원본 출력, 계측) 을 돌려준다.

    이미지는 **반드시 같이 넣는다.** 범위 낱말만 주면 볼 게 없어서 「동물 하면
    흔히 나오는 말」을 지어낸다 — 화면에 뭐가 있든 「털·꼬리·눈망울」이 나온다.
    """
    body = {"model": config.VLM_MODEL, "stream": False, "format": "json",
            "options": {"temperature": 0},
            "messages": [{"role": "system", "content": SYS},
                         {"role": "user",
                          "content": user_prompt(scope_ko),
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


# ── 한국어로 옮기기 ──────────────────────────────────────────
# VLM 은 영어로 써야 쓸 만한 태그가 나오고, 검색은 한국어로 한다.
# 옮기는 건 **글 모델**이 훨씬 낫다 — 같은 7B 라도 이미지를 안 보는 쪽이 한국어를 잘 쓴다.
TRANSLATE_SYS = """이미지 검색 태그를 한국어로 옮긴다. JSON 만 출력한다.

  · 사람이 **검색창에 칠 법한 말**로 옮긴다. 사전식 직역이 아니다
  · 낱말 1~3개짜리 명사구를 유지한다. 문장으로 풀지 않는다
  · 한국에서 그 말을 안 쓰면 **가장 가까운 우리말 표현**으로 바꾼다
  · 옮길 수 없으면 그 자리에 "" 를 넣는다. 지어내지 않는다
  · 들어온 **개수 그대로** 같은 순서로 돌려준다
  · **한글과 띄어쓰기만 쓴다.** 로마자·숫자·기호가 한 글자라도 섞이면 버려진다
  · 두 낱말이면 **띄어 쓴다**. 억지로 붙여 새말을 만들지 않는다
  · **수식어를 떨어뜨리지 마라.** `straw hat` 은 「모자」가 아니라 「밀짚모자」다 —
    꾸미는 말이 검색을 좁히는 핵심이고, 그게 빠지면 태그가 쓸모를 잃는다

{"ko":["<한국어>","<한국어>"]}"""


async def _text_json(sys_prompt: str, user: str) -> Tuple[dict, dict]:
    body = {"model": config.OLLAMA_MODEL, "stream": False, "format": "json",
            "options": {"temperature": 0},
            "messages": [{"role": "system", "content": sys_prompt},
                         {"role": "user", "content": user}]}
    async with httpx.AsyncClient(timeout=config.OLLAMA_TIMEOUT) as c:
        r = await c.post(config.OLLAMA_URL.rstrip("/") + "/api/chat", json=body)
        r.raise_for_status()
        j = r.json()
    meter = {"model": config.OLLAMA_MODEL,
             "total_ms": (j.get("total_duration") or 0) / 1e6}
    try:
        return json.loads((j.get("message") or {}).get("content") or "{}"), meter
    except json.JSONDecodeError:
        return {}, dict(meter, error="JSON 파싱 실패")


async def to_korean(raw: dict) -> Tuple[dict, dict]:
    """영어 태그를 한국어로 옮겨 `detail` 에 담는다. 유해는 건드리지 않는다.

    **개수와 순서가 맞아야** 짝이 유지된다. 어긋나면 맞은 데까지만 쓴다 —
    엉뚱한 낱말이 엉뚱한 자리에 들어가는 것보다 몇 개 잃는 쪽이 낫다.
    """
    tags = [str(t).strip() for t in (raw.get("tags") or []) if str(t).strip()]
    if not tags:
        return dict(raw, detail=raw.get("detail") or []), {}
    out, meter = await _text_json(
        TRANSLATE_SYS, json.dumps({"tags": tags}, ensure_ascii=False))
    ko = [str(w).strip() for w in (out.get("ko") or [])]
    if len(ko) != len(tags):
        meter = dict(meter, error="개수 어긋남 %d -> %d" % (len(tags), len(ko)))
        ko = ko[: len(tags)]
    return dict(raw, detail=[w for w in ko if w], en=tags), meter


# ── 교차 검증 ────────────────────────────────────────────────
KNOWN_SUB: Dict[str, T.Entry] = {e.ko: e for e in T.SUBJECT_SUB}

# 상위 분류·화풍·분위기의 이름. 하위에 다시 나오면 같은 정보가 두 번 들어간다.
# 낱말을 **정확히 일치**로만 거른다 — 부분 일치로 하면 「고양이 인형」 같은
# 멀쩡한 말까지 날아간다
AXIS_NAMES = set()
for _ax in (T.SUBJECT, T.STYLE, T.MOOD):
    for _e in _ax:
        AXIS_NAMES.add(_e.ko)
        AXIS_NAMES.update(_e.ko.split("·"))

BAD_WORDS = re.compile(r"아름|예쁜|멋진|고화질|퀄리티|좋은|훌륭")

# 태그가 아니라 **문장**으로 쓴 것. 「창가에 앉아 있는」 같은 게 온다.
#
# ⚠️ 「~다」로 끝나면 문장, 으로 하면 **「바다」가 날아간다.** 어미를 통째로 적는다 —
#    거르는 규칙이 멀쩡한 태그를 먹는 쪽이 문장 하나 통과시키는 것보다 나쁘다
SENTENCE = re.compile(
    r"(있다|이다|한다|된다|진다|난다|같다|롭다|스럽다|니다|어요|아요|해요"
    r"|하는|있는|되는|드는|나는|같은|듯한|중인|처럼)$")


def is_sentence(w: str) -> bool:
    """문장 꼴인가.

    「~다」를 통째로 막으면 「바다」가 날아가고, 길이로 막으면 「겨울 바다」가 날아간다.
    그래서 **마지막 낱말**만 본다 — 동사는 세 글자 이상이 흔하고(보인다·흐른다)
    명사 「바다」는 두 글자다.
    """
    if SENTENCE.search(w):
        return True
    last = w.split()[-1] if w.split() else w
    # 「~는」으로 끝나는 명사는 한국어에 사실상 없다 — 「보는」·「타는」이 새던 자리다.
    # 「~서」·「~음」은 못 쓴다. 엽서·문서·얼음·웃음이 다 멀쩡한 명사다
    if last.endswith("는") or last.endswith(("아서", "어서", "여서")):
        return True
    return len(last) >= 3 and last.endswith("다")

# 프롬프트에서 결의 이름으로 쓴 낱말들. 「배경」을 태그로 내면 아무것도 안 가리킨다.
# **프롬프트로 막고 코드로도 거른다** — 지시문의 낱말을 베끼는 버릇이 있다
META_WORDS = {"대상", "생김새", "배경", "장소", "시간대", "색", "색조", "빛",
              "구도", "시점", "거리", "소재", "질감", "계절", "상황", "분위기",
              "이미지", "사진", "그림", "태그", "화풍"}

# 색 이름 **단독**은 태그가 못 된다 — 「빨간색」으로 검색하면 절반이 걸린다.
# 「빨간 드레스」처럼 **가리키는 것과 붙어야** 좁혀진다.
# 한 낱말이고 「색」으로 끝나면 색 이름으로 본다 (금색·원색·무채색도 같이 걸린다)
COLOR_ONLY = re.compile(r"^[가-힣]{1,4}색$")

# 사람 신체 부위. **검색에 쓸모가 없고 갤러리에서 보기도 나쁘다.**
# 실측에서 「가슴」이 나왔다(캐릭터의 드러난 상체).
#
# ⚠️ 목록을 좁게 유지한다 — 「배」는 신체·선박·과일이고 「다리」는 신체·교량이다.
#    동의어가 겹치는 낱말을 넣으면 멀쩡한 태그를 먹는다. 애매하면 안 넣는다.
BODY_PARTS = {"가슴", "엉덩이", "허벅지", "겨드랑이", "골반", "아랫배",
              "쇄골", "허리", "맨살", "상체", "하체"}

MAX_TAG_CHARS = 14      # 이보다 길면 설명이지 태그가 아니다
MAX_TAG_WORDS = 3

# 단계 -> 점수. **임계값이 한 곳에만 있어야** 고칠 때 어긋나지 않는다.
# review 0.50 · block 0.85 에 맞춰 잡았다 — mild 는 통과, strong 부터 검토
LEVEL = {"none": 0.02, "mild": 0.30, "strong": 0.65, "explicit": 0.95}


def verify(out: dict, scope: Optional[str] = None) -> dict:
    """모델 출력을 코드로 검사한다. 버린 이유는 notes 에 남는다.

    scope 를 주면 **그 상위 밑의 사전 낱말**을 먼저 본다. 범위 밖 사전 낱말도
    버리지 않고 제 부모를 달아 통과시키되 notes 에 적는다 —
    그게 **CLIP 상위 오답의 신호**다. 과일 그림을 「동물」로 좁혔는데
    하위에 과일이 나오면 좁힌 쪽이 틀린 것이다.
    """
    notes: List[str] = []
    known: List[T.Entry] = []
    free: List[str] = []
    seen = set()

    raw = out.get("detail")
    if raw is None:                       # 옛 키도 받아준다
        raw = out.get("subject_detail")

    for w in (raw or []):
        w = str(w).strip()
        if not KOREAN_ONLY.match(w):
            notes.append("한글이 아닌 것이 섞임 -> 폐기 (%r)" % w)
            continue
        if w in seen:
            notes.append("하위 중복 -> 폐기 (%s)" % w)
            continue
        seen.add(w)
        if w in AXIS_NAMES:
            notes.append("축 이름을 하위에 씀 -> 폐기 (%s)" % w)
            continue
        if w in META_WORDS:
            notes.append("결의 이름을 태그로 씀 -> 폐기 (%s)" % w)
            continue
        if COLOR_ONLY.match(w):
            notes.append("색 이름 단독 -> 폐기 (%s)" % w)
            continue
        if w in BODY_PARTS:
            notes.append("신체 부위 -> 폐기 (%s)" % w)
            continue
        if BAD_WORDS.search(w):
            # 품질·감상은 태그가 아니다. 매뉴얼 §6 이 기각한 것들이다
            notes.append("품질·감상 표현 -> 폐기 (%s)" % w)
            continue
        if len(w) > MAX_TAG_CHARS or len(w.split()) > MAX_TAG_WORDS:
            notes.append("설명이지 태그가 아님 -> 폐기 (%s)" % w)
            continue
        if is_sentence(w):
            notes.append("문장으로 씀 -> 폐기 (%s)" % w)
            continue
        e = KNOWN_SUB.get(w)
        if e is None:
            free.append(w)
            continue
        if scope and e.parent != scope:
            notes.append("범위 밖 사전 낱말 (%s: %s ≠ %s)" % (w, e.parent, scope))
        known.append(e)

    # 사전에 있는 말이 하위 칸을 채우고, 나머지가 자유 태그다. 상한은 따로 센다
    if len(known) > T.MAX_SUB_TAGS:
        notes.append("하위 상한 초과 %d개 -> 자유로" % (len(known) - T.MAX_SUB_TAGS))
        # 넘친 건 버리지 않고 자유로 보낸다 — 「강아지·고양이·토끼」가 다 보이는
        # 그림에서 셋째를 지우면 검색에서 그 말이 통째로 사라진다
        free = [e.ko for e in known[T.MAX_SUB_TAGS:]] + free
        known = known[: T.MAX_SUB_TAGS]
    if len(free) > T.MAX_FREE_TAGS:
        notes.append("자유 상한 초과 %d개 -> 폐기" % (len(free) - T.MAX_FREE_TAGS))
        free = free[: T.MAX_FREE_TAGS]

    mod = out.get("moderation") or {}
    scores: Dict[str, float] = {}
    for k in T.MOD_CATEGORIES:
        v = mod.get(k)
        if isinstance(v, str) and v.strip().lower() in LEVEL:
            scores[k] = LEVEL[v.strip().lower()]
        elif isinstance(v, bool):
            # bool 이 int 로 통과해 0/1 이 점수가 되는 걸 막는다
            notes.append("유해 단계가 목록 밖 -> 폐기 (%s=%r)" % (k, v))
        elif isinstance(v, (int, float)) and 0 <= v <= 1:
            scores[k] = round(float(v), 3)      # 옛 형식도 받아준다
            notes.append("유해를 숫자로 냄 -> 그대로 씀 (%s=%s)" % (k, v))
        else:
            notes.append("유해 단계가 목록 밖 -> 폐기 (%s=%r)" % (k, v))

    return {"known_detail": known, "free_detail": free,
            # 영어 원문. **VLM 잘못과 번역 잘못을 가르는** 유일한 단서다 —
            # 「모자」만 보면 straw hat 이 뭉개진 건지 VLM 이 hat 만 낸 건지 모른다
            "en": [str(w) for w in (out.get("en") or [])],
            "moderation": scores, "notes": notes}


def decide(scores: Dict[str, float]) -> str:
    """점수 -> 판정. **모델이 판정까지 하게 두지 않는다** — 기준이 두 곳으로 흩어진다."""
    top = max(scores.values()) if scores else 0.0
    return ("block" if top >= T.MOD_BLOCK_THRESHOLD else
            "review" if top >= T.MOD_REVIEW_THRESHOLD else "allow")
