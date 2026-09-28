# GPU 서버 큐 연동 계약서

**작성:** 2026-09-21 · **대상:** EC2 Backend 개발자
**관련:** [`NEXT-ACTIONS.md`](./NEXT-ACTIONS.md) · [`PERF-QUEUE-BOTTLENECK.md`](./PERF-QUEUE-BOTTLENECK.md)

> 이 문서의 JSON 은 전부 **실제로 주고받은 응답을 복사한 것**이다. 예시가 아니다.
> GPU 서버는 **이미지 생성 + 코칭 전담**이다. CLIP 태깅은 2026-09-21 EC2 로 이관했다.

---

## 0. 한 장 요약

```
BE ──[gpu_queue]──> 워커 ──HTTP──> AI 서버(FastAPI) ──> SD 서버 / Ollama
                      │
BE <──[gpu_result_queue]── 결과 JSON
```

- 브로커: EC2 RabbitMQ · vhost `/` · 큐 `gpu_queue`(요청) / `gpu_result_queue`(결과), 둘 다 `durable`
- **큐는 BE 가 소유한다.** 워커는 `passive` 로 확인만 한다 — 인자를 바꿔 재선언하면 워커가 붙지 못한다
- 이미지 실물은 큐에 싣지 않는다. **MinIO 경유**(브로커 메모리 보호)
- 실패해도 **재시도하지 않는다.** 결과로 알린다 — 다시 돌릴지는 BE 가 정한다

---

## 1. 메시지 봉투

### 요청 → `gpu_queue`

```json
{ "job_id": "<BE 가 정하는 id>", "type": "image.generate", "payload": { } }
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `job_id` | ○ | 없으면 AMQP `correlation_id` 를 쓴다. 저장 경로·멱등성의 기준 |
| `type` | ○ | 아래 표에 있는 것만. 없는 이름이면 `UNSUPPORTED_TYPE` |
| `payload` | ○ | 타입별 본문 |
| `deadline_at` | – | ISO8601. 지난 작업은 **GPU 를 쓰지 않고 버린다** (`EXPIRED`) |

AMQP 속성 `reply_to` 를 주면 결과가 **그 큐로** 간다(없으면 `gpu_result_queue`).

### 결과 → `gpu_result_queue`

```json
{
  "job_id": "<요청의 job_id>",
  "type": "image.generate",
  "status": "success",
  "result": { },
  "error_code": null,
  "message": null,
  "elapsed_ms": 3482
}
```

`status` 는 `success` | `error`. **실패해도 같은 형태로 온다** — `result: null`, `error_code`/`message` 가 채워진다.

### `error_code` 전체

| 코드 | 뜻 | BE 대응 |
|---|---|---|
| `UNSUPPORTED_TYPE` | 표에 없는 `type` | 오타. 재시도 무의미 |
| `BAD_REQUEST` | payload 가 규칙 위반 (`object_key` 등) | 고쳐서 재발행 |
| `EXPIRED` | `deadline_at` 이 지남 | 정상 폐기 |
| `TIMEOUT` | AI 서버 응답 초과 (`WORKER_TIMEOUT=95s`) | 재시도 가능 |
| `SD_UNAVAILABLE` / `SD_ERROR` | 생성 서버 문제 | 잠시 후 재시도 |
| `STORAGE_FAILED` | MinIO 실패 | 그림은 GPU 로컬에 보관됨. 재시도 가능 |
| `INTERNAL` | 그 외 | 로그 확인 필요 |

---

## 2. 작업 타입

| `type` | 용도 | 실측 |
|---|---|---|
| `image.generate` | 프롬프트 → 그림 → MinIO | **2.0 ~ 9.4초** |
| `coach.parse` | 한국어 한 줄 → 기준 추출 | 0.7초 |
| `coach.classify` | 답변 → 기준 확정 / 되묻기 | 0.3초 |
| `coach.subject_count` | 주제+개수 → 영어 | 0.2초 |
| `coach.assemble` | 기준 모음 → 영어 프롬프트 | 0.01초 (LLM 미사용) |
| `meta.models` · `meta.vocabulary` · `meta.taxonomy` · `meta.dictionary` | 사전 | 0.01 ~ 0.03초 |
| `ops.health` | 생존 확인 | 0.03초 |
| ~~`image.analyze`~~ | ~~태깅~~ | **EC2 로 이관됨** |

> `meta.*` 는 **BE 가 받아서 캐시한다.** 매 요청마다 큐를 타면 안 된다.

---

## 3. 스튜디오 흐름 — 실제로 돌린 전 체인

사용자 입력 「**노을 지는 바닷가에 서 있는 소녀를 수채화로 그려줘**」 → **총 4.0초**

### ① `coach.parse` — 무엇을 말했는지 뽑는다

```json
요청  {"text": "노을 지는 바닷가에 서 있는 소녀를 수채화로 그려줘"}
```
```json
응답(감지된 축만)
{"lighting":    {"level": 2, "value_ko": null},
 "environment": {"level": 2, "value_ko": null},
 "subject":     {"level": 2, "value_ko": "노을 지는 바닷가에 서 있는 소녀",
                 "value_en": "a girl standing by the seaside at sunset",
                 "subject_count": 1}}
