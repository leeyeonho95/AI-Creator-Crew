# AI 가이드 — BE 프록시 연동 명세

작성 기준일: 2026-09-21 · 대상 브랜치: `feat/AI/Coaching_Tune`

프론트의 **AI 가이드**가 사는 데 필요한 것은 **프록시 6개**뿐이다. 저장할 것도,
가공할 것도 없다. 받아서 넘기고 받아서 돌려주면 끝이다.

정본은 `05_ML/coaching/router.py` 다. 이 문서와 어긋나면 코드가 먼저다.
태깅 연동은 [tagging-api.md](tagging-api.md) 를 따른다 — **인증 방식이 같다.**

---

## 1. 무엇을 만드나

```
브라우저 ──▶ BE  /api/coach/*  ──▶ ML  http://<AI서버>:8000/coach/*
        ◀──     (응답 그대로)   ◀──
```

### 프록시가 필요한 이유

| | |
|---|---|
| **키 노출** ★ | 세 엔드포인트에 `X-Internal-Key` 가 필요하다. **브라우저에 두면 devtools 에서 그냥 보인다** |
| CORS | 배포에서 ML 의 `ALLOW_CORS` 를 켜둘 수는 없다 |
| 망 | AI 서버 8000 포트가 외부에 안 열려 있다 (§5 참고) |
| 인증 | LLM 을 태우는 호출이라 로그인 사용자만 쓰게 하려면 BE 가 막아야 한다 |

### 하지 말아야 할 것 셋

- **저장하지 않는다.** 서버가 무상태다. 세션을 화면이 들고 있다가 매 요청에 통째로
  보낸다. BE 에 테이블이 필요 없다
- **응답을 가공하지 않는다.** 키 이름 하나만 바꿔도 화면 타입이 깨진다.
  실제로 그렇게 한 번 터졌다 — 주제를 `en` 으로 보냈는데 서버는 `value_en` 을 읽고 있었다
- **`/coach/dictionary` 는 안 넘겨도 된다.** 프로토타입 전용이라 화면이 안 쓴다

---

## 2. 엔드포인트 6개

| FE 가 부르는 것 | ML 로 | 메서드 | `X-Internal-Key` |
|---|---|---|---|
| `/api/coach/taxonomy?category=` | `/coach/taxonomy` | GET | — |
| `/api/coach/parse` | `/coach/parse` | POST | **필요** |
| `/api/coach/classify` | `/coach/classify` | POST | **필요** |
| `/api/coach/subject-count` | `/coach/subject-count` | POST | **필요** |
| `/api/coach/subject-ask` | `/coach/subject-ask` | POST | **필요** |
| `/api/coach/assemble` | `/coach/assemble` | POST | — |

인증이 절반만 걸린 이유 — `taxonomy` 와 `assemble` 은 **LLM 을 안 탄다.**
사전을 읽거나 문자열을 잇는 일이라 비용이 없다.

키가 틀리면 ML 이 `401` 을 준다. ML 의 `INTERNAL_KEY` 가 빈 값이면 인증이 꺼진다
(`05_ML/config.py`). 태깅과 같은 방식이다.

---

## 3. 요청·응답

### 3-1. `GET /coach/taxonomy?category=person`

카테고리에서 **물을 기준과 선택지**를 준다. 카테고리를 빼면 전부 온다.

```jsonc
{
  "categories": { "person": "인물", "animal": "동물", "object": "사물",
                  "landscape": "풍경", "architecture": "건축" },
  "axis_ko": { "style": "화풍", "lighting": "조명", "...": "..." },
  "order": ["style", "lighting", "environment", "..."],
  "axes": [
    { "name": "style", "ko": "화풍",
      "question": "어떤 그림체로 만들까요?",
      "question_vague": "화풍을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요",
      "why": "사진인지 그림인지에 따라 나머지 선택의 뜻이 달라집니다",
      "priority": 0,
      "group": 1,
      "options": [
        { "ko": "사진", "term": "photograph",
          "clause": "A photograph", "verified": true }
      ] }
  ],
  "known_hard": { "hands": { "ko": "손 · 손가락", "hints": ["손가락"], "msg": "..." } },
  "vague_ko": ["고화질로", "분위기 있게"]
}
```

> ⚠️ `categories` 는 **배열이 아니라 맵**이다. 화면이 처음에 `string[]` 로 잘못
> 적어뒀다가 고쳤다.

