# Blockchain Service 내부 API 계약

- 상태: 가입·세션·게임 보상/요청 조회, 작품 등록·확정 전달, 잔액·Studio 소각·멘토링 예치/거절 영수증 조회 및 멘토링 지급·반환 의도/제출/확정 API 구현
- 대상 서비스: `blockchain-service`
- 호출자: Identity, Evaluation, Artwork, Studio, Mentoring Service
- 기준일: 2026-09-21

## 2026-09-23 구현 상태

- `blockchain-service`는 `BLOCKCHAIN_ENABLED=true`일 때 내부 API를 연다. 이때 `AICC_SERVICE_INTERNAL_KEY`가 비어 있으면 기동에 실패한다.
- 가입·세션·게임 보상 POST는 기존 멱등 요청을 저장하고, 상태가 `REQUESTED`이면 listener 제출을 시도한 뒤 현재 저장 상태를 반환한다. 실제 토큰 전송을 유발할 수 있으므로 임의 데이터로 호출하지 않는다.
- `GET /internal/v1/requests/{requestId}`는 저장된 요청과 마지막 전송 시도를 읽는다. 조회는 재전송하지 않는다.
- `POST /internal/v1/requests/confirmed-tx-hashes:batch-get`는 토큰 내역 화면용 읽기 전용 배치 조회다. 체인에 제출하지 않는다.
- 작품 등록 POST의 요청 저장 코드는 연결됐다. 별도 서비스의 영수증 확정은 Blockchain DB의 `work_registration_confirmation_outbox`에 같은 트랜잭션으로 기록한다. 같은 `requestId`의 재기록은 작품·온체인 ID·확정 시각이 모두 같을 때만 허용한다.
- outbox 전달 worker는 만기된 항목을 선점하고 Artwork 내부 API에 전송한다. 성공 응답 뒤에만 `delivered_at`을 기록한다. timeout 뒤에는 같은 `eventId`를 다시 보내며, 수신부의 `artwork_registration_inbox`가 중복 반영을 막는다. 외부 HTTP를 기다리는 동안 DB 트랜잭션을 열지 않는다.
- Blockchain Service의 재검사 worker는 `CONFIRMED` 작품 등록 요청 중 Outbox 행이 없는 건을 순회한다. 원래 트랜잭션의 확정 시각과 온체인 영수증·이벤트를 다시 검증한 뒤 기존 멱등 `record` 경로로 Outbox를 복구한다. DB 이관 시 누락된 알림도 이 경로로 복구할 수 있지만, RPC가 불가하거나 영수증이 불일치하면 생성하지 않고 다음 순회에서 다시 확인한다. 이미 Outbox가 있고 전달 실패 상태인 건은 별도의 운영 확인 대상이다.
- 수신부의 400(이벤트 형식 오류)·409(기존 등록과 충돌)는 같은 payload를 재전송해도 성공할 수 없으므로 `failed_at`·`failure_status`를 기록하고 자동 재시도를 멈춘다. 네트워크 오류·5xx·그 밖의 HTTP 오류는 기존 지연 재시도를 유지한다. 운영자는 `SELECT event_id, request_id, failure_status, failed_at FROM work_registration_confirmation_outbox WHERE failed_at IS NOT NULL`로 실패를 확인하고, 원인을 수정한 뒤 해당 행의 `failed_at`·`failure_status`를 `NULL`로 되돌려 재전달할 수 있다. 원인 확인 없이 되돌리면 같은 실패가 반복된다.
- 수신부 Java 코드는 `modules/artwork`에 있지만 전환기 실행 주체와 `artwork_registration_inbox` migration은 아직 기존 `app`이다. 수신부에는 `WORK_CONFIRMATION_RECEIVER_ENABLED=true`와 `AICC_SERVICE_INTERNAL_KEY`가 필요하다. Blockchain Service에는 `WORK_CONFIRMATION_RELAY_ENABLED=true`와 `ARTWORK_SERVICE_BASE_URL`을 실제 수신부의 내부 주소로 설정한다. 로컬 MSA Compose의 기본 대상은 호스트 18080 포트의 app이며, 이 경로는 Gateway의 `/internal/**` 차단을 우회하는 사설 네트워크에서만 호출한다.
- `WORK_REGISTRATION_ENABLED=true`는 outbox와 전달 worker가 함께 활성화됐을 때만 허용된다. 수신부 접근성·데이터 이관을 확인하지 않고 운영에서 켜지 않는다.
- `app`의 가입·세션·게임 보상 호출은 `BLOCKCHAIN_REMOTE_ENABLED=true`일 때만 내부 HTTP를 사용한다. `app`의 로컬 Blockchain 실행 경로는 제거했다. 기존 `BLOCKCHAIN_ENABLED=true`를 `app`에 설정하면 기동에 실패한다. Blockchain Service는 별도 프로세스에서 `BLOCKCHAIN_ENABLED=true`와 같은 `AICC_SERVICE_INTERNAL_KEY`로 실행한다. 원격 연결을 끈 개발 환경에서는 보상은 미연결, 잔액은 미확인으로 처리한다.
- 투표·게임 보상(2026-09-23 MSA 1단계): Blockchain Service 에 닿지 않으면 완료는 `REWARD_STATUS_UNKNOWN` 으로 성공하고, 청구는 `play_sessions`·`game_sessions.reward_dispatched_at`(V31)이 빈 채로 남는다. `app`의 `RemoteRewardDispatchReconciler`가 끝난 지 `REWARD_DISPATCH_GRACE`(2m)가 지난 것을 같은 `claimId`로 다시 보낸다. 400·409 영구 거절·지갑 없음·제재 보류·비활성 사용자는 적고 다시 보내지 않는다. 가입 보상은 Identity outbox 가 재전송한다. 그 밖의 원격 쓰기는 사용자가 같은 업무 요청을 다시 호출하면 동일 식별자 기준의 멱등 계약으로 처리한다.
- `app`에서 `BLOCKCHAIN_REMOTE_ENABLED=true`와 `WORK_REGISTRATION_ENABLED=true`이면 작품 분석 완료 이벤트와 재검사 worker가 Blockchain 내부 API로 등록 요청을 보낸다. 대상 작품·AI 분석·대표 화풍·지갑을 Artwork DB 트랜잭션에서 확인해 불변 snapshot을 만든 뒤 HTTP를 호출한다. provenance 화면의 상태도 Blockchain Service에서 조회한다.
- 이 전환 모드는 두 DB를 한 트랜잭션으로 묶지 않는다. 자격 확인 직후 작품이 변경될 경쟁 가능성은 남아 있으므로 작품의 확정된 입력 값을 변경하지 않는 정책이 필요하다. 장애 뒤에는 같은 `artworkId`로만 재요청한다. 재검사 worker는 자체 작품 테이블만 순회하며 원격 상태가 이미 있으면 다시 등록하지 않는다.
- 원격 모드에서 Studio의 유료 게이트와 프로필·지갑 표시용 잔액은 Blockchain Service의 `balanceOf` 조회를 사용한다. 지갑이 없으면 기존대로 미확인 값을 반환한다. 원격 장애 시 유료 게이트는 `503`, 표시용 잔액은 `null`을 유지한다.
- Studio 생성은 외부 잔액을 DB 트랜잭션 전에 읽고, 사용자별 DB 잠금 안에서 활성 홀드 합계를 다시 확인해 저장한다. 두 탭의 동시 생성은 기존 잠금으로 직렬화되지만, 조회와 저장 사이 온체인 잔액 변동까지 원자적으로 묶을 수는 없다.
- Studio 정산은 소각 영수증을 Blockchain Service에서 조회한 뒤, 별도 DB 트랜잭션에서 작업 상태·지갑을 다시 확인하고 정산한다. 영수증이 아직 없으면 `PENDING`, 소각 이벤트가 불일치하면 `400`, RPC 장애는 `503`이다. 같은 해시로 재시도할 수 있으며 해시의 대소문자는 같은 영수증으로 취급한다.
- 멘토링 요청의 예치 영수증과 멘토링 거절의 반환 영수증은 Blockchain Service에서 검증한다. 원격 모드의 지급과 기한 반환은 앱의 답변·만료 여부 확인 후 멱등 의도를 저장하고, Blockchain Service worker가 listener 제출과 영수증 확정을 맡는다. 앱은 확정된 해시를 받은 후 지급 해시 또는 `EXPIRED`를 기록한다. 두 기능은 각각 별도 플래그로 활성화한다. 앱의 로컬 직접 호출은 제거했다. 지급·반환이 `REJECTED`·`VOIDED`로 끝나면 `mentoring_threads.chain_failure_status`·`chain_failed_at`(V32)에 적고 재검사에서 뺀다(`MENTORING_RELEASE_FAILED`·`MENTORING_REFUND_FAILED` 로그). 스레드 상태는 바꾸지 않는다. `UNKNOWN`은 계속 재검사한다. **두 열을 `NULL`로 되돌리면 reconciler 가 같은 요청을 다시 확인하지만, Blockchain Service 의 그 요청이 여전히 `REJECTED`·`VOIDED`면 같은 답이 와서 곧바로 다시 표시된다** — Blockchain Service 에는 끝난 요청을 되살리는 경로가 없다. 실제 복구는 운영 재처리 API(§13 뒤 「멘토링 지급·반환 운영 재처리」)로 한다 — 체인 대조 뒤 미지급일 때만 같은 요청을 다시 연다(6단계 정책 9). 체인 쪽에서 이미 확정됐다면 두 열을 비울 때 `CONFIRMED`와 해시가 와서 지급이 기록된다.
- `app`의 Blockchain 모듈 코드 의존성은 제거했다. 기존 DB의 Flyway 이력은 보존하며 운영 데이터 이관과 Infra 배포 설정 전환은 아직 별도 작업이다. 기존 `06_Infra` 모놀리스 Compose는 `BLOCKCHAIN_ENABLED=true`를 넘기므로 그대로 사용하면 `app`이 기동하지 않는다. 이를 Blockchain Service + 원격 app 설정으로 바꾸기 전에는 운영에 적용하지 않는다.