```
- `level` 0 = 안 나옴, 높을수록 구체적. **`level > 0` 인 축만 추려서** 되묻기 대상을 정한다
- **`subject` 는 여기서 이미 `value_en` 이 나온다.** 따로 번역할 필요 없다
- 그 외 키: `category` · `notes` · `meters`

### ② `coach.classify` — 되묻고 답을 확정한다

```json
요청  {"text": "수채화", "asked_axis": "style", "allow_askback": true}
```
```json
응답(확정됨)
{"axis": "style",
 "entry": {"ko": "수채화", "term": "watercolor painting", "clause": "A watercolor painting"},
 "extra": "", "direction": true, "askback": null, "notes": [], "hard_limit": null}
```

**사용자가 애매하게 답하면** `entry` 가 `null` 이고 `askback` 이 온다 — FE 가 이걸 그대로 띄우면 된다:

```json
요청  {"text": "음 잘 모르겠어요", "asked_axis": "mood", "allow_askback": true}
```
```json
응답
{"axis": "mood", "entry": null, "direction": false,
 "askback": {"label": "색 · 분위기", "question": "어떤 분위기로 표현할까요?",
             "options": [{"ko":"차분한","en":"muted"}, {"ko":"쨍하고 선명한","en":"vibrant"},
                         {"ko":"무겁고 음울한","en":"moody"}, {"ko":"흑백","en":"black and white"},
                         {"ko":"향수 어린","en":"nostalgic"}],
             "source": "dict"}}
```

> **판정 규칙: `entry` 가 있으면 확정, `null` 이고 `askback` 이 있으면 되물어라.**

### ③ `coach.assemble` — 영어 프롬프트를 만든다 ★ 여기가 제일 틀리기 쉽다

```json
요청
{"axes": {
   "style":       {"entry": {"ko":"수채화","term":"watercolor painting","clause":"A watercolor painting"}},
   "subject":     {"value_ko": "소녀", "value_en": "a girl"},
   "time_of_day": {"entry": {"ko":"노을","term":"golden hour","clause":"bathed in golden hour light"}},
   "environment": {"entry": {"ko":"바닷가","term":"rocky coastline","clause":"Along a rocky coastline"}}
 },
 "prompt_style": "narrative"}
```
```json
응답
{"prompt": "A watercolor painting of a girl. Along a rocky coastline, bathed in golden hour light.",
 "parts": { }, "style": { }, "unslotted": []}
```

> ⚠️ **축마다 읽는 키가 다르다.** 여기서 실수하면 조용히 이상한 프롬프트가 나온다.
>
> | 축 | 읽는 키 | 없으면 |
> |---|---|---|
> | `subject` | **`value_en`** | `<value_ko>` 로 남는다 — 꺾쇠가 보이면 번역이 빠진 것 |
> | 그 외 전부 | **`entry`** (+선택 `extra`) | 문장에서 빠진다 |
>
> `{"skipped": true}` 를 넣으면 그 축을 건너뛴다.
> `unslotted` 가 비어 있지 않으면 **문장에 반영 안 된 기준**이 있다는 뜻이니 로그로 남길 것.
> `prompt_style` 은 `narrative`(문장) | `keyword`(쉼표 나열).
> 이 단계는 **LLM 을 안 쓴다.** 순수 함수라 늘 같은 답이고 인증도 필요 없다.

### ④ `image.generate` — 그린다

```json
payload
{"prompt": "A watercolor painting of a girl.",
 "model_id": "sdxl-lightning-4", "aspect": "16:9", "resolution": 1536,
 "seed": 21, "object_key": "works/9/doccap.png"}