**카테고리마다 기준이 다르다.** 표정·의상은 인물에만, 날씨·계절은 풍경에만,
자세는 인물·동물에만 온다. 선택지도 갈린다 — 자세의 「기대선」은 사람에만,
「웅크린」은 동물에만.

```
animal    (10) style, lighting, environment, composition_angle, material,
               pose, composition_shot, count, mood, time_of_day
landscape ( 9) style, lighting, environment, composition_angle,
               composition_shot, mood, time_of_day, weather, season
```

`question_vague` 와 `group` 은 **화면이 그대로 쓴다.**

| 키 | 쓰임 |
|---|---|
| `question_vague` | 막연한 답(`level: 1`)에 되비추는 문구. `{value}` 자리에 사용자가 한 말이 들어간다. **지금은 잠자고 있다** — §3-2 참고 |
| `group` | **1 장면 · 2 구도 · 3 분위기.** 한 턴에 무엇을 같이 물을지를 정한다 |

둘 다 안 내보내던 동안 화면이 문구를 지어 쓰고 `priority` 순으로 턴을 잘랐다.
그러면 한 턴에 자세(장면)와 앵글(구도)이 섞인다.

### 3-2. `POST /coach/parse`

첫 입력을 분석한다. **카테고리 판정과 주제 번역**이 핵심이다.

```jsonc
// 요청
{ "text": "비 온 뒤 골목을 걷는 여자" }

// 응답
{
  "category": "person",
  "axes": {
    "style":   { "level": 0, "value_ko": null },
    "lighting":{ "level": 0, "value_ko": null },
    "subject": { "level": 2, "value_ko": "비 온 뒤 골목을 걷는 여자",
                 "value_en": "a woman walking in an alley after the rain",
                 "subject_count": 1 }
  },
  "notes": [],
  "meters": [ { "total_ms": 0, "load_ms": 0, "prompt_eval_ms": 0, "eval_ms": 0 } ]
}
```

**모든 기준이 다 온다.** 채워진 것만 오는 게 아니라 `level: 0` 으로 전부 온다.

| `level` | 뜻 | 화면 동작 |
|---|---|---|
| 0 | 언급 없음 | 묻는다 |
| 1 | 막연함 | **이제 안 나온다** (아래) |
| 2 | 구체적 | 안 묻는다 |

> ⚠️ **`parse` 는 `level: 1` 을 내지 않는다.** 「분위기 있는 여자」의 「분위기 있는」을
> 되물어 봐야 **고를 답이 없다** — 분위기 선택지는 색감 계열뿐이다. 그래서 막연한 말은
> 되묻지 않고 **주제 영어에 녹여 넣는다**: `a woman with a moody atmosphere`.
> 「고화질로」처럼 그림에 영향이 없는 말은 조용히 버린다.
>
> 타입과 `question_vague` 문구는 **남겨 뒀다.** 판정을 되돌릴 때 화면을 안 고쳐도 되고,
> 지우면 되돌릴 길이 사라진다.

### 3-3. `POST /coach/classify`

답변 한 줄을 **네 갈래**로 가른다.

```jsonc
// 요청
{ "text": "노을빛으로", "asked_axis": "lighting", "allow_askback": true }

// 응답
{ "hard_limit": null, "axis": "lighting",
  "entry": { "ko": "노을빛", "term": "golden hour",
             "clause": "bathed in golden hour light", "verified": true },
  "extra": "", "direction": true, "askback": null,
  "original": "노을빛으로", "notes": [] }
```

| 갈래 | 차 있는 것 | 뜻 |
|---|---|---|
| A | `hard_limit` | 프롬프트로 못 고치는 것(손·글자). **되묻지 않고 알린다** |
| B | `entry` | 사전에 있는 표현 → 「검증됨」 |
| C | `extra` | 사전 밖이지만 방향은 있다 → 영어로 옮겨 살린다 |
| D | `askback` | 막연하다 → 선택지를 주고 다시 묻는다 |

### 3-4. `POST /coach/subject-ask`

**주인공을 되묻는다.** 「고양이」라고만 써도 주제는 확정으로 치고 조명·배경을
아홉 개나 물었는데, 정작 품종·색·나이가 그림을 제일 크게 바꾼다.

