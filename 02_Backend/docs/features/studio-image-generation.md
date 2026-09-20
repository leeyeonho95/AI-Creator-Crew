# 스튜디오 이미지 생성 — 백엔드 설계

사용자가 프롬프트를 적어 그림을 요청하면, GPU 서버가 만들어 MinIO 에 올리고,
화면에 뜨기까지 Spring 이 무엇을 해야 하는가.

> 이 문서는 **dev 기준**이다. prod 는 아직 배포한 적이 없다.
> 화면 주소는 `https://j15a302.p.ssafy.io/dev/api/...` 이고, nginx 가 `/dev` 를 떼고
> 백엔드의 `/api/...` 로 넘긴다. 백엔드 코드에는 `/dev` 가 등장하지 않는다.

---

## 1. API 가 두 개면 되는가 — 아니다, 넷이다

「요청하는 API」와 「보여주는 API」 둘이면 될 것 같지만, **토큰 때문에 넷이 된다.**
생성이 오래 걸려서가 아니라, **돈이 오가는 순서가 정해져 있어서**다.

프론트(`01_Frontend/src/features/studio/model/useGenerate.ts`)가 이미 이 순서로 짜여 있다.

```
지갑 확인 → 체인 확인 → ① 홀드+요청 → ② 폴링 → 소각 서명 → ③ settle(확정) 
```

| | 메서드 · 경로 | 왜 필요한가 |
|---|---|---|
| ① | `POST /api/studio/generate` | 토큰을 **잡아두고**(홀드) 작업을 큐에 넣는다. 202 |
| ② | `GET  /api/studio/jobs/{jobId}` | 2초 간격 폴링. 끝나면 이미지 주소를 준다 |
| ③ | `POST /api/studio/jobs/{jobId}/settle` | 사용자가 소각 서명을 한 뒤 **확정 차감**으로 바꾼다 |
| ④ | `GET  /api/studio/models` | 고를 수 있는 모델·비율·해상도 목록 |

여기에 화면이 이미 쓰고 있는 것 둘이 더 있다 (생성 흐름 밖).

| | |
|---|---|
| `GET /api/studio/creations` | 「오늘 만든 것」 |
| `GET /api/studio/works/{workId}/classification` | 자동 태깅·유해 판정 결과 |

> **왜 차감이 생성 뒤인가.** 먼저 태우면 생성이 실패했을 때 돌려줄 방법이 없다.
> `CrewToken` 의 발행 경로는 보상 3종뿐이고 전부 소진 가드가 걸려 있어 **환불용 역발행이
> 불가능하다.** 생성 실패는 흔하고(타임아웃·유해 반려) 서명 거부는 고의여야 한다.
> 기술 스펙 6-3-1 의 결정이고, 프론트 주석에도 같은 내용이 적혀 있다.

---

## 2. 전체 흐름

```
[브라우저]
   │ ① POST /api/studio/generate
   ▼
[Spring]  토큰 홀드(Postgres) → studio_generate_jobs INSERT → 큐 발행
   │                                                            │
   │ 202 {jobId, holdAmount, balanceAfterHold}                  │ gpu_queue
   ▼                                                            ▼
[브라우저] ② 2초 폴링 ──────────────────────────────►    [SSH 터널] → GPU 워커
   │                                                            │
   │                                          ┌─────────────────┤ 그림 생성
   │                                          │ MinIO PUT       │ (8.6초 @1024²)
   │                                          ▼                 ▼
   │                                    [MinIO 버킷]      gpu_result_queue
   │                                                            │
   │                       Spring 이 결과를 소비 ◄───────────────┘
   │                       artworks INSERT · 잡 SUCCEEDED
   │ ② 폴링 응답 {status:'done', workId, mediumUrl, ...}
   ▼
[브라우저] mediumUrl 로 **MinIO 에서 직접** 이미지를 받아 그린다
   │ 소각 서명 (지갑)
   │ ③ POST /api/studio/jobs/{id}/settle
   ▼
[Spring]  홀드 → 확정 차감
```

### ⚠️ 이미지는 Spring 을 통과하지 않는다

