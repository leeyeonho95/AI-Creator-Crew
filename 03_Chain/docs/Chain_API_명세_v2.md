# Spring ↔ Node 블록체인 서비스 REST API 명세 v2 (S15P21A302-154)

> v1 → v2: 독립 기술 검토(`Chain_API_명세_v1_기술검토.md`) 반영판. 바뀐 것만 표시했고, 나머지는 v1과 동일.
> 대상: `블록체인_기술_스펙.md` §6-1~6-8을 154번 1차 하위작업 기준으로 엔드포인트 단위로 재구성한 문서. 스펙 본문과 갈리면 스펙 §6이 원본.
>
> 컨트랙트 구현 상태(2026-09-11): `SeasonRegistry`·`CrewToken`(-156, `PaidUnlock` 포함)·`WorkRegistry`(-157)
> 모두 SSAFY 체인에 배포 완료. `CrewToken`은 활동 보상 지급 로직(-161, `claimSessionReward`/`claimGameReward`/
> `claimAccruedReward`, 금액 상한 `MAX_ACCRUED_SETTLE` 포함)까지 listener 연결·테스트 완료. `WorkRegistry`도
> `POST /ops/work/register` listener 연결 완료. **`MentoringEscrow`(-207)도 배포·연결 완료(2026-09-14,
> `POST /ops/mentoring/release`, §2 참고).** `/chain/tx/*`는 컨트랙트가
> 나오기 전까지 요청/응답 포맷 합의용 초안이며, **§8에 정리된 항목은 서동호님(Spring)과 별도로 맞춰야 한다.**
>
> **`/chain/read/*` 폐쇄 확정(2026-09-11, 이연호 확인)** — Nginx에 `/chain` location을 만들지 않는 것으로
> 최종 결론났다. `season`/`checkpoint`/`tx`는 프론트가 공개 RPC를 직접 호출하고, `balance`는 Spring 신규
> 엔드포인트(`GET /api/me/balance`)로 이관한다. 상세는 §1 참고.
>
> **트랜잭션 상태 추적 구현 완료(2026-09-11, -154)** — Node가 자기 트랜잭션의
> `SUBMITTED→CONFIRMED/VOIDED`를 자체 저장소(메모리)로 추적하고, season/checkpoint 봉인이
> confirm되면 Spring에 `POST /internal/chain/confirmed`를 1회성으로 호출한다(§4 "예외" 참고,
> 구현 상세는 `03_Chain/listener/README.md` "동작하는 것" 절).

## 0. 라우팅 3분류 (스펙 §6-2)

| 접두사 | 성격 | 외부 노출 | 인증 |
| --- | --- | --- | --- |
| `/chain/read/` | 조회 전용 | **폐쇄(2026-09-11 확정).** Nginx에 `/chain` location을 만들지 않는다 — §1 참고 | 해당 없음 (라우트 자체가 외부에 없음) |
| `/chain/tx/` | 사용자 본인 자산 이동 서명 제출 | 공개 | **JWT** (v2에서 확정 — §5, 적용 범위는 §3 참고) |
| `/chain/ops/` | 지급·봉인·정산 | **차단됨.** Nginx에서 절대 프록시하지 않는다 | 내부 API 키 |

