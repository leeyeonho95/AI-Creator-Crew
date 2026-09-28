# 대화형 AI 스튜디오 — 연동 명세

작성 기준일: 2026-09-22 · 브랜치 `feat/AI/Studio_Chat`

스튜디오를 **말로 지시하고 그림을 받는** 흐름으로 바꾼다.
[AI 가이드](coaching-api.md)와 같은 화면에 있지만 **성격이 정반대다.**

| | AI 가이드 | AI 스튜디오 (이 문서) |
|---|---|---|
| AI 가 하는 일 | 빠진 것을 **되묻는다** | **이미지만** 낸다. 말을 걸지 않는다 |
| 응답 | 질문 + 선택지 | 프롬프트 한 줄 |
| 언제 | 생성 전 | 생성 중 |

화면 모양은 목업으로 따로 공유했다. 레포에는 커밋하지 않았으니 필요하면 요청해 달라.

---

## 1. 다른 파트가 할 일

| 파트 | 할 일 | 분량 |
|---|---|---|
| **BE** ★ | 프록시 **1개** — `/api/coach/compose` | 한 줄 |
| **FE** | `features/imagechat/` + `StudioCreatePage` 의 캔버스 자리 교체 | 반나절 |
| **인프라** | (2단계에만) Ollama `keep_alive`, GPU 경합 확인 | — |

ML 은 끝났다 — `POST /coach/compose` 가 `05_ML/coaching/router.py` 에 있다.

### BE — 이것만 추가하면 된다

`CoachController` 에 지금 6개가 있다. 7번째이고 **나머지와 완전히 같은 모양**이다.

```java
@PostMapping("/compose")
public ApiResponse<JsonNode> compose(@RequestBody(required = false) JsonNode body) {
    return ApiResponse.of(client.post("/coach/compose", body, true));
}
```

- `true` 는 `X-Internal-Key` 를 붙이라는 뜻이다. **LLM 을 타므로 필요하다**
- 타임아웃은 `COACH_LLM_READ_TIMEOUT`(60초) 쪽이다. `parse`·`classify` 와 같은 성격이다
- 몸통을 **가공하지 않는다.** `{data:…}` 로 감싸기만 한다

> ⚠️ 지금 배포에서는 **503 이 정상이다.** `ml` 컨테이너에 Ollama 가 없다
> (`06_Infra/NEXT-ACTIONS.md` P1-3). 가이드의 LLM 엔드포인트 셋과 같은 처지고
> 같이 풀린다. 화면은 그 메시지만 실패로 표시하고 대화는 살아 있다.

---

## 2. `POST /coach/compose`

한국어 지시를 영어 프롬프트로 옮기되, **이전 프롬프트에 녹인다.**

```jsonc
// 요청
{ "instruction_ko": "좀 더 밝게",
  "prev_prompt": "A photograph of a woman walking in an alley at sunset.",
  "prev_facts": null }

// 응답
{ "prompt": "A brightly lit photograph of a woman walking in an alley at sunset.",
  "notes": [],
  "meter": { "total_ms": 1840.2, "load_ms": 0.1, "eval_ms": 1620.4 } }
```

| 키 | | |
|---|---|---|
| `instruction_ko` | **필수** | 사용자가 한국어로 쓴 지시 |
| `prev_prompt` | 기본 `""` | 직전 턴의 영어 프롬프트. **첫 턴이면 비운다** → 순수 번역 |
| `prev_facts` | 기본 `null` | 직전 그림을 VLM 이 읽은 사실. **1단계에서는 늘 `null`** (§4) |

### 덧붙이지 않고 녹인다

이게 이 엔드포인트의 존재 이유다.

```
✗  A photograph of a woman at sunset, brighter.
✓  A brightly lit photograph of a woman walking in an alley at sunset.
```

뒤에 이으면 모델이 앞뒤를 따로 읽어 「brighter」 가 어디에 걸리는지 모른다.

### 서버는 대화를 기억하지 않는다

**이력을 보내지 않는다.** `prev_prompt` 한 줄이면 된다 — 매 턴 녹여 왔으므로
지금까지 말한 것이 이미 다 들어 있다.

