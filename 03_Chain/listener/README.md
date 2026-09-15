# chain-listener

블록체인 연동 서비스. **이 프로젝트에서 유일하게 프라이빗 키를 들고 있는 컴포넌트다.**

```
React (MetaMask)  ──▶  Nginx  ──▶  Spring Boot  ──▶  chain-listener  ──▶  SSAFY 체인
                                        ◀── 이벤트 콜백 ──┘
```

`03_Chain/contracts` 와 다르다. contracts 는 **온체인에 배포되는 코드**로 CI 가 테스트만 돌리고,
이쪽은 **EC2 컨테이너**라 Jenkins 가 이미지를 굽고 배포한다 (`06_Infra/scripts/lib.sh` 참고).

---

## 담당 범위

| # | 항목 | 지라 | 상태 |
| --- | --- | --- | --- |
| 1 | 머클루트 빌더 (`src/merkle.js`) | -208 | ✅ 계산부 · ⛔ 데이터 수급 |
| 1 | 시즌 봉인 스케줄러 | -208 · -159 | 미착수 (위에 의존) |
| 2 | 이벤트 구독 → Spring 콜백 (컨펌 대기 + backfill) | -154 | ✅ 완료(2026-09-11) |
| 3 | 트랜잭션 실패 시 DB 레코드 `voided` 처리 | -154 | ✅ 완료(2026-09-11) |
| — | 스캐폴딩 + 공개 조회 API | -153 | ✅ |
| ~~가스 대납 (EIP-712 릴레이)~~ | ~~-155~~ | **제거됨** (아래) |

**현재는 조회만 동작한다.** 나머지는 각 컨트랙트가 배포되는 시점에 붙인다.

### 가스 대납이 없어진 이유 (2026-09-10)

SSAFY 체인은 `gasPrice` 가 0 이라 **잔액이 없어도 트랜잭션이 나간다.** 사용자가 MetaMask 로
컨트랙트를 직접 호출하면 되고, 그 비용이 0 이다. 대납할 것이 없다.

```
빠진 것   EIP-712 domain·types, nonce/deadline 관리, 서명 검증, 릴레이 전송,
         릴레이어 키 분산, 잔액 소진 모니터링, 대납 남용 방지
```

**릴레이어 키는 여전히 필요하다.** 우리가 실행하는 트랜잭션이 남아 있기 때문이다 —
시즌 봉인(`SEALER_ROLE`), 활동 보상 지급·작품 지문 등록(`ORACLE_ROLE`).
사용자 대신 서명하는 경로는 처음부터 없었고 앞으로도 만들지 않는다.

---

## 머클루트 빌더 (`src/merkle.js`)

시즌 봉인에 올라가는 `datasetRoot` 를 만든다. **순수 계산 모듈**이라 DB·체인·네트워크를
건드리지 않는다 — 검증 화면(`-162`)이 브라우저에서 같은 로직을 돌려야 하기 때문이다.

```js
const { buildFromMatches, proofFor, verifyProof } = require("./merkle");

const { root, levels, leaves } = buildFromMatches(matches);  // 정규화·정렬까지 한다
const proof = proofFor(levels, 0);
verifyProof(leaves[0], proof, root);   // → true
```

규칙은 기술 스펙 2-1 · 4-3 이다.

```
리프    keccak256(keccak256(abi.encode(uint64,uint64,uint64,uint8,uint64)))
내부    keccak256(sorted(left, right))
정렬    matchId 오름차순
홀수    다음 레벨로 승격 — 복제하지 않는다
정규화  workA < workB 로 재배치하고 choice 를 함께 뒤집는다
```

**`choice` 를 같이 안 뒤집으면 절반 가까운 경기의 승자가 반대로 기록된다.** 좌우 배치를
무작위로 하기 때문에(위치 편향 방지) DB 의 `choice` 는 "화면에 보인 순서" 기준이다.

**홀수 노드를 복제하면 서로 다른 경기 집합이 같은 루트를 낼 수 있다.** `merkletreejs` 를
옵션 없이 쓰면 여기서 갈린다 — 3건·5건 케이스만 다른 루트가 나온다.

### ⛔ 아직 실제로 돌릴 수 없다

계산부는 끝났지만 **경기 로그를 가져올 방법이 없다.**