> **v2 수정.** `/chain/ops/`는 라우팅 표에만 존재하는 "외부에서는 항상 404/차단"인 접두사이고, 실제로 호출되는 경로가 아니다.
> Spring이 실제로 호출하는 대상은 **Node 서비스 자체의 내부 라우트**(`http://node:3000/ops/...` — `/chain` 접두사 없음)이며
> Docker 내부망을 통해 Nginx를 거치지 않고 직접 도달한다(스펙 §6-2 원문). 이 문서의 `/chain/ops/*` 표기는 "Nginx 라우팅
> 분류상 성격"을 나타내는 것이지 실제 호출 URL이 아니다 — 아래 각 엔드포인트의 실제 호출 주소는 `http://node:3000/ops/...` 형태다.
>
> **✅ 해결 (2026-09-11, 이연호 확인)** — 위 미결 항목은 `/chain/read/`를 통째로 닫는 것으로 결론났다. CORS를
> 실측한 결과(`OPTIONS` → 204, `access-control-allow-origin` 에코, `allow-headers: *`; `POST` → 200으로
> `SeasonRegistry.today()`의 실제 값 수신 확인) 브라우저가 공개 RPC를 직접 호출할 수 있음이 확인됐다. 그 결과
> `season`/`checkpoint`/`tx` 세 엔드포인트는 프론트 직접 조회로 대체 가능하고, `balance`는 애초에 단순 온체인
> 조회가 아니라 Spring `token_ledger`와의 조합이 필요해 Spring 쪽 신규 엔드포인트로 옮긴다(상세: §1).
> **`06_Infra/nginx/conf.d/app.conf`에 `/chain` location이 지금 없는 상태가 곧 최종 상태다** — 인프라에 추가로
> 요청할 것이 없다(김성현님께는 이연호님이 "Nginx에 `/chain` location을 만들지 않는다"로 전달 예정).

## 1. `/chain/read/` — 폐쇄 (2026-09-11 최종 결정)

> **v2 최종 수정.** 아래 네 엔드포인트는 전부 폐쇄한다. Nginx에 `/chain` location을 만들지 않으므로 외부에서는
> 애초에 도달할 수 없다(§0 참고). 근거: CORS 실측 결과 브라우저가 공개 RPC를 직접 호출할 수 있음이 확인됐고
> (`OPTIONS` 204, `POST` 200으로 `SeasonRegistry.today()` 실값 수신), "검증 화면이 이 서버를 신뢰 소스로 쓰면
> 안 된다"는 기존 원칙(`03_Chain/listener/README.md` "검증 화면" 절)을 조회 전체로 확장하는 편이 일관적이다.
> 코드(`src/routes/read.js`)는 당장 지우지 않고 남겨둔다 — 삭제는 별도 판단.

### GET `/chain/read/season/:styleId/:seasonNo` → 폐쇄

대체: 프론트가 공개 RPC로 `SeasonRegistry.getSeason()`/`isSealed()`를 직접 호출한다. 화면 표시용으로만
필요하면 Spring의 기존 `GET /api/seasons/{id}`(요구사항 §2에 이미 있음)를 쓴다 — Node/listener 쪽 신규
작업은 없다.

### GET `/chain/read/checkpoint/:styleId/:dayDate` → 폐쇄

대체: 프론트가 공개 RPC로 `SeasonRegistry.dailyCheckpointOf()`를 직접 호출한다. `dayDate`는 **KST 에폭
일수**(`today()`와 같은 정수, 예: 20705) — YYYYMMDD 아님. 이 변환 규칙 자체는 그대로 유효하다(계산 주체만
Node에서 프론트로 바뀐다).

### GET `/chain/read/tx/:txHash` → 폐쇄

대체: 프론트가 지갑 provider로 직접 `getTransactionReceipt`/`getTransaction`을 호출한다. MetaMask가 이미
그 트랜잭션의 provider 연결을 갖고 있어 Node가 대신 조회해 줄 이유가 없다. 상태 전이 규칙(§7)은 프론트
쪽 상태 매핑에 참고용으로 남긴다.

### GET `/chain/read/balance/:address` → 폐쇄, Spring으로 이관

가장 예외적인 케이스다. 단순 온체인 조회가 아니라 **지갑 연결 여부에 따라 정답의 출처가 갈린다**:
- 지갑이 연결된 유저 → `CrewToken.balanceOf()`가 실제 잔액이다.
- 지갑을 아직 연결하지 않은 유저 → 온체인에는 아무 기록이 없다. 실제 잔액은 Spring `token_ledger`의
  누적치뿐이다(지갑 연결 시 `POST /ops/reward/accrued`로 한 번에 mint되는 바로 그 값, §2 참고).