Spring 이 브라우저에 보내는 것은 **주소(`mediumUrl`)뿐**이다. 이미지 바이트를 Spring 이
받아 다시 내보내면 EC2 대역폭과 JVM 힙을 그림 크기만큼 태우고, 브라우저 캐시도 못 쓴다.
기존 업로드 경로(`PresignedArtworkImageUrlResolver`)가 이미 presigned URL 방식이다.
**같은 방식을 그대로 쓴다.**

---

## 3. 큐 연동 — Spring 이 결과를 직접 소비한다

GPU 서버는 교육망이라 **EC2 에서 들어가는 길이 막혀 있다**(실측). 그래서 HTTP 로 부르지
못하고 **GPU 가 EC2 의 큐에서 꺼내오는** 방향이다. 메시지 계약은 `05_ML/worker/README.md` 가 정본이다.

| | 큐 | |
|---|---|---|
| 요청 | `gpu_queue` | **Spring 이 발행** |
| 결과 | `gpu_result_queue` | **Spring 이 소비** |

`spring-boot-starter-amqp` 을 추가한다 (현재 저장소에 amqp 의존성이 하나도 없다).

> **왜 중간에 FastAPI 게이트웨이를 두지 않는가.**
> 게이트웨이를 두면 결과가 `큐 → 게이트웨이 → Spring 콜백` 으로 한 홉 늘고, 콜백이
> 실패했을 때를 위해 재시도·DLQ 를 따로 짜야 한다. Spring 이 직접 소비하면
> **DB 커밋 뒤에 ack** 하면 되므로 유실 처리가 구조적으로 사라진다.
> FastAPI(05_ML)는 AI 추론만 맡는다 — 세션 인증·토큰 원장·체인은 Spring 의 것이다.

### 보내는 메시지

```json
{
  "job_id": "3f2a…",                       // studio_generate_jobs.request_id (UUID)
  "type": "image.generate",
  "deadline_at": 1789700000000,            // epoch ms. 아래 ⚠️
  "output_key": "works/42/3f2a….png",      // BE 가 정한다
  "payload": {
    "prompt": "a watercolor cat, soft light",
    "negative_prompt": "",
    "model_id": "sdxl-base",
    "aspect": "16:9",
    "resolution": 1024,
    "seed": -1
  }
}
```

AMQP 속성: `correlation_id = job_id`, `delivery_mode = 2`(영속),
`expiration = 데드라인까지 남은 ms`.

`aspect`·`resolution` 을 그대로 넘기면 된다. **실제 픽셀 치수와 스텝 수는 AI 서버의
레지스트리가 정한다** — 표가 두 곳에 있으면 한쪽만 고쳤을 때 티가 안 난다.
`GET /models` 도 같은 표에서 나온다.

> ⚠️ **`deadline_at` 을 반드시 채운다.** 터널이 한참 끊겼다 붙으면 밀린 메시지가
> 쏟아지는데, 사용자는 이미 화면을 떠났고 GPU 는 그걸 전부 태운다. 워커가 작업 시작
> 직전에 이 값을 보고 지났으면 GPU 를 쓰지 않고 버린다. 이것이 유일한 방어선이다.

### 받는 메시지

```json
{
  "job_id": "3f2a…",
  "type": "image.generate",
  "status": "success",
  "result": {
    "images": [{ "object_key": "works/42/3f2a….png",
                 "width": 1344, "height": 768, "bytes": 305251, "seed": 42 }],
    "model": "stabilityai/stable-diffusion-xl-base-1.0",
    "stored": true, "elapsed_ms": 8612
  },
  "error_code": null, "message": null, "elapsed_ms": 8612
}
```

`status` 는 `success` / `error` 둘뿐이다. **실패해도 워커는 재배달하지 않는다** —
같은 메시지가 영원히 돌며 GPU 를 먹기 때문이다. 다시 돌릴지는 Spring 이 정한다.