```
턴1  노을 지는 골목을 걷는 여자
     → A photograph of a woman walking in an alley at sunset.
턴2  좀 더 밝게
     → A brightly lit photograph of a woman walking in an alley at sunset.
턴3  고양이도 한 마리
     → A brightly lit photograph of a woman walking in an alley at sunset, with a cat.
```

턴3 에 턴1 의 「노을」이 살아 있다. **누적 프롬프트가 곧 대화 기억이다.**

### 실패해도 502 가 아니다

| 무슨 일 | 응답 |
|---|---|
| 모델이 한국어를 뱉음 | **200** · `prompt` 는 이전 프롬프트 그대로, `notes` 에 이유 |
| 모델이 빈 값을 줌 | **200** · 위와 같다 |
| 800자를 넘김 | **200** · 잘라서 준다 |
| **Ollama 에 못 닿음** | **502** |

대화 한 턴이 통째로 죽는 것보다 이전 프롬프트로 한 장 더 그리는 편이 낫다 —
사용자는 앞에서 쌓은 맥락을 잃지 않는다. 서버가 없는 것은 그와 다른 문제라 502 다.

> `notes` 를 **버리지 말고 로그에 남겨 달라.** 조용히 물러서면 품질이 나빠져도 모른다.

---

## 3. FE 가 붙이는 자리

```
사용자 지시
   │
   ├─▶ POST /api/coach/compose     prev_prompt + instruction_ko
   │      └─ prompt
   │
   └─▶ POST /api/studio/generate   prompt + modelId + aspect + resolution + seed
          └─ workId + mediumUrl
```

생성은 **기존 `useGenerate` 를 그대로 쓴다.** 지갑·홀드·소각 흐름을 손대지 않는다.

### 화면이 들고 있어야 하는 것

서버가 무상태라 대화는 화면 몫이다.

```ts
interface Turn {
  id: string
  instruction: string                 // 사용자가 쓴 한국어
  prompt: string | null               // compose 결과
  status: 'composing' | 'drawing' | 'done' | 'failed'
  image?: { workId: string; url: string }
  error?: string
}
```

### 시드를 이어 쓴다

같은 대화 안에서는 **첫 성공 결과의 `seed` 를 물려준다.** 안 그러면 「좀 더 밝게」가
전혀 다른 그림을 내놓아 대화가 성립하지 않는다.

화면에는 「시드」라고 쓰지 않는다. 칩 두 개로 가른다.

| 칩 | 하는 일 |
|---|---|
| **이어서 고치기** (기본) | `prev_prompt` 를 싣고 시드를 물려준다 |
| **새로 그리기** | `prev_prompt` 를 비우고 시드를 새로 뽑는다 |

### 지켜야 할 것 셋

기존 코드에 이유가 적혀 있는 것들이다.

1. **그리는 중에는 입력을 잠근다.** `useGenerate` 는 한 번에 한 작업만 든다 —
   두 번 부르면 뒤엣것이 앞엣것을 덮는다
2. **보낼 때마다 `gen.reset()` 을 먼저 부른다.** 안 하면 실패 뒤에 영영 멈춘다
   (`phase === 'failed'` 라 러너 effect 가 안 돈다)
3. **실패한 턴만 실패로 표시한다.** 대화를 통째로 비우지 않는다

---

## 4. 2단계 — VLM 판독 (아직 아님)

`prev_facts` 가 왜 지금부터 요청에 있는지에 대한 설명이다. **지금은 늘 `null` 을 보낸다.**

나중에 켜면 이렇게 된다.

```
그림이 나온다 ──▶ (뒤에서) qwen2.5vl 판독 ──▶ {"brightness":"dark","subjects":["woman"]}
                                                        │
                        다음 턴의 prev_facts ────────────┘
```

「좀 더 밝게」가 왔는데 프롬프트에 이미 `bright` 가 있고 판독이 여전히 `dark` 면
더 세게 쓴다. 지금은 그걸 모르니 같은 단어를 한 번 더 붙이고 만다.

**필드를 미리 열어둔 덕에 그때 ML·BE·FE 계약을 다시 안 건드린다.**