이 분기는 Node가 알 수 없는 정보(지갑 연결 여부, 유저 세션)에 의존하므로 애초에 Node가 답할 수 있는 질문이
아니었다. **`GET /api/me/balance`를 Spring이 신규로 제공한다** — 이연호님이 서동호님께 직접 요청 예정
(§8 항목 7 참고, 구현 여부는 아직 미확인).

## 2. `/chain/ops/` — 내부 전용 (지급·봉인)

Spring이 세션/사유 검증을 마친 뒤에만 `http://node:3000/ops/...`로 직접 호출한다(§0 참고, Nginx 미경유).

**v2 공통 규칙 (모든 write 엔드포인트에 적용):**
1. Node는 브로드캐스트 전에 반드시 `eth_call`(dry-run)로 먼저 검증한다.
2. dry-run에서 revert가 나면 **트랜잭션을 만들지 않고** 동기 4xx로 즉시 응답한다 (아래 각 엔드포인트의 4xx 예시가 전부 이 경로).
3. dry-run을 통과한 것만 실제 브로드캐스트하고 `202 {txHash, status:"pending"}`을 반환한다.
4. 이후 성패는 호출 주체(Spring 또는 프론트)가 공개 RPC로 직접 `getTransactionReceipt`를 폴링해 확인한다
   (§1/§4 참고 — `/chain/read/tx`는 폐쇄됐다).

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
> 이었다 — 지갑 연결 전에는 가입 보상(40 T)과 그 사이 세션 보상이 Spring `token_ledger`에만 적립되고, 지갑을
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

### POST `/ops/mentoring/release` — v2 신설 (2026-09-14, -207 실구현 반영)

> `MentoringEscrow`(-207)가 SSAFY 체인에 배포(`0x8e7f2fd0f78e125f8fc72C90D4291ea9E0DF143b`)되면서
> listener 라우트를 연결했다. `release(id)`를 그대로 감싼다.
>
> **에스크로 4개 함수 중 이것만 ops 엔드포인트다.** `request()`는 `transferFrom(msg.sender)`라
> 멘티 본인이, `decline()`은 멘토 본인이 불러야 하고, `refund()`는 마감 후 누구나 부를 수 있지만
> 예치금이 멘티에게 돌아가므로 서버가 대신 낼 이유가 없다. `release()`만 릴레이어가 서명하는
> 이유는 **"답변이 실제로 등록됐는가"가 오프체인 사실이라 온체인에서 증명할 수 없기** 때문이다 —
> `ORACLE_ROLE`이 그 판정을 대신한다(스펙 2-3 정정 3, WorkRegistry와 같은 신뢰 구조).

```json
// 요청 — id 는 컨트랙트가 발급한 값이다 (아래 ★ 참고)
{ "requestId": 7 }

// 202
{ "txHash": "0x...", "status": "pending" }

// 404 — 그 id 로 예치된 적이 없다 (온체인 status = None). 재시도해도 결과가 같다
{ "error": { "code": "REQUEST_NOT_FOUND", "requestId": "99" } }

// 409 — 이미 종료된 건. status 는 Released | Declined | Refunded
{ "error": { "code": "REQUEST_NOT_PENDING", "requestId": "5", "status": "Released" } }

// 400
{ "error": { "code": "VALIDATION_ERROR", "message": "requestId는 1 이상 정수여야 한다" } }

// 500 — 릴레이어에 ORACLE_ROLE 이 없다. 설정 문제라 재시도로 풀리지 않는다
{ "error": { "code": "MISSING_ORACLE_ROLE", "account": "0x..." } }

// 502 — 토큰 transfer 가 false 를 반환
{ "error": { "code": "TRANSFER_FAILED" } }

// 503 — CONTRACT_ESCROW_ADDRESS 가 0 주소
{ "error": { "code": "NOT_DEPLOYED", "message": "MentoringEscrow 미배포" } }
```

