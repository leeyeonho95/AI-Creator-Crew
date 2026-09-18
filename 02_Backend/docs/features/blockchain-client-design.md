# Blockchain Client 및 가입 보상 연동 설계

- 상태: Draft
- Jira: [S15P21A302-221](https://ssafy.atlassian.net/browse/S15P21A302-221)
- 브랜치: `feat/BE/blockchain-client`
- 담당: 서동호
- 최종 수정일: 2026-09-16

## 1. 목적

Spring Boot가 블록체인 개인키를 소유하지 않은 채 내부 `chain-listener`에 쓰기 요청을 전달하고, SSAFY Chain 공개 RPC에서 트랜잭션 영수증을 확인할 수 있는 공통 연동 기반을 만든다.

이 브랜치에서는 공통 기반의 첫 사용 사례로 지갑 주소와 함께 계정이 최초 생성된 사용자에게 가입 보상 40 CREW를 한 번 지급하는 흐름까지 구현한다. 이후 투표·게임 보상, 작품 등록, 시즌 봉인, 멘토링은 이 모듈의 Client와 Request/Attempt 상태 모델을 재사용한다.

## 2. 범위 및 제외 범위

### 2.1 포함 범위

- `modules/blockchain` 패키지와 공통 Port 구성
- `chain-listener` 내부 API용 HTTP Client
- `X-Internal-Api-Key` 자동 첨부
- listener timeout 및 오류 응답 변환
- SSAFY Chain JSON-RPC Client
- `eth_getTransactionReceipt`, `eth_blockNumber` 호출
- `SUBMITTED`, `CONFIRMING`, `CONFIRMED`, `VOIDED` 상태 판정
- 논리적 블록체인 Request와 실제 전송 Attempt 이력 저장
- `POST /ops/reward/accrued` 가입 보상 요청
- 동일 지갑에 대한 가입 보상 멱등성
- 설정 검증, 단위 테스트 및 통합 테스트

### 2.2 제외 범위

- 사용자 지갑 주소 저장: `S15P21A302-219`, `feat/BE/wallet-address`
- 투표·게임 보상 자격과 ID 발급: `S15P21A302-220`, `feat/BE/blockchain-reward`
- 작품 지문 등록: `S15P21A302-234`, `feat/BE/work-registry`
- AI 생성 토큰 hold: `S15P21A302-222`, `feat/BE/token-hold`
- 시즌·체크포인트 봉인: `S15P21A302-223`, `feat/BE/season-sealing`
- PaidUnlock 및 MentoringEscrow 연동
- MetaMask UI와 사용자 트랜잭션 서명
- 지갑 소유권 서명 검증
- Spring의 블록체인 개인키 보관
- Kafka와 별도 메시지 브로커 도입
- 범용 Outbox와 자동 가스 조정

현재 listener에는 Spring의 `requestId`가 전달되지 않으므로 timeout으로 결과가 불명확한 Attempt는 자동 재전송하지 않는다. 다중 Attempt 구조는 향후 listener가 requestId 기반 조회·멱등 계약 또는 replacement 정보를 제공할 때 안전하게 이력을 남기기 위한 기반이다.

## 3. 현재 구조

### 3.1 Spring Boot

- Java 21, Spring Boot 4.1.1 기반 Gradle 멀티모듈 프로젝트다.
- `modules:blockchain`에 listener·RPC Client와 Request/Attempt 영속 기반을 구현한다.
- 실행 모듈 `app`이 `identity`, `artwork`, `evaluation`, `blockchain` 모듈을 조합한다.
- JPA, Validation, Spring MVC, 공통 오류 응답 기반은 이미 있다.
- 현재 Flyway migration은 V1~V5까지 적용 대상이며 이 브랜치에서 V6 Request/Attempt 테이블을 추가한다.
- 지갑 주소 저장과 계정 생성 트리거 연결은 `feat/BE/wallet-address` 결과에 의존한다.

### 3.2 Chain Listener

- Docker 내부 주소는 `http://chain-listener:3000`이다.
- 실제 Express 쓰기 경로는 `/ops/**`이며 `/chain` prefix를 붙이지 않는다.
- 모든 쓰기 요청은 `X-Internal-Api-Key`로 인증한다.
- listener가 프로젝트에서 유일하게 relayer 개인키를 소유한다.
- listener는 쓰기 전 `staticCall`로 dry-run하고, 성공하면 트랜잭션을 전송한다.
- 성공 응답 `202 {txHash, status:"pending"}`은 브로드캐스트 접수만 의미한다.
- `/chain/read/**`는 폐쇄됐으며 Spring은 공개 RPC에서 receipt를 직접 확인한다.

### 3.3 온체인 계약

- 네트워크: SSAFY Chain
- chain ID: `31221`
- RPC: `https://rpc.ssafy-blockchain.com`
- 토큰: `CrewToken`, 18 decimals
- 컨트랙트 주소의 정본: `03_Chain/contracts/deployments/ssafy.json`
- 가입 보상 함수는 listener의 `/ops/reward/accrued`를 통해 호출한다.
- 컨트랙트의 `accruedSettled(address)`가 주소당 중복 지급을 최종 차단한다.

## 4. 확정 정책

| 항목 | 결정 |
|---|---|
| Spring의 체인 쓰기 | `chain-listener` 내부 API 사용 |
| Spring의 receipt 조회 | SSAFY Chain 공개 RPC 직접 사용 |
| 사용자 자산 이동 서명 | MetaMask에서 사용자 직접 수행 |
| 개인키 보관 | listener만 보관 |
| 내부 인증 헤더 | `X-Internal-Api-Key` |
| 실제 listener prefix | `/ops` |
| 가입 보상 | 지갑 주소당 40 CREW, 한 번 |
| listener 202 의미 | 제출됨, 확정 아님 |
| 확정 기준 | 기본 3 confirmations |
| 토큰 요청 단위 | wei가 아닌 10진 문자열 `"40"` |
| DB 금액 단위 | 이번 가입 보상은 고정 문자열 `"40"`; 범용 금액 저장 시 최소 단위 `numeric(78,0)` 사용 |
| 재시도 | timeout/5xx는 상태를 보존하고 즉시 무한 재시도하지 않음 |
| 멱등 키 | 정규화된 지갑 주소 기반 |
| 잔액 정본 | `CrewToken.balanceOf(address)` |

## 5. 시스템 구조

```text
Identity / 후속 도메인
        |
        | BlockchainCommandGateway
        v
+---------------- modules:blockchain ----------------+
| BlockchainRequestService                           |
|   |                                                |
|   +--> Request/Attempt Repository ------> PostgreSQL|
|   |                                                |
|   +--> ChainListenerClient --------------------+    |
|   |                                            |    |
|   +--> ChainRpcClient ----------------------+  |    |
+---------------------------------------------|--|----+
                                              |  |
                receipt 조회                  |  | 쓰기 요청
                                              v  v
                           SSAFY Chain RPC   chain-listener
                                                  |
                                                  | relayer 서명
                                                  v
                                             SSAFY Chain
```

`modules:blockchain`은 Identity Entity나 Artwork Entity를 직접 참조하지 않는다. 호출 도메인은 사용자 ID, 지갑 주소, 업무 참조 ID처럼 필요한 값만 Command로 전달한다.

## 6. 가입 보상 흐름

```text
지갑 연결 API       Blockchain Module      PostgreSQL       Listener       SSAFY RPC
    |                       |                  |               |               |
    |-- 보상 요청 --------->|                  |               |               |
    |                       |-- 멱등 조회 ---->|               |               |
    |                       |-- REQUESTED ---->|               |               |
    |                       |--------------------------------->|               |
    |                       |  POST /ops/reward/accrued        |               |
    |                       |<------------- 202 + txHash ------|               |
    |                       |-- SUBMITTED --->|               |               |
    |<-- pending 결과 ------|                  |               |               |
    |                       |                  |               |               |
    |                       |----------------------------------------------->|
    |                       |       eth_getTransactionReceipt               |
    |                       |<-----------------------------------------------|
    |                       |-- CONFIRMING/CONFIRMED/VOIDED -->|             |
```

지갑 저장 트랜잭션에서는 외부 listener 응답을 기다리지 않는다. `WalletLinkOrchestrationService`는 지갑 저장이 커밋된 다음 멱등 가입 보상 Request를 별도 트랜잭션으로 저장하고 listener에 제출한다. 따라서 listener 또는 블록체인 장애가 지갑 연결을 롤백하거나 `PATCH /api/users/me/wallet`을 실패로 바꾸지 않는다.

실제 연결 순서는 다음과 같다.

1. `WalletLinkService`가 최초 지갑 주소를 저장하고 커밋한다.
2. `AccruedRewardService.requestSignupReward(userId, walletAddress)`가 주소 기반 멱등 Request를 저장한다.
3. `AccruedRewardSubmissionService`가 트랜잭션 밖에서 listener에 제출한다.
4. listener 장애가 발생해도 지갑은 유지하고 Request/Attempt 상태와 서버 로그에서 결과를 추적한다.
5. 같은 주소 연결 요청은 기존 Request 상태를 사용하며 이미 제출된 보상을 다시 전송하지 않는다.

## 7. 내부 Java 계약

### 7.1 외부 도메인용 Port

```java
public interface BlockchainCommandGateway {

    BlockchainSubmission requestAccruedReward(
            String requestId,
            Long userId,
            String walletAddress,
            String amount
    );

    TransactionReceiptResult getTransactionReceipt(String txHash);
}
```

가입 보상 전용 서비스는 외부 도메인이 listener 세부사항을 알지 않게 한다.

```java
public interface AccruedRewardService {

    AccruedRewardResult requestSignupReward(
            Long userId,
            String walletAddress
    );
}
```

### 7.2 Listener Client

```java
interface ChainListenerClient {

    ListenerSubmissionResponse claimAccruedReward(
            AccruedRewardRequest request
    );
}
```

```java
record AccruedRewardRequest(
        String address,
        String amount
) {
}

record ListenerSubmissionResponse(
        String txHash,
        String status
) {
}
```

### 7.3 RPC Client

```java
interface ChainRpcClient {

    Optional<RpcTransactionReceipt> getTransactionReceipt(String txHash);

    long getLatestBlockNumber();
}
```

Spring MVC 기반 현재 구조에 맞춰 listener와 RPC 모두 `RestClient`로 구현한다. 이 브랜치에서는 Spring이 ABI를 사용해 컨트랙트 함수를 직접 호출하지 않으므로 Web3j를 추가하지 않는다.

## 8. 외부 API 계약

### 8.1 가입 보상 요청

```http
POST http://chain-listener:3000/ops/reward/accrued
X-Internal-Api-Key: ${INTERNAL_KEY}
Content-Type: application/json
```

```json
{
  "address": "0x1234567890abcdef1234567890abcdef12345678",
  "amount": "40"
}
```

성공:

```http
HTTP/1.1 202 Accepted
```

```json
{
  "txHash": "0x...",
  "status": "pending"
}
```

주요 오류:

| HTTP | code | 처리 |
|---:|---|---|
| 400 | `VALIDATION_ERROR` | 내부 요청 버그, 자동 재시도하지 않음 |
| 400 | `ACCRUED_TOO_LARGE` | 금액 정책 오류, 자동 재시도하지 않음 |
| 409 | `ALREADY_SETTLED` | 재호출 중단, 온체인 상태 대조 필요 |
| 409 | `SUPPLY_CAP_EXCEEDED` | 운영 확인 필요 |
| 503 | `NOT_DEPLOYED` | 환경·배포 설정 확인 필요 |
| timeout | 응답 없음 | 전송 여부 불명 상태로 보존 |
| 5xx | 응답 또는 없음 | 제한된 backoff 대상 |

listener 코드에는 `{"code": ...}`와 `{"error":{"code": ...}}` 두 응답 형태가 있으므로 Client의 오류 파서는 양쪽을 지원한다.

### 8.2 Receipt 조회

```json
{
  "jsonrpc": "2.0",
  "id": 1,
  "method": "eth_getTransactionReceipt",
  "params": ["0x..."]
}
```

판정 규칙:

| RPC 결과 | 내부 상태 |
|---|---|
| `result = null` | `SUBMITTED` |
| receipt `status = 0x0` | `VOIDED` |
| receipt `status = 0x1`, confirmations 미달 | `CONFIRMING` |
| receipt `status = 0x1`, confirmations 충족 | `CONFIRMED` |

```text
confirmations = latestBlock - receipt.blockNumber + 1
```

## 9. 데이터베이스 설계

### 9.1 마이그레이션

```text
V7_1__create_blockchain_requests.sql
```

### 9.2 테이블

기존 ERD의 Request/Attempt 분리 원칙을 유지한다.

- `blockchain_requests`: 한 번의 논리적 업무 요청, 멱등성 key, 불변 payload와 최종 상태
- `blockchain_transaction_attempts`: 실제 listener 전송 시도별 txHash, receipt와 오류 이력
- `request_id`는 UUID가 아니라 업무 의미를 가진 `varchar(120)` 멱등성 key로 저장한다.
- `reference_type`과 `reference_id`로 지갑, 보상 청구, 작품, 시즌, Batch, Snapshot을 공통 참조한다.
- 세션·게임 보상은 Vote 기능에서 생성할 `reward_claims.id`를 `REWARD_CLAIM`으로 참조하고, 가입 보상은 지갑 주소를 `WALLET`로 참조한다.
- `canonical_payload`는 재전송 시 원본 입력을 재현하고 `payload_hash`를 다시 검증하기 위해 저장한다.
- 현재 listener의 제출 응답에는 컨트랙트 주소와 nonce가 없으므로 Attempt의 두 컬럼은 nullable이다.
- `final_attempt_id`는 `CONFIRMED` 상태에서만 지정하고 최종 성공 Attempt를 가리킨다.

가입 보상의 업무 참조는 다음과 같다.

```text
requestType   = ACCRUED_REWARD
referenceType = WALLET
referenceId   = 소문자로 정규화한 walletAddress
requestId     = reward:accrued:{walletAddress}
```

DB는 토큰 잔액을 저장하지 않는다. 두 테이블은 외부 연동 요청과 트랜잭션 시도 이력만 저장한다.

## 10. 도메인 상태 및 전이

```text
REQUESTED
   |
   v
SUBMITTING
   |\
   | +-- 동기 4xx/영구 오류 ------> REJECTED
   | +-- timeout/결과 불명 --------> UNKNOWN
   |
   +-- 202 + txHash --------------> SUBMITTED
                                        |
                                        +-- receipt 없음 ------> SUBMITTED
                                        +-- 컨펌 미달 ----------> CONFIRMING
                                        +-- status 0x1 --------> CONFIRMED
                                        +-- status 0x0 --------> VOIDED
```

허용 전이:

- `REQUESTED -> SUBMITTING`
- `SUBMITTING -> SUBMITTED | UNKNOWN | REJECTED`
- `SUBMITTED -> CONFIRMING | CONFIRMED | VOIDED`
- `CONFIRMING -> CONFIRMED | VOIDED`
- `UNKNOWN`은 listener에 멱등성 조회 계약이 추가되기 전까지 자동 전이하거나 재전송하지 않는다.

`CONFIRMED`, `VOIDED`, `REJECTED`는 이번 구현의 terminal 상태다. terminal 상태는 일반 서비스 코드에서 이전 상태로 되돌리지 않는다.

## 11. 멱등성·동시성·재시도

### 11.1 멱등성

- 가입 보상은 정규화된 지갑 주소당 하나의 Request만 생성한다.
- 같은 `requestId`와 같은 payload 요청은 기존 operation을 반환한다.
- 같은 `requestId`와 다른 payload는 `IDEMPOTENCY_CONFLICT`로 거부한다.
- 애플리케이션 조회만으로 중복을 막지 않고 DB unique constraint를 최종 방어선으로 사용한다.

가입 보상의 payload hash 입력은 일반 JSON 직렬화 결과를 사용하지 않고 고정된 canonical text를 사용한다.

```text
ACCRUED_REWARD|v1|{normalizedWalletAddress}|40
```

해시는 SHA-256 hex로 저장한다. 이 값은 온체인 컨트랙트 hash가 아니라 Spring 내부 멱등성 검사용이다.

### 11.2 동시성

- Worker가 operation을 가져갈 때 행 잠금 또는 조건부 상태 변경을 사용한다.
- `REQUESTED -> SUBMITTING` 변경에 성공한 Worker만 외부 요청을 수행한다.
- 동일 지갑에 대한 동시 생성은 unique constraint 충돌을 기존 operation 조회로 변환한다.

### 11.3 재시도

| 상황 | 자동 재시도 |
|---|---|
| 연결 실패, DNS, listener 5xx | 제한된 exponential backoff |
| read timeout | 즉시 재시도 금지, `UNKNOWN`으로 보존 |
| 400 입력 오류 | 하지 않음 |
| 409 `ALREADY_SETTLED` | 하지 않음, 온체인 확인 대상으로 기록 |
| 503 `NOT_DEPLOYED` | 하지 않음, 설정 오류로 기록 |
| mined revert | 하지 않음 |
| receipt 없음 | 전송 재시도가 아니라 receipt 조회만 반복 |

timeout은 listener가 트랜잭션을 보냈지만 응답만 유실됐을 가능성이 있다. listener API에는 `requestId` 기반 조회가 없으므로 무조건 같은 요청을 다시 전송하지 않는다. 데모에서는 `UNKNOWN`을 운영 확인 대상으로 남기고, 후속으로 listener의 idempotency/조회 계약을 추가한다.

## 12. 설정 설계

`application.yml`:

```yaml
aicc:
  blockchain:
    enabled: ${BLOCKCHAIN_ENABLED:false}
    chain-id: ${CHAIN_ID:31221}
    confirmations: ${CHAIN_CONFIRMATIONS:3}
    contracts:
      crew-token-address: ${CONTRACT_TOKEN_ADDRESS:}
    listener:
      base-url: ${CHAIN_LISTENER_BASE_URL:http://chain-listener:3000}
      internal-api-key: ${INTERNAL_KEY:}
      connect-timeout: ${CHAIN_LISTENER_CONNECT_TIMEOUT:2s}
      read-timeout: ${CHAIN_LISTENER_READ_TIMEOUT:10s}
    rpc:
      url: ${CHAIN_RPC_URL:https://rpc.ssafy-blockchain.com}
      connect-timeout: ${CHAIN_RPC_CONNECT_TIMEOUT:2s}
      read-timeout: ${CHAIN_RPC_READ_TIMEOUT:10s}
    polling:
      enabled: ${CHAIN_RECEIPT_POLL_ENABLED:true}
      fixed-delay: ${CHAIN_RECEIPT_POLL_DELAY:10s}
      batch-size: ${CHAIN_RECEIPT_POLL_BATCH_SIZE:20}
```

정책:

- local에서는 `BLOCKCHAIN_ENABLED=false`로 애플리케이션을 실행할 수 있다.
- `enabled=true`일 때 base URL, RPC URL, API key, chain ID, CrewToken 주소와 polling 설정을 검증한다.
- 블록체인 연동이 활성화된 상태에서 `INTERNAL_KEY`가 비어 있으면 시작을 실패시킨다.
- 설정과 로그 어디에도 relayer private key를 추가하지 않는다.
- API key와 Authorization 계열 Header를 로그에 출력하지 않는다.

## 13. 오류 처리

| Spring code | 의미 |
|---|---|
| `BLOCKCHAIN_LISTENER_UNAVAILABLE` | listener 연결 실패 또는 5xx |
| `BLOCKCHAIN_LISTENER_TIMEOUT` | 응답을 받지 못해 전송 여부 불명 |
| `BLOCKCHAIN_RPC_UNAVAILABLE` | receipt RPC 호출 실패 |
| `BLOCKCHAIN_CONTRACT_NOT_DEPLOYED` | listener `NOT_DEPLOYED` |
| `BLOCKCHAIN_REQUEST_INVALID` | listener 요청 검증 실패 |
| `BLOCKCHAIN_TRANSACTION_INVALID` | txHash 또는 receipt 형식 오류 |
| `BLOCKCHAIN_TRANSACTION_VOIDED` | mined transaction revert |
| `BLOCKCHAIN_IDEMPOTENCY_CONFLICT` | 같은 requestId에 다른 payload |
| `REWARD_ALREADY_SETTLED` | 해당 주소의 accrued 보상 소진 |
| `REWARD_SUPPLY_CAP_EXCEEDED` | 토큰 전체 발행 한도 초과 |

외부 listener의 메시지를 사용자 API 응답에 그대로 노출하지 않는다. 내부 로그에는 trace ID, operation ID, HTTP status, error code만 남기며 API key와 전체 요청 Header는 남기지 않는다.

## 14. 보안 고려사항

- `/ops/**`는 Nginx를 거치지 않고 Docker 내부망에서만 접근한다.
- `X-Internal-Api-Key`는 환경변수로만 주입한다.
- Spring은 relayer 및 사용자 개인키를 저장하지 않는다.
- Client 로그에서 내부 API key를 마스킹한다.
- wallet address는 저장 전에 소문자로 정규화된 값을 받는다.
- txHash는 `^0x[0-9a-fA-F]{64}$`로 검증한다.
- RPC 응답을 신뢰하기 전에 요청 txHash와 receipt txHash 일치를 확인한다.
- 설정한 chain ID와 실제 RPC의 `eth_chainId`를 기동 health check 또는 별도 점검에서 비교한다.
- 가입 보상 요청 자격은 외부 요청 body가 아니라 서버가 확인한 최초 계정 생성과 저장된 지갑 주소에서 나온다.

## 15. 테스트 계획

### 15.1 설정 테스트

- `enabled=false`일 때 외부 Client 없이 Context가 시작된다.
- `enabled=true`이고 API key가 없으면 설정 검증에 실패한다.
- chain ID, confirmation 수, timeout 값의 범위를 검증한다.

### 15.2 Listener Client 테스트

| 입력/상황 | 기대 결과 |
|---|---|
| 정상 accrued 요청 | API key Header와 `{address, amount}`가 정확히 전달됨 |
| 202 pending | 유효한 txHash 반환 |
| txHash 형식 오류 | `BLOCKCHAIN_TRANSACTION_INVALID` |
| 400 `VALIDATION_ERROR` | 재시도 불가 오류 |
| 409 `ALREADY_SETTLED` | `REWARD_ALREADY_SETTLED` |
| 503 `NOT_DEPLOYED` | 설정/배포 오류 |
| connect failure | 재시도 가능 오류 |
| read timeout | `UNKNOWN`, 즉시 재전송하지 않음 |
| 중첩/비중첩 error JSON | 동일한 내부 오류로 변환 |

### 15.3 RPC Client 테스트

- receipt가 `null`이면 `SUBMITTED` 유지
- `status=0x0`이면 `VOIDED`
- `status=0x1`이고 컨펌 미달이면 `CONFIRMING`
- `status=0x1`이고 컨펌 충족이면 `CONFIRMED`
- hex block number를 `long`으로 변환
- JSON-RPC error 응답을 `BLOCKCHAIN_RPC_UNAVAILABLE`로 변환

### 15.4 도메인 및 DB 테스트

- 같은 지갑의 가입 보상 요청은 하나만 생성
- 동일 request ID와 동일 payload는 기존 결과 반환
- 동일 request ID와 다른 payload는 충돌
- txHash unique constraint 적용
- 허용되지 않은 상태 전이 차단
- terminal 상태 역행 차단
- 두 Worker가 같은 요청을 동시에 제출하지 않음

### 15.5 애플리케이션 통합 테스트

- 가입 보상 요청 저장 후 listener 202를 받아 `SUBMITTED`가 됨
- listener 실패가 계정 생성 결과를 롤백하지 않음
- receipt polling으로 `CONFIRMED` 전이
- 애플리케이션 재시작 후 `SUBMITTED` request와 attempt 재조회

실제 SSAFY Chain에 쓰는 테스트는 기본 자동 테스트에서 제외한다. 별도 환경변수로 명시적으로 활성화한 수동 smoke test만 허용한다.

## 16. 구현 대상 파일 및 순서

### 16.1 실제 구현 파일

```text
02_Backend/app/src/main/resources/db/migration/
  V7_1__create_blockchain_requests.sql

02_Backend/modules/blockchain/src/main/java/com/ssafy/aicc/blockchain/
  application/
    AccruedRewardService.java
    DefaultAccruedRewardService.java
    AccruedRewardSubmissionService.java
    BlockchainSubmissionTransaction.java
    BlockchainReceiptService.java
    BlockchainReceiptTransaction.java
    BlockchainReceiptPollingService.java
    BlockchainReceiptPollingTransaction.java
  domain/
    BlockchainRequest.java
    BlockchainRequestStatus.java
    BlockchainRequestType.java
    BlockchainReferenceType.java
    BlockchainTransactionAttempt.java
    BlockchainAttemptStatus.java
  repository/
    BlockchainRequestRepository.java
    BlockchainTransactionAttemptRepository.java
  client/
    ChainListenerClient.java
    RestChainListenerClient.java
    AccruedRewardRequest.java
    ListenerSubmissionResponse.java
    ChainRpcClient.java
    JsonRpcChainRpcClient.java
    RpcTransactionReceipt.java
  config/
    BlockchainProperties.java
    BlockchainClientConfiguration.java
    BlockchainSchedulingConfiguration.java
```

요청·응답 record와 연동 전용 예외는 각 `application`, `client` 패키지에 함께 둔다.
현재 작업 방침에 따라 자동 테스트 파일은 추가하지 않고 수동 검증 항목을 검증 문서에 기록한다.

### 16.2 변경 파일

- `02_Backend/.env.example`
- `02_Backend/app/src/main/resources/application.yml`
- `02_Backend/docs/verification/S15P21A302-221.md`
- `06_Infra/.env.example`
- `06_Infra/docker-compose.yml`
- `06_Infra/README.md`

### 16.3 구현 순서

```text
[완료] 설정 Properties와 검증
→ [완료] Listener Client와 오류 변환
→ [완료] RPC Receipt Client
→ [완료] DB migration과 Request/Attempt Entity
→ [완료] 멱등 가입 보상 Request 저장 Service
→ [완료] listener 제출 처리
→ [완료] receipt 갱신 및 polling 처리
→ [완료] 배포 환경변수 연결
→ [대기] wallet-address 신규 사용자 생성 흐름과 연결
→ [대기] 실제 listener/RPC 수동 통합 검증
```

## 17. 완료 조건과 미결정 사항

### 17.1 완료 조건

- [x] Spring이 내부 API key를 포함해 `/ops/reward/accrued`를 호출한다.
- [x] 가입 보상 금액은 서버 고정값 `40`이며 클라이언트 입력을 받지 않는다.
- [x] HTTP 202를 최종 성공으로 처리하지 않는다.
- [x] txHash와 Request/Attempt 상태가 PostgreSQL에 저장된다.
- [x] 공개 RPC receipt로 `CONFIRMING`, `CONFIRMED`, `VOIDED`를 구분한다.
- [x] 동일 지갑의 가입 보상 요청이 멱등하게 처리된다.
- [x] timeout 시 중복 전송하지 않고 결과 불명 상태를 보존한다.
- [ ] listener와 RPC 장애가 계정 생성을 롤백하지 않는다.
- [x] API key와 개인키가 로그·응답·저장소에 노출되지 않는다.
- [ ] 실제 listener, RPC, PostgreSQL을 사용한 수동 통합 검증이 통과한다.
- [x] 설정 및 연동 문서가 실제 코드와 일치한다.

체크된 항목은 코드 구현과 정적 대조가 완료됐다는 의미다. 실제 네트워크와 DB를 사용하는 결과는
`docs/verification/S15P21A302-221.md`의 수동 검증 항목을 완료한 뒤 최종 확정한다.

### 17.2 미결정 사항

1. `wallet-address` 구현 병합 후 계정 생성 트랜잭션에서 가입 보상 Request를 함께 저장하는 실제 모듈 연결 방식
2. listener timeout으로 `UNKNOWN`이 된 요청의 운영 대조 방식. listener에 requestId 기반 조회가 생기기 전에는 자동 재전송하지 않는다.
3. `409 ALREADY_SETTLED`를 온체인 확인 후 어떤 최종 상태로 기록할지

receipt polling은 이 브랜치에서 활성화한다. `SUBMITTED`, `CONFIRMING`만 조회하고
`next_retry_at` 예약에 성공한 Worker만 RPC를 호출한다. 이 작업은 receipt 조회만 반복하며 listener로 거래를 재전송하지 않는다.

현재 `feat/BE/wallet-address`에는 설계 문서만 있고 지갑 저장·신규 사용자 생성 연동 코드가 없다.
따라서 이 브랜치에서는 Identity 코드를 추측해 수정하지 않는다. 구현이 병합된 뒤 Request 저장은 사용자 생성 트랜잭션 안에서,
listener 제출은 커밋 이후에 실행되도록 연결한다.

### 17.3 향후 확장

listener가 nonce, contract address 또는 replacement 정보를 응답하기 시작하면 Attempt의 nullable 필드를 채우고 replacement 전이를 활성화한다.

## 18. 관련 문서

- [블록체인 연동 후속 확인 사항](blockchain-open-items.md)
- [Backend 외부 서비스 연동 설계](../integration-design.md)
- [Backend API 명세](../api-specification.md)
- [Backend DB migration 계획](../database/migration-plan.md)
- [블록체인 Backend 연동 요청](../../../03_Chain/docs/백엔드_연동_요청.md)
- [Chain API 명세 v2](../../../03_Chain/docs/Chain_API_명세_v2.md)
- [Chain Listener README](../../../03_Chain/listener/README.md)
- [Chain 기술 스펙](../../../03_Chain/docs/블록체인_기술_스펙.md)
- Jira [S15P21A302-219](https://ssafy.atlassian.net/browse/S15P21A302-219)
- Jira [S15P21A302-220](https://ssafy.atlassian.net/browse/S15P21A302-220)
- Jira [S15P21A302-221](https://ssafy.atlassian.net/browse/S15P21A302-221)
- Jira [S15P21A302-234](https://ssafy.atlassian.net/browse/S15P21A302-234)
