# 스튜디오 생성 4~7단계 — 구현 계획

`studio-image-generation.md` 9절의 **4·5·6·7** 을 만든다. 1~2 는 끝났고(`V11`,
`GET /api/studio/models`), 3 은 발행 쪽만 되어 있다.

이 문서는 **설계가 아니라 작업 계획**이다. 설계의 정본은
`docs/features/studio-image-generation.md`, 큐 계약의 정본은 `05_ML/worker/README.md` 다.
둘과 어긋나는 것이 있으면 이 문서가 틀린 것이다.

작성 시점: 2026-09-20 · 브랜치 `feat/BE/Fast_API_call`

---

## 0. 정해진 것

| | |
|---|---|
| 범위 | 9절 4~7 단계. 8(settle·체인)·9(`image.analyze`)는 이번에 하지 않는다 |
| 토큰 잔액 | **온체인 `balanceOf`**. `ChainRpcClient` 에 `eth_call` 을 더한다 |
| 홀드 | Postgres. `studio_generate_jobs` 행 자체가 홀드다 (별도 원장 테이블을 만들지 않는다) |

가용 잔액 = `온체인 balanceOf` − `활성 홀드 합계`. 활성 홀드는
`status IN (QUEUED, RUNNING, SUCCEEDED)` 이면서 아직 settle 되지 않은 잡이다.
실패·만료 잡은 홀드가 풀린 것이므로 빠진다.

> **왜 오프체인 원장을 만들지 않는가.** 보상이 이미 온체인으로 나가고 있다
> (`BlockchainRewardAdapter`). 잔액 표를 따로 두면 진실이 둘이 되고, 어긋났을 때
> 맞추는 일이 새로 생긴다. 소각도 사용자가 직접 서명하므로 우리 표를 거치지 않는다.

---

## 1. 설계 문서와 실제 코드의 간극

작업 전에 코드를 읽어 찾은 것들이다. **설계 문서가 가정한 것 중 지금 코드에 없는 것**이라
그대로 짜면 막힌다.

### 1-1. 잔액을 읽을 방법이 없다

`ChainRpcClient` 는 `getTransactionReceipt` · `getLatestBlockNumber` 둘뿐이다.
`/api/users/me` 도 `tokenBalance` 를 내려주지 않는다(프론트 스키마에서 optional).
`PlayFinishResponse.tokenBalance` 는 주석에 "온체인 balanceOf 미연동으로 0" 이라 적혀 있다.

→ `JsonRpcChainRpcClient` 에 `eth_call` + `balanceOf(address)` (selector `0x70a08231`)
   를 더한다. 기존 `execute`/`parseQuantity` 를 그대로 쓴다.

→ `aicc.blockchain.enabled=false` 이거나 `CONTRACT_TOKEN_ADDRESS` 가 비면 잔액을 모른다.
   이때는 **생성을 막지 않는다.** 로컬에서 체인 없이 화면을 붙일 수 있어야 하기 때문이고,
   `NoopRewardPort` 가 이미 같은 판단을 하고 있다. 대신 잔액 검사를 건너뛰었다는 것이
   응답에 드러나야 한다 — 3-1 의 `balanceKnown` 참고.

### 1-2. `artworks` 를 ACTIVE 로 넣으려면 sha256 이 있어야 한다

`ck_artworks_upload_state` 가 ACTIVE 에 `image_sha256_hash IS NOT NULL` 을 요구한다
(`V2__create_artworks.sql:55`). 워커 결과에는 해시가 없다(`bytes`·`seed` 뿐).

→ 결과 소비 때 `ArtworkObjectStorage.read(objectKey, MAX)` 로 한 번 내려받아 해시한다.
   **이것이 설계 문서 3절의 `headObject` 검증을 겸한다** — 못 읽으면 객체가 없는 것이다.

> 「이미지는 Spring 을 통과하지 않는다」에 어긋나지 않는다. 그 규칙은 **브라우저에
> 내보내는 경로**를 말한다. 기존 업로드 완료(`ArtworkUploadService.complete`)도
> 같은 `read` 로 바이트를 받아 검사한다. 생성 1건당 1.3MB 를 한 번 읽는 비용이다.

### 1-3. `ArtworkImageInspector` 를 그대로 쓰면 16:9 가 막힌다

`MINIMUM_SIDE = 1024` 인데 16:9 · resolution 1024 는 **1344×768** 이다(설계 문서 3절 예시).
768 < 1024 라 `IMAGE_TOO_SMALL` 로 튕긴다.