> **★ `requestId`는 Node가 만들지 않는다.** 컨트랙트의 `nextRequestId`가 발급하고, 값은
> 사용자의 `request()` 트랜잭션이 낸 `Requested(id, mentee, mentor, styleId, amount, deadline)`
> 이벤트에만 나온다. **Spring이 그 이벤트를 받아 `mentoring.requests`에 저장해 두고 여기에
> 넘겨야 한다** — 이 수신 경로가 §8 미결 항목이다.
>
> id를 외부에서 받지 않는 이유는 `MentoringEscrow.sol` 주석에 있다. 같은 id로 두 번 들어오면
> 앞선 `Request`가 덮어써지고 **그 예치금이 어떤 함수로도 꺼낼 수 없게 영구히 잠긴다.**
>
> `REQUEST_NOT_FOUND`(404)와 `REQUEST_NOT_PENDING`(409)를 나눈 건 Spring의 재시도 판단
> 때문이다. 전자는 id가 틀린 것이라 재시도가 무의미하고, 후자는 이미 정산이 끝난 것이라
> 역시 재시도 대상이 아니지만 원인이 다르다(중복 호출 vs 멘토 거절 vs 마감 반환).

#### `spend()`는 ops 엔드포인트가 아니다 — 2026-09-10 가스 대납 제거 결정 반영

> **문서 정정 (2026-09-11)**: 위 초안에 있던 `/ops/token/spend`(holdId 기반)는 폐기한다. `CrewToken.spend()`는
> `onlyRole` 제한이 없고 `msg.sender`가 곧 소각 대상이다 — **유저가 자기 지갑(MetaMask)으로 직접 호출**하는
> 함수이지 Node가 대신 호출해주는 경로가 아니다. `03_Chain/listener/README.md`의 "가스 대납이 없어진 이유"
> (2026-09-10)와 같은 결정이다: SSAFY 체인은 `gasPrice`가 0이라 유저가 직접 트랜잭션을 보내는 데 비용이 없고,
> 그래서 Node가 대신 서명해 줄 이유(=대납)가 애초에 사라졌다. Redis/`token_ledger` holdId 이중화 설계도 함께
> 폐기한다 — Node가 관여하지 않으므로 Node 쪽에 잡아둘 상태가 없다.
>
> Spring/프론트은 유저가 `spend(amount, reason)`을 직접 호출한 뒤의 **결과만** 공개 RPC로 직접
> `getTransactionReceipt`를 호출해 조회하면 된다(§1 참고, `/chain/read/tx`는 폐쇄됐다). §3(`/chain/tx/`)에
> 이미 있는 "사용자 본인 자산 이동" 성격과 동일하며, 별도 내부 API가 필요 없다.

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
>   직접 호출하고, 결과도 프론트가 공개 RPC로 직접 조회한다(§1 참고, `/chain/read/tx`는 폐쇄됐다).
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

> **v2 추가 수정 (2026-09-11, 이연호 확인).** 위 "Spring(또는 프론트)은 ... `GET /chain/read/tx/:txHash`를
> 호출" 부분은 §1 결정으로 더 이상 유효하지 않다 — 이 엔드포인트 자체가 폐쇄됐다. Spring/프론트은 이제 각자
> 공개 RPC로 직접 `getTransactionReceipt`를 폴링한다(Node의 내부 저장소를 거치지 않는다). Node가 자기
> 저장소에 상태를 유지하는 것 자체는 그대로 유효하다 — 재시도·백필 등 Node 내부 로직에 필요하기 때문이다.
> 다만 그 저장소를 외부에 읽기 API로 노출하지는 않는다. 사람에게 알려야 하는 예외(운영 알림, `POST
> /internal/chain/confirmed`)는 이 변경과 무관하게 그대로 유지된다.
>
> **구현 완료(2026-09-11)** — 위 저장소·폴링·콜백을 `03_Chain/listener/src/txStore.js` +
> `src/confirmWatcher.js`로 실제로 붙였다. Spring은 `POST /internal/chain/confirmed`를 season/
> checkpoint 봉인 confirm 시점에 받게 된다(페이로드: `{txHash, kind, blockNumber, styleId,
> seasonNo}` 또는 `{..., dayDate}`) — 아직 이 콜백을 실제로 받는 핸들러가 Spring 쪽에 있는지는
> 미확인이다(§8 참고).