## 1. 목적과 경계

모듈러 모놀리스에서는 `app` 어댑터가 Identity·Evaluation·Artwork·Studio와 Blockchain application service를 Java 호출로 연결한다. MSA 전환 뒤에는 이 직접 호출을 아래 내부 HTTP 계약으로 교체한다.

Blockchain Service는 전달받은 업무 snapshot으로 멱등 요청을 생성하고 listener 제출·receipt 확인을 담당한다. 다른 서비스 DB를 조회해 보상 자격, 작품 공개 상태 또는 지갑 소유권을 다시 판정하지 않는다.

이 문서는 Spring 서비스 사이의 계약이다. Node listener의 `/ops/**` 계약은 기존 Chain API 명세를 계속 사용한다.

## 2. 공통 규칙

### 접근 경로

```text
http://blockchain-service:8084/internal/v1/**
```

- 외부 Nginx/Gateway는 `/internal/**`를 `404`로 차단한다.
- 서비스 간 호출은 Docker network 또는 private network에서 직접 수행한다.
- 운영에서는 mTLS 또는 서비스별 자격 증명으로 교체할 수 있다. 전환기에는 `X-Internal-Api-Key`를 사용한다. 값은 listener의 `INTERNAL_KEY`와 분리된 `AICC_SERVICE_INTERNAL_KEY`다.

