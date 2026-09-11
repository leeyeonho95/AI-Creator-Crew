# Spring ↔ Node 블록체인 서비스 REST API 명세 v2 (S15P21A302-154)

> v1 → v2: 독립 기술 검토(`Chain_API_명세_v1_기술검토.md`) 반영판. 바뀐 것만 표시했고, 나머지는 v1과 동일.
> 대상: `블록체인_기술_스펙.md` §6-1~6-8을 154번 1차 하위작업 기준으로 엔드포인트 단위로 재구성한 문서. 스펙 본문과 갈리면 스펙 §6이 원본.
>
> 컨트랙트 구현 상태(2026-09-11): `SeasonRegistry`·`CrewToken`(-156, `PaidUnlock` 포함)·`WorkRegistry`(-157)
> 모두 SSAFY 체인에 배포 완료. `CrewToken`은 활동 보상 지급 로직(-161, `claimSessionReward`/`claimGameReward`/
> `claimAccruedReward`, 금액 상한 `MAX_ACCRUED_SETTLE` 포함)까지 listener 연결·테스트 완료. `WorkRegistry`도
> `POST /ops/work/register` listener 연결 완료. `MentoringEscrow`(-207) 미착수. `/chain/tx/*`는 컨트랙트가
> 나오기 전까지 요청/응답 포맷 합의용 초안이며, **§8에 정리된 항목은 서동호님(Spring)과 별도로 맞춰야 한다.**

## 0. 라우팅 3분류 (스펙 §6-2)

| 접두사 | 성격 | 외부 노출 | 인증 |
| --- | --- | --- | --- |
| `/chain/read/` | 조회 전용 | 공개 | 없음 |
| `/chain/tx/` | 사용자 본인 자산 이동 서명 제출 | 공개 | **JWT** (v2에서 확정 — §5, 적용 범위는 §3 참고) |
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

### POST `/ops/reward/session-claim`, `/ops/reward/game`, `/ops/reward/accrued` — v2 수정 (2026-09-11, -161 실구현 반영)

> 아래 세 엔드포인트는 위 초안(`/ops/token/earn`)을 대체한다. `CrewToken`(-156) 컨트랙트 코드·테스트가 나오면서
> 실제 함수 시그니처가 확정됐고(`claimSessionReward`/`claimGameReward`/`claimAccruedReward`, 모두
> `REWARD_MINTER_ROLE`만 호출 가능), listener(`03_Chain/listener/src/routes/ops.js`)에도 이미 연결·테스트 완료됐다.
> 실배포(주소 채우기)만 남았다. **토큰 금액은 wei가 아니라 사람이 읽는 10진 문자열로 주고받는다**(예: `"15"`,
> `"220.5"`) — Node가 `ethers.parseUnits(amount, 18)`로 변환한다.

#### POST `/ops/reward/session-claim` — 투표 세션 완주 보상

```json
// 요청 — sessionId가 자연 멱등키(rewardedSessions, ALREADY_REWARDED와 동일 원칙)
{ "voterAddress": "0x...", "sessionId": 123, "pairCount": 10 }

// 202
{ "txHash": "0x...", "status": "pending" }

// 409 — dry-run 단계에서 감지, 브로드캐스트 안 함
{ "code": "ALREADY_REWARDED", "id": "123" }
{ "code": "DAILY_CAP_EXCEEDED", "address": "0x...", "day": 20705 }

// 400
{ "code": "INVALID_AMOUNT" }   // pairCount가 0
```
> `pairCount`만 넘기면 Node가 `PAIR_REWARD_RATE`(2 T/쌍)를 곱해 mint한다. **rewardEligible 사전 검사(QLT-04/05)는
> Node/컨트랙트가 하지 않는다** — Spring이 호출 전에 자격을 판정해 자격 없는 유저는 애초에 이 엔드포인트를 부르지
> 않는 것이 신뢰 경계다(기술 스펙 6-8 신뢰 가정과 동일 원칙).

#### POST `/ops/reward/game` — 안목 게임 세트 보상