```
```json
result
{"job_id": "doccap",
 "images": [{"object_key": "works/9/doccap.png", "width": 2016, "height": 1152,
             "url": "", "b64": "", "local_path": "", "bytes": 2942945, "seed": 21}],
 "model": "ByteDance/SDXL-Lightning", "model_id": "sdxl-lightning-4",
 "stored": true, "elapsed_ms": 3482, "mock": false, "warning": "",
 "applied": {"steps": 4, "cfg_scale": 0.0, "width": 1344, "height": 768},
 "overridden": {},
 "warnings": ["sdxl-lightning-4 는 steps=4 · cfg_scale=0.0 고정 모델입니다. 요청값을 무시했습니다."]}
```

---

## 4. `image.generate` 세부

### 모델

`GET /models`(= `meta.models`) 로 받아 캐시한다. **`isActive: true` 인 것만 FE 에 노출할 것** —
가중치가 실제로 올라간 모델만 true 다.

| `model_id` | 이름 | 고정값 | 1024 생성 | 성격 |
|---|---|---|---|---|
| `sdxl-base` | SDXL 1.0 | – (steps 20~40, cfg 3~12) | **9.4초** | 수채화 질감·번짐·여백이 산다 |
| `sdxl-lightning-4` | 빠른 생성 (4스텝) | `steps=4` · `cfg_scale=0` **강제** | **2.0초** | 디테일·채도 높음. 디지털 일러스트에 가깝다 |

`price_token` 이 3 vs 1 로 갈려 있다. **둘은 빠른/느린이 아니라 서로 다른 그림이다.**
Lightning 에 `steps` 를 보내도 무시되고 `warnings` 로 알려준다 (조용히 안 고친다).

### 크기 — `applied` 와 `images[].width` 는 다르다 ★

```
aspect + resolution  →  latent 크기로 그린 뒤  →  목표 크기로 늘린다
16:9 / 1536          →  1344 x 768 로 그림      →  2016 x 1152 로 저장
```

| 필드 | 뜻 |
|---|---|
| `applied.width/height` | **그릴 때 쓴 크기** (1344×768) |
| `images[].width/height` | **실제로 저장된 크기** (2016×1152) ← **FE 는 이걸 쓴다** |

SDXL 은 1024² 근방에서 학습돼 그보다 크게 **그리면** 인물이 둘로 갈라진다.
그래서 크게 그리지 않고 **크게 키운다**. 업스케일은 단순 리샘플이라 없던 디테일은 안 생긴다.

`aspect` = `1:1` `4:5` `3:2` `16:9` `9:16` · `resolution` = `1024` `1536`
(`4:5`·`16:9` 는 픽셀 예산 때문에 정확한 비가 아니다. 오차 ≤2.8%, `images[].width/height` 로 그리면 안 깨진다)

### `object_key` 규칙

- **`works/` 로 시작해야 한다.** 아니면 `BAD_REQUEST`. `..` 도 막힌다
- 안 주면 `ai/generated/<job_id>/0.png` 에 저장된다
- **같은 `job_id` 재배달 시 같은 키를 덮어써 멱등하다**

### `url` 은 **항상 빈 문자열이다** — 설계다

GPU 는 URL 을 만들지 않는다. `object_key` 만 준다. 이유가 둘이다 (커밋 `b07fbc4`):

1. **서명에 host 가 들어간다.** GPU 는 MinIO 를 터널(`127.0.0.1:9010`)로 본다.
   그 주소로 서명하면 받는 쪽에서 안 열린다. 열리지 않는 주소를 주느니 키만 주는 편이 낫다.
2. **presigned URL 은 접근 권한 그 자체다.** 결과 메시지는 큐에 남고 로그에도 찍힌다.
   거기 실을 값이 아니다.

**URL 은 화면 수명을 아는 Spring 이 만든다** — `StudioPresignedImageUrlAdapter`.
BE 는 `object_key` 만 읽는다 (`GpuJobResult`). nginx 가 `/aicc-artworks-dev/` 를
dev MinIO 로 넘기도록 이미 열어 뒀으므로, 브라우저는 Spring 이 준 URL 로 직접 받는다.

---

## 5. 타이밍 — BE 가 잡아야 할 값

### `elapsed_ms` 와 사용자 체감은 다르다 ★

| | 뜻 | 상한 |
|---|---|---|
| `elapsed_ms` (결과에 실림) | **워커가 집어 든 뒤** 걸린 시간 | `PREFETCH(3) × 건당` ≈ **28초**(base) · **5.7초**(Lightning) |
| 사용자 체감 | **발행부터 결과 도착까지** — 큐 대기 포함 | **상한 없음. 동시 인원에 비례** |

**화면 타임아웃은 체감 기준으로 잡아야 한다.** `elapsed_ms` 만 보면 짧게 잡게 된다.

### 동시 N명일 때 마지막 사람의 대기 (2026-09-22 실측)

| 동시 N | Lightning | base |
|---|---|---|
| 1 | 2.2초 | 9.5초 |
| 3 | 5.8초 | 27.7초 |
| 5 | 9.5초 | **46.3초** |
| 10 | 19.1초 | 약 93초 |

건당 처리율은 **Lightning 1.9초 · base 9.3초**로 일정하다(완벽히 선형).
**먼저 누른 사람은 언제나 빠르다** — 첫 건은 항상 2.1초 / 9.5초다.

### 타임아웃별 수용 인원

| 타임아웃 | Lightning | base |
|---|---|---|
| 30초 | 약 15명 | **약 3명** |
| 60초 | 약 31명 | 약 6명 |
| 90초 | 약 47명 | 약 9명 |

> 서버 쪽 상한은 `GEN_TIMEOUT=90s` · `WORKER_TIMEOUT=95s` 다.
> 이걸 넘는 작업은 `TIMEOUT` 으로 실패한다.

### 단계별 소요 (동시 1건 기준)

| 작업 | 소요 |
|---|---|
| 코칭 한 단계 | 0.2 ~ 0.7초 |
| 생성 Lightning / base | 2.0초 / 9.4초 |
| 생성 + 업스케일(1536) | 3.5초 |
| 한국어 입력 → 최종 이미지 전 체인 | **4.0초** |

**코칭·경량 작업은 생성 뒤에 줄 서지 않는다** — `PREFETCH=3` 으로 레인이 분리돼 있다.

## 6. 주의 — 자주 틀리는 것

1. **큐를 다른 인자로 재선언하지 말 것.** `406 PRECONDITION_FAILED` 가 나고 워커 재접속 루프가 영원히 돈다
2. **`assemble` 의 `subject` 는 `value_en`**, 나머지는 `entry`. 꺾쇠(`<소녀>`)가 보이면 번역이 빠진 것이다
3. **`applied.width` 를 FE 에 쓰지 말 것.** 저장된 크기는 `images[].width` 다
4. **실패도 결과로 온다.** `status: "error"` 를 안 보고 `result` 만 읽으면 `null` 에 걸린다
5. **자격증명을 바꾸면 GPU 쪽 워커를 재시작해야 한다.** 프로세스는 `.env` 를 기동 시점에 한 번만 읽는다
   (2026-09-21 실제로 15분 중단)

---

## 7. 연결 확인

BE 컨슈머를 붙이기 전에 `gpu_result_queue` 에 **검증용 메시지가 남아 있을 수 있다.**
모르는 `job_id` 를 받아도 죽지 않는지 확인하거나, EC2 에서 비우고 시작한다:

```bash
sudo rabbitmqctl purge_queue gpu_result_queue
```

GPU 쪽이 살아 있는지는 `ops.health` 를 큐로 던져 보면 된다 (30ms 왕복).