```http
X-Internal-Api-Key: ${AICC_SERVICE_INTERNAL_KEY}
X-Trace-Id: <호출 요청의 trace ID>
Content-Type: application/json
```

### 응답 형식

성공 응답은 기존 공통 envelope를 사용한다.

```json
{
  "data": {}
}
```

오류 응답은 `ApiErrorResponse`를 사용한다.

```json
{
  "code": "BLOCKCHAIN_IDEMPOTENCY_CONFLICT",
  "message": "같은 업무 식별자에 다른 요청 값이 전달되었습니다.",
  "traceId": "7dca...",
  "fields": [],
  "details": null
}
```

### 상태와 HTTP

| 상황 | HTTP |
| --- | ---: |
| 새 Request 생성 | `202 Accepted` |
| 동일 payload의 기존 Request 반환 | `200 OK` |
| 입력 검증 실패 | `400 Bad Request` |
| 같은 업무 ID에 다른 payload | `409 Conflict` |
| 내부 인증 실패 | `401 Unauthorized` |
| 요청 없음 | `404 Not Found` |
| listener/RPC를 호출할 수 없음 | `503 Service Unavailable` |

`202`와 `SUBMITTED`는 온체인 확정이 아니다. 호출자는 응답의 `status`를 기준으로 판단하고 필요하면 상태 조회 API를 사용한다.