```json
// 요청 — setId는 sessionId와 같은 키 공간(둘이 겹치면 안 됨). amount는 세트당 단가를 오프체인에서 계산해 넘긴다
{ "playerAddress": "0x...", "setId": 456, "amount": "15" }

// 202
{ "txHash": "0x...", "status": "pending" }

// 409
{ "code": "ALREADY_REWARDED", "id": "456" }
{ "code": "DAILY_CAP_EXCEEDED", "address": "0x...", "day": 20705 }
```

#### POST `/ops/reward/accrued` — 지갑 연결 시 적립분 일괄 mint (구 `/ops/reward/signup`)

> **명칭 변경 (2026-09-11)**: 초안 단계의 `/ops/reward/signup`을 `/ops/reward/accrued`로 바꿨다. Jira -161
> "★ 추가 요구사항"이 확정한 실제 필요는 "가입 시점의 즉시 지급"이 아니라 **"지갑이 생기는 시점의 일괄 정산"**
> 이었다 — 지갑 연결 전에는 가입 보상(100 T)과 그 사이 세션 보상이 Spring `token_ledger`에만 적립되고, 지갑을
> 연결하는 순간 이 엔드포인트로 누적분을 한 번에 mint한다. 데모처럼 가입과 동시에 지갑이 있는 경우도 이 경로로
> 100 T만 담아 1회 호출하면 된다.

```json
// 요청 — amount는 그때까지 Spring token_ledger에 쌓인 누적 적립분 전체
{ "address": "0x...", "amount": "220.5" }

// 202
{ "txHash": "0x...", "status": "pending" }

// 409 — 이 주소로 이미 한 번 정산했음 (멱등 가드, accruedSettled)
{ "code": "ALREADY_SETTLED", "address": "0x..." }

// 400 — amount가 MAX_ACCRUED_SETTLE(10,000 T)을 초과 (코드 리뷰 반영, 2026-09-11)
{ "code": "ACCRUED_TOO_LARGE" }
```
> **주소당 딱 1회만 호출 가능하다.** Spring은 이 호출이 성공(202)한 뒤에만 `token_ledger`의 미정산 적립분을
> 0으로 비워야 한다 — 실패했는데 먼저 비우면 그 적립분은 영구히 사라진다. **`DAILY_REWARD_CAP`(하루 100 T)이
> 적용되지 않는다** — 여러 날에 걸쳐 쌓인 금액을 한 번에 반영하는 것이라 하루 한도로 쪼갤 이유가 없다(총량
> 상한 `MAX_SUPPLY`는 그대로 적용).
>
> **금액 상한 (2026-09-11, 코드 리뷰 반영).** `accruedSettled`는 같은 주소의 이중 호출만 막을 뿐 `amount` 값
> 자체는 검증하지 않는다 — 위에서 설명한 대로 `DAILY_REWARD_CAP`을 의도적으로 안 걸었기 때문에, 이 함수만
> 온체인 방어선이 `MAX_SUPPLY`(전체 발행량 상한) 하나뿐이었다. `amount`는 전적으로 Spring `token_ledger` 값을
> 신뢰하는 구조라, 값 하나가 잘못 넘어와도 온체인에서 걸러줄 장치가 사실상 없었던 셈이다. 그래서 컨트랙트에
> `MAX_ACCRUED_SETTLE = 10_000e18` 상수와 `AccruedTooLarge` 에러를 추가했다 — 데모 규모(100명 미만)에서 1인
> 적립분이 10,000 T를 넘을 일은 없으므로(가입 100 T + 세션 다수를 합쳐도 이 자릿수는 아님), 그 이상이 들어오면
> Spring 계산 오류로 보고 온체인에서 막는다.

### POST `/ops/work/register` — v2 신설 (2026-09-11, -157 실구현 반영)

> `WorkRegistry`(-157) 컨트랙트가 SSAFY 체인에 배포되면서 listener 라우트를 연결했다.
> `register(styleId, contentHash, metadataHash, origin, creatorAddress, metadataURI)`를
> 그대로 감싼다. `register()`는 `ORACLE_ROLE`(Node 릴레이어)만 호출 가능 — 유저가 직접
> 호출하는 함수가 아니다. "이 창작자가 실제로 이 작품을 만들었다"는 판정은 오프체인 검수
> (`moderation_logs`)에서 이미 끝나 있고, 이 엔드포인트는 그 결과를 사후 수정 불가능하게
> 온체인에 봉인하는 역할만 한다(SeasonRegistry와 같은 신뢰 구조).