```
listener 는 DB 에 직접 붙지 않는다 (아키텍처 절대 규칙 1 — 서비스 경계)
  → Spring 이 경기 로그를 내줘야 한다
  → 02_Backend 에 해당 엔드포인트가 아직 없다
  → BACKEND_BASE_URL 설정만 있고 호출하는 코드가 0줄이다
```

CSV 정규화를 Spring 이 할지 여기서 할지도 미정이다(`백엔드_API명세_블록체인요구사항.md`).
**지금은 이미 정규화된 입력이든 아니든 `buildFromMatches` 가 알아서 정규화한다** —
어느 쪽으로 정해져도 동작한다.

### 테스트 픽스처가 두 벌인 이유

```
03_Chain/contracts/merkle/fixtures/merkle-vector.json   정본
03_Chain/listener/test/fixtures/merkle-vector.json      복사본
```

`06_Infra/scripts/test.sh:90` 이 서비스 디렉터리만 컨테이너에 마운트해서
(`-v "${REPO_ROOT}/${dir}:/app"`) 여기 테스트가 `../contracts` 를 읽을 수 없다.
`src/abi/` 에 ABI 를 복사해 둔 것과 같은 제약이다.

**손으로 복사하지 않는다.** 생성기가 두 곳에 직접 쓴다.

```bash
cd 03_Chain/contracts && node merkle/scripts/gen-merkle-vector.js
```

1000건 케이스는 입력(`elo-golden.json`, 128KB)을 복사하지 않아 루트 대조를 여기서 하지
않는다. 규칙 커버리지는 1·2·3·5·8 로 충분하고 — 홀수 승격이 레벨 0(3건)과 레벨 1(5건)
양쪽에서 걸린다 — 1000건 대조는 contracts 쪽 생성기가 담당한다.

---

## 로컬 실행

```bash
cd 03_Chain/listener
npm install
cp .env.example .env      # 값을 채운다
npm run dev               # --watch
npm test                  # node:test
```

**개인키는 `.env` 에만 둔다.** `.gitignore` 에 들어가 있고, 커밋하면 즉시 폐기하고 새로 만들어야 한다.

---

## API

Nginx location 분리 기준과 이름을 맞췄다 (기술 스펙 6-2).

| 구분 | Express 마운트 | 외부 경로 | 인증 |
| --- | --- | --- | --- |
| ~~공개 조회~~ | `/chain/read/` | **폐쇄 (2026-09-11 확정).** Nginx에 `/chain` location 자체를 만들지 않는다 | 해당 없음 |
| **내부 전용** | **`/ops/`** | **외부 노출 없음** | 내부망 + `X-Internal-Api-Key` |

> **★ 2026-09-11 — ops 마운트가 `/chain/ops` → `/ops` 로 바뀌었다.** Spring 은 Nginx 를 거치지
> 않고 Docker 내부망에서 `http://chain-listener:3000/ops/...` 를 직접 부른다. `/chain/ops/` 는
> **Nginx 차단 규칙의 이름**이었을 뿐 Express 라우트가 아니었고, 그대로 뒀으면 Spring 호출이
> 전부 404 였다.
>
> **✅ 해결 (2026-09-11, 이연호 확인).** 위 비대칭 문제는 `/chain/read` 를 통째로 폐쇄하는 것으로
> 결론났다. 제가 여기 적어뒀던 "Nginx·Spring 이 컨테이너 이름으로 붙는다"는 설명도 절반은 틀렸었습니다 —
> **Spring 은** Docker 내부망에서 컨테이너 이름(`chain-listener`)으로 붙지만, **Nginx 는** 컨테이너가
> 아니라 호스트에 직접 설치된 프로세스라(`06_Infra/nginx/conf.d/app.conf` 헤더 주석 참고) 애초에
> 컨테이너 이름으로 붙을 방법이 없었습니다. 이제는 그것도 상관없는 이야기가 됐습니다 —
> `season`/`checkpoint`/`tx` 는 프론트가 공개 RPC 를 직접 호출하고(CORS 동작 실측 완료 — `OPTIONS` 204,
> `POST` 200 으로 `SeasonRegistry.today()` 실값 수신 확인), `balance` 는 지갑 연결 여부에 따라 정답의
> 출처가 갈리는 값이라 애초에 단순 체인 조회가 아니었습니다 — Spring 이 신규로 `GET /api/me/balance`
> 를 냅니다(지갑 연결 시 `balanceOf`, 미연결 시 `token_ledger` 누적치). **`app.conf` 에 `/chain/`
> location 이 지금 없는 상태가 곧 최종 상태입니다** — 추가 Nginx 변경은 필요 없습니다.