| `error_code` | 뜻 | Spring |
|---|---|---|
| `EXPIRED` | 데드라인이 지나 버렸다 | 이미 리퍼가 처리했을 것. 무시 |
| `UNSUPPORTED_TYPE` | 모르는 `type` | 배포 불일치. 알림 |
| `BAD_REQUEST` | payload 오류 | 재시도 무의미 |
| `TIMEOUT` · `SD_UNAVAILABLE` · `SD_ERROR` | AI 쪽 장애 | 재시도 가능 |
| `STORAGE_FAILED` | MinIO 업로드 실패 | **그림은 GPU 디스크에 남아 있다.** `message` 에 경로 |
| `INTERNAL` | 그 밖 | 로그 확인 |

### 결과 처리 트랜잭션 (성공 경로)

1. `studio_generate_jobs` 를 `SELECT … FOR UPDATE`. **이미 종료 상태면 아무것도 하지 않는다**(멱등).
2. `S3Client.headObject(output_key)` 로 객체가 진짜 있는지 확인. 없거나 0바이트면 실패 처리.
   워커가 「성공」이라 해도 **객체 존재는 Spring 이 확인한다.**
3. `artworks` INSERT (creator, object_key, width, height, prompt, model, seed, 미출품).
4. 잡 `SUCCEEDED`, `artwork_id` 채움.
5. 홀드는 **건드리지 않는다.** `settle` 이 올 때까지 PENDING.
6. 커밋 후 **ack.**

---

## 4. 저장 위치 — 키는 Spring 이 정한다

```
works/{creatorId}/{jobRequestId}.png
```

기존 업로드 규약 `works/{creatorId}/{uuid}.{ext}` 와 같은 모양이고, uuid 자리에 잡의
`request_id` 를 쓴다. **재배달돼도 같은 키에 같은 그림을 덮어쓰므로 멱등하다.**
리키잉·복사·이동은 없다.

AI 서버는 `works/` 로 시작하지 않는 키를 거부한다 — 큐 메시지가 버킷 아무 데나 쓰지
못하게 하는 서버측 검증이다.

### presigned URL 수명을 갤러리와 분리한다

> ⚠️ 기본 TTL 이 10분이면 **화면에 떠 있던 그림이 10분 뒤 403 으로 깨진다.**
> 프론트는 `done` 결과를 컴포넌트 상태에 들고 있고 **갱신 경로가 없다.**
> `aicc.storage.studio-presign-ttl` 을 따로 두고 **60분**을 권한다.

---

## 5. 데이터베이스 (V10)

`ai_analysis_jobs`(ERD 207-228행)와 **합치지 않는다.** 그 테이블은
`artwork_id NOT NULL` + `unique(artwork_id, revision)` 인데 **생성 시점에는 artwork 가
아직 없다.** 합치려면 가짜 artwork 행을 먼저 만들어야 하고 업로드 라이프사이클이 오염된다.

### `studio_models`

| 칼럼 | 화면 노출 | |
|---|---|---|
| `id` varchar PK | ✅ | `sdxl-base`, `sdxl-lightning-4` |
| `display_name` | ✅ `name` | |
| `price_token` int | ✅ `priceToken` | **정수 T 단위** |
| `sort_order`, `is_active` | ✅ | 운영 레버 |
| `aspects`, `resolutions` | ✅ 배열 | |

`GET /api/studio/models` 는 이 일곱 개만 투영한다. 체크포인트 경로 같은 엔진 세부는
AI 서버가 들고 있고 나가지 않는다.

### `studio_generate_jobs`

`request_id uuid unique`(= 화면의 `jobId`), `user_id`, `model_id`, `prompt`, `negative`,
`aspect`, `resolution`, `width`, `height`, `seed`, `output_key`,
`status`(QUEUED/RUNNING/SUCCEEDED/FAILED/EXPIRED), `hold_id`, `hold_amount`,
`artwork_id`(nullable), `deadline_at`, `error_code`, `error_message`,
`created_at`/`started_at`/`completed_at`, `elapsed_ms`.

인덱스 `(user_id, status)`, `(status, deadline_at)`.

> `jobId` 로는 **`request_id` UUID 를 노출한다.** bigint PK 를 내보내면 다른 사람의
> 잡 개수와 생성 속도가 새어 나간다.