## 3. 공통 Request 상태 응답

```json
{
  "data": {
    "requestId": "reward:session:123",
    "type": "SESSION_REWARD",
    "referenceType": "REWARD_CLAIM",
    "referenceId": "123",
    "status": "SUBMITTED",
    "created": true,
    "txHash": "0x...",
    "errorCode": null,
    "blockNumber": null,
    "confirmationCount": 0,
    "completedAt": null
  }
}
```

`status` 값은 현재 `BlockchainRequestStatus`와 동일하다.

```text
REQUESTED, SUBMITTING, SUBMITTED, CONFIRMING,
CONFIRMED, VOIDED, REJECTED, UNKNOWN
```

## 4. 가입 보상

Identity Service가 지갑 주소 저장을 완료한 뒤 호출한다. 지갑 저장 transaction 안에서 호출하지 않는다.

```http
POST /internal/v1/rewards/signup
```

```json
{
  "userId": "42",
  "walletAddress": "0x1234567890abcdef1234567890abcdef12345678"
}
```

멱등 계약:

```text
requestId = reward:accrued:{normalizedWalletAddress}
amount    = 40 CREW
```

`userId`는 추적 정보이며 canonical payload와 온체인 입력은 기존 구현처럼 정규화된 지갑 주소를 기준으로 한다. Identity Service 재시도는 동일 결과를 돌려받는다.

## 5. 세션 보상

Evaluation Service가 세션 완료 transaction을 커밋한 뒤 호출한다.

```http
POST /internal/v1/rewards/sessions
```

```json
{
  "claimId": "123",
  "userId": "42",
  "walletAddress": "0x1234567890abcdef1234567890abcdef12345678",
  "completedPairs": 10
}
```

검증:

- `claimId > 0`
- `completedPairs`는 `1..65535`
- `walletAddress`는 20-byte Ethereum 주소

멱등 계약:

```text
requestId        = reward:session:{claimId}
canonicalPayload = SESSION_REWARD|v1|{claimId}|{normalizedWallet}|{completedPairs}
```

`userId`는 추적 정보다. 같은 `claimId`에 지갑이나 완료 쌍 수가 다르면 `409 BLOCKCHAIN_IDEMPOTENCY_CONFLICT`다.

### 게임 보상

Evaluation Service가 게임 세트 완료를 커밋한 뒤 호출한다. 세션 보상과 별도 온체인 함수이며 토큰 금액을 그대로 넘긴다.

```http
POST /internal/v1/rewards/games
```

```json
{
  "claimId": 124,
  "userId": 42,
  "walletAddress": "0x1234567890abcdef1234567890abcdef12345678",
  "amountTokens": 5
}
```

`claimId > 0`, `userId > 0`, `amountTokens`는 `1..1000`이다. 같은 `claimId`에 주소나 금액이 달라지면 409다. 요청 ID는 `reward:game:{claimId}`이고 실제 보상 확정은 receipt polling이 처리한다.

## 6. 작품 등록

Artwork Service가 AI 분석·moderation·대표 Style·지갑 조건을 확인하고 metadata를 고정한 뒤 호출한다. Blockchain Service는 작품 테이블을 다시 조회하지 않는다.

```http
POST /internal/v1/work-registrations
```

```json
{
  "artworkId": "201",
  "styleId": 3,
  "contentHash": "64-character-lowercase-keccak256-hex-without-0x",
  "metadataHash": "64-character-lowercase-keccak256-hex-without-0x",
  "origin": "uploaded",
  "creatorAddress": "0x1234567890abcdef1234567890abcdef12345678",
  "metadataUri": "s3://aicc-artworks/metadata/201-v1.json"
}
```

검증과 멱등 계약은 현재 `WorkRegistrationPayload`를 그대로 사용한다.

```text
styleId          = 0..255
origin           = uploaded | generated
requestId        = work:register:{artworkId}
canonicalPayload = WORK_REGISTRATION|v1|{artworkId}|{styleId}|{contentHash}|
                   {metadataHash}|{origin}|{normalizedCreatorAddress}|{metadataUri}
```