> `/chain/tx/` 계층은 **없앴다.** 가스 대납을 위한 통로였는데, 사용자가 컨트랙트를
> 직접 호출하게 되면서 서버를 경유할 이유가 사라졌다.

> **`/ops/` 를 외부에 열면 보상 위조가 가능해진다.** `claimSessionReward` 가 외부에서
> 호출되면 아무나 `sessionId` 를 만들어 토큰을 발행시킬 수 있다 — Node 는 세션 완주 사실을
> 모르고, 그 근거는 Spring 의 `vote_sessions` 에만 있다.
>
> `deny all`(403) 이 아니라 `return 404` 다. 403 은 그 엔드포인트가 존재한다는 사실을 노출한다.

### 동작하는 것

```
GET  /ops/health                                  릴레이어 nonce·블록
POST /ops/season/seal                             시즌 봉인      (-154)
POST /ops/checkpoint/seal                         일 체크포인트  (-154)
POST /ops/reward/session-claim                    투표 세션 완주 보상 (-161)
POST /ops/reward/game                             안목 게임 세트 보상 (-161)
POST /ops/reward/accrued                          지갑 연결 시 적립분 일괄 mint (-161)
POST /ops/work/register                           작품 지문 등록 (-157)
POST /ops/mentoring/release                       멘토링 예치금 지급 (-207)
GET  /ops/tx/:txHash                              내부 전용 tx 상태 조회 (-154, 아래 참고)
```

> **★ 2026-09-11 — `/chain/read/*` 세 개(`season`/`checkpoint`/`tx`) 폐쇄.** Nginx에 `/chain` location이
> 없어 외부에서 도달할 수 없다(위 "API" 절 참고). 코드(`src/routes/read.js`)는 지금 당장은 그대로 둔다 —
> 실제로 삭제할지, dead code로 남겨둘지는 별도 판단이 필요해서 아직 손대지 않았다.

> **★ 2026-09-11 — `/work/register` 연결.** `WorkRegistry` 컨트랙트가 SSAFY 체인에 배포되면서
> listener 라우트를 붙였다. `register(styleId, contentHash, metadataHash, origin,
> creatorAddress, metadataURI)`를 그대로 감싼다 — `origin`은 온체인 enum 정수(0/1)를 그대로
> 받지 않고 `"generated"`/`"uploaded"` 문자열로 받아 서버가 변환한다(토큰 금액을 wei로 안 받는
> 것과 같은 이유). 동일한 `contentHash`로 두 번째 등록을 시도하면 409 `DUPLICATE_CONTENT`
> (`existingWorkId` 포함)로 막힌다 — "이 창작자가 이미 등록했는지"가 아니라 "이 파일이 이미
> 등록됐는지"를 보는 가드다.

> **★ 2026-09-11 — `/reward/signup` 스텁을 `/reward/accrued`로 바꿨다.** CrewToken이
> 브랜치에 합쳐지면서 실제 필요가 분명해졌다: "가입 시점의 즉시 지급"이 아니라 "지갑이
> 생기는 시점의 일괄 정산"이 필요한 함수였다(Jira -161 "★ 추가 요구사항"). 지갑이 없던
> 동안 쌓인 적립분(가입 보상 40 T 포함)을 지갑 연결 시점에 한 번에 mint한다 — 데모처럼
> 가입과 동시에 지갑이 있는 경우도 이 경로로 100 T만 담아 1회 호출하면 된다. 컨트랙트의
> `claimAccruedReward(address to, uint256 amount)`를 그대로 연결한다. 주소당 1회만
> 허용되고(`accruedSettled`), 재호출은 409 `ALREADY_SETTLED`로 막힌다.
>
> 세 엔드포인트 모두 body의 토큰 금액(`amount`)은 wei가 아니라 **사람이 읽는 10진
> 문자열**로 받는다(예: `"15"`, `"220.5"`) — Spring이 BigInteger 없이 다룰 수 있게, 그리고
> 온체인 raw 값을 그대로 노출하지 않게 하기 위해서다. 서버가 `ethers.parseUnits(amount, 18)`
> 로 변환해 컨트랙트에 넘긴다.