---

## 6. 상태와 시간

| | 값 | 근거 |
|---|---|---|
| 프론트 폴링 상한 | **120초** | `useGenerate.ts`. 고정, 바꿀 수 없다 |
| **서버 잡 데드라인** | **90초** | 프론트 상한보다 반드시 짧아야 한다 |
| 홀드 만료 | 30분 | 사용자가 서명을 안 할 때 |

> 프론트의 「시간이 너무 오래 걸립니다. **토큰은 곧 돌아옵니다**」 문구는 프론트가 그 뒤를
> 확인할 수단이 없다. 서버 데드라인을 90초로 두어 **정상 경로에서는 이 문구가 뜨지 않게**
> 하고(서버 실패가 먼저 도착한다), 떠도 리퍼가 실제로 홀드를 풀어야 한다.

**리퍼**: `(status IN (QUEUED,RUNNING) AND deadline_at < now())` 를 주기적으로 훑어
`FAILED/GEN_TIMEOUT` + 홀드 해제.

### 실측 소요 (V100S, GPU 서버 로그 175건)

| | |
|---|---|
| 1024² · 20스텝 | **8.6초** |
| 768² · 25스텝 | 6.5초 |
| 큐 왕복 오버헤드 | **0.3초** |
| 태깅 (모델 로드 후) | 36ms · **첫 요청은 25초** |

> 배포 직후 `ops.health` 를 한 번 보내 두면 첫 사용자가 25초를 안 기다린다.

---

## 7. 진행률은 합성한다

실시간 진행률의 원천은 GPU 박스 안에만 있고, EC2 로 나르려면 잡당 초당 1건이
터널·큐를 타야 한다. 얻는 것은 2초 폴링이 몇 번 찍는 막대 하나다. 게다가 체감을
지배하는 것은 디노이즈가 아니라 **큐 대기**다.

```
eta_total = 모델 p50 × 업스케일 계수 × (내 앞의 대기 건수 + 1)
progress  = min(95, 5 + 90 × elapsed / eta_total)
```

- **`progress` 는 0~100 정수다.** 화면이 `width: ${progress}%` 로 그대로 렌더한다
  (`Canvas.tsx`). 0~1 소수로 주면 막대가 1% 에 붙는다.
- `running` 에서 **100 을 내보내지 않는다**(95 상한). 100% 인데 안 끝난 화면이 제일 나쁘다.
- **0 에서 시작하지 않는다**(5부터). 0% 막대는 고장으로 읽힌다.
- `etaSec` 은 추정을 넘기면 `null` — 화면이 「약 N초」를 숨긴다.

모델별 `eta_p50_ms` 는 성공한 잡의 `elapsed_ms` 로 EWMA(α=0.2) 갱신한다.

---

## 8. 오류 코드

프론트가 **실제로 분기하는 값**이다(`client.ts` 의 `CODE_MAP`/`KNOWN`). 철자가 계약이다.

| 상황 | HTTP | `code` | 화면 문구 |
|---|---|---|---|
| 잔액 부족 | 409 | `INSUFFICIENT_TOKEN` 또는 `INSUFFICIENT_BALANCE` | 「토큰이 N개 모자랍니다」 — `details{required, balance}` 를 채우면 개수가 나온다 |
| 일일 한도 | 429 | `DAILY_QUOTA_EXCEEDED` | 「오늘 만들 수 있는 양을 다 썼습니다」 |
| 미로그인 | 401 | `UNAUTHENTICATED` → `UNAUTHORIZED` | 「다시 로그인해주세요」 |
| 잘못된 조합 | 400 | `VALIDATION_FAILED` / `INVALID_REQUEST` | 「설정을 다시 확인해주세요」 |
| 남의 잡 조회 | 404 | `RESOURCE_NOT_FOUND` | 403 을 쓰면 jobId 존재 여부가 샌다 |

폴링 응답의 `failed.code` 는 **화면이 읽지 않는다.** `refunded` 만 본다.
그래도 운영·로그용으로 채운다.