```json
// 요청 — origin은 온체인 enum 정수(0/1)가 아니라 문자열로 받는다("generated" | "uploaded")
{ "styleId": 3, "contentHash": "0x...", "metadataHash": "0x...",
  "origin": "generated", "creatorAddress": "0x...", "metadataURI": "ipfs://bafy.../work.json" }

// 202
{ "txHash": "0x...", "status": "pending" }

// 409 — dry-run 단계에서 감지, 브로드캐스트 안 함 (동일 contentHash 재등록)
{ "code": "DUPLICATE_CONTENT", "contentHash": "0x...", "existingWorkId": 7 }

// 400
{ "code": "EMPTY_CONTENT_HASH" }
{ "code": "EMPTY_METADATA_HASH" }
{ "code": "INVALID_CREATOR_ADDRESS" }
{ "code": "VALIDATION_ERROR" }   // styleId/hash 형식/origin 문자열/creatorAddress/metadataURI 검증 실패
```
> `DUPLICATE_CONTENT`는 "이 창작자가 이미 등록했는지"가 아니라 **"이 파일(contentHash)이
> 이미 등록됐는지"**를 보는 가드다(WRK-03, 동일 파일 재등록 방지) — 컨트랙트는 창작자별로
> 등록 이력을 구분하지 않는다. `origin`을 문자열로 받는 이유는 토큰 금액을 wei가 아니라
> 10진 문자열로 받는 것과 같다 — 온체인 raw 값(enum 정수)을 요청 바디에 그대로 노출하지
> 않기 위해서다.

#### `spend()`는 ops 엔드포인트가 아니다 — 2026-09-10 가스 대납 제거 결정 반영

> **문서 정정 (2026-09-11)**: 위 초안에 있던 `/ops/token/spend`(holdId 기반)는 폐기한다. `CrewToken.spend()`는
> `onlyRole` 제한이 없고 `msg.sender`가 곧 소각 대상이다 — **유저가 자기 지갑(MetaMask)으로 직접 호출**하는
> 함수이지 Node가 대신 호출해주는 경로가 아니다. `03_Chain/listener/README.md`의 "가스 대납이 없어진 이유"
> (2026-09-10)와 같은 결정이다: SSAFY 체인은 `gasPrice`가 0이라 유저가 직접 트랜잭션을 보내는 데 비용이 없고,
> 그래서 Node가 대신 서명해 줄 이유(=대납)가 애초에 사라졌다. Redis/`token_ledger` holdId 이중화 설계도 함께
> 폐기한다 — Node가 관여하지 않으므로 Node 쪽에 잡아둘 상태가 없다.
>
> Spring/프론트은 유저가 `spend(amount, reason)`을 직접 호출한 뒤의 **결과만** `GET /chain/read/tx/:txHash`로
> 조회하면 된다. §3(`/chain/tx/`)에 이미 있는 "사용자 본인 자산 이동" 성격과 동일하며, 별도 내부 API가 필요 없다.

## 3. `/chain/tx/` — 공개, 본인 자산 이동

(v1과 동일, `MentoringEscrow`(-207) 착수 시 확정)
- `POST /chain/tx/mentoring/request`
- `POST /chain/tx/unlock/purchase`