같은 `artworkId`에 고정된 provenance 값이 달라지면 자동 갱신하지 않고 `409`로 중단한다.

### 작품 등록 상태 조회

```http
GET /internal/v1/work-registrations/{artworkId}
```

요청이 없으면 404다. 있으면 `WorkRegistrationStatus`의 `requestId`, `status`, `contentHash`, `metadataHash`, `metadataUri`, `txHash`, `contractAddress`, `blockNumber`, `confirmationCount`를 `{data: ...}`로 반환한다. `app`의 `GET /api/works/{workId}/provenance`는 원격 모드에서 이 값을 사용한다.

### 작품 등록 확정 전달 (Blockchain → Artwork)

전환 기간에는 기존 `app`이 수신하고, Artwork Service 추출 시 수신 코드와 `artwork_registration_inbox`를 함께 이동한다.

```http
POST /internal/v1/artworks/registrations/confirmed
X-Internal-Api-Key: ${AICC_SERVICE_INTERNAL_KEY}
```

```json
{
  "schemaVersion": 1,
  "eventId": "work-registration-confirmed:work:register:201",
  "requestId": "work:register:201",
  "artworkId": 201,
  "workId": "42",
  "confirmedAt": "2026-09-23T12:00:00Z"
}
```

수신부는 `requestId`·`eventId`·`artworkId`의 일치 여부를 검사한다. 같은 이벤트를 재전달하면 기존 결과를 반환하고, 같은 이벤트 ID에 다른 온체인 ID나 확정 시각이 오면 409다. 작품 ID와 inbox 기록은 한 DB 트랜잭션에서 갱신한다. 요청은 실제 DB를 수정하므로 임의의 작품 ID로 시험하지 않는다.

실제 확정 건이 생겼을 때 수동 확인할 위치:

```sql
-- Blockchain DB: 전달 성공 시 delivered_at이 채워진다.
SELECT event_id, delivery_attempts, delivered_at
FROM work_registration_confirmation_outbox
WHERE request_id = 'work:register:201';

-- Artwork DB: inbox와 작품의 온체인 ID가 같은 건을 가리킨다.
SELECT event_id, artwork_id, work_id FROM artwork_registration_inbox
WHERE request_id = 'work:register:201';
SELECT id, onchain_work_id, onchain_confirmed_at FROM artworks WHERE id = 201;
```

## 7. Request 상태 조회

```http
GET /internal/v1/requests/{requestId}
```

`requestId`에는 `:`가 포함되므로 Client는 path segment를 URL encoding한다.

```text
reward%3Asession%3A123
work%3Aregister%3A201
```

응답은 3절의 공통 Request 상태 응답을 사용한다. 조회 자체가 listener 제출을 다시 실행하지 않는다.

### 확인된 투표·게임 보상 거래 해시 배치 조회

```http
POST /internal/v1/requests/confirmed-tx-hashes:batch-get
Content-Type: application/json

{"requestIds":["reward:session:123","reward:game:124"]}
```

`1..50`개의 세션·게임 보상 request ID만 받는다. 응답 `data`는 확인된 요청 ID에서 거래 해시로 가는 JSON 객체다. 요청이 없거나 아직 확정되지 않은 ID는 객체에서 빠진다. 이 POST는 조회 전용이며 listener 제출·DB 변경을 하지 않는다. 기존 내부 인증 키가 필요하다. Identity 원격 모드는 가입 보상에 기존 `GET /internal/v1/requests/reward:accrued:{walletAddress}`를 사용하고, 화면에 표시할 투표·게임 행의 해시만 이 배치 API로 조회한다. 원격 서비스가 응답하지 않으면 불완전한 토큰 내역을 반환하지 않고 오류를 전달한다.

## 8. 토큰 잔액 조회

```http
GET /internal/v1/wallets/{walletAddress}/token-balance
```

```json
{
  "data": {
    "walletAddress": "0x1234567890abcdef1234567890abcdef12345678",
    "amountRaw": "120000000000000000000",
    "decimals": 18,
    "symbol": "CREW",
    "blockNumber": "94821"
  }
}
```