→ 사용자 업로드에 거는 품질 하한을 우리가 만든 그림에 적용할 이유가 없다. 치수는 우리
   레지스트리가 정한 값이다. 스튜디오 경로는 **해시·크기·content-type 만** 구하고
   width/height 는 워커가 준 값을 쓴다. `ArtworkImageInspector` 는 건드리지 않는다.

### 1-4. 같은 seed 로 다시 만들면 유니크 인덱스에 걸린다

`uk_artworks_creator_image_hash (creator_id, image_sha256_hash)` 가 있다. 같은
모델·프롬프트·seed 면 바이트가 같아 두 번째 INSERT 가 깨진다.

→ 해시가 이미 있으면 **기존 artwork 를 가리키며 잡을 SUCCEEDED** 로 끝낸다. 내용이
   말 그대로 같은 그림이고, 홀드는 settle 이 정리한다. INSERT 를 시도해 예외를 잡는 대신
   먼저 조회한다 — 예외로 흐름을 만들면 트랜잭션이 더러워진다.

### 1-5. presign TTL 이 10분이다

`aicc.storage.get-url-ttl:10m`. 프론트는 `done` 결과를 컴포넌트 상태로 들고 있고 갱신
경로가 없어 10분 뒤 403 으로 깨진다(설계 문서 4절 ⚠️).

→ `aicc.storage.studio-presign-ttl:60m` 을 따로 두고 스튜디오 응답에만 쓴다.

### 1-6. 마이그레이션 번호

설계 문서는 `V10` 이라 적었지만 V10·V11 이 이미 쓰였다.
**V12 로 잡았다가 V14 로 밀었다** — 같은 시기에 다른 브랜치도 V11·V12 를 썼고,
머지 뒤 같은 번호가 둘씩 생겨 Flyway 가 기동을 거부했다(2026-09-21).
studio_models 는 V13, 이 파일은 V14 다. FK 순서는 그대로 유지된다.

---

## 2. 만들 것

순서대로. 각 항목의 「검증」은 그 단계가 끝났다고 말할 수 있는 근거다.

### T1. `V14__create_studio_generate_jobs.sql`

설계 문서 5절의 칼럼을 그대로. `request_id uuid UNIQUE`(= 화면의 `jobId`),
`user_id`, `model_id`, `prompt`, `negative`, `aspect`, `resolution`, `width`, `height`,
`seed`, `output_key`, `status`, `hold_amount`, `settled_at`, `artwork_id`,
`deadline_at`, `error_code`, `error_message`, `created_at`/`started_at`/`completed_at`,
`elapsed_ms`. 인덱스 `(user_id, status)`, `(status, deadline_at)`.

- `status` CHECK: `QUEUED|RUNNING|SUCCEEDED|FAILED|EXPIRED`
- `hold_id` 는 두지 않는다. 별도 홀드 표가 없으므로 행 자체가 홀드다
- `artwork_id` FK 는 `ON DELETE SET NULL`. 작품이 지워져도 잡 기록은 남는다
- 종료 상태(`SUCCEEDED|FAILED|EXPIRED`)면 `completed_at IS NOT NULL` CHECK

**검증** — 배열 없는 평범한 표다. `ddl-auto=validate` 통과와 CHECK 위반 INSERT 거부.

### T2. `StudioErrorCode`

설계 문서 8절의 철자가 계약이다. 프론트 `client.ts` 의 `CODE_MAP`/`KNOWN` 이 읽는다.

| | HTTP | |
|---|---|---|
| `INSUFFICIENT_TOKEN` | 409 | `details{required, balance}` 를 채운다 |
| `DAILY_QUOTA_EXCEEDED` | 429 | 이번엔 쓰지 않는다. 자리만 만든다 |
| `MODEL_NOT_FOUND` | 404 | |
| `INVALID_GENERATION_OPTION` | 400 | 비율·해상도가 모델이 지원하지 않는 값 |
| `JOB_NOT_FOUND` | 404 | **남의 잡도 404.** 403 이면 jobId 존재가 샌다 |

### T3. 생성 옵션 검증 — 홀드보다 먼저

`{modelId, aspect, resolution}` 조합을 `studio_models` 로 확인한다. V13 의 CHECK 는
「프론트가 파싱할 수 있는가」만 보므로 모델이 지원하지 않는 조합도 통과한다. AI 서버의
`resolve()` 는 그런 조합에 `ValueError` 를 던진다 — **환불 경로가 없으므로 홀드 전에 막는다.**

### T4. `POST /api/studio/generate`