Spring↔Node 시퀀스는 §9 참고(단, 아래 다이어그램의 "GET /read/tx" 폴링 부분은 위 수정으로 대체됐다).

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
   `ethers.parseUnits`로 변환), 응답은 txHash/status뿐이라 별도 금액 필드 없음. balance 조회는 §1 결정에 따라
   `/chain/read/balance`가 아니라 Spring 신규 엔드포인트로 이관됐다 — 아래 7번 참고.
2. JWT 발급·클레임 스키마
3. ~~holdId 발급 주체와 Redis/DB 스키마~~ — **폐기(2026-09-11)**: `spend()`는 유저가 직접 호출해 Node가
   관여하지 않는다(§2 "`spend()`는 ops 엔드포인트가 아니다" 참고). Spring이 자체 `token_ledger`에 잔액을
   추적한다면 그 스키마는 Spring 내부 결정이고 이 문서 범위 밖이다.
4. `ALREADY_REWARDED`/멱등 replay 응답을 Spring이 어떻게 처리할지
5. mock API 기간 동안의 응답 고정값
6. **`/ops/reward/accrued` 정산 실패 시 재시도 정책** — Spring `token_ledger`를 언제 비울지(202 받은 직후 vs
   프론트가 직접 `getTransactionReceipt`로 confirmed 확인 후)가 아직 팀 확정 사항이 아니다(2026-09-11 신규).
7. **`GET /api/me/balance` 신규 구현 필요 (2026-09-11 신규)** — §1 결정에 따라 balance 조회는 Node/chain
   몫이 아니라 Spring 몫이 됐다. 지갑 연결 시 `CrewToken.balanceOf()`, 미연결 시 `token_ledger` 누적치를
   반환해야 한다. 이연호님이 서동호님께 요청 예정 — 실제 구현 확인 전까지 열어둔다.
8. **`POST /internal/chain/confirmed` 수신 핸들러 — 미구현 확인됨 (2026-09-11, -154).** Node는 이제
   이 콜백을 실제로 호출한다(§4 참고). `02_Backend` 로컬 코드를 직접 확인한 결과:
   - `modules/blockchain`을 포함한 모든 도메인 모듈이 아직 Gradle 스캐폴딩뿐 — `src` 자체가 없다.
   - `docs/common-api.md`(-174 구현 현황 정본)에 "`/internal/**`는 내부 인증이 구현될 때까지
     차단한다"고 명시돼 있다 — 즉 `/internal/` 경로 전체가 지금은 다 막혀 있다.
   - `docs/integration-design.md`(오래된 초안으로 보임 — 다른 문서들보다 수정 시각이 훨씬 이르다)에는
     이것과 다른 방식(Spring이 `POST /internal/v1/vote-batches`를 호출하고 `GET
     /internal/v1/operations/{operationId}`로 직접 폴링)이 적혀 있다 — 지금 chain-listener가 실제로
     쓰는 `/ops/season/seal` 등과 경로명부터 다르다. 초안이 갱신 안 된 것으로 보인다.
   - 결론: 서동호님께 "확인"이 아니라 **"미구현 확정, 신규 구현 필요 + 오래된 integration-design.md
     초안을 실제 체인 API에 맞게 갱신 필요"**로 전달해야 한다. 그 전까지 Node의 알림은 유실된다
     (재시도 없음, §4 "1회성").