판독은 **후행형**이다 — 그림이 나오자마자 뒤에서 읽어둔다. 사용자가 다음 지시를
타이핑하는 동안 끝나므로 대기가 0 이다. AI 가이드의 주제 되묻기가 쓰는 것과 같은 수법이다.

### 왜 compose 는 VLM 으로 안 하나

`qwen2.5vl` 하나로 통일하면 구조는 깔끔하지만 **빠른 모드가 죽을 수 있다.**

```
SDXL + Lightning   4스텝  ≈ 2초
qwen2.5            0.7~1.0초   ← 실측 (2026-09-22, 노트북)
qwen2.5vl          3~7초       ← 문서 추정. 아직 안 재봤다
```

`qwen2.5vl` 도 재보고 2초 안쪽이면 합친다.

### 실측 (2026-09-22 · 노트북 Ollama)

```
첫 호출                    8.9초   ← 모델 로드가 여기 다 들어 있다
그 뒤 턴                   0.7~1.0초
```

**`keep_alive` 를 길게 잡아야 하는 이유가 이 8.9초다.** Ollama 가 모델을
내리면 다음 첫 호출이 이만큼 걸린다. 응답 `meter.load_ms` 에 그게 찍힌다.

실제로 녹는 것도 확인했다.

```
좀 더 밝게        -> A brightly lit photograph of a woman walking in an alley at sunset.
고양이도 한 마리   -> ... at sunset, with a cat beside her.
수채화 느낌으로    -> A watercolor-style photograph of a cat sleeping on a windowsill.
```

뒤에 덧붙지 않고 `A` 다음에 끼어든다. 이 엔드포인트의 존재 이유가 그것이다.

> 실측에서 지침 하나를 고쳤다. 「고화질로」를 버리라고 적어뒀는데 모델이
> `high-quality` 를 넣었고, **모델이 맞았다.** 가이드가 그 말을 버리는 건
> 되묻기 대상이 아니라서지, 스튜디오에서는 사용자가 직접 요구한 것이다.

---

## 5. 쓰는 모델

**새로 올릴 모델이 없다.** 전부 GPU 에 이미 있다.

| 모델 | 크기 | 어디에 |
|---|---|---|
| `qwen2.5:7b` | 4.68GB | **compose** · AI 가이드 |
| `qwen2.5vl:7b` | 5.97GB | 태깅 · (2단계) 그림 판독 |
| SDXL base | ~7GB | **고품질** · 25스텝 · 3 T |
| SDXL + Lightning | +1.7GB | **빠른 모드** · 4스텝 고정 · 1 T |

> ⚠️ **화면에 뜨는 모델 이름을 맞춰야 한다.** 목(`mocks/fixtures.ts`)이
> `SDXL Turbo · 10 T` 를 내주는데 레지스트리에 없는 모델이다. 실제는
> **빠른 모드**와 **고품질** 둘뿐이다 (`05_ML/generation/registry.py`).

---

## 6. 테스트

Windows PowerShell 에서 실제로 돌려본 명령이다. **ML 은 Python 3.11 이어야 한다**
(레포 기준이 `python:3.11-slim`, 3.12 에서는 `_pydantic_core` 적재에 실패한다).

```powershell
cd 05_ML
py -3.11 -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
python -m pytest tests/test_compose.py -q     # 14 passed
```

LLM 을 안 탄다 — `verify_compose` 는 순수 함수이고 엔드포인트는 모델을 대체한다.
CI 에서 그대로 돌아간다.

Ollama 가 있으면 실제로도 볼 수 있다.

```powershell
$env:ALLOW_CORS="1"
python -m uvicorn app:app --port 8000 --reload

# 다른 터미널
curl.exe -s -X POST http://127.0.0.1:8000/coach/compose `
  -H "Content-Type: application/json" `
  --data "{\"instruction_ko\":\"좀 더 밝게\",\"prev_prompt\":\"A photograph of a woman at sunset.\"}"
```

프론트에서 BE 를 건너뛰고 보려면 `01_Frontend/.env.local` 에
`VITE_COACH_BASE=http://127.0.0.1:8000/coach` 를 넣는다.