```
① 모델 조회 (없거나 비활성 → MODEL_NOT_FOUND)
② 옵션 검증 (T3)
③ 잔액 확인 (알 수 있으면). 모자라면 INSUFFICIENT_TOKEN + details
④ studio_generate_jobs INSERT — status=QUEUED, deadline_at = now + 90s
⑤ 커밋
⑥ 큐 발행 (커밋 뒤)
```

트랜잭션과 큐 발행을 나눈다. `VotePickService`/`PlayFinishService` 가 이미 쓰는 갈래다 —
커밋 전에 발행하면 롤백된 잡을 GPU 가 태운다.

발행이 실패하면 잡을 `FAILED/QUEUE_UNAVAILABLE` 로 내리고 500 을 낸다. 홀드는 그 잡이
들고 있으므로 같이 풀린다.

- `output_key` = `works/{creatorId}/{requestId}.png` (설계 문서 4절)
- `deadline_at` 90초 — 프론트 폴링 상한 120초보다 **반드시** 짧아야 한다
- 응답 202 `{jobId, holdAmount, balanceAfterHold}`

### T5. `gpu_result_queue` 소비

`@RabbitListener`. **수동 ack** 로 DB 커밋 뒤에 ack 한다.

```
① request_id 로 SELECT … FOR UPDATE. 종료 상태면 아무것도 안 하고 ack (멱등)
② status=error → FAILED + error_code. 홀드 해제. ack
③ objectStorage.read(output_key) — 못 읽거나 0바이트면 FAILED/STORAGE_MISSING
④ sha256 계산 (1-2). 같은 해시의 내 작품이 있으면 그것을 쓴다 (1-4)
⑤ artworks INSERT (ACTIVE, hidden=false, title=프롬프트 앞부분)
⑥ 잡 SUCCEEDED + artwork_id + elapsed_ms
⑦ 커밋 → ack
```

- **실패해도 requeue 하지 않는다.** 워커가 이미 그렇게 정했고, 되돌리면 같은 메시지가
  영원히 돈다. 처리 중 예외가 나면 `basicNack(requeue=false)`
- `EXPIRED` 회신은 리퍼가 이미 처리했을 것이므로 조용히 ack

### T6. `GET /api/studio/jobs/{jobId}`

프론트 `GenerateJobSchema` 가 `status` 로 갈라지는 discriminated union 이다. 셋 중 하나만 나간다.

| status | 필드 |
|---|---|
| `running` | `progress`(0~100 정수), `etaSec`(nullable) |
| `done` | `workId`, `mediumUrl`, `width`, `height` |
| `failed` | `code`, `refunded` |

진행률은 합성한다(설계 문서 7절). `progress = min(95, 5 + 90 × elapsed / eta)`.
**0 에서 시작하지 않고 95 를 넘지 않는다.** 소수로 주면 막대가 1% 에 붙는다.

이번엔 모델 p50 을 EWMA 로 갱신하지 않는다. 고정 추정값을 쓰고, 근거를 주석에 남긴다
(1024² 20스텝 8.6초 실측). 갱신은 잡 데이터가 쌓인 뒤에 붙인다.

`mediumUrl` 은 60분 TTL(1-5).

### T7. 리퍼

`(status IN (QUEUED,RUNNING) AND deadline_at < now())` → `FAILED/GEN_TIMEOUT` + 홀드 해제.

`BlockchainSchedulingConfiguration` 과 같은 모양으로 `@ConditionalOnProperty` 를 걸어
끌 수 있게 한다. 테스트에서 스케줄러가 돌면 다른 테스트의 잡을 건드린다.

---

## 3. 계약에서 조심할 것

### 3-1. `balanceAfterHold` 를 모를 때

프론트 계약은 `z.number()` 다 — null 을 못 받는다. 체인이 꺼져 있으면 진짜 잔액을 모르는데
0 을 보내면 화면이 「잔액 0」으로 읽는다.

→ 체인이 꺼져 있으면 **잔액 검사를 건너뛰고** `balanceAfterHold` 에 홀드 뒤 값을 계산해
   넣을 수 없으므로, 이 경우에만 `-1` 같은 가짜 값을 쓰지 않고 **0 을 보내되 로그에 남긴다.**
   화면에 잘못 뜨는 것은 사실이며, 이것은 체인 연동 전까지의 알려진 한계다.
   여기에 필드를 더하려면 프론트 스키마 변경이 필요하다 — **FE 협의 대상으로 남긴다.**

### 3-2. `GENERATE_IN_PROGRESS` 는 쓰지 않는다

프론트 `KNOWN` 목록에 없어서 화면에 일반 문구가 뜬다(설계 문서 8절 ⚠️). 동시 생성 제한은
이번에 넣지 않는다.

---

## 4. 하지 않는 것

