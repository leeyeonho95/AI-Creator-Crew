# 큐 연동 계약 — BE 용

GPU 서버(교육망)와 EC2 는 **EC2 → GPU 방향이 막혀 있다**(`Connection timed out` 실측).
그래서 BE 가 AI 서버를 HTTP 로 부르지 못하고, **GPU 서버가 EC2 의 큐에서 꺼내오는** 방향으로 붙는다.
터널이 끊겨도 요청은 큐에 쌓였다가 이어서 처리된다 — 생성은 초 단위가 아니라 **8.6초**라 이 점이 중요하다.

```
Spring --(gpu_queue)--> RabbitMQ --[SSH 터널]--> GPU 워커
                                                   │  http://127.0.0.1:8000
                                                   ▼
                                          FastAPI (태깅·코칭·생성)
                                                   │  이미지는 MinIO 로
Spring <--(gpu_result_queue)-- RabbitMQ <──────────┘
```

> **중간에 게이트웨이를 두지 않는다.** Spring 이 두 큐를 직접 쓴다
> (`spring-boot-starter-amqp`). 릴레이를 하나 끼우면 결과가 한 홉 더 가고, 콜백이
> 실패했을 때를 위한 재시도·DLQ 를 따로 짜야 한다. Spring 이 직접 소비하면
> **DB 커밋 뒤에 ack** 하면 되므로 유실 처리가 구조적으로 사라진다.
> FastAPI(05_ML)는 AI 추론만 맡는다 — 세션 인증·토큰 원장·체인은 Spring 의 것이다.
>
> 2026-09-18 정정. 그 전 판에는 EC2 에 FastAPI 게이트웨이를 두는 그림이 있었다.

---

## 1. 큐

| | 이름 | 누가 |
|---|---|---|
| 작업 | `gpu_queue` | **Spring 이 넣고**, GPU 워커가 꺼낸다 |
| 결과 | `gpu_result_queue` | GPU 워커가 넣고, **Spring 이 꺼낸다** |

둘 다 `durable`. 결과 메시지는 `delivery_mode=2` 라 브로커가 재시작해도 남는다.
`correlation_id` 에 `job_id` 를 실어 보내면 그대로 되돌려준다.
`reply_to` 를 채우면 결과가 **`gpu_result_queue` 대신 거기로** 간다 (테스트·RPC 용).

> GPU 워커 계정(`gpuworker`)은 **큐를 만들지 않는다**(`DECLARE_QUEUES=0`).
> 이미 있는 큐를 인자가 다른 채로 재선언하면 `406 PRECONDITION_FAILED` 가 나고
> 재접속 루프가 영원히 돈다. 큐의 소유자는 EC2 다.

---

## 2. 작업 메시지 (Spring → 워커)

```json
{
  "job_id": "3f2a…",
  "type": "image.generate",
  "deadline_at": 1789700000000,
  "output_key": "works/42/3f2a….png",
  "payload": { }
}
```

| 필드 | |
|---|---|
| `job_id` | BE 의 작업 id. 결과에 그대로 돌아온다. **재배달돼도 같은 키를 덮어써 멱등하다** |
| `type` | 아래 표 중 하나. 모르는 값이면 `UNSUPPORTED_TYPE` 로 회신한다 |
| `deadline_at` | epoch ms 또는 ISO8601. **지났으면 GPU 를 쓰지 않고 즉시 `EXPIRED`** |
| `output_key` | 생성 결과를 저장할 MinIO 키. `image.generate` 에서만 |
| `payload` | 종류별 본문 |

### ⚠️ `deadline_at` 을 꼭 채운다

터널이 한참 끊겼다 붙으면 밀린 메시지가 쏟아진다. 사용자는 이미 화면을 떠났는데
GPU 는 그걸 전부 태운다. **시작 직전에 한 번 보는 것이 유일한 방어선이다.**

---

## 3. `type` — 05_ML 엔드포인트와 1:1

