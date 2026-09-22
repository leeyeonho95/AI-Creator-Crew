# 블록체인 보상 연동 설계

- 상태: 구현 중
- Jira: [S15P21A302-220](https://ssafy.atlassian.net/browse/S15P21A302-220)
- 브랜치: `feat/BE/blockchain-reward`
- 담당: 서동호
- 최종 수정일: 2026-09-17

## 1. 목적

Evaluation이 세션 완료 시 생성한 보상 청구를 `CrewToken.claimSessionReward`까지 연결한다. Spring은 보상 자격과 청구 ID를 결정하고, `chain-listener`는 relayer 서명과 트랜잭션 전송을, 컨트랙트는 중복 지급·일일 한도·총 발행량 한도를 책임진다.

이번 브랜치는 이미 구현된 다음 기반을 이어 붙이는 작업이다.

- Evaluation의 `RewardPort`와 `play_sessions.reward_claim_id`
- Identity의 사용자별 `wallet_address`
- Blockchain의 `blockchain_requests`, `blockchain_transaction_attempts`
- Blockchain의 listener/RPC Client와 receipt polling
- Listener의 `POST /ops/reward/session-claim`

핵심 결과는 `NoopRewardPort`를 실제 블록체인 어댑터로 교체하고, 동일 세션 완료 요청이 반복되거나 동시에 들어와도 온체인 보상 청구가 하나만 생성되게 하는 것이다.

## 2. 관련 문서와 정본

| 구분 | 문서/코드 | 이 설계에서 사용하는 내용 |
|---|---|---|
| 공통 블록체인 기반 | [blockchain-client-design.md](blockchain-client-design.md) | Request/Attempt 상태, listener/RPC 오류 정책, receipt 확정 기준 |
| 지갑 연결 | [wallet-address-design.md](wallet-address-design.md) | 지갑 정규화, 사용자당 한 주소, 지갑 미연결 상태 |
| 투표 세션 | [evaluation/api.md](evaluation/api.md) | `finish` API와 보상 응답 계약 |
| Evaluation 구조 | [evaluation/README.md](evaluation/README.md) | `RewardPort`, 모듈 경계, 완료 처리 |
| Listener 계약 | `03_Chain/docs/Chain_API_명세_v2.md` | `/ops/reward/session-claim` 요청·응답 |
| 온체인 정본 | `03_Chain/contracts/contracts/CrewToken.sol` | `claimSessionReward`, 보상률과 한도 |

문서와 코드가 충돌하면 실행 코드인 `CrewToken.sol`과 listener route를 우선한다. 현재 컨트랙트 기준 세션 보상은 한 쌍당 2 CREW이며, `pairCount`만 listener에 전달하면 컨트랙트가 금액을 계산한다.

## 3. 현재 구현 상태

### 3.1 이미 구현됨

- 세션 최초 완료 시 공용 시퀀스 `reward_claim_id_seq`에서 청구 ID를 발급한다. `local` 프로필은 운영 체인의 낮은 ID와 충돌하지 않도록 시퀀스 값을 `BLOCKCHAIN_TEST_CLAIM_ID_MIN`부터 시작하는 테스트 범위로 변환하고, 그 외 프로필은 시퀀스 값을 그대로 사용한다.
- 발급한 ID는 `play_sessions.reward_claim_id`에 유일하게 저장된다.
- 완료 트랜잭션 커밋 후 `RewardPort.requestSessionReward(claimId, userId, completedPairs)`를 호출한다.
- 동시 `finish` 요청은 같은 보상 포트를 호출하되, 동일 `reward_claim_id`의 Request와 제출은 하나만 유지한다.
- Blockchain DB는 `SESSION_REWARD`와 `REWARD_CLAIM` 타입을 이미 허용한다.
- listener 인증, timeout 분류, 트랜잭션 영수증 확인과 confirmation polling이 구현되어 있다.
- Listener와 컨트랙트에는 세션 보상 API가 구현되어 있다.
- `ChainListenerClient`가 `/ops/reward/session-claim`을 호출할 수 있다.
- 세션 보상 canonical payload를 만들고 `blockchain_requests`에 멱등하게 저장할 수 있다.

### 3.2 아직 연결되지 않음

- Spring의 `CrewToken.balanceOf` 조회가 없어 `tokenBalance`는 현재 0이다.

## 4. 범위

### 4.1 포함 범위

1. 세션 보상 listener Client 계약 추가
2. 세션 보상 Request 생성과 payload 멱등 검증
3. 세션 보상 제출과 상태 기록
4. Identity 지갑 조회와 Evaluation `RewardPort`를 연결하는 app 어댑터
5. 최초 및 반복 `finish`의 보상 상태 응답
6. 지갑 연결 완료 후 가입 보상 40 CREW Request 생성·제출 연결
7. 동시성, 멱등성, 장애 시나리오 테스트
8. 관련 API/기능 문서의 임시 no-op 설명 갱신

### 4.2 제외 범위

- ~~안목 게임 보상: 게임 완료 API가 실제 구현될 때 같은 구조로 확장한다.~~ → **2026-09-21 창구 구현, 2026-09-22 `app` 어댑터 연결 완료.** 8.3과 [game-reward-design.md](game-reward-design.md) 참조. 게임 도메인(세트·문항)은 여전히 범위 밖이다.
- AI 생성 토큰 hold·spend
- 작품 온체인 등록, 시즌·체크포인트 봉인, 멘토링 Escrow
- MetaMask 서명과 지갑 소유권 검증
- 보상 정책을 관리하는 운영자 API
- 범용 메시지 브로커 또는 Outbox 도입
- listener의 `requestId` 기반 멱등 처리와 timeout 요청 자동 재전송
- 과거 미지급 세션 일괄 보정 배치

## 5. 책임 경계

| 계층 | 책임 | 하지 않는 일 |
|---|---|---|
| Evaluation | 세션 완료, `completedPairs`, 공용 `claimId` 확정 | 지갑·listener·컨트랙트 직접 접근 |
| App adapter | `userId`로 지갑 조회, Evaluation과 Blockchain 연결 | 온체인 상태 머신 구현 |
| Blockchain | 멱등 Request/Attempt 저장, listener 제출, receipt 확인 | 세션 완료 여부 재판정, Identity Entity 의존 |
| chain-listener | 내부 키 인증, dry-run, relayer 서명·전송 | 보상 자격 판정 |
| CrewToken | claim 중복, 일일 한도, 총량 한도 검증 및 mint | Spring 세션의 진위 확인 |

`modules:blockchain`은 `modules:identity`나 `modules:evaluation`에 의존하지 않는다. 두 모듈을 조합하는 코드는 현재 `NoopRewardPort`가 있는 `app` 모듈에 둔다.

## 6. 확정 설계

### 6.1 온체인 세션 ID

Listener 요청의 `sessionId`에는 `play_sessions.id`나 Redis의 문자열 `session_key`가 아니라 `reward_claim_id`를 사용한다.

근거는 다음과 같다.

- 컨트랙트의 `rewardedSessions`는 세션과 게임이 같은 숫자 키 공간을 사용한다.
- `reward_claim_id_seq`는 이를 위해 만든 공용 시퀀스다.
- DB에 저장되므로 재시도할 때 같은 값을 복원할 수 있다.
- 내부 DB PK나 Redis 키를 온체인 계약에 노출하지 않는다.

### 6.2 listener 요청

```http
POST /ops/reward/session-claim
X-Internal-Api-Key: ${INTERNAL_KEY}
Content-Type: application/json
```

```json
{
  "voterAddress": "0x1234567890abcdef1234567890abcdef12345678",
  "sessionId": 123,
  "pairCount": 10
}
```

성공 응답의 `202`는 mint 확정이 아니라 트랜잭션 브로드캐스트 성공을 뜻한다.

```json
{
  "txHash": "0x...64 hex characters...",
  "status": "pending"
}
```

### 6.3 멱등 키와 canonical payload

```text
requestType     = SESSION_REWARD
referenceType   = REWARD_CLAIM
referenceId     = {claimId}
requestId       = reward:session:{claimId}
canonicalPayload= SESSION_REWARD|v1|{claimId}|{normalizedWallet}|{completedPairs}
payloadHash     = sha256(canonicalPayload)
```

동일 `claimId`가 다시 들어오면 기존 Request를 반환한다. 같은 `claimId`인데 지갑 주소나 `completedPairs`가 다르면 단순 재요청이 아니라 데이터 무결성 오류이므로 `BlockchainIdempotencyConflictException`으로 중단한다.

`pairCount`는 listener의 `uint16` 범위에 맞춰 `1..65535`만 허용한다. 현재 pick이 없는 세션은 보상 포트를 호출하지 않으므로 0은 정상 세션 보상 payload가 아니다.

### 6.4 보상 금액

Spring은 금액을 listener로 보내지 않는다.

```text
예상 보상 = completedPairs × 2 CREW
```

실제 지급 여부는 컨트랙트의 일일 한도와 총량 한도를 통과하고 트랜잭션이 확정돼야 알 수 있다. 따라서 예상 금액과 확정 지급 금액을 같은 의미로 취급하지 않는다.

### 6.5 지갑 미연결

지갑이 없는 사용자는 listener에 제출할 수 없다.

- 블록체인 Request를 만들지 않는다.
- `finish` 자체와 투표 데이터 저장은 성공한다.
- 응답은 `tokensEarned = 0`, `tokenBalance = 0`, `withheldReason = WALLET_NOT_LINKED`로 한다.
- 이번 브랜치에서는 과거 미연결 세션을 지갑 연결 후 자동 합산 지급하지 않는다.

현재 컨트랙트의 `claimAccruedReward`는 최신 주석 기준 가입 보상 40 CREW를 주소당 한 번 지급하는 용도다. 존재하지 않는 `token_ledger`를 이번 브랜치에서 임의로 도입하거나 세션 보상을 accrued 지급에 섞지 않는다.

### 6.6 상태별 `finish` 응답

첫 `finish`와 반복 `finish` 모두 같은 `claimId`로 RewardPort를 조회한다. RewardPort 내부 멱등성이 중복 제출을 차단한다.

| Request 상태 | `tokensEarned` | `tokenBalance` | `withheldReason` |
|---|---:|---:|---|
| 지갑 미연결 | 0 | 0 | `WALLET_NOT_LINKED` |
| `REQUESTED`, `SUBMITTING`, `SUBMITTED`, `CONFIRMING` | 0 | 0 | `REWARD_PENDING` |
| `CONFIRMED` | `completedPairs × 2` | 아래 잔액 정책 참고 | `null` |
| `REJECTED` + `ALREADY_REWARDED` | `completedPairs × 2` | 아래 잔액 정책 참고 | `null` |
| `REJECTED` + `DAILY_CAP_EXCEEDED` | 0 | 0 | `DAILY_REWARD_CAP_EXCEEDED` |
| 그 밖의 `REJECTED`, `VOIDED` | 0 | 0 | `REWARD_FAILED` |
| `UNKNOWN` | 0 | 0 | `REWARD_STATUS_UNKNOWN` |
| 블록체인 비활성화 | 0 | 0 | `REWARD_NOT_CONNECTED` |

`ALREADY_REWARDED`는 컨트랙트가 동일 `claimId`의 과거 성공을 보장하는 충돌이므로 성공과 같은 의미로 해석한다. 다만 이 경우 현재 Request에 txHash가 없을 수 있어 운영 로그에 별도 표시한다.

### 6.7 잔액 정책

현재 `ChainRpcClient`는 receipt와 최신 블록 번호만 조회하고 `CrewToken.balanceOf`는 구현하지 않았다. 이 브랜치에서 잔액 조회까지 구현하면 `CONFIRMED` 또는 `ALREADY_REWARDED` 결과에 실제 온체인 잔액을 반환한다.

잔액 조회가 실패했다고 보상 성공을 실패로 바꾸지 않는다. 그 경우 `tokensEarned`는 확정 금액을 반환하고 `tokenBalance`는 기존 API 호환값 0을 반환하며 경고 로그를 남긴다. 장기적으로는 `tokenBalance`를 nullable로 바꾸는 API 버전 변경이 더 정확하다.

## 7. 처리 흐름

### 7.1 세션 최초 완료

```text
Client       Evaluation       App Adapter       Identity       Blockchain       Listener       RPC
  |              |                |                |                |                |           |
  |-- finish --->|                |                |                |                |           |
  |              |-- 세션 완료/claimId 저장 ------>| DB COMMIT      |                |           |
  |              |-- RewardPort ->|                |                |                |           |
  |              |                |-- wallet 조회 ->|               |                |           |
  |              |                |<-- address -----|               |                |           |
  |              |                |-- request --------------------->| REQUESTED      |           |
  |              |                |                                 |-- submit ----->|           |
  |              |                |                                 |<-- 202/txHash --|           |
  |              |                |                                 | SUBMITTED       |           |
  |<-- REWARD_PENDING ------------|                                 |                |           |
  |                               |                                 |-- poll receipt ------------>|
  |                               |                                 |<- receipt/blocks ------------|
  |                               |                                 | CONFIRMED       |           |
```

세션 완료 DB 트랜잭션과 listener HTTP 호출을 한 트랜잭션으로 묶지 않는다. 외부 장애로 세션 완료가 롤백되어서는 안 된다.

### 7.2 반복 완료 요청

1. `PlayFinishTransaction.complete`가 저장된 `rewardClaimId`를 반환한다.
2. `PlayFinishService`는 `firstCompletion` 여부와 관계없이 RewardPort를 호출한다.
3. RewardPort는 `reward:session:{claimId}`를 조회한다.
4. 기존 payload와 입력을 검증한다.
5. 이미 제출된 요청은 재전송하지 않고 현재 상태를 응답으로 변환한다.
6. `REQUESTED`이며 아직 Attempt가 없는 경우에만 제출을 시도한다.

이 구조는 “최초 호출 직후 프로세스가 종료되어 Request만 남은 상황”을 사용자의 반복 `finish`로 복구할 수 있다.

### 7.3 지갑 연결과 가입 보상

지갑 연결 성공은 블록체인 장애와 분리한다.

1. `WalletLinkService`가 지갑을 저장하고 flush한다.
2. app 조합 계층이 `AccruedRewardService.requestSignupReward(userId, walletAddress)`를 호출해 `REQUESTED`를 남긴다.
3. DB 커밋 후 `AccruedRewardSubmissionService.submit(requestId)`를 호출한다.
4. listener 실패 시 지갑 연결은 유지하고 Request 상태로 추적한다.
5. 동일 주소 재호출은 `reward:accrued:{address}` 멱등 키로 한 건만 유지한다.

Identity 모듈이 Blockchain 모듈을 직접 참조하지 않도록 `WalletLinkedEvent`와 app listener를 사용하거나, app에 orchestration service를 둔다. 현재 Controller가 `WalletLinkService`를 직접 호출하므로 구현 복잡도가 낮은 app orchestration service 방식을 우선한다.

## 8. Java 계약

### 8.1 Listener Client

```java
public interface ChainListenerClient {

    ListenerSubmissionResponse claimAccruedReward(AccruedRewardRequest request);

    ListenerSubmissionResponse claimSessionReward(SessionRewardRequest request);
}
```

```java
public record SessionRewardRequest(
        String voterAddress,
        long sessionId,
        int pairCount
) {
}
```

### 8.2 Blockchain application service

```java
public interface SessionRewardService {

    SessionRewardResult request(
            long claimId,
            String walletAddress,
            int completedPairs
    );
}
```

`SessionRewardResult`는 최소한 `requestId`, `status`, `created`, `errorCode`를 제공한다. app 어댑터는 이 결과를 Evaluation의 `RewardOutcome`으로 변환한다.

### 8.3 안목 게임 보상 (2026-09-21 추가)

```java
public interface GameRewardService {

    GameRewardResult request(
            long claimId,
            String walletAddress,
            int amountTokens
    );
}
```

**`SessionRewardService`에 금액 인자를 더하지 않고 따로 둔다.** 이유는 셋이다.

| | 세션 보상 | 게임 보상 |
|---|---|---|
| 컨트랙트 함수 | `claimSessionReward(주소, 세션, 쌍수)` | `claimGameReward(주소, 세트, 금액)` |
| listener 경로 | `POST /ops/reward/session-claim` | `POST /ops/reward/game` |
| 금액을 정하는 곳 | 컨트랙트(쌍당 2 T) | **오프체인.** 난이도별 2·5·9 T |

그리고 한 서비스에 금액을 얹으면 기존 `SESSION_REWARD` 요청의 canonical payload 모양이 바뀐다. 이미 DB에 쌓인 요청의 해시가 전부 어긋나므로 그 길은 쓸 수 없다.

**금액은 canonical payload에 들어간다.**

```text
GAME_REWARD|v1|{claimId}|{walletAddress}|{amountTokens}
requestId = reward:game:{claimId}
```

빠뜨리면 같은 세트를 다른 금액으로 다시 요청해도 「이미 처리된 요청」으로 조용히 통과하고 처음 넣은 금액이 지급된다. 넣어 두면 그런 재요청이 `BlockchainIdempotencyConflictException`으로 드러난다.

금액은 **정수 토큰**이다. listener가 `parseUnits(amount, 18)`로 wei 환산하므로 `GameRewardRequest.amount`는 10진 **문자열**이어야 한다 — 숫자로 보내면 `VALIDATION_ERROR`다. 상한은 세트당 1,000 T이며 자릿수를 잘못 넘긴 요청이 체인까지 가지 않게 막는 값이다.

`claimId`는 `RewardClaimIdGenerator`(공용 `reward_claim_id_seq`)에서 받는다. 6.1의 근거가 그대로 적용된다 — 세션과 게임이 같은 숫자 키 공간을 쓴다.

제출은 `GameRewardSubmissionService.submit(requestId)`이고 확정은 기존 영수증 폴링이 맡는다. `BlockchainReceiptService`가 이미 `GAME_REWARD`를 CrewToken 주소로 매핑하고 있어 따로 붙일 것이 없다.

**게임 도메인은 여기 없다.** 세트·문항 테이블과 정답 판정은 범위 밖이고, 난이도에서 금액을 정하는 것도 부르는 쪽 몫이다. 이 절이 여는 것은 「금액을 받아 체인으로 보내는 창구」뿐이다.

### 8.3 App adapter

```java
@Component
class BlockchainRewardAdapter implements RewardPort {

    private final UserRepository userRepository;
    private final SessionRewardService sessionRewardService;

    @Override
    public RewardOutcome requestSessionReward(
            long claimId,
            long userId,
            int completedPairs
    ) {
        // 사용자와 지갑 조회
        // SessionReward Request 생성 또는 기존 상태 조회
        // 필요할 때만 listener 제출
        // Evaluation 응답 모델로 변환
    }
}
```

블록체인 비활성 환경에서는 기존 no-op 구현을 사용한다. 두 구현이 동시에 Bean으로 등록되지 않도록 `@ConditionalOnProperty`와 `matchIfMissing` 조건을 서로 배타적으로 둔다.

## 9. 저장 모델

기존 테이블을 그대로 사용하므로 이번 기능만을 위한 migration은 필요하지 않다.

### 9.1 `blockchain_requests` 예시

| 컬럼 | 값 |
|---|---|
| `request_id` | `reward:session:123` |
| `request_type` | `SESSION_REWARD` |
| `reference_type` | `REWARD_CLAIM` |
| `reference_id` | `123` |
| `canonical_payload` | `SESSION_REWARD\|v1\|123\|0xabc...\|10` |
| `payload_hash` | canonical payload의 SHA-256 |
| `status` | `REQUESTED`부터 상태 전이 |

### 9.2 상태 전이

```text
REQUESTED
   |
   v
SUBMITTING ---- permanent 4xx/409 ----> REJECTED
   |
   +---------- timeout/5xx -----------> UNKNOWN
   |
   v
SUBMITTED -> CONFIRMING -> CONFIRMED
                 |
                 +------ reverted ----> VOIDED
```

`UNKNOWN` 요청은 listener가 Spring `requestId` 조회·멱등 계약을 지원하기 전까지 자동 재전송하지 않는다. timeout 직전에 이미 체인 전송이 됐을 수 있기 때문이다.

## 10. 오류 변환

| Listener/내부 상황 | Request 상태 | 사용자 응답 의미 |
|---|---|---|
| 202 `pending` | `SUBMITTED` | `REWARD_PENDING` |
| 400 validation / `INVALID_AMOUNT` | `REJECTED` | `REWARD_FAILED` |
| 409 `ALREADY_REWARDED` | 성공으로 정규화 | 이미 지급됨 |
| 409 `DAILY_CAP_EXCEEDED` | `REJECTED` | `DAILY_REWARD_CAP_EXCEEDED` |
| 503/5xx | `UNKNOWN` | `REWARD_STATUS_UNKNOWN` |
| connect/read timeout | `UNKNOWN` | `REWARD_STATUS_UNKNOWN` |
| receipt status `0x0` | `VOIDED` | `REWARD_FAILED` |
| confirmation 기준 충족 | `CONFIRMED` | 지급 확정 |

보상 연동 예외는 `finish` 전체를 5xx로 만들지 않는다. 투표 완료와 작품 결과 공개는 정상 반환하고, 보상 필드로 상태를 전달한다. 단, 같은 `claimId`에 payload가 달라지는 내부 무결성 위반은 로그·모니터링에서 즉시 발견할 수 있도록 예외를 숨기지 않는다.

## 11. 예상 변경 파일

### 11.1 Blockchain 모듈

```text
modules/blockchain/src/main/java/.../blockchain/
  application/
    SessionRewardPayload.java
    SessionRewardService.java
    DefaultSessionRewardService.java
    SessionRewardSubmissionService.java
    SessionRewardResult.java
    GameRewardPayload.java                   # 2026-09-21
    GameRewardService.java                   # 2026-09-21
    DefaultGameRewardService.java            # 2026-09-21
    GameRewardSubmissionService.java         # 2026-09-21
    GameRewardResult.java                    # 2026-09-21
    GameRewardSubmission.java                # 2026-09-21
  client/
    SessionRewardRequest.java
    GameRewardRequest.java                   # 2026-09-21
    ChainListenerClient.java                 # 메서드 추가
    RestChainListenerClient.java             # 경로 추가
  application/
    BlockchainSubmissionTransaction.java     # session prepare 공통화/추가
```

### 11.2 App 조합 계층

```text
app/src/main/java/.../
  evaluation/adapter/
    BlockchainRewardAdapter.java
    NoopRewardPort.java                      # 비활성 조건 추가
  identity/application 또는 adapter/
    WalletLinkOrchestrationService.java      # 가입 보상 연결
```

### 11.3 Evaluation 모듈

```text
modules/evaluation/src/main/java/.../
  application/
    PlayFinishService.java                   # 반복 요청도 저장 상태 조회
    RewardPort.java                          # 상태 상수/계약 보강
```

기존 구조를 재사용할 수 없는 명확한 이유가 나오기 전에는 보상 전용 새 테이블을 추가하지 않는다.

## 12. 검증 설계

이 기능은 프로젝트 작업 지침에 따라 자동 테스트를 새로 추가하지 않고, 변경 모듈 컴파일과 local 검증 화면, DB 및 txHash 확인으로 검증한다.

### 12.1 멱등 Request 저장 확인

1. `/dev/blockchain-test`에서 테스트 전용 청구 ID `9,000,000,000,000~9,999,999,999,999`를 입력한다.
2. `DB 요청만 저장`을 누르고 응답의 `created=true`, `status=REQUESTED`를 확인한다.
3. 같은 값을 다시 저장해 `created=false`인지 확인한다.
4. `blockchain_requests`에서 동일 `request_id`가 한 행뿐인지 확인한다.
5. 같은 청구 ID의 지갑 주소나 pair 수를 바꾸면 멱등 충돌로 거부되는지 확인한다.

### 12.2 listener 직접 연결 확인

1. 테스트 전용 청구 ID를 입력한다.
2. `실제 세션 보상 전송`을 눌러 `202`, `txHash`, `pending`을 확인한다.
3. 동일 청구 ID 재호출이 `ALREADY_REWARDED`로 거부되는지 확인한다.

### 12.3 실제 업무 흐름 확인

1. `BLOCKCHAIN_ENABLED=true`와 listener/RPC/contract 환경 변수를 설정한다.
2. 테스트 사용자에게 지갑을 연결한다.
3. 가입 보상 Request와 txHash를 확인한다.
4. 투표 세션을 완료한다.
5. `blockchain_requests`의 `SESSION_REWARD`와 Attempt txHash를 확인한다.
6. explorer 또는 RPC에서 `RewardClaimed` 이벤트와 잔액을 확인한다.
7. 같은 `finish`를 다시 호출해 추가 mint가 없는지 확인한다.

## 13. 구현 순서

1. `SessionRewardRequest`와 listener Client 호출을 추가한다. (완료)
2. `SessionRewardPayload`와 Request 멱등 저장을 구현한다. (완료)
3. session 제출 처리를 기존 `BlockchainSubmissionTransaction`에 연결한다. (완료)
4. app의 `BlockchainRewardAdapter`에서 사용자 지갑 조회를 연결한다. (완료)
5. `PlayFinishService` 반복 호출이 기존 보상 상태를 읽도록 수정한다. (완료)
6. 상태별 `RewardOutcome`과 API 문서를 갱신한다. (완료)
7. 지갑 연결 orchestration에 가입 보상 생성·제출을 연결한다. (완료)
8. 단위·통합·동시성 테스트를 추가한다.
9. 실제 listener와 테스트 체인에서 end-to-end 검증한다.

## 14. 완료 조건

- [ ] 세션 완료 시 `POST /ops/reward/session-claim`이 정확한 payload로 한 번 호출된다.
- [ ] 온체인 `sessionId`로 `reward_claim_id`를 사용한다.
- [ ] 동일 claim의 Request와 실제 제출이 중복 생성되지 않는다.
- [ ] listener 202를 지급 확정으로 오인하지 않는다.
- [ ] receipt polling으로 최종 상태를 기록한다.
- [ ] 지갑 미연결·일일 한도·실패·불명 상태가 서로 구분된다.
- [ ] 블록체인 장애가 세션 완료나 지갑 연결을 롤백하지 않는다.
- [ ] 반복 `finish`가 저장된 보상 상태를 반환한다.
- [ ] 지갑 연결 시 가입 보상 40 CREW 흐름이 실제 제출까지 연결된다.
- [ ] 블록체인 비활성 로컬 환경에서 애플리케이션이 정상 기동한다.
- [ ] 변경 모듈 컴파일과 local 화면·DB·txHash 수동 검증이 완료된다.

## 15. 후속 결정이 필요한 항목

| 항목 | 현재 결정 | 후속 검토 |
|---|---|---|
| 지갑 미연결 상태에서 얻은 과거 보상 | 지급하지 않고 `WALLET_NOT_LINKED` | 투표 자체 제한 또는 별도 ledger 도입 여부 |
| `tokenBalance` 실패 표현 | 기존 타입 호환을 위해 0 | nullable 또는 별도 `balanceStatus` 도입 |
| `UNKNOWN` 자동 복구 | 재전송하지 않음 | listener requestId 멱등/조회 API 이후 재시도 |
| 보상 상태 조회 API | 반복 `finish`에서 조회 | 별도 reward status endpoint 필요 여부 |
| 게임 보상 | **2026-09-22 연결 완료.** `BlockchainGameRewardAdapter`가 `GameRewardService`를 거쳐 `/ops/reward/game`으로 제출한다. 설계는 [game-reward-design.md](game-reward-design.md) | 게임 API 응답에 보상 상태를 싣는 건은 FE 계약이라 열려 있다 |