| | 왜 |
|---|---|
| 8단계 `settle` | 체인 연동이 선행. 홀드는 settle 전까지 잡힌 채로 둔다 |
| 9단계 `image.analyze` | 태그 택소노미를 다른 팀원이 작업 중이다. `tags.category` 축이 정해져야 한다 |
| `GET /api/studio/creations` · `classification` | 생성 흐름 밖. 9단계와 묶인다 |
| 유해 판정 게이트 | AI 쪽 미구현. 지금 붙이면 모든 작품이 보류된다 |
| WebP 파생본 | 별건 |
| 동시 생성 제한 | 3-2 |
| 일일 한도 | 정책 미정. 오류 코드 자리만 만든다 |

---

## 5. 검증

1. 각 단계마다 테스트를 쓴다. 브로커는 띄우지 않는다 — 발행은 mock `RabbitTemplate`,
   소비는 리스너 메서드를 직접 부른다. Testcontainers 에 RabbitMQ 를 더하면 새 의존성이다.
2. `./gradlew build --offline` 초록.
3. **하위 에이전트에게 검증을 넘긴다.** 계약 일치(프론트 스키마·워커 README),
   멱등성, 홀드 누수, 오류 코드 철자, 테스트의 실효성을 본다.

---

## 6. 실제 구현에서 계획과 달라진 것

작업하면서 계획을 바꾼 부분이다. 문서를 사실과 맞춰 둔다.

### 6-1. 수동 ack 를 쓰지 않았다 (T5)

계획은 「수동 ack 로 DB 커밋 뒤에 ack」였다. 컨테이너 기본 AUTO 모드가 **리스너 메서드가 정상
반환한 뒤에** ack 하고, 트랜잭션은 그 메서드 안에서 커밋되므로 순서는 그대로 보장된다.
`Channel`·delivery tag 배선을 더해도 얻는 것이 없어서 뺐다.

대신 `spring.rabbitmq.listener.simple.default-requeue-rejected=false` 를 켰다. 기본값이면
예외가 난 메시지를 되돌려 같은 메시지가 영원히 돈다. 유실된 잡은 리퍼가 데드라인에 내린다.

### 6-2. artwork 모듈의 URL 해석기에 TTL 오버로드를 더했다

`aicc.storage.studio-presign-ttl` 을 쓰려면 60분으로 서명해야 하는데, presign 코드는
artwork 모듈에 있고 **app 모듈에는 AWS SDK 가 없다**(artwork 가 `implementation` 으로 들고 있다).
app 에 SDK 의존성을 새로 넣는 대신 `ArtworkImageUrlResolver.resolve(objectKey, ttl)` 오버로드를
더해 위임했다. 갤러리 동작은 그대로다(인자 없는 쪽이 기본 TTL 로 위임한다).

### 6-3. 치수를 워커 값이 아니라 바이트에서 읽는다

계획은 「width/height 는 워커가 준 값을 쓴다」였다. 그대로 두면 워커가 0이나 null을 준 경우
`ck_artworks_image_dimensions_positive` 에 걸려 생성 전체가 실패한다. 어차피 해시하려고 바이트를
들고 있으므로 헤더만 읽어 치수를 구하고, 실패하면 워커 값으로 떨어진다.

### 6-4. `RUNNING` 은 아직 아무도 세우지 않는다

`markStarted` 는 있지만 부르는 곳이 없다. 워커가 「집었다」를 알려주는 메시지가 계약에 없어서,
결과가 오기 전까지 잡은 `QUEUED` 에 머문다. 리퍼와 홀드 계산은 두 상태를 같이 보므로 동작에
차이가 없다. 워커가 시작 신호를 보내기로 하면 그때 붙인다.

### 6-5. 병합 충돌 마커를 지웠다

작업 시작 시점의 HEAD(`65afb04`)에 **해소되지 않은 충돌 마커가 커밋되어** 있었다
(`ArtworkCatalogApiTests`, `GalleryRatingIntegrationTests`). 테스트 컴파일이 전부 막혀 있어
먼저 지웠다. 양쪽 결론이 같아(활성 7종, `pixel-art`) 주석만 고르는 문제였다.

---

## 7. 검증에서 나온 것과 조치

하위 에이전트 검증(2026-09-20)에서 「반드시 고쳐야 할 것」 7건이 나왔고 모두 고쳤다.