> **v2 수정 (2026-09-11, 코드 리뷰 반영).** `/chain/ops/`와 마찬가지로 이 접두사도 "실제 호출 URL"이 아니라
> "유저가 직접 자기 지갑으로 호출하는 함수들의 분류 이름"일 수 있다 — 다만 함수별로 확정 여부가 다르므로
> 아래 둘을 구분한다.
>
> - **`unlock/purchase`는 확정적으로 폐기.** `PaidUnlock.purchase()`는 `onlyRole` 등 접근 제한이 전혀 없고
>   `msg.sender`가 곧 구매자다 — `CrewToken.spend()`와 완전히 같은 패턴(§2 "`spend()`는 ops 엔드포인트가
>   아니다" 참고)으로, 유저가 MetaMask로 직접 `purchase()`를 호출한다. Node/Spring이 대신 호출해줄 이유가
>   없으므로 `POST /chain/tx/unlock/purchase`라는 서버 엔드포인트는 만들 필요가 없다 — 프론트가 컨트랙트를
>   직접 호출하고, 결과는 `GET /chain/read/tx/:txHash`로 조회한다.
> - **`mentoring/request`는 아직 미확정.** `MentoringEscrow`(-207)는 컨트랙트 자체가 착수 전이라 `request()`가
>   `purchase()`/`spend()`처럼 유저 직접 호출 패턴일지, 아니면 실제로 Node/Spring이 관여해야 하는 설계(예:
>   에스크로 매칭에 서버 검증이 필요한 경우)일지 아직 정해지지 않았다. **이 자리의 표기는 착수 전 임시
>   플레이스홀더이지 확정된 API가 아니다** — -207 설계 시 다시 판단한다.
>
> §0/§5의 "JWT" 표기도 위와 같은 조건부다: "Node가 JWT를 검사하는 서버 라우트"가 실제로 필요해지는 경우는
> `mentoring/request`가 서버 개입 설계로 확정될 때뿐이다. `unlock/purchase`처럼 유저 직접 호출로 남으면
> 그 경로엔 애초에 JWT를 검사할 서버 라우트 자체가 없다(Node가 관여하지 않으므로).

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

1. ~~토큰 금액 타입/decimals 정책~~ — **확정(2026-09-11)**: `/ops/reward/*` 요청 바디는 10진 문자열(18 decimals,
   `ethers.parseUnits`로 변환), 응답은 txHash/status뿐이라 별도 금액 필드 없음. `GET /chain/read/balance/:address`
   응답 포맷은 아직 미확정 — 배포 후 별도 확인 필요.
2. JWT 발급·클레임 스키마
3. ~~holdId 발급 주체와 Redis/DB 스키마~~ — **폐기(2026-09-11)**: `spend()`는 유저가 직접 호출해 Node가
   관여하지 않는다(§2 "`spend()`는 ops 엔드포인트가 아니다" 참고). Spring이 자체 `token_ledger`에 잔액을
   추적한다면 그 스키마는 Spring 내부 결정이고 이 문서 범위 밖이다.
4. `ALREADY_REWARDED`/멱등 replay 응답을 Spring이 어떻게 처리할지
5. mock API 기간 동안의 응답 고정값
6. **`/ops/reward/accrued` 정산 실패 시 재시도 정책** — Spring `token_ledger`를 언제 비울지(202 받은 직후 vs
   `GET /chain/read/tx/:txHash`로 confirmed 확인 후)가 아직 팀 확정 사항이 아니다(2026-09-11 신규).

> 상세 논의 안건은 별도 문서 `Chain_API_v2_Spring_논의사항.md` 참고.

## 9. Spring ↔ Node 시퀀스 (write tx 1건 예시, `/ops/reward/session-claim`)

```text
Spring                Node                        Ethereum RPC
  |                     |                                |
  |-- POST /ops/reward/session-claim --->|                |
  |   {voterAddress, sessionId, pairCount}|                |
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
2. ~~`CrewToken`(-156)·`WorkRegistry`(-157) 실배포~~ — **완료(2026-09-11)**. `deployments/ssafy.json` 주소를
   `06_Infra/.env`에 반영하는 작업만 남음 — 로컬엔 `06_Infra/.env` 실체가 없어 인프라 담당자 확인 필요.
3. `MentoringEscrow`(-207) 착수 시 `/chain/tx/*` 상세 확정.
4. **§0의 `/chain/read` Nginx 접두사 유지/제거 결정** — 공개 조회 착수 전 필수(2026-09-11 신규).
5. ~~`POST /ops/work/register` listener 연결~~ — **완료(2026-09-11)**, §2 참고.
