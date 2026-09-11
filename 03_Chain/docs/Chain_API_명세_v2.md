# Spring ↔ Node 블록체인 서비스 REST API 명세 v2 (S15P21A302-154)

> v1 → v2: 독립 기술 검토(`Chain_API_명세_v1_기술검토.md`) 반영판. 바뀐 것만 표시했고, 나머지는 v1과 동일.
> 대상: `블록체인_기술_스펙.md` §6-1~6-8을 154번 1차 하위작업 기준으로 엔드포인트 단위로 재구성한 문서. 스펙 본문과 갈리면 스펙 §6이 원본.
>
> 컨트랙트 구현 상태(2026-09-11): `SeasonRegistry`는 SSAFY 체인에 배포·검증 완료(-159 완료). `CrewToken`(-156)은
> 컨트랙트 코드·테스트 완료, 실배포 대기. `WorkRegistry`(-157)는 컨트랙트 코드·테스트·배포 스크립트 완료, 실배포 대기.
> `MentoringEscrow`(-207) 미착수. `/chain/ops/token/*`·`/chain/tx/*`는 컨트랙트가 나오기 전까지 요청/응답 포맷
> 합의용 초안이며, **§8에 정리된 항목은 서동호님(Spring)과 별도로 맞춰야 한다.**

## 0. 라우팅 3분류 (스펙 §6-2)

| 접두사 | 성격 | 외부 노출 | 인증 |
| --- | --- | --- | --- |
| `/chain/read/` | 조회 전용 | 공개 | 없음 |
| `/chain/tx/` | 사용자 본인 자산 이동 서명 제출 | 공개 | **JWT** (v2에서 확정 — §5) |
| `/chain/ops/` | 지급·봉인·정산 | **차단됨.** Nginx에서 절대 프록시하지 않는다 | 내부 API 키 |

> **v2 수정.** `/chain/ops/`는 라우팅 표에만 존재하는 "외부에서는 항상 404/차단"인 접두사이고, 실제로 호출되는 경로가 아니다.
> Spring이 실제로 호출하는 대상은 **Node 서비스 자체의 내부 라우트**(`http://node:3000/ops/...` — `/chain` 접두사 없음)이며
> Docker 내부망을 통해 Nginx를 거치지 않고 직접 도달한다(스펙 §6-2 원문). 이 문서의 `/chain/ops/*` 표기는 "Nginx 라우팅
> 분류상 성격"을 나타내는 것이지 실제 호출 URL이 아니다 — 아래 각 엔드포인트의 실제 호출 주소는 `http://node:3000/ops/...` 형태다.
>
> **🔴 미결 (2026-09-11, 이연호 확인)** — `/chain/read/`도 같은 종류의 문제가 남아 있다. `06_Infra/nginx/conf.d/app.conf`에는
> 현재 `/chain/` location 자체가 없다(`/api/` → Spring, `/` → React뿐). 공개 조회를 실제로 열 때 **Nginx가 `/chain` 접두사를
> 유지한 채 넘길지, 벗기고 넘길지**를 먼저 정해야 한다. 벗기는 쪽으로 정하면 아래 §1의 경로도 전부 `/read/...`로 내려야
> 한다 — `/ops` 마운트를 `/chain/ops`에서 고친 것과 같은 종류의 버그가 되므로, 공개 조회 착수 전에 반드시 확인할 것
> (상세: `03_Chain/listener/README.md` "API" 절).

## 1. `/chain/read/` — 조회

### GET `/chain/read/season/:styleId/:seasonNo`

(v1과 동일) `SeasonRegistry.getSeason()`/`isSealed()` 래핑.

```json
// 200
{ "sealed": true, "seasonKey": "0x...", "styleId": 3, "seasonNo": 2,
  "startsAt": 1798000000, "endsAt": 1798600000, "matchCount": 48204, "workCount": 248,
  "datasetRoot": "0x...", "eloParamsHash": "0x...", "rankingHash": "0x...",
  "voterAuditRoot": "0x00...0", "sealedAt": 1798600100 }
```
**404** `SEASON_NOT_SEALED`