- `amountRaw`와 `blockNumber`는 JavaScript 정밀도 손실을 피하기 위해 문자열이다. `blockNumber`는 잔액 조회 직후 읽은 최신 블록 높이이며, 잔액을 읽은 블록과 정확히 동일하다는 보장은 없다.
- Studio Service는 사람이 읽는 단위로 바꾸기 전에 `decimals`를 확인한다.
- RPC 장애를 잔액 0으로 처리하지 않고 `503`으로 반환한다.
- 컨트랙트 주소가 비어 있거나 RPC가 실패하면 `503`이다. 지갑 주소 형식이 잘못되면 `400`이다. 이 GET은 체인 상태를 변경하지 않는다.

## 9. Studio 소각 영수증 검증

```http
GET /internal/v1/receipts/{txHash}/studio-burn?walletAddress={walletAddress}&amountTokens={amountTokens}
```

- `txHash`는 32바이트 16진수 해시, `walletAddress`는 20바이트 16진수 주소, `amountTokens`는 양의 정수다.
- 영수증이 아직 없으면 `{ "data": { "status": "PENDING" } }`, 올바른 `CrewToken.spend()` 영수증이면 `CONFIRMED`다.
- 영수증은 있지만 토큰 컨트랙트·지갑·금액·생성 사유가 맞지 않으면 `400`이다. RPC 장애·컨트랙트 주소 미설정은 `503`이다.
- 읽기 전용이며 체인 트랜잭션을 발행하지 않는다. 정산 확정은 Studio DB에서만 수행한다.

### 프롬프트 열람권 확인

```http
GET /internal/v1/prompt-unlocks/{artworkId}/access?buyerAddress={walletAddress}
```

- `PaidUnlock.hasAccess(artworkId, buyerAddress)`를 읽어 `{ "data": { "hasAccess": true|false } }`로 돌려준다.
- `artworkId`는 양의 정수, `buyerAddress`는 20바이트 16진수 주소다. 형식이 틀리면 `400`, `CONTRACT_UNLOCK_ADDRESS` 미설정·RPC 장애는 `503`이다.
- 읽기 전용이다. 호출하는 `app`(`PromptUnlockService.record`)은 이 응답을 기다리는 동안 DB 트랜잭션을 열지 않고, `true`일 때만 `prompt_unlocks`에 기록한다.

## 10. 멘토링 예치 영수증 검증

```http
GET /internal/v1/receipts/{txHash}/mentoring-escrow?menteeAddress={menteeAddress}&mentorAddress={mentorAddress}
```

- 아직 영수증이 없으면 `data.status=PENDING`, 유효한 `MentoringEscrow.Requested` 이벤트가 있으면 `CONFIRMED`와 문자열 `requestId`·`deadline`, 숫자 `styleId`·`price`를 반환한다.
- 영수증은 있지만 지갑·컨트랙트·이벤트가 다르면 `400`, RPC 장애나 컨트랙트 주소 미설정은 `503`이다.
- 조회 자체는 체인이나 DB를 변경하지 않는다. 기존 `POST /api/mentorings`가 검증 뒤 앱 DB에 요청을 기록한다. 동일한 예치 번호의 재요청은 같은 요청으로 취급한다.

## 11. 멘토링 거절 영수증 검증

```http
GET /internal/v1/receipts/{txHash}/mentoring-decline?requestId={requestId}
```

- `requestId`는 MentoringEscrow가 발급한 양의 정수이며 문자열로 전달한다. 아직 영수증이 없으면 `data.status=PENDING`, 해당 예치 번호의 유효한 `Declined` 이벤트가 있으면 `CONFIRMED`다.
- 영수증은 있지만 이벤트·컨트랙트·예치 번호가 다르면 `400`, RPC 장애나 컨트랙트 주소 미설정은 `503`이다. 조회는 체인과 DB를 변경하지 않는다.
- 앱은 검증 뒤 해당 요청 행을 잠그고 `PENDING` 상태와 예치 번호를 재확인한 다음 `DECLINED`로 바꾼다. 그 사이 다른 처리가 끝났다면 거절하지 않는다.

## 12. 멘토링 지급 의도와 확정

```http
POST /internal/v1/mentorings/releases
Content-Type: application/json

{"threadId": 42, "escrowRequestId": 7}
```