> **★ 2026-09-11 — 트랜잭션 상태 추적(`src/txStore.js` + `src/confirmWatcher.js`) 완료
> (Jira -154, 담당 범위 2·3번).** 위 모든 write 엔드포인트는 브로드캐스트에 성공하면
> `txStore`에 `SUBMITTED`로 기록한다. 백그라운드 워커(`confirmWatcher`)가 5초마다(설정
> `CHAIN_POLL_INTERVAL_MS`) 영수증을 폴링해 컨펌 수가 기준(`CHAIN_CONFIRMATIONS`, 기본
> 3)에 도달하면 `CONFIRMED`로, mined됐지만 revert됐으면 `VOIDED`로 갱신한다 — §7 상태
> 머신 그대로다. `VOIDED`는 실패한 블록 직전 상태에서 `eth_call`을 재현해 커스텀 에러
> 이름을 최선을 다해 복원한다(완벽하진 않다 — 같은 블록의 앞선 tx 효과까지는 못
> 되돌린다).
>
> **season/checkpoint 봉인만** CONFIRMED가 되는 순간 Spring에 `POST
> /internal/chain/confirmed`를 1회성으로 호출한다(Chain_API_명세_v2.md §4 "예외" —
> 운영 알림). reward/work 계열은 Spring이 이미 자기 트리거로 202를 받아갔으므로 별도
> 알림이 필요 없다 — 그 결과는 Spring/프론트가 각자 공개 RPC로 직접 확인한다(§1).
>
> 저장소는 **메모리뿐이다.** Redis/Postgres를 새로 놓지 않았다 — 데모 규모에서 그럴
> 필요가 없다고 판단했다. 재시작하면 비므로, 시작 시 `watcher.backfill()`이 최근 500
> 블록(`CHAIN_BACKFILL_BLOCKS`)에서 릴레이어가 보낸 트랜잭션을 다시 찾아 채운다 — 이때
> 복구된 항목은 어떤 엔드포인트가 보냈는지 알 수 없어 `kind: "unknown"`으로 남고,
> Spring 알림 대상에서 자동으로 빠진다(모르는 걸 season/checkpoint로 잘못 알리는 것보다
> 안전).
>
> `GET /ops/tx/:txHash`는 이 상태를 내부에서 들여다보는 디버깅용이다 — `/chain/read/tx`
> 폐쇄(§1)의 대체가 아니다. Spring/프론트에게 열어주는 API가 아니라 우리끼리 운영 중
> 확인용으로만 쓴다.

**쓰기 엔드포인트는 모두 dry-run 먼저 한다.** `staticCall` 로 시뮬레이션해서 revert 하면 트랜잭션을
아예 만들지 않고, `SeasonRegistry` 커스텀 에러(`AlreadySealed`·`InvalidPeriod` 등)를
디코드해 409/400 으로 내린다. 성공하면 브로드캐스트하고 `202 { txHash, status: "pending" }`.

`/ops/checkpoint/seal` 은 `dayDate` 를 받지 않는다. 브로드캐스트 직전 온체인 `today()` 를
읽어 `today - 1` 로 계산한다 — 호출자와 체인의 날짜 경계가 어긋나는 것을 막는다.

**미봉인 시즌은 404 `SEASON_NOT_SEALED`** 를 반환한다. 컨트랙트는 revert 하지 않고
`sealedAt == 0` 인 빈 구조체를 주므로 여기서 변환한다.

### 501 로 막아둔 것

착수 전 엔드포인트는 **200 스텁을 두지 않는다.** Spring 이 성공으로 오인하면
그 상태로 통합 테스트가 통과해버린다.

```
POST /ops/reward-eligibility     -161   온체인 자격 판정 없음 — Spring 설계 필요
```

---

## ★ 검증 화면(SC-28)이 이 API 를 신뢰 소스로 쓰면 안 된다

`/chain/read/season/...` 은 **UI 보조용**이다.

```
브라우저 ──▶ 공개 RPC 직접 조회 ──▶ 이 API 값과 대조
```

브라우저가 공개 RPC 로 컨트랙트를 직접 조회해 대조해야 독립적인 검증이 성립한다.
우리 서버가 "일치합니다" 라고만 알려주는 구조는 검증이 아니다.

---

## 주의사항

### `dayDate` 는 KST 에폭 일수다

```
2026-09-09  →  20705       (block.timestamp + 9 hours) / 86400
               20260908 아님
```