### GET `/chain/read/checkpoint/:styleId/:dayDate`

`dayDate`는 **KST 에폭 일수**(`today()`와 같은 정수, 예: 20705) — YYYYMMDD 아님.

```json
// 200 — v2: sealed 필드 명시 추가 (zero-hash로 유추하게 하지 않음)
{ "dayDate": 20705, "sealed": false, "dailyRoot": "0x00...0" }
```
> **v2 수정.** 상태코드는 v1과 동일하게 200 유지(하루의 대부분은 "아직 안 봉인됨"이 정상 상태이므로 404로 처리하면 매일 반복되는 정상적인 조회가 계속 에러로 보임 — season의 404와는 성격이 다르다는 판단, §3-9 참고). 다만 클라이언트가 zero-hash를 보고 추론하지 않도록 `sealed` 불리언을 추가했다.

### GET `/chain/read/balance/:address`

(v1과 동일, CrewToken 확정 후 상세화 — §8-1 참고)

### GET `/chain/read/tx/:txHash` — v2 수정

트랜잭션 상태 조회. **상태 통지 방식은 §4, 상태 전이 규칙은 §7 참고** (v1의 "아래 2절" 오기 수정).

```json
// 200 — 진행 중 (SUBMITTED 또는 CONFIRMING, §7)
{ "txHash": "0x9f2c...", "status": "pending", "confirmations": 0 }

// 200 — 확정 (§7 CONFIRMED 이상)
{ "txHash": "0x9f2c...", "status": "confirmed", "confirmations": 5, "blockNumber": 7345210 }

// 200 — 온체인 revert (mined 됐지만 실패 — §7 VOIDED)
{ "txHash": "0x9f2c...", "status": "voided", "blockNumber": 7345209,
  "revertReason": { "errorName": "AlreadySealed", "args": { "seasonKey": "0x..." } } }

// 404 — 이 서비스가 발급한 적 없는 txHash
{ "code": "TX_NOT_FOUND" }
```

## 2. `/chain/ops/` — 내부 전용 (지급·봉인)

Spring이 세션/사유 검증을 마친 뒤에만 `http://node:3000/ops/...`로 직접 호출한다(§0 참고, Nginx 미경유).

**v2 공통 규칙 (모든 write 엔드포인트에 적용):**
1. Node는 브로드캐스트 전에 반드시 `eth_call`(dry-run)로 먼저 검증한다.
2. dry-run에서 revert가 나면 **트랜잭션을 만들지 않고** 동기 4xx로 즉시 응답한다 (아래 각 엔드포인트의 4xx 예시가 전부 이 경로).
3. dry-run을 통과한 것만 실제 브로드캐스트하고 `202 {txHash, status:"pending"}`을 반환한다.
4. 이후 성패는 `GET /chain/read/tx/:txHash` 폴링으로 확인한다(§4).

### POST `/ops/season/seal`

```json
// 요청 (v1과 동일)
{ "styleId": 3, "seasonNo": 2, "startsAt": 1798000000, "endsAt": 1798600000,
  "matchCount": 48204, "workCount": 248, "datasetRoot": "0x...", "eloParamsHash": "0x...",
  "rankingHash": "0x...", "voterAuditRoot": "0x00...0" }

// 202 — dry-run 통과 + 브로드캐스트 성공
{ "txHash": "0x...", "status": "pending" }

// 409 — dry-run 단계에서 즉시 감지 (v2: 브로드캐스트 자체를 안 함, txHash 없음)
{ "code": "ALREADY_SEALED", "seasonKey": "0x..." }

// 400 — dry-run 단계에서 감지
{ "code": "INVALID_PERIOD" }   // 또는 EMPTY_ROOT, EMPTY_DATASET
```
> 에러 코드 정의는 **§6** (v1의 "§4 참고" 오기 수정).

### POST `/ops/checkpoint/seal` — v2 수정