9. **`Requested` 이벤트 → `requestId` 저장 경로 (2026-09-14 신규, -207).** `POST /ops/mentoring/release`는
   `requestId`를 받아야 부를 수 있는데, 그 id는 **컨트랙트가 발급하고 사용자의 `request()` 트랜잭션
   이벤트로만 나온다.** Node 릴레이어는 이 트랜잭션에 관여하지 않으므로 id를 알 방법이 없다.
   - 멘티가 MetaMask로 `request(mentor, styleId)` 호출 → `Requested(id, mentee, mentor, styleId, amount, deadline)`
   - 누군가는 이 이벤트를 받아 `mentoring.requests`에 `request_id`를 저장해야 한다.
   - **누가 받을지가 미정이다.** 세 가지 중 하나를 골라야 한다:
     (a) 프론트가 영수증에서 id를 읽어 Spring에 POST — 가장 단순하지만 사용자가 창을 닫으면 유실된다
     (b) Spring이 직접 이벤트를 구독 — Spring에 web3 의존성이 생긴다
     (c) listener가 구독해 Spring에 콜백 — 8번과 같은 `/internal/` 경로 문제를 그대로 안는다
   - 이게 정해지기 전까지 `/ops/mentoring/release`는 **구현은 끝났지만 부를 수가 없다.**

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
  |-- (필요할 때만, 폐쇄 전 구도) GET /read/tx/:txHash --->|
  |<-- 200 {status:"confirmed", confirmations:5} --|
```

> **위 마지막 두 줄은 폐쇄 전(v2 초안) 구도다.** §1/§4 수정에 따라 Spring은 이제 이 조회를 Node에 하지 않고
> 공개 RPC에 직접 `getTransactionReceipt`를 호출한다. Node→Ethereum RPC 구간(브로드캐스트, dry-run, 백그라운드
> 폴링)은 그대로 유효하다 — 바뀐 것은 Spring이 결과를 "어디서" 확인하느냐뿐이다.

## 10. 남은 것 (다음 스텝)

1. §8/`Chain_API_v2_Spring_논의사항.md`를 서동호님과 맞추기 — Day 7~9 실제 구현 전 필수.
2. ~~`CrewToken`(-156)·`WorkRegistry`(-157) 실배포~~ — **완료(2026-09-11)**. `deployments/ssafy.json` 주소를
   `06_Infra/.env`에 반영하는 작업만 남음 — 로컬엔 `06_Infra/.env` 실체가 없어 인프라 담당자 확인 필요.
3. ~~`MentoringEscrow`(-207) 착수 시 `/chain/tx/*` 상세 확정~~ — **컨트랙트 배포·`/ops/mentoring/release`
   연결 완료(2026-09-14)**, §2 참고. 다만 `/chain/tx/mentoring/request`는 **만들지 않는다** —
   `request()`가 `transferFrom(msg.sender)`라 서버가 대신 부르면 서버 잔고에서 빠진다(§3 참고).
   **남은 것은 Spring이 `Requested` 이벤트에서 `requestId`를 받아 저장하는 경로다(§8 신규 항목).**
4. ~~§0의 `/chain/read` Nginx 접두사 유지/제거 결정~~ — **완료(2026-09-11, 이연호 확인)**. `/chain/read/`
   통째로 폐쇄, `/chain` Nginx location을 만들지 않는 것이 최종 상태(§0/§1 참고). balance는 Spring 신규
   엔드포인트(`GET /api/me/balance`)로 이관 — 구현 여부는 §8 항목 7에서 추적.
5. ~~`POST /ops/work/register` listener 연결~~ — **완료(2026-09-11)**, §2 참고.
6. **`GET /api/me/balance` Spring 구현 확인** — 이연호님이 서동호님께 요청 예정(2026-09-11 신규, §1/§8 참고).
7. ~~트랜잭션 상태 추적 (SUBMITTED→CONFIRMED/VOIDED, backfill)~~ — **완료(2026-09-11, -154)**. §4/§8
   항목 8 참고.
8. **`POST /internal/chain/confirmed` 수신 핸들러가 Spring에 있는지 확인** — 2026-09-11 신규, §8 항목 8.