컨트랙트 `today()` 가 반환하는 값과 같아야 한다. 일일 보상 한도
`dailyRewarded[user][day]` 도 같은 함수를 쓴다. API 는 ISO 문자열(`"2026-09-08"`)로
받고 **변환은 이 서비스 한 곳에서만** 한다.

### 미배포 컨트랙트는 0 주소로 시작한다

`CONTRACT_*_ADDRESS` 가 `0x000...0` 이어도 서버는 뜬다. 컨트랙트 하나가 미배포라고
전체가 못 뜨면 개발이 막힌다. 실제로 쓰려는 시점에 `requireContract()` 가 막고,
조회 라우트는 503 `NOT_DEPLOYED` 를 반환한다.

### 릴레이어 nonce 직렬화 — 부담이 크게 줄었다

단일 주소는 nonce 가 순차라 동시 요청이 줄을 선다. **가스 대납을 하던 때는 사용자 트랜잭션이
전부 이 주소를 거쳐서 시연 중 동시 클릭이 곧바로 병목이었다.**

지금은 사용자가 직접 호출하므로 릴레이어를 거치는 것은 **우리가 실행하는 트랜잭션뿐**이다.

```
시즌 봉인       월 8건
일 체크포인트    일 1건 (채택 시)
보상 지급       세션 완주마다
작품 지문 등록   출품마다
```

보상 지급이 가장 잦은데, 동시에 몰려도 큐가 흘러가는 수준이다. **키 분산은 당장 필요하지
않지만**, 부하가 보이면 `RELAYER_PRIVATE_KEYS`(쉼표 구분)로 늘리는 방향을 열어둔다.

### DB 에 직접 붙지 않는다

아키텍처 절대 규칙 1(다른 서비스의 테이블은 SELECT 도 금지). 도메인 데이터는 Spring 을
경유한다. CLAUDE.md 의 규칙 번호와는 무관하다 — 그쪽 1항은 Morning Routine 이다.

---

## 컨트랙트 주소

정본은 `03_Chain/contracts/deployments/ssafy.json` 이다. 배포 때마다 갱신된다.

```
SeasonRegistry   0x2364449C3B15644e1196e63e6D563999fD077104
CrewToken        0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e   (2026-09-11 배포)
PaidUnlock       0xf900e5BCA291637c31CC9D28C8AA93ff4de4fc61   (2026-09-11 배포, CONTRACT_TOKEN_ADDRESS와 무관 — 별도 프런트 연동)
MentoringEscrow  미배포 (-207)
WorkRegistry     0xDFad8934269Db69f2736cf3eD9993bE723BB71E1   (2026-09-11 배포)
```

**재배포하면 주소가 바뀐다.** 컨트랙트는 수정이 안 되므로 버그를 고치면 새 주소에
새로 배포된다. `06_Infra/.env` 갱신이 필요하고, **프론트는 `VITE_` 빌드 인자라
이미지 재빌드까지 해야 한다** (컨테이너 재시작만으로는 반영되지 않는다).

ABI 는 `src/abi/` 에 커밋해 둔다. `03_Chain/contracts/artifacts/` 는 gitignore 대상이라
빌드 환경에서 참조할 수 없다.

---

## 인프라 연동

```
docker-compose.yml   chain-listener
  build context      ../03_Chain/listener
  호스트 포트         열지 않는다 — Spring 은 Docker 내부망에서 컨테이너 이름(`chain-listener`)으로
                     붙지만, Nginx 는 컨테이너가 아니라 호스트 설치라 애초에 컨테이너 이름을 못 쓴다.
                     `/chain/read` 폐쇄로 Nginx 가 이 서비스에 붙을 일 자체가 없다(위 "API" 절 참고).
  이미지 태그         LISTENER_TAG
```

`06_Infra/scripts/test.sh` 가 `package.json` 에 `"test"` 스크립트가 있으면
`npm ci && npm test` 를 돌린다. Node 버전은 `.nvmrc` 로 결정된다 (현재 24).

### 인프라에 요청한 항목

```
CONTRACT_VOTE_ADDRESS → CONTRACT_SEASON_ADDRESS   이름 변경
CONTRACT_WORK_ADDRESS                             신규 추가
```

`VOTE` 는 투표를 온체인에 건별 기록하던 초기 설계에서 나온 이름이다. 지금은 투표를
오프체인 DB 에 쌓고 시즌 종료 시 머클루트 1건만 봉인하므로, 이 주소가 가리키는
컨트랙트는 `SeasonRegistry` 다.