`dayDate`는 클라이언트가 보내지 않는다. **Node는 브로드캐스트 직전 컨트랙트의 `today()` view를 직접 조회해
`dayDate = onchainToday - 1`로 계산한다** — 로컬 시계로 미리 계산해두지 않는다.
(근거: `SeasonRegistry.sol` 주석 — "매일 00시 KST 스케줄러가 **전일** 구간을 봉인한다". 로컬 시계와 체인 시계가
어긋나면 자정 경계에서 하루를 놓치거나 잘못된 날짜로 시도할 수 있다.)

> **경로명 확정 (2026-09-11)** — 스텁 초안에 있던 `/season/checkpoint`는 폐기한다. 체크포인트 키는
> `(styleId, dayDate)`로 시즌 하위 자원이 아니고(`seasonNo`가 들어가지 않는다), `seal` 동사를 두 엔드포인트에
> 일관되게 붙이는 게 맞아 `/checkpoint/seal`로 확정했다(이연호 확인).

```json
// 요청
{ "styleId": 3, "dailyRoot": "0x..." }

// 202 — 응답에 실제 봉인 대상 날짜를 포함(확인용)
{ "txHash": "0x...", "status": "pending", "dayDate": 20704 }

// 409 — dry-run 단계에서 감지 (이미 그 날짜가 봉인됨)
{ "code": "ALREADY_CHECKPOINTED", "styleId": 3, "dayDate": 20704 }
```

### POST `/ops/token/earn`

```json
// 요청 — sessionId가 자연 멱등키 (스펙 §6-7 ALREADY_REWARDED와 동일 원칙)
{ "voter": "0x...", "sessionId": 123, "pairCount": 10 }

// 202
{ "txHash": "0x...", "status": "pending" }

// 200 — v2: 같은 sessionId 재청구는 새 트랜잭션을 만들지 않고 원래 결과를 그대로 반환 (기존 v1은 409였음)
{ "txHash": "0x...(원래 tx)", "status": "confirmed", "code": "ALREADY_REWARDED" }

// 403
{ "code": "DAILY_CAP_REACHED" }   // 또는 REWARD_NOT_ELIGIBLE
```
> 금액/함수 시그니처는 `CrewToken`(-156) 실배포 후 확정. §8-1 참고.

### POST `/ops/token/spend` — v2 수정 (금액 타입, holdId 규칙)

```json
// 요청 — 금액 타입은 §8-1에서 팀 결정 필요. 아래는 18-decimals 채택 시 예시
{ "user": "0x...", "amountBaseUnits": "25000000000000000000", "reason": "AI_STUDIO_GENERATE", "holdId": "b3f1..." }

// 202
{ "txHash": "0x...", "status": "pending" }

// 200 — 같은 holdId + 동일 파라미터 재시도 (멱등 replay, 새 트랜잭션 안 만듦)
{ "txHash": "0x...(원래 tx)", "status": "confirmed" }

// 409 — v2 신설: 같은 holdId인데 amount/reason/user가 다름 (클라이언트 버그로 간주, 절대 새 값으로 덮어쓰지 않음)
{ "code": "HOLD_PARAM_MISMATCH" }

// 402/403
{ "code": "INSUFFICIENT_BALANCE" }
```
> **v2 신설 — holdId 저장.** Redis(짧은 TTL, 빠른 실패 판단) + Postgres `token_ledger`(권위 있는 최종 기록, 스펙 §6-4와
> 같은 계층 원칙: 온체인 > DB > 캐시) 이중화. Node 메모리에만 두지 않는다 — 재시작 시 중복 차감 가능.

## 3. `/chain/tx/` — 공개, 본인 자산 이동

(v1과 동일, `MentoringEscrow`(-207) 착수 시 확정)
- `POST /chain/tx/mentoring/request`
- `POST /chain/tx/unlock/purchase`

## 4. 상태 통지 방식 — 폴링 (v2: 아키텍처 재정의)

> **v2 수정 — v1의 모순 해소.** v1은 "폴링 채택"이라 하면서 동시에 "Node가 이벤트 구독해 확정/voided를 갱신"이라고 써서
> Node가 Spring DB를 직접 갱신하는 것처럼 읽혔다(사실상 webhook). 아래로 명확히 정정한다.

**Node는 Spring의 DB나 엔드포인트를 절대 호출하지 않는다.**