> ⚠️ **`GENERATE_IN_PROGRESS` 는 프론트의 `KNOWN` 목록에 없다.** 동시 생성을 막고 싶다면
> 이 코드를 쓰되, 화면에는 일반 문구가 뜬다. 제대로 안내하려면 `client.ts` 의
> `ApiErrorCode`·`KNOWN` 에 한 줄을 FE 가 추가해야 한다 — **협의 필요.**

---

## 9. 만들 순서

| # | | 큐 없이 검증되는가 |
|---|---|---|
| 1 | V10 마이그레이션 + `studio_models` 시드 | ✅ |
| 2 | `GET /api/studio/models` | ✅ 프론트 목을 실서버로 교체하는 첫 단계 |
| 3 | `spring-boot-starter-amqp` + 발행/소비 설정 | 큐 필요 |
| 4 | `POST /api/studio/generate` (홀드 → 발행) | 큐 필요 |
| 5 | 결과 소비 → `artworks` INSERT → `SUCCEEDED` | 큐 필요 |
| 6 | `GET /api/studio/jobs/{jobId}` + 합성 진행률 | ✅ |
| 7 | 리퍼(데드라인·홀드 만료) | ✅ |
| 8 | `POST .../settle` | 체인 필요 |
| 9 | 생성 성공 후 `image.analyze` 후속 잡 → `classification` | 큐 필요 |

2번까지는 GPU 서버 없이도 화면을 붙일 수 있다. **거기부터 시작하는 것을 권한다.**

---

## 10. 코드 관례 (이 저장소)

| | |
|---|---|
| 컨트롤러 | `@RestController @RequestMapping("/api/studio")`, 반환은 `ApiResponse.of(x)` → `{data: …}` |
| 인증 | `@AuthenticationPrincipal AuthenticatedPrincipal principal` → `principal.userId()` |
| 오류 | `BusinessException` + 모듈별 `ErrorCode` enum (`StudioErrorCode` 신설) |
| 오류 본문 | `ApiErrorResponse{code, message, traceId, fields, details}` — **성공과 달리 껍데기가 없다** |
| 마이그레이션 | 다음 번호는 `V10__` (현재 V9 까지) |
| MinIO | `ArtworkStorageConfiguration` 의 `S3Client`(내부) / `S3Presigner`(공개) 두 빈을 그대로 쓴다 |
| Redis | `aicc:<도메인>:<종류>:<id>` + 명시적 TTL |
| 내부 클라이언트 | `BlockchainClientConfiguration` 의 `RestClient` 패턴이 참고 표본 |

---

## 11. 아직 정해지지 않은 것

| | |
|---|---|
| **유해 판정** | AI 쪽이 아직 미구현이다. `moderation.decision` 이 **항상 `review`** 로 온다. 이걸 그대로 공개 게이트로 쓰면 **모든 작품이 보류**된다 — 붙기 전까지의 정책 합의가 필요하다 |
| `tags.category` | 지금 `STYLE\|HASHTAG` 뿐이라 `/analyze` 의 `subject`·`mood` 축을 넣을 자리가 없다. `artwork_tags.source='AI'` 와 `confidence` 칼럼은 이미 있다 |
| 2048 해상도 | AI 서버가 아직 열지 않았다. `studio_models.resolutions` 에서 빼면 **프론트 수정 없이** 선택지에서 사라진다 |
| 동시 생성 제한 | 1인 1건으로 막을지, 막는다면 위 ⚠️ 의 코드 협의 |
| WebP 파생본 | 1024² PNG 가 1.27MB 인데 **WebP q90 이 95KB(7%)** 다. 화면용 `mediumUrl` 을 WebP 로 두면 로딩이 크게 줄어든다. 원본 PNG 는 다운로드용으로 남긴다 |

### 관련 문서

- `05_ML/worker/README.md` — 큐 메시지 계약 **정본**
- `02_Backend/docs/database/erd.dbml` — `ai_analysis_jobs` 원 스펙
- `01_Frontend/src/shared/api/schema.ts` — 바꿀 수 없는 화면 계약