| type | 하는 일 |
|---|---|
| `image.generate` | 프롬프트 → 이미지 → MinIO |
| `image.analyze` | 이미지 → 화풍·주제 태그 + 유해 판정 |
| `coach.parse` | 첫 한국어 입력 분석 |
| `coach.classify` | 답변 한 줄을 A/B/C/D 로 |
| `coach.subject_count` | 주어를 개수에 맞춰 다시 옮김 |
| `coach.assemble` | 최종 프롬프트 조립 (LLM 안 부름) |
| `meta.models` | 생성 모델 카탈로그 — 비율·해상도·고정값·**가중치 준비 여부** |
| `meta.vocabulary` | 닫힌 어휘 전체 (Tag 테이블 채울 때) |
| `meta.taxonomy` | 코칭 기준·선택지 |
| `meta.dictionary` | 코칭 상수 전체 |
| `ops.health` | 살아 있는지 |

> 인계 문서의 `vlm_tag`·`clip_classify`·`llm_coach`·`text_to_image` 는 **쓰지 않는다.**
> 앞의 둘은 `/analyze` 한 방이고(쪼개면 같은 이미지를 터널로 두 번 나른다),
> `llm_coach` 하나에는 요청·응답 모양이 다른 여섯 개가 들어간다.

`payload` 는 **05_ML 의 HTTP 본문과 같다.** 큐는 전송 수단일 뿐이고 계약의 정본은 HTTP 다.
`http://localhost:8000/docs` 에서 모양을 그대로 볼 수 있다.

### `meta.*` 는 캐시한다

사전이라 매 요청마다 큐를 타면 안 된다. 한 번 받아 Redis 에
`aicc:ai:vocabulary:v1` · `aicc:ai:taxonomy:{category}` · `aicc:ai:dictionary:v1` 로 24h 넣어 둔다.

---

## 4. 결과 메시지 (워커 → Spring)

```json
{
  "job_id": "3f2a…",
  "type": "image.generate",
  "status": "success",
  "result": { },
  "error_code": null,
  "message": null,
  "elapsed_ms": 8612
}
```

`status` 는 `success` / `error` 둘뿐이다. 실패면 `result` 가 `null` 이고
`error_code` 와 `message` 가 찬다.

### `error_code`

| 코드 | 뜻 | BE 가 할 일 |
|---|---|---|
| `EXPIRED` | 데드라인이 지나 버렸다 | 이미 실패 처리했을 것이다. 무시 |
| `UNSUPPORTED_TYPE` | 모르는 `type` | 배포 불일치. 알림 |
| `BAD_REQUEST` | payload 가 틀렸다 | 고치기 전엔 재시도 무의미 |
| `TIMEOUT` | AI 서버 응답 초과 | 재시도 가능 |
| `SD_UNAVAILABLE` | 생성 서버가 안 뜸 | 재시도 가능 |
| `SD_ERROR` | 생성 중 오류 | 재시도 가능 |
| `STORAGE_FAILED` | MinIO 업로드 실패 | **그림은 GPU 서버 디스크에 남아 있다.** `message` 에 경로가 있다 |
| `INTERNAL` | 그 밖 | 로그 확인 |

> **실패해도 재배달하지 않는다.** requeue 하면 같은 메시지가 영원히 돌며 GPU 를 먹는다.
> 실패는 **결과로 알린다.** 다시 돌릴지는 BE 가 정할 일이다.

---

## 5. 이미지는 큐로 다니지 않는다

실측이다. 1024² PNG 한 장이 **1,275,519 B** 이고 base64 로 감싸면 **1.33배**(1,700,692 B),
JSON 메시지로는 **1,700,791 B** 가 된다. 지금 설계의 결과 메시지는 **544 B** 이므로
**3,126배**다. AMQP 프레임도 13개로 쪼개진다(frame_max 128KB).