- 답변이 앱 DB에 확정된 뒤 앱만 호출해야 한다. Blockchain Service는 앱 DB를 조회하지 않으므로 답변 여부를 독자적으로 판정할 수 없다. 내부 키를 가진 호출자를 신뢰하는 전환기 계약이다.
- `requestId=mentoring:release:{escrowRequestId}`, `referenceType=MENTORING_ESCROW`, `referenceId={escrowRequestId}`로 `blockchain_requests`에 `REQUESTED`를 기록한다. canonical payload는 `MENTORING_RELEASE|v1|{escrowRequestId}|{threadId}`다. 같은 예치 번호와 스레드는 재호출해도 한 건이고, 다른 스레드면 `409`다.
- `escrowRequestId`는 현재 Node listener의 JavaScript 정수 계약 때문에 1부터 `9007199254740991`까지만 허용한다. 범위를 벗어나면 `400`이다.
- `aicc.blockchain.mentoring-release.enabled=true`일 때만 이 API를 받는다. 앱과 Blockchain Service 양쪽에서 명시적으로 켜야 한다. 기본값은 `false`다.
- 앱은 답변 DB 커밋 후 이 API로 지급 의도를 보내고, 전송이 실패해도 `ANSWERED`이면서 지급 해시가 없는 요청을 주기적으로 재검사한다. 재검사는 같은 의도를 조회·저장하는 호출이며 체인에 직접 재제출하지 않는다.
- Blockchain Service worker가 `REQUESTED`를 listener의 `release`로 제출한다. listener 응답이 불명확하면 `UNKNOWN`으로 멈추고 자동 재제출하지 않는다. 명시적 거절은 `REJECTED`다. 운영자가 체인과 listener 상태를 확인해야 한다.
- 제출된 거래는 기존 영수증 polling에서 MentoringEscrow 주소, 성공 여부, `Released` 이벤트의 예치 번호와 양수 금액을 확인한 뒤 `CONFIRMED`로 기록한다. 앱 재검사가 확인된 거래 해시를 `mentoring_threads.settle_tx_hash`에 기록한다. 답변 직후에는 해시가 비어 있을 수 있다.
- 지급을 켜기 전에 이미 저장된 `mentoring:release:*` 의도가 있는지 점검해야 한다. 이 worker를 켜면 기존 `REQUESTED`도 제출 대상이다.

## 13. 멘토링 기한 만료 반환

```http
POST /internal/v1/mentorings/refunds
Content-Type: application/json

{"threadId": 42, "escrowRequestId": 7}
```

- 앱은 `PENDING` 또는 `ACCEPTED` 요청의 만료 시각이 지난 것을 DB 잠금으로 재확인한 뒤 호출한다. 답변과 수락은 만료 시각 이후 허용하지 않는다. Blockchain Service는 앱 DB를 조회하지 않으며, 컨트랙트가 실제 deadline 경과와 예치 상태를 최종 검증한다.
- `requestId=mentoring:refund:{escrowRequestId}`와 `MENTORING_REFUND|v1|{escrowRequestId}|{threadId}` payload로 멱등 저장한다. 동일 예치 번호의 다른 스레드는 `409`다. listener의 JavaScript 정수 계약 때문에 예치 번호는 1부터 `9007199254740991`까지만 허용한다.
- 앱과 Blockchain Service 양쪽에 `MENTORING_REFUND_ENABLED=true`를 명시해야 한다. 기본값은 `false`다. Blockchain Service worker가 `REQUESTED`를 listener의 `refund`로 제출하며, 불명확한 응답은 `UNKNOWN`으로 멈추고 자동 재제출하지 않는다.
- 기존 영수증 polling이 MentoringEscrow 주소와 해당 예치 번호의 `Refunded` 이벤트를 확인한 뒤 `CONFIRMED`로 기록한다. 앱은 이 결과를 재검사하여 거래 해시와 `EXPIRED` 상태를 함께 기록한다. 제출만 됐거나 영수증이 아직 없으면 `PENDING`/`ACCEPTED`로 남는다.
- 활성화 전에 기존 `mentoring:refund:*`의 `REQUESTED`를 점검한다. 켜면 기존 요청도 제출된다. 이 API는 실제 토큰을 반환하므로 내부 인증이 필요하다.