- Node는 자기 자신의 상태 저장소(예: Redis/Postgres)만 가진다. 이벤트 구독(또는 영수증 폴링)으로 이 저장소를
  `SUBMITTED → CONFIRMED/VOIDED`로 갱신하는 주체는 Node 자신이다.
- Spring(또는 프론트)은 필요한 시점에만 `GET /chain/read/tx/:txHash`를 호출해 Node의 저장소를 조회한다. 이게 "폴링"의 실체다.
- 화면은 이미 낙관적 반영(스펙 §6-3)으로 즉시 표시했으므로, Spring이 Node의 완료를 실시간으로 알아야 하는 경우가 없다 — 필요할 때 조회하면 충분하다.
- **예외**: 운영 알림(스펙 §6-3-1 4c, 재시도 소진 등 사람에게 알려야 하는 이벤트)은 Node가 Spring 내부 API를 1회성으로
  호출하는 콜백을 쓴다. 이건 tx 상태 동기화가 아니라 "사람 알림"이라 위 규칙과 별개다.

Spring↔Node 시퀀스는 §9 참고.

## 5. 인증 — v2 수정, 2026-09-11 헤더명 확정

- `/chain/ops/*`(실제 호출 경로는 `/ops/*`, §0 참고): 고정 API 키 헤더 **`X-Internal-Api-Key`**. 환경별(local/dev/prod)
  별도 값, `.env`로만 관리하고 저장소에 커밋하지 않는다. 서버 측 비교는 constant-time으로 한다(타이밍 공격 방지, 저비용).
  > **확정 근거(2026-09-11, 이연호 확인)**: 이 저장소 전체에 내부 인증 헤더를 정의·검사하는 곳은 `03_Chain/listener`가
  > 유일했고(Spring·FastAPI는 `INTERNAL_KEY` 환경변수만 받고 헤더 이름은 정해진 적 없음), 실제 코드·테스트·README가
  > 이미 `X-Internal-Api-Key`를 쓰고 있어(4곳) 문서(1곳)를 코드에 맞춰 고쳤다. **`05_ML`(FastAPI)도 내부 전용이라
  > 헤더 이름이 필요하면 동일하게 `X-Internal-Api-Key`로 맞출 것** — 안 그러면 같은 불일치가 한 번 더 생긴다.
- `/chain/tx/*`: **JWT로 단일화** (v1의 "Spring 세션/JWT" 병기 삭제 — Node가 Spring 세션 스토어에 접근할 수단이 없어
  구현 계약이 안 됐었다). Spring이 로그인된 사용자에 대해 짧은 만료(예: 5분)의 JWT를 발급(`sub`=지갑 주소 또는 userId,
  `exp`, `aud`=chain-service)하고, 클라이언트가 `/chain/tx/*` 호출 시 이 JWT를 첨부한다. Node는 서명·만료·
  `sub`가 요청 바디의 자산 소유자와 일치하는지만 검증하면 되고 Spring에 별도 조회를 하지 않는다.
  지갑 방식이 non-custodial(MetaMask 직접 서명)이면 JWT는 "이 API를 호출할 자격"만 증명하고, 실제 자산 이동의
  권한은 EIP-712 서명 자체가 증명한다 — 둘은 레이어가 다르며 둘 다 필요하다.

## 6. 에러 코드

스펙 §6-7 표를 그대로 채택 + v2 신설 2건: `HOLD_PARAM_MISMATCH`, `TX_NOT_FOUND`.

## 7. Transaction State Machine — v2 신설