대역폭이 문제가 아니다 — 터널은 15~19MB/s 라 1.3MB 가 70ms 에 간다. 문제는 이것들이다:
**브로커 메모리 워터마크를 넘기면 `connection.blocked` 으로 발행자가 전부 멈춘다**
(이미지와 무관한 태깅·코칭까지). 밀린 작업 100건이 54KB 대신 **170MB** 가 된다.
ack 를 한 번 놓치면 1.7MB 를 다시 나른다. 그리고 브라우저가 캐시할 수 없다.

메시지에는 키만 싣는다.

### 생성 — `image.generate`

```json
{ "job_id": "3f2a…", "type": "image.generate",
  "deadline_at": 1789700000000,
  "output_key": "works/42/3f2a….png",
  "payload": { "prompt": "a watercolor cat, soft light", "negative_prompt": "",
               "model_id": "sdxl-base", "aspect": "16:9", "resolution": 1024,
               "seed": -1 } }
```

**치수·스텝·cfg 는 보내지 않는다.** `model_id`·`aspect`·`resolution` 만 주면 AI 서버의
레지스트리가 정한다 — 표가 두 곳에 있으면 한쪽만 고쳤을 때 티가 안 난다.
같은 표가 `GET /models` 로도 나간다. (`width`/`height`/`steps` 를 직접 주는 경로는
시험용으로 남아 있다.)

`prompt` 는 **영어**다. 한국어는 `coach.*` 가 먼저 옮긴다.
`seed` 가 `-1` 이면 무작위이고, 결과에 실제 쓴 값이 담겨 온다 — **그 값을 그대로 넣으면 재현된다.**

결과:

```json
{ "status": "success",
  "result": { "job_id": "3f2a…",
              "images": [{ "object_key": "works/42/3f2a….png",
                           "url": "", "bytes": 305251, "seed": 42 }],
              "model": "stabilityai/stable-diffusion-xl-base-1.0",
              "stored": true, "elapsed_ms": 8612, "mock": false, "warning": "" } }
```

**`object_key` 를 쓴다.** `url` 은 **항상 비어 있다** — 아래를 본다.

### 왜 `url` 을 안 주는가

presigned URL 은 **서명에 host 가 들어간다.** GPU 서버는 MinIO 를 터널(`127.0.0.1:9010`)로
보므로 그 주소로 서명하면 **받는 쪽에서 절대 안 열린다.** 열리지 않는 주소를 주느니
키만 주는 편이 낫다. **URL 은 화면 수명을 아는 Spring 이 만든다.**

> ⚠️ 스튜디오 결과 URL 의 TTL 을 갤러리와 분리해야 한다. FE 는 `done` 결과를 컴포넌트
> 상태에 들고 있고 **갱신 경로가 없다.** 기본 10분이면 화면에 떠 있던 그림이
> 10분 뒤 403 으로 깨진다. 60분을 권한다.

### 태깅 — `image.analyze`

이미지를 주는 방법이 셋이다. **`input_key` 를 쓴다.**

| | |
|---|---|
| `input_key` | MinIO 키. 워커가 내려받는다. **버킷을 공개로 열 필요가 없다** |
| `image_url` | 주소로 줄 때 |
| `image_b64` | 테스트용. 큐에 실리므로 운영에서 쓰지 않는다 |

```json
{ "job_id": "j99", "type": "image.analyze",
  "payload": { "input_key": "works/42/3f2a….png", "artwork_id": "a_8421" } }
```

응답 모양과 실패 정책(태그 실패는 등록 통과 · 유해 실패는 공개 보류)은 **`../README.md` §3·§6 그대로다.**

> ⚠️ **유해 판정은 아직 붙지 않았다.** `moderation.status` 가 항상 `failed`,
> `decision` 이 항상 `review` 로 온다. 붙기 전까지는 모든 작품이 공개 보류가 되므로,
> BE 는 이 값을 그대로 게이트로 쓰기 전에 팀과 합의해야 한다.

---

## 6. 시간 예산