### 멘토링 지급·반환 운영 재처리 (6단계 정책 9)

```http
POST /internal/v1/mentorings/{releases|refunds}/{escrowRequestId}/reprocess
Content-Type: application/json

{"operator": "admin:7"}
```

- `REJECTED`·`VOIDED` 로 끝난 멘토링 지급·반환 요청을 **자동으로 다시 보내지 않는다.** 운영자가 mentoring-service 관리자 API(`POST /api/admin/mentorings/{threadId}/chain-failures/reprocess`, 사유 필수)로 부를 때만 이 API 가 불린다.
- Blockchain Service 는 먼저 체인의 `MentoringEscrow.requests(escrowRequestId)` 상태 칸을 읽는다(`eth_call`, selector `0x81d12c58`, 여섯 번째 워드). **`Requested`(아직 잠겨 있음, 미지급)일 때만** 같은 요청을 `REQUESTED` 로 다시 연다(`outcome=REOPENED`). 다음 제출은 같은 요청의 새 시도(attempt)로 나가고 이전 시도 기록은 남는다. 컨트랙트도 `Requested` 가 아니면 되돌리므로 이중 지급은 없다.
- 체인이 `Released`·`Declined`·`Refunded`·`None` 이면 DB 와 체인이 어긋난 것이다. 아무것도 바꾸지 않고 `outcome=INVESTIGATE` 와 `chainStatus` 를 준다 — 운영자가 조사한다. 끝난 실패가 아니면 `NOT_FAILED`, 요청이 없으면 `NOT_FOUND`(둘 다 바꾸지 않음). 체인을 읽지 못하면 `503` 이고 바꾸지 않는다. 다만 부르는 쪽 읽기 제한(10초) 뒤에 다시 열기가 커밋될 수 있어, 부르는 쪽이 `503` 을 받았어도 이미 열렸을 수 있다 — 다시 부르면 `NOT_FAILED`(요청 상태 REQUESTED 등)로 확인되고 mentoring-service 가 그때 실패 표시를 지운다.
- 응답: `{requestId, outcome, requestStatus(다시 열기 전), chainStatus}`. 누른 사람·사유·결과는 mentoring-service 가 `mentoring.chain_reprocess_audits`(V54)에 남긴다(503 도 `UNAVAILABLE` 로 남는다). `REOPENED` 면 mentoring-service 가 스레드의 실패 표시(V32)를 지워 재확인 worker 가 새 시도의 결과(`CONFIRMED` 면 지급 해시)를 받는다. 스레드 상태나 요청 상태를 손으로 바꾸는 SQL 은 쓰지 않는다.

## 14. timeout과 재시도

- Client 권장 connect timeout: `2s`
- Client 권장 read timeout: `10s`
- `GET` 상태·잔액 조회는 짧은 backoff로 재시도할 수 있다.
- `POST`는 연결 실패만 보고 무조건 재전송하지 않는다.
- timeout 뒤에는 deterministic `requestId`로 상태를 조회한다.
- 상태가 없을 때만 동일 payload로 POST를 재시도한다.
- `UNKNOWN`은 listener가 requestId 조회·멱등 계약을 제공하기 전까지 자동 재제출하지 않는다.

## 15. 구현 순서

1. Blockchain Service에 내부 인증 filter와 DTO 추가
2. 가입·세션 보상 Controller를 기존 application service에 연결
3. 작품 등록 Controller를 `WorkRegistrationService`에 연결
4. 공통 Request 상태 조회 projection 추가
5. Token `balanceOf` 조회 Controller 추가
6. Identity/Evaluation/Artwork/Studio의 직접 Java adapter를 내부 HTTP client로 교체
7. 다른 서비스 module dependency와 교차 DB 접근 제거

Controller가 구현되기 전에는 이 문서의 endpoint가 존재한다고 간주하지 않는다.

## 16. 관련 문서

- [MSA 전환 설계](msa-migration-design.md)
- [Blockchain Client 설계](blockchain-client-design.md)
- [Blockchain 보상 연동](blockchain-reward-design.md)
- [블록체인 후속 확인 사항](blockchain-open-items.md)