```text
                 Node가 tx 구성
                       |
              dry-run (eth_call / estimateGas)
                       |
        +--------------+--------------+
        |                             |
   revert 감지                     통과
   (커스텀 에러 이름               |
    그대로 디코드)          eth_sendRawTransaction
        |                             |
        v                       +-----+-----+
  FAILED_PRESIM              broadcast    broadcast
  (동기 4xx,                  거부         accepted
   txHash 없음)                (RPC        |
                               에러)        v
                               |        SUBMITTED  <-----------------+
                               v            |                        |
                          FAILED_BROADCAST  | (mempool, 영수증 없음) | 재브로드캐스트
                          (동기 4xx/5xx)     |                        | (동일 nonce,
                                    +--------+--------+               |  가스 인상)
                                    |        |         |              |
                              계속 대기   드롭됨     같은 nonce로     |
                                    |        |        교체됨          |
                                    |        +---------+--------------+
                                    v
                            MINED (영수증 존재)
                                    |
                    +---------------+---------------+
                    |                               |
              status = 1 (성공)               status = 0 (revert)
                    |                               |
                    v                               v
              CONFIRMING                        VOIDED
              (1..N-1 컨펌)                 (eth_call 리플레이로
                    |                        revert reason 추출,
                    v                         자동 재시도 안 함)
              CONFIRMED (N컨펌 이상, N=설정값 예: 3)
                    |
                    v
              FINALIZED (선택 — 시즌 봉인처럼 "증거"로 쓰이는 tx만)

  [reorg로 CONFIRMING/CONFIRMED 블록이 밀려나면 Node의 이벤트 구독자가
   blockHash 불일치를 감지해 SUBMITTED로 되돌리고 재큐잉 — 조용히 사라지지 않는다]

외부 API 노출 상태 (3개로 축약):
  pending   ← SUBMITTED, CONFIRMING
  confirmed ← CONFIRMED, FINALIZED
  voided    ← VOIDED
  (FAILED_PRESIM/FAILED_BROADCAST는 txHash가 없어 애초에 폴링 대상이 아니라
   최초 요청에 대한 동기 에러 응답으로 끝난다)

confirmations = latestBlock - receipt.blockNumber + 1 (영수증 있을 때만 의미 있음)
```

## 8. Spring과 확정해야 하는 항목 — v2 신설 (§9에서 상세)

1. 토큰 금액 타입/decimals 정책
2. JWT 발급·클레임 스키마
3. holdId 발급 주체와 Redis/DB 스키마
4. `ALREADY_REWARDED`/멱등 replay 응답을 Spring이 어떻게 처리할지
5. mock API 기간 동안의 응답 고정값

> 상세 논의 안건은 별도 문서 `Chain_API_v2_Spring_논의사항.md` 참고.

## 9. Spring ↔ Node 시퀀스 (write tx 1건 예시, `/ops/token/earn`)

```text
Spring                Node                        Ethereum RPC
  |                     |                                |
  |-- POST /ops/token/earn ------------->|                |
  |   {voter, sessionId, pairCount}      |                |
  |                     |-- eth_call (dry-run) ---------->|
  |                     |<-- OK (revert 없음) -------------|
  |                     |   [revert면: 여기서 즉시 409/403/400 반환, 아래로 진행 안 함]
  |                     |-- eth_sendRawTransaction ------->|
  |                     |<-- txHash ----------------------|
  |                     |-- Node 자신의 저장소에 저장 {txHash, status:SUBMITTED, sessionId}
  |<-- 202 {txHash, status:"pending"} ---|                |
  |                     |                                |
  |                     |  [Node 백그라운드 워커 — 이벤트 구독/영수증 폴링]
  |                     |-- eth_getTransactionReceipt --->|
  |                     |<-- receipt {status:1, blockNum} -|
  |                     |-- eth_blockNumber (컨펌 수 계산) ->|
  |                     |-- 저장소 갱신: status=CONFIRMED (Spring에는 아무것도 push 안 함)
  |                     |
  |-- (필요할 때만) GET /read/tx/:txHash --->|
  |<-- 200 {status:"confirmed", confirmations:5} --|
```

## 10. 남은 것 (다음 스텝)

1. §8/`Chain_API_v2_Spring_논의사항.md`를 서동호님과 맞추기 — Day 7~9 실제 구현 전 필수.
2. `CrewToken`(-156) 실배포 후 `/ops/token/*` 함수 시그니처를 실제 컨트랙트에 맞춰 갱신.
3. `MentoringEscrow`(-207) 착수 시 `/chain/tx/*` 상세 확정.
4. **§0의 `/chain/read` Nginx 접두사 유지/제거 결정** — 공개 조회 착수 전 필수(2026-09-11 신규).