| | 무엇이 문제였나 | 어떻게 고쳤나 |
|---|---|---|
| 7-1 | **성공한 잡의 홀드가 영구히 안 풀린다.** `settled_at` 을 쓰는 코드가 없는데 `sumActiveHolds` 가 `SUCCEEDED` 를 세서, 생성에 성공할 때마다 가용 잔액이 영구히 줄었다. 정상 경로에서 100% 발생 | 설계 문서 6절의 **홀드 만료 30분**을 구현. `sumActiveHolds` 가 성공 잡은 `completed_at > now - 30m` 인 것만 센다 |
| 7-2 | **동시 요청이 같은 잔액으로 두 번 산다.** 잔액 확인과 INSERT 사이에 잠금이 없어 READ COMMITTED 에서 둘 다 통과 | `pg_advisory_xact_lock` 으로 사용자 단위 직렬화. 동시성 테스트를 넣고 **잠금을 빼면 실제로 깨지는 것을 확인한 뒤 되돌렸다** |
| 7-3 | **`etaSec` 키가 사라져 zod 가 깨진다.** `@JsonInclude(NON_NULL)` 이 키째로 지우는데 프론트 계약은 nullable(= 키 필수) | 상태별 record 3개를 가진 sealed 인터페이스로 분리. 판별자 `status` 는 record 컴포넌트가 아니라 `@JsonProperty` 가 필요했다 |
| 7-4 | **리퍼가 방금 성공한 잡을 EXPIRED 로 덮는다.** `findExpired` 에 잠금이 없어 lost update | `@Lock(PESSIMISTIC_WRITE)` |
| 7-5 | **결과 반영 직전에 잡이 끝나면 주인 없는 작품이 남고 신호를 버렸다** | `succeed()` 반환값을 확인해 `log.error` 로 남긴다. 7-6 덕에 그 작품은 공개되지 않는다 |
| 7-6 | **생성물이 결제·검수 전에 공개 다운로드된다.** `ACTIVE + hidden=false` 로 넣었는데 `GET /api/works/{id}/download` 는 permitAll 이고 태그 JOIN 이 없다 | `hidden=true` 로 넣는다(`Artwork.hide` 추가). 출품 시점에 공개로 바꾸는 것은 다음 작업 |
| 7-7 | **RPC 가 흔들리면 유료 게이트가 통째로 사라진다.** 조회 실패를 「잔액 모름」으로 만들어 검사를 건너뛰었다 | 체인이 켜져 있으면 조회 실패를 503으로 올린다. 「모른다 = 통과」는 체인이 꺼진 로컬에만 남는다 |

### 오류 코드 철자를 프론트 계약에 맞췄다

`MODEL_NOT_FOUND`·`INVALID_GENERATION_OPTION`·`JOB_NOT_FOUND`·`QUEUE_UNAVAILABLE` 은
프론트 `client.ts` 의 `CODE_MAP`·`KNOWN` 어디에도 없어 전부 `UNKNOWN` 으로 떨어졌다.
설계 문서 8절이 정한 철자(`RESOURCE_NOT_FOUND`·`VALIDATION_FAILED`)를 쓰도록 바꾸고,
`StudioErrorCode` 에는 프론트가 아는 둘(`INSUFFICIENT_TOKEN`·`DAILY_QUOTA_EXCEEDED`)만 남겼다.

### 그 밖

- 발행 메시지의 **바이트와 AMQP 속성**을 검증하는 테스트를 넣었다. 그전에는 포트 record 만 봐서
  `output_key` → `outputKey` 로 바꿔도 전부 통과했다
- `elapsed_ms` 를 봉투와 `result` 양쪽에서 읽는다 (README 4절과 5절 예시가 다르다)
- 제목 자르기가 이모지를 쪼개지 않게 코드포인트 경계로 자른다
- `aicc.storage.studio-presign-ttl` 을 `application-local/prod.yml` 과 `.env.example` 에 노출
- 테스트 전역에서 리퍼를 끈다(`app/src/test/resources/application.properties`). 켜 두면 캐시된
  다른 컨텍스트의 리퍼가 남의 잡을 EXPIRED 로 바꿔 간헐 실패를 만든다
- 진행률 테스트의 범위를 좁혔다. 전에는 계수를 90→9 로 줄여도 통과했다

### 남긴 것 (조치하지 않음)

- **`gpu_result_queue` 를 아무도 만들지 않는다.** 큐가 없으면 기본 exchange 발행이 조용히
  버려지고 202 가 나간다. 큐 생성은 배포 절차(`06_Infra`)의 일이라 여기서 하지 않았다 —
  **인프라 담당과 합의가 필요하다**
- `artwork_generation_metadata` 에 prompt·model·seed 를 남기는 것. `GET /studio/creations` 를
  만들 때 함께 한다
- `countQueuedBefore` 전용 인덱스. 표가 작은 동안은 무해하다