```jsonc
// 요청
{ "value_ko": "고양이", "category": "animal" }

// 응답
{ "needed": true, "question": "어떤 고양이인가요?",
  "options": [ { "ko": "샴",   "en": "a siamese cat" },
               { "ko": "턱시도", "en": "a tuxedo cat" },
               { "ko": "검은 고양이", "en": "a black cat" } ] }

// 이미 구체적이면
{ "needed": false, "question": "", "options": [] }
```

> ⚠️ **`en` 은 조각이 아니라 완성된 주제다** — 「샴」이 아니라 `a siamese cat`.
> 화면이 첫 턴을 띄운 뒤 **뒤에서** 이걸 부르는 구조라(대기 0), 고른 뒤에
> 합치려고 서버를 또 부르면 그 이점이 사라진다.

축과 달리 사전을 못 만든다 — 주제마다 물어볼 게 다르다. 서버가 그때그때 만들고
**3개 미만이면 통째로 버린다.** 둘 중에 고르라는 건 고르라는 게 아니다.

### 3-5. `POST /coach/subject-count`

주어를 개수에 맞춰 다시 옮긴다. 복수형이 불규칙해서(person/people) 코드로는 틀린다.

```jsonc
{ "value_ko": "산책하는 강아지", "count_ko": "셋" }   →   { "en": "three dogs on a walk" }
```

### 3-6. `POST /coach/assemble`

**LLM 을 안 부른다.** 순수 문자열 조립이라 빠르다.

```jsonc
// 요청 — 지금까지 고른 것을 통째로
{ "axes": {
    "subject":  { "value_en": "a woman", "value_ko": "여자" },
    "style":    { "entry": { "ko": "사진", "term": "photograph",
                             "clause": "A photograph", "verified": true } },
    "lighting": { "extra": "in soft morning light" },
    "pose":     { "skipped": true }
  },
  "prompt_style": "narrative" }

// 응답
{ "prompt": "A photograph of a woman, in soft morning light.",
  "parts": { "lighting": { "term": "", "clause": "in soft morning light", "extra": "..." } },
  "style": { "ko": "사진", "term": "photograph", "...": "..." },
  "unslotted": [] }
```

> ⚠️ **키 이름이 계약이다.** 주제만 `value_en`·`value_ko` 이고 나머지는
> `entry`·`extra`·`skipped` 다. 주제는 번역된 영어를 문장 머리에 그대로 쓰기 때문이다.

---

## 4. 타임아웃

엔드포인트마다 성격이 다르다. **하나로 묶으면 안 된다.**

| | LLM | 권고 |
|---|---|---|
| `taxonomy` · `assemble` | 안 탄다 | 짧게 (5초) |
| `parse` · `classify` · `subject-count` | **탄다** | 길게 — 실측 후 확정 |

실측이 아직이다. ML 서버를 띄우고 아래로 재서 채운다.

```powershell
# 05_ML 을 띄운 상태에서
curl.exe -s -o NUL -w "%{time_total}s`n" -X POST http://127.0.0.1:8000/coach/parse `
  -H "Content-Type: application/json" --data "{\"text\":\"잠자는 고양이\"}"
```

응답의 `meters` 에 Ollama 의 `load_ms`·`prompt_eval_ms`·`eval_ms` 가 들어 있어
어디가 느린지도 바로 나온다.

---

## 5. 아직 막혀 있는 것

**AI 서버가 EC2 에서 안 닿는다.** 실측으로 확인됐다
(`kca/작업로그/2026-09-16-태깅API-스펙.md`).

```
[노트북]  curl http://<GPU서버>:7860/health  →  200 · 37ms
[EC2]     같은 명령                          →  Connection timed out
```

**방화벽 해제가 전제다.** 프록시를 만들어도 이게 안 열리면 배포에서는 못 부른다.
태깅과 같은 문제라 한 번에 풀어야 한다.

---

## 6. 프론트는 준비돼 있다

프록시가 붙으면 **화면 코드는 한 줄도 안 바뀐다.**

```
test        목  — 망을 타면 CI 에서 죽는다
배포 빌드    /api/coach  (이 프록시)
개발        기본은 목. VITE_COACH_BASE 를 주면 05_ML 직통
```

**토글은 기본 꺼짐이다.** 프록시가 붙기 전까지 가이드를 켜면
「AI 서버에 닿지 못했어요」 말풍선이 뜬다 — 화면은 안 깨진다.