| | 값 | |
|---|---|---|
| FE 폴링 상한 | 120초 | 고정. 바꿀 수 없다 |
| **Spring 잡 데드라인** | **90초** | FE 상한보다 **반드시 짧아야** 한다 |
| 워커 `WORKER_TIMEOUT` | 95초 | |
| 05_ML `GEN_TIMEOUT` | 90초 | |

FE 의 「시간이 너무 오래 걸립니다. **토큰은 곧 돌아옵니다**」 문구는 FE 가 뒤를 확인할
수단이 없다. 서버 데드라인을 90초로 두어 **정상 경로에서 이 문구가 뜨지 않게** 하고,
뜨더라도 리퍼가 실제로 홀드를 해제해야 한다.

### 실측 (V100S, `~/aicoach/api-calls.log` 175건)

| | |
|---|---|
| 생성 1024²/20step | **8.6초** (n=36) |
| 생성 768²/25step | 6.5초 (n=104) |
| 생성 512²/15step | 2.3초 |
| 태깅 CLIP ViT-L/14 | **~45ms** (모델이 올라온 뒤) |
| 태깅 첫 요청 | **25초** — 모델을 그때 올린다 |

첫 요청이 느린 것은 `tagging/router.py` 가 **첫 요청 때 모델을 올리기** 때문이다.
띄울 때 올리면 모델이 없을 때 서버가 아예 못 뜬다. 배포 뒤 `ops.health` 를 한 번
때려 두면 첫 사용자가 25초를 안 기다린다.

---

## 7. 띄우기 (GPU 서버)

```bash
~/server/run-ai.sh        # 05_ML FastAPI  127.0.0.1:8000
~/server/run-worker.sh    # 큐 워커
```

환경변수는 `~/server/.env` 한 곳이다. 셸에서 준 값이 파일보다 우선한다 —
`MODEL_BACKEND=mock ~/server/run-ai.sh` 로 모델 없이 띄울 수 있다.

### Spring 없이 왕복 시험

```bash
python tools/mqprobe.py --type ops.health
python tools/mqprobe.py --type image.generate --prompt "a cat" --seed 42 \
                        --output-key works/1/test.png
```

---

## 8. BE 가 해야 할 것

1. **`gpu_result_queue` 생성.** 큐의 소유자는 EC2 다 (워커는 `DECLARE_QUEUES=0`).

   워커 계정 권한은 이렇게 준다:
   ```bash
   sudo rabbitmqctl set_permissions -p / gpuworker \
     '^gpu_' '^(gpu_.*|amq[.]default)$' '^gpu_'
   ```
   ⚠️ **write 를 `^gpu_` 로만 주면 발행이 전부 막힌다.** 기본 exchange 로 발행할 때
   RabbitMQ 는 큐가 아니라 **`amq.default` exchange 의 write** 를 검사한다.
   실제로 이 함정을 한 번 밟았다 — 거부 메시지가
   `write access to exchange 'amq.default' refused` 로 나온다.
2. **`deadline_at` 을 항상 채워 보낸다** (§2 의 ⚠️)
3. **`output_key` 를 BE 가 정한다.** `works/{creatorId}/{jobId}.png` 권장 —
   기존 업로드 키 규약과 같은 모양이고, 재배달돼도 덮어써 멱등하다
4. **`object_key` 로 받아 presign 은 BE 가 한다** (§5)
5. **`meta.*` 는 Redis 캐시** (§3)
6. **실패는 재시도하지 않는다** — 다시 돌릴지는 BE 판단 (§4)

## 9. 아직 합의가 안 된 것

| | |
|---|---|
| 유해 판정 | 미구현. 항상 `review` 로 온다 |
| `tags.category` | `STYLE\|HASHTAG` 뿐이라 `subject`·`mood` 축을 넣을 자리가 없다 |
| prod MinIO | 배포 시 포트를 열기로 했다. 터널에 포트 하나가 더 필요하다 |
