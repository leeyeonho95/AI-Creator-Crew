# 투표 보상 체인 연동 진단과 수정 설계

- 상태: **원인 복구 완료(§6.0)** · 재발 방지와 표시 결함 미착수
- 브랜치: `fix/BE/Vote_Chain_Reward`
- 기준 커밋: `dev` `ae0fc52`
- 담당: 서동호
- 최종 수정일: 2026-09-22

> **2026-09-22 복구됨.** 서버 `.env` 의 `ADMIN_PRIVATE_KEY` 를 `0x03A8…` 의 키로 되돌려
> (§6.0 A 안) listener 를 재시작했다. 같은 날 04:09·04:11 에 `RewardGranted` 2건이
> `0x03A8…` 서명으로 온체인에 찍혔다(id 960·961). 5일 만의 첫 지급이다.
>
> **다만 장애 구간의 미지급분은 자동으로 복구되지 않는다 — §6.6 참조.**

## 1. 신고된 증상

> 투표를 해도 지갑에 코인이 들어오지 않는다. 결과 화면에는
> 「토큰을 보내지 못했습니다」가 뜬다.

**원인은 확정됐다(§5).** `/srv/a302/dev/.env` 의 `ADMIN_PRIVATE_KEY` 가 권한 없는 주소로
파생되는 키로 바뀌어 있다. 코드 문제가 아니라 설정 문제이고, **체인에 쓰는 경로가 전부
죽어 있다** — 보상뿐 아니라 작품 등록과 시즌 봉인도 마찬가지다.

조사 과정에서 코드 결함 세 개를 함께 찾았다(§4). 그중 §4.3 이 이 사고를 9시간 동안
「잘못된 요청」으로 위장시켰다.

| 절 | 내용 |
|---|---|
| §3 | 코드 감사 — 미구현이 원인이 아니다 |
| §4 | 코드 결함 3개 |
| §5 | 원인 확정과 실측 근거 |
| §6 | 수정 — 6.0 이 증상을 없애고 나머지는 재발을 막는다 |

## 2. 관련 문서

| 구분 | 문서 | 이 문서에서 쓰는 내용 |
|---|---|---|
| 원 설계 | [blockchain-reward-design.md](blockchain-reward-design.md) | 상태별 `finish` 응답(§6.6), 잔액 정책(§6.7), 구현 순서(§13) |
| 공통 기반 | [blockchain-client-design.md](blockchain-client-design.md) | Request/Attempt 상태, 오류 분류 |
| 지갑 | [wallet-address-design.md](wallet-address-design.md) | 사용자당 한 주소, 오프체인 잔액 표를 두지 않는다 |
| 투표 API | [evaluation/api.md](evaluation/api.md) | `finish` 응답 계약 |
| 미결 항목 | [blockchain-open-items.md](blockchain-open-items.md) | 남은 결정 |

## 3. 코드 감사 결과 — 미구현이 원인이 아니다

[blockchain-reward-design.md §13](blockchain-reward-design.md)의 1~7번이 **실제로 코드에
들어와 있다.** 전 구간을 파일 단위로 확인했다.

| 구간 | 구현체 | 확인 |
|---|---|---|
| 세션 완료 → 보상 호출 | `PlayFinishService.finish` | 최초·반복 모두 `rewardPort` 호출. DB 커밋 뒤 |
| 포트 선택 | `BlockchainRewardAdapter` / `NoopRewardPort` | `aicc.blockchain.enabled` 로 배타 등록 |
| 지갑 조회 | `CurrentUserQueryService.findActiveUser` | 미연결 시 `WALLET_NOT_LINKED` 로 조기 반환 |
| 멱등 Request | `DefaultSessionRewardService` | `reward:session:{claimId}` |
| listener 제출 | `SessionRewardSubmissionService.submit` | `POST /ops/reward/session-claim` |
| listener 라우트 | `03_Chain/listener/src/routes/ops.js:225` | `claimSessionReward(voter, sessionId, pairCount)` |
| 영수증 확정 | `BlockchainReceiptPollingService` | `SUBMITTED → CONFIRMING → CONFIRMED` |

Client 경로와 listener 라우트, 요청 필드 이름(`voterAddress` · `sessionId` · `pairCount`)이
서로 일치한다. 배포 compose 도 `BLOCKCHAIN_ENABLED` 기본값을 `true` 로 두고
`CHAIN_LISTENER_BASE_URL` 을 내부 서비스명으로 준다.

**즉 「Spring 이 체인을 부르지 않는다」는 사실이 아니다.** Spring 은 매번 불렀고, listener 도
매번 컨트랙트를 불렀다. 거절당한 것은 그 다음이다(§5).

## 4. 코드에서 확인한 결함

### 4.1 투표 결과 화면은 확정을 끝내 보여주지 않는다

첫 `finish` 는 **항상** `pending()` 을 돌려준다. listener 가 202 를 주면 상태가 `SUBMITTED`
이고, [§6.6](blockchain-reward-design.md) 표가 이를 `REWARD_PENDING` 으로 정한다. 맞는 설계다
— 202 는 브로드캐스트 성공이지 mint 확정이 아니다.

문제는 그 다음이다.

- 확정은 `BlockchainReceiptPollingService` 가 **나중에** `CONFIRMED` 로 기록한다.
- 결과 화면에 그 변화를 가져오는 경로가 없다. 푸시도, 폴링도 없다.
- 반복 `finish` 는 저장된 상태를 읽어 `confirmed()` 를 돌려주지만,
  `PlayDonePage.tsx:58` 이 `result` 가 있으면 재호출하지 않는다.

그래서 투표 결과 화면이 보여주는 마지막 문장은 언제나 「토큰을 보내는 중입니다」다.

**다만 제품 전체로 보면 확정이 안 보이는 것은 아니다.** `GET /api/users/me/profile`
(그리고 전환용 별칭 `/api/me/profile`)이 `TokenBalanceReader` 로 온체인 잔액을 읽어
`tokenBalance` 를 싣는다. 내 프로필과 계정 메뉴에는 지급된 토큰이 반영된다.

> `GET /api/users/me` 에 잔액을 얹지 않은 것은 의도된 결정이다 —
> [API_연결_계획.md §2.3](../../../docs/API_연결_계획.md), RPC 장애 시 전원 로그아웃을 막기
> 위해서다. 그래서 잔액은 프로필 경로에만 있다.

### 4.2 보상 응답의 `tokenBalance` 만 0으로 고정돼 있다

```java
public static RewardOutcome confirmed(int completedPairs) {
    return new RewardOutcome(Math.multiplyExact(completedPairs, 2L), 0L, null);
}
```

[§6.7](blockchain-reward-design.md) 이 「이 브랜치에서 잔액 조회까지 구현하면 실제 온체인
잔액을 반환한다」고 예고했고, 그 상태로 남아 있다. `PlayFinishResponse` 의 스키마 주석도
`현재는 온체인 balanceOf 미연동으로 0을 반환` 이다.

**그런데 잔액을 읽는 코드는 그 뒤에 두 개나 생겼다.**

| 구현체 | 위치 | 실패 정책 |
|---|---|---|
| `TokenBalanceReader` | `app/identity/service` | 0 으로 표시. 화면이 죽지 않는다 |
| `ChainTokenBalanceAdapter` | `app/studio/adapter` | 503 으로 올린다. 유료 게이트라 뭉개면 안 된다 |

보상 응답만 아직 상수 0 이다. 프로필은 실제 잔액을 보여주는데 투표 결과 화면은 0 을
보여주므로 **같은 화면 흐름 안에서 숫자가 어긋난다.**

### 4.3 알 수 없는 revert 가 「잘못된 요청」으로 뭉개진다

`handleRewardRevert`(`03_Chain/listener/src/routes/ops.js:450`)의 `default` 는 **모르는
revert 를 전부 400 `VALIDATION_ERROR` 로 바꾼다.**

```js
default:
  return res.status(400).json({ code: "VALIDATION_ERROR", message: e.errorName });
```

Spring 쪽도 대칭으로 뭉갠다. `mapRejected` 는 `ALREADY_REWARDED` 와
`DAILY_CAP_EXCEEDED` 만 구분하고 나머지는 모두 `REWARD_FAILED` 다.

그래서 **권한 누락·ABI 불일치처럼 운영 설정이 틀린 경우와 요청이 틀린 경우를 구분할 수
없다.** 화면에는 똑같이 「토큰을 보내지 못했습니다」가 뜨고, `blockchain_requests.error_code`
에도 똑같이 `VALIDATION_ERROR` 가 남는다. 원인을 좁히는 데 드는 시간이 이 한 줄에서 나온다.

`AccessControlUnauthorizedAccount`(OpenZeppelin 권한 실패)는 이 경로에서 가장 그럴듯한
미등록 revert 인데, 지금 구조에서는 그것이 발생했는지조차 응답으로 알 수 없다.

### 4.4 토큰 내역이 미지급분을 「적립」으로 보여준다

2026-09-22 에 토큰 내역(SC-26)이 들어왔다. **잔액은 옳고 목록이 틀렸다.**

`MyWalletService` 는 `balance` 를 `TokenBalanceReader` 로 온체인에서 읽는다. 클래스 주석도
「원장 누계를 잔액이라고 부르지 않는다」고 못박았다 — [wallet-address-design.md]
(wallet-address-design.md) 의 결정을 지켰다.

문제는 `JdbcMyWalletQuery` 가 UNION 하는 **출처들의 조건이 제각각**이라는 점이다.

| 행 종류 | 출처 | 체인 확인 |
|---|---|:---:|
| 가입 보상 | `blockchain_requests` | ✅ `status = 'CONFIRMED'` |
| **투표 완주** | `play_sessions` | ❌ **없음** |
| **안목 게임** | `game_sessions` | ❌ **없음** |
| 스튜디오 소모 | `studio_generate_jobs` | `status = 'SUCCEEDED'` |

투표 완주는 `reward_claim_id IS NOT NULL AND completed_pairs > 0` 이면 무조건 적립으로
찍는다. 가입 보상은 `CONFIRMED` 를 확인하므로 의도된 설계라기보다 누락으로 보인다.

> **게임 가지는 `fix/BE/Game_Token_History` 가 더했다**(2026-09-22). 게임 보상이 내역에
> 아예 안 보이던 것을 고치면서, 투표와 같은 기준으로 맞췄다 — 게임만 엄격하게 하면
> 「투표는 보이는데 게임만 안 보인다」가 생기기 때문이다. 담당자가 이 절을 모르는 상태에서
> 내린 판단이고, 그 상황에서는 맞다. **네 출처를 한 번에 정리하는 것이 이 절의 몫이다.**

실측 — `0x93f5…` 지갑(2026-09-22)

| 항목 | 화면 | 온체인 |
|---|---:|---:|
| 08:58 +10 · 09:34 +24 · 10:33 +24 · 10:48 +8 | 적립 | **미지급** |
| 13:09 +32 · 13:11 +32 | 적립 | ✅ 64 지급 |
| | 누계 127 | 잔액 149 |

네 건의 합 66 CREW 가 §6.6 의 `REJECTED` 4건과 **정확히 일치한다.**

**이것이 사고를 가린다.** 사용자에게는 적립됐다고 보이는데 지갑에는 없다. 소급을 미루면
「코인이 사라졌다」는 신고로 돌아온다.

#### 판정 기준 (2026-09-22 합의)

**금액을 체인 요청의 상태로 정한다.** 지갑 유무로 가르지 않는다.

| 상태 | 금액 | 뜻 |
|---|---:|---|
| 요청 행 없음 | **0** | 지갑 없이 활동해 애초에 지급 대상이 아니었다 |
| `REQUESTED`·`SUBMITTING`·`SUBMITTED`·`CONFIRMING` | +N | 가는 중 |
| `CONFIRMED` | +N | 지급됨 |
| `REJECTED`·`VOIDED`·`UNKNOWN` | **0** | 끝났고 못 받았다 |
| `REJECTED` + `ALREADY_REWARDED` | **+N** | 예외. 아래 |

조인은 `request_id` 로 건다 — 세션은 `'reward:session:' || reward_claim_id`,
게임은 `'reward:game:' || …`. 가입 보상 가지는 이미 `blockchain_requests` 를 본다.

**왜 지갑 유무가 아닌가.** `walletAddress` 는 **조회 시점** 상태인데 지급 자격은 **투표
시점**에 갈렸다. 지갑 없이 투표한 사람이 나중에 지갑을 연결하면 과거 세션이 다시
「적립」으로 되살아난다. 요청 행은 그때의 판정이 남은 기록이라 그런 일이 없다 —
`BlockchainRewardAdapter` 가 `request()` 를 부르기 **전에** 지갑 null 이면 반환하므로,
행이 없다는 것이 곧 「그때 자격이 없었다」는 뜻이다.

실제로 이미 일어나 있다. **재배포 전 안목 게임 미지급분 14건(4명, 253 CREW)은 네 명 다
지갑이 연결돼 있어** 지갑 기준으로는 안 잡히고 요청 존재 기준으로만 잡힌다.

**왜 미확정을 한 덩어리로 보지 않는가.** `REJECTED` 를 +N 으로 두면 §4.4 를 쓰게 만든
66 CREW 사례가 그대로 남는다 — 그 4건이 `REJECTED` 라 「요청 있음」에는 걸린다. 반대로
진행 중인 것까지 0 으로 두면 투표 직후 몇 초간 0 이 보인다. 상태로 가르면 둘 다 없다.

**`ALREADY_REWARDED` 는 예외다.** 컨트랙트가 「이미 줬다」고 거절한 것이라 실제로는 지급된
것이고, `BlockchainRewardAdapter.mapRejected` 도 이것만 `confirmed()` 로 정규화한다.
화면만 0 을 주면 둘이 다른 말을 한다. 마지막 시도의 `error_code` 를 LATERAL 로 읽는다 —
`findBackfillCandidates` 가 쓰는 방식 그대로다.

> `UNKNOWN` 은 체인에 갔는지 모르는 상태라 0 이 실제보다 낮을 수 있다. 그래도 0 으로
> 둔다 — 없는 돈을 있다고 하는 것보다 안전하고, 상단 잔액은 어차피 온체인을 읽으므로
> 진실은 거기 있다.

#### 소급과의 관계 — 조율이 필요 없다

소급 대기 22건은 이 기준에서 **지금 0 으로 뜨다가 소급 성공 후 `CONFIRMED` 가 되면 +N 으로
바뀐다.** 화면이 항상 사실을 따라가므로 데이터 손질도 배포 순서 조율도 필요 없다.
그 며칠간 실제보다 낮게 보이지만 그쪽이 안전한 방향이다.

재배포 전 게임 판도 자동으로 0 이 되므로 **dev DB 정리가 필요 없어진다**(§6.6).

#### 배지는 별개다

금액이 이미 사실이므로 배지는 「왜 0인지」를 설명하는 개선이지 정확성 문제가 아니다.
`withheldReason` 어휘가 이미 있으니(§5.8) 나중에 같은 말을 쓴다.

**범위는 네 출처 전부다.** 투표와 게임 둘만 고치면 같은 화면에서 어떤 줄은 기준이 다르게
된다.

**담당: `fix/BE/Game_Token_History` 쪽.** `JdbcMyWalletQuery` 는 이 브랜치가 만든 코드가
아니고, 게임 가지를 더하면서 네 출처를 모두 본 사람이 그쪽이다.

## 5. 원인 확정 — 2026-09-22

**listener 가 권한 없는 주소로 서명하고 있다.** 공개 RPC(`https://rpc.ssafy-blockchain.com`,
chainId 31221)와 서버의 `/ops/health` 로 확인했다. 아래는 전부 실측값이다.

### 5.0 결론

| | 주소 | `REWARD_MINTER_ROLE` | nonce |
|---|---|---|---|
| **listener 가 지금 쓰는 키** | `0x89374Ad3…bb2035E` | ❌ **false** | **0** |
| 기록된 relayer | `0x03A8cB3F…15E3cBd` | ✅ true | 18 |
| 배포자(admin) | `0x9ffC18d0…Ba934796` | ✅ true | 20 |

`0x8937…` 은 **이 체인에서 트랜잭션을 한 건도 보낸 적이 없다**(nonce 0). 새로 만들어졌고
권한을 받은 적이 없는 키다. `deployments/ssafy.json` 의 `roles.relayer` 기록과도 다르다.

그래서 `claimSessionReward` 가 `AccessControlUnauthorizedAccount` 로 revert 하고,
§4.3 의 `default` 가 그것을 400 `VALIDATION_ERROR` 로 바꾸고, Spring 이 `REWARD_FAILED` 로
뭉갠다. 화면에 뜬 「토큰을 보내지 못했습니다」가 그 끝이다.

**투표 보상만의 문제가 아니다.** 같은 키로 같은 결과가 난다.

| 기능 | 필요한 역할 | `0x8937…` 보유 | Spring 이 부르나 |
|---|---|:---:|---|
| 세션 보상 · 가입 보상 | `CrewToken.REWARD_MINTER_ROLE` | ❌ | ✅ |
| 작품 온체인 등록 | `WorkRegistry.ORACLE_ROLE` | ❌ | ✅ |
| 게임 보상 | `CrewToken.REWARD_MINTER_ROLE` | ❌ | ⬜ `NoopGameRewardPort` |
| 시즌·체크포인트 봉인 | `SeasonRegistry.SEALER_ROLE` | ❌ | ⬜ **미배선** |

**Spring 이 실제로 부르는 두 경로 — 보상과 작품 등록 — 이 죽어 있었다.**

시즌 봉인은 `BlockchainRequestType.SEASON_SEAL` 이 enum 에만 있고 그것을 만드는 코드가
없다. listener 에 `/ops/season/seal` 라우트는 있지만 **Spring 이 한 번도 부르지 않는다.**
온체인의 `SeasonSealed` 5건은 전부 `styleId=255`, `seasonNo` 9999·999001·9001~9003 으로
손으로 넣은 시험값이다. 이 키 사고와는 무관하고, 복구 후에도 저절로 돌지 않는다.

### 5.1 그 밖에는 모두 정상이다

| 항목 | 실측값 | 판정 |
|---|---|---|
| `totalSupply` | 215 CREW / 상한 10,000,000 | `SupplyCapExceeded` 아님 |
| `PAIR_REWARD_RATE` | 2 CREW | 설계와 일치 |
| `DAILY_REWARD_CAP` | 100 CREW (= 50쌍) | 한도 자체는 정상 |
| 서명자 잔고 | 0 ETH | **문제 아님.** 이 체인은 gasPrice 0 |
| listener `contracts` | season·token·escrow·work 전부 `true` | 주소 설정 정상 |
| 컨테이너 | 9시간 연속 `Up` | 기동 정상 |

컨트랙트도 권한 부여 자체도 멀쩡하다. **틀린 것은 `.env` 의 키 하나뿐이다.**

### 5.2 결정적 사실 — 5일간 지급이 없다

`RewardGranted` 이벤트를 배포 블록부터 전수 조회했다. 총 19건이고 **마지막이
2026-09-17 05:51 UTC, `sessionId=12`** 다. 오늘까지 5일간 한 건도 없다.

```
2026-09-17T05:39:35Z  blk 11295060  SESSION id=9   2.0 CREW
2026-09-17T05:40:15Z  blk 11295064  SESSION id=10  2.0 CREW
2026-09-17T05:45:05Z  blk 11295093  SESSION id=11  2.0 CREW
2026-09-17T05:51:05Z  blk 11295129  SESSION id=12  2.0 CREW   ← 마지막
```

`AccruedSettled`(가입 보상 40 CREW)도 2026-09-17 04:10 의 1건이 전부다.

`id` 가 2~12 의 작은 연번이라는 점이 중요하다. `reward_claim_id_seq` 가 09-17 에 12 까지
갔다는 뜻이고, 그 뒤 **한 번도 체인에 닿지 않았다.**

### 5.3 서명 키가 언제 바뀌었나

성공한 19건의 트랜잭션 서명자(`tx.from`)를 전수 조회했다. **키가 두 번 바뀌었고 두 번째가
사고다.**

| 기간 | 서명자 | 건수 |
|---|---|---:|
| 09-14 | 배포자 `0x9ffC…` | 6 |
| 09-16 권한 분리 → 09-17 | relayer `0x03A8…` | 13 |
| 09-17 05:51 이후 | **`0x8937…` (권한 없음)** | **0** |

09-16 의 권한 분리는 제대로 됐고 09-17 까지 정상 동작했다. 그 뒤 `/srv/a302/dev/.env` 의
`ADMIN_PRIVATE_KEY` 가 **권한을 받은 적 없는 새 키로 교체됐다.** 교체한 사람이 권한 부여
스크립트를 함께 돌리지 않았다.

### 5.4 `0x03A8…` 은 어디서 왔나

저장소에 유래가 없어 보이지만 커밋 이력에 전부 있다.
**`8ca6b69`**(이연호, 2026-09-16 11:21) — 「정산용 릴레이어 지갑 분리 — 서버 키와 admin 을
나눈다」.

그전까지 배포자 지갑 하나가 admin·sealer·minter·oracle 을 겸했다. 커밋 메시지가 나눈
이유를 적어 두었다.

> 그 키가 서버에 올라가면, 키가 샜을 때 멘토링 지급과 작품 등록이 뚫리고 admin 까지 같은
> 키라 권한 회수도 함께 뚫린다. 되돌릴 방법이 없어진다.

그래서 `scripts/new-relayer-wallet.js` 가 `ethers.Wallet.createRandom()` 으로 **그날 새로
만든 난수 지갑**이 `0x03A8…` 이다. 스크립트는 개인키를 화면에 찍지 않고 파일에만
쓴다(`mode 0o600`) — 터미널에 찍히면 셸 히스토리·스크롤백·화면 공유에 남기 때문이다.

**키는 저장소에 없다. 파일로 전달됐다.** 같은 커밋의 마지막 줄이다.

> 남은 것 — 서버 `.env` 의 `ADMIN_PRIVATE_KEY` 설정과 `APP_SERVICES` 복귀는 인프라
> 담당자와 함께 해야 한다. **키는 파일로 전달한다.**

파일 형식은 이렇고, 사용 예시 경로는 `~/relayer-key.txt` 다.

```
# 정산용 릴레이어 개인키. 저장소에 넣지 말 것.
# 주소 0x03A8cB3Fe15B48F5f8A9d21077144F0B215E3cBd
ADMIN_PRIVATE_KEY=0x...
```

### 5.5 이름이 사고를 거들었다

**`ADMIN_PRIVATE_KEY` 는 admin 키가 아니다.** listener 는 이 값을 릴레이어 키로 쓴다.

```js
// 03_Chain/listener/src/config.js:60
relayerKey: privateKey("ADMIN_PRIVATE_KEY"),
```

서버에 있는 키 슬롯은 **이것 하나뿐**인데 이름은 admin 을 가리킨다. 그리고
`06_Infra/.env.example` 은 09-16 이후 갱신되지 않아 아직 이렇게 되어 있다.

```
# 지갑이 정해지면 여기에 넣고 리스너를 다시 활성화한다.
ADMIN_PRIVATE_KEY=0xchange-me
```

「지갑이 정해지면 넣어라」라고만 하고 **그 주소가 온체인 권한 4종을 받아야 한다는 말이
어디에도 없다.** 새 지갑을 만들어 채워 넣으면 listener 는 정상 기동하고 헬스체크도 통과한다.
실패는 요청 하나하나에서만 일어난다.

§6.2 의 기동 시 역할 검증이 이 구멍을 직접 막는다. 변수 이름도 `RELAYER_PRIVATE_KEY` 로
바꾸는 것이 옳지만, 서버 `.env` 와 compose 를 함께 고쳐야 하므로 복구 뒤에 한다.

### 5.6 코드를 읽어 기각한 것들

원인을 좁히는 과정에서 다음을 근거와 함께 배제했다. 같은 증상이 다시 나오면 이 표부터
건너뛸 수 있다.

| 후보 | 기각 근거 |
|---|---|
| 일일 한도·중복 지급·총량 한도 | 각자 별도 문구가 있다. §5.1 |
| `pairCount = 0` → `InvalidAmount` | `SessionRewardPayload.create` 가 1~65535 만 허용 |
| 지갑 주소 형식 | 같은 곳에서 소문자 정규화. `isAddress` 통과 |
| `INTERNAL_KEY` 불일치 | listener 가 **404** 를 준다 → `UNAVAILABLE` → `UNKNOWN` 문구 |
| listener 미기동·5xx·`NOT_DEPLOYED` | 전부 `UNAVAILABLE`/503 → `UNKNOWN` 문구 |
| Spring 의 오류 파싱 | `resolvedCode()` 가 `{code}`·`{error:{code}}` 둘 다 처리한다 |
| 가스 부족 | 이 체인은 gasPrice 0. listener 주석도 같은 말을 한다 |

### 5.7 판별에 쓴 명령 — 다시 필요할 때

**① listener 가 실제로 쓰는 서명 주소.** 이 한 줄이 원인을 잡았다.

```bash
docker exec a302-dev-chain-listener-1 node -e "fetch('http://localhost:3000/ops/health',{headers:{'X-Internal-Api-Key':process.env.INTERNAL_KEY}}).then(r=>r.json()).then(o=>console.log(JSON.stringify(o,null,2)))"
```

`relayerAddress` 를 `deployments/ssafy.json` 의 `roles.relayer` 와 대조한다.
인증 실패는 **401 이 아니라 404** 다(「존재를 알려주지 않는다」) — 경로 오류와 헷갈리지 않는다.

**② 거부 코드의 정본.**

> `error_code` 는 `blockchain_requests` 가 아니라 `blockchain_transaction_attempts` 에
> 있다. 요청은 상태만 갖고, 거부 코드와 txHash 는 시도(attempt)에 남는다.

```sql
SELECT r.request_id, r.status, r.created_at,
       a.attempt_no, a.status AS attempt_status,
       a.tx_hash, a.error_code, a.error_message
  FROM blockchain_requests r
  LEFT JOIN blockchain_transaction_attempts a
         ON a.blockchain_request_id = r.id
 WHERE r.request_type = 'SESSION_REWARD'
 ORDER BY r.created_at DESC, a.attempt_no DESC
 LIMIT 20;
```

`error_code` 가 `VALIDATION_ERROR` 면 §4.3 때문에 그 이상은 알 수 없다 — listener 컨테이너
로그의 `e.errorName` 을 봐야 한다. `error_message` 는 지금 **항상 비어 있다**(§6.1).

| ② 결과 | 해석 |
|---|---|
| 행이 없다 | `NoopRewardPort` 가 떴거나 지갑 미연결 |
| `REQUESTED` 에서 멈춤 | 제출이 시도되지 않았다. 애플리케이션 로그 |
| `UNKNOWN` | listener 에 닿지 못했다 |
| `REJECTED` + `VALIDATION_ERROR` | **이번 사고가 여기다.** §5.0 |
| `SUBMITTED` 에서 멈춤 | 영수증 폴링이 안 돈다 |
| `CONFIRMED` | 체인은 성공했다 — §4 가 원인 |

### 5.8 참고 — 화면 문구와 원인의 대응

| 화면 문구 | `withheldReason` |
|---|---|
| 토큰 지급이 아직 연결 전입니다 | `REWARD_NOT_CONNECTED` |
| 지갑을 연결하면 토큰을 받을 수 있습니다 | `WALLET_NOT_LINKED` |
| 토큰을 보내는 중입니다 | `REWARD_PENDING` |
| 오늘 받을 수 있는 토큰을 다 받았습니다 | `DAILY_REWARD_CAP_EXCEEDED` |
| **토큰을 보내지 못했습니다** | **`REWARD_FAILED` ← 신고된 문구** |
| 결과를 아직 확인하지 못했습니다 | `REWARD_STATUS_UNKNOWN` |

매핑은 `01_Frontend/src/pages/PlayDonePage.tsx` 의 `WITHHELD` 다.

### 5.9 곁들여 확인할 것

MetaMask 잔액은 **CrewToken 을 import 해야** 보인다. ERC-20 은 컨트랙트 주소를 직접 추가해야
목록에 뜬다 — `deployments/ssafy.json` 의 `CrewToken`
(`0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e`), 네트워크는 chainId 31221.

이번 신고에서는 **원인이 아니다.** §5.2 가 밝힌 대로 09-17 이후 mint 자체가 없으므로 지갑에
보일 것이 애초에 없다. 다만 09-17 이전에 투표한 계정이라면 잔액이 실제로 있을 수 있어,
「지갑에 안 보인다」는 관찰과 분리해 둘 필요가 있다.

## 6. 수정 설계

**6.0 이 증상을 없앤다. 6.1~6.3 은 같은 사고가 다시 나지 않게 한다.** 둘을 섞지 않는다 —
6.0 은 코드 변경이 없고, 나머지는 배포가 필요하다.

### 6.0 서명 키를 바로잡는다 〔완료 — 2026-09-22〕

**A 안으로 닫혔다.** `0x03A8…` 의 키 파일이 남아 있어 `.env` 한 줄 교체와 listener 재시작만으로
끝났다. 온체인 트랜잭션도 코드 변경도 없었다.

| 확인 | 결과 |
|---|---|
| `/ops/health` 의 `relayerAddress` | `0x03A8cB3F…15E3cBd` |
| `RewardGranted` 재개 | 2026-09-22 04:09:55 (id 960), 04:11:55 (id 961) |
| 서명자 | `0x03A8…` — 09-17 이전과 같다 |

`reward_claim_id` 가 12 에서 960 으로 뛴 것은 장애 구간에도 세션이 계속 완주됐기 때문이다.
그 사이의 청구는 지급되지 않았다 — §6.6.

#### 후속 확인 — 나머지 쓰기 경로 (2026-09-22, 온체인 실측)

| 경로 | 마지막 이벤트 | 판정 |
|---|---|---|
| 세션 보상 `RewardGranted` | **09-22 04:11** (id 961) | ✅ 복구됨 |
| 가입 보상 `AccruedSettled` | 09-17 04:10, **총 1건** | ⚠ 09-17 이후 아무도 못 받았다 — §6.6 |
| 작품 등록 `WorkRegistered` | 09-16 02:20 (workId=3), **총 3건** | ⚠ 확인 필요 |
| 시즌 봉인 `SeasonSealed` | 09-17, 전부 시험값 | — Spring 미배선. 원래 안 돈다 |
| 일 체크포인트 | **0건** | — 한 번도 쓰인 적 없다 |

작품 등록이 09-16 이후 멈춘 것은 이 키 사고만으로 설명되지 않는다. 그 사이 온체인 등록
기능 자체가 들어왔고(V15 provenance, `WorkRegistrationOrchestrationService`),
`WORK_REGISTRATION_ENABLED` 는 `application.yml` 기본값이 `false` 이고 compose 가 `true` 로
덮는다. 서버 `.env` 가 그것을 다시 덮고 있는지, AI 승인을 통과한 작품이 없었는지,
장애로 `REJECTED` 가 쌓였는지를 갈라 봐야 한다.

**prod 스택에는 `a302-prod-chain-listener-1` 컨테이너가 없다.** `scripts/lib.sh` 의
`APP_SERVICES` 에는 `chain-listener` 가 들어 있고 `DEV_ONLY_SERVICES` 는 `test` 뿐이므로,
빠질 이유가 없다 — **prod 스택 자체가 떠 있지 않을 가능성이 높다.** master 배포 여부를
확인한다.

아래는 당시 판단 근거로 남겨 둔다.

두 길이 있고 **가진 키에 따라 정해진다.** 지금 팀이 가진 `ADMIN_PRIVATE_KEY` 는
`0x8937…` 로 파생되는 키이며, 그 주소는 아무 역할도 없고 **스스로에게 권한을 줄 수도 없다**
(`ADMIN_ROLE` 없음). 따라서 이 키만으로는 복구가 불가능하다.

| 길 | 필요한 키 | 온체인 트랜잭션 | 문서 수정 |
|---|---|:---:|---|
| **A. 키를 되돌린다** | `0x03A8…` 의 개인키 | 없음 | 없음 |
| **B. 새 주소에 권한을 준다** | `0x9ffC…`(admin) 의 개인키 | 3건 | `deployments/ssafy.json` |

**A 를 우선한다.** `0x03A8…` 은 이미 세 역할을 다 갖고 있어 `.env` 한 줄과 재시작으로 끝난다.
온체인 상태를 건드리지 않으므로 되돌릴 것도 없다.

```bash
cd /srv/a302/dev
# .env 의 ADMIN_PRIVATE_KEY 를 0x03A8… 의 키로 교체한 뒤
docker compose --env-file .env --env-file .tags -p a302-dev \
  -f docker-compose.yml -f docker-compose.dev.yml \
  up -d --no-deps --force-recreate chain-listener
```

`0x03A8…` 의 키를 아무도 갖고 있지 않다면 B 로 간다. `03_Chain/contracts/scripts/
grant-relayer-roles.js` 를 `0x8937…` 대상으로 실행하고, 끝난 뒤 `deployments/ssafy.json` 의
`roles.relayer` 와 `grantedAt` 을 **반드시 같이 고친다.** 이번 사고의 절반은 기록과 실제가
갈라진 것이었다.

어느 쪽이든 완료 판정은 같다 — §7.1 로 `RewardGranted` 가 다시 찍히는지 본다.

> **prod 스택도 같이 확인한다.** 이 문서는 dev 만 봤다. `a302-prod` 의 `.env` 가 같은 키를
> 쓰고 있다면 운영도 같은 상태다.

### 6.1 revert 사유를 잃지 않는다 〔재발 방지〕

listener 의 `default` 가 `e.errorName` 을 `message` 에 담고는 있지만, Spring 은
`resolvedCode()` 로 `code` 만 읽고 `message` 를 버린다. 양쪽을 고친다.

**listener** — 모르는 revert 에 전용 코드를 준다. 400(잘못된 요청)이 아니라
**500(서버 설정 문제)** 이 맞다. 요청은 정상인데 체인이 거부한 것이고, 재시도해도 같은
결과이므로 `REJECTED` 로 기록돼야 한다.

```js
default:
  return res.status(400).json({
    error: { code: "UNEXPECTED_REVERT", errorName: e.errorName },
  });
```

> 상태 코드를 바꾸면 Spring 의 `fromHttpError` 가 500 을 `UNAVAILABLE` → `UNKNOWN` 으로
> 보낸다. 재전송하지 않는다는 점은 같지만 「모른다」로 남는다. **이번 사고에서는 400 이
> 맞았다** — 권한 실패는 재시도해도 같으므로 `REJECTED` 가 옳다. 400 을 유지하되 코드만
> `UNEXPECTED_REVERT` 로 바꾸고 `errorName` 을 싣는 쪽을 택한다.

**Spring** — `ListenerErrorResponse` 에 `errorName` 을 받아 남긴다. 화면 문구는 그대로
`REWARD_FAILED` 여도 되지만, **운영자가 DB 한 줄로 원인을 알 수 있어야 한다.**

**마이그레이션이 필요 없다.** `blockchain_transaction_attempts.error_message
varchar(500)` 이 이미 있고 엔티티에 매핑돼 있는데 **한 번도 쓰이지 않는다** — getter 만 있고
쓰는 경로가 없다. `markRejected(errorCode)` 를 `markRejected(errorCode, errorMessage)` 로
넓혀 그 칸을 채우면 된다. `error_code` 는 `varchar(100)` 이라
`UNEXPECTED_REVERT` 같은 값도 그대로 들어간다.

`AccessControlUnauthorizedAccount` 는 `handleRewardRevert` 에 **명시적 case 로 추가**한다.
전용 코드 `NOT_AUTHORIZED` 와 함께 revert 인자의 주소·역할 해시를 싣는다. 그러면 로그 한 줄로
「어느 주소에 어느 역할이 없다」가 바로 읽힌다.

서명 키 교체는 이 프로젝트에서 **두 번** 일어났다(compose 주석의 `0xchange-me` 사고,
그리고 §5.3). 세 번째가 있으면 즉시 드러나야 한다.

### 6.2 기동 시 서명 주소를 검증한다 〔재발 방지〕

더 나은 방어선이 있다. listener 는 이미 기동할 때 릴레이어 주소를 출력한다
(`index.js:78`). **거기서 역할까지 확인하고 없으면 경고를 남긴다.**

```text
릴레이어    0x8937…
⚠ CrewToken.REWARD_MINTER_ROLE 없음 — 보상 지급이 전부 실패한다
```

`hasRole` 3번은 읽기 호출이라 비용이 없다. 이번 사고는 **9시간 동안 아무 신호 없이**
지속됐는데, 이 세 줄이면 컨테이너가 뜨는 순간 드러났다.

기동을 실패시킬지는 선택이다. 권한 없이 뜨는 것이 조용히 실패하는 것보다 나은 상황은
없으므로 실패시키는 쪽이 맞지만, 배포 파이프라인이 listener 하나 때문에 롤백된 전례가 있어
(compose 주석) **경고만 남기고 뜨는 쪽**을 먼저 넣는다.

아래 6.3·6.4 는 §4.1·§4.2 의 표시 결함이다.

### 6.3 `tokenBalance` 를 실제 잔액으로

**새 포트도 새 어댑터도 만들지 않는다.** `TokenBalanceReader` 를 그대로 쓴다.

근거는 그 클래스의 주석에 이미 적혀 있다 — 「프로필과 지갑이 같은 값을 보여야 해서 한 곳에
모은다. 각자 읽으면 한쪽만 고쳤을 때 두 화면의 숫자가 갈린다」. 투표 결과 화면도 같은
이유로 같은 곳을 봐야 한다.

주입은 그대로 된다. `BlockchainRewardAdapter` 와 `TokenBalanceReader` 가 **둘 다 `app`
모듈**이라 모듈 경계를 건드리지 않는다.

```java
// app/evaluation/adapter/BlockchainRewardAdapter
RewardOutcome.confirmed(completedPairs, tokenBalanceReader.balanceOf(user))
```

`RewardOutcome.confirmed` 에 잔액 인자를 더한다. 실패 정책은 `TokenBalanceReader` 가 이미
가진 것을 따른다 — 조회 실패는 0 이고 경고 로그를 남기며, 보상 성공을 실패로 바꾸지 않는다.
[§6.7](blockchain-reward-design.md) 의 결정과 같다.

> `ChainTokenBalanceAdapter`(스튜디오)를 쓰지 않는 이유는 실패 정책이 다르기 때문이다.
> 그쪽은 RPC 장애를 503 으로 올린다 — 유료 게이트라 옳다. 투표 결과 화면에 그것을 물리면
> **체인이 흔들릴 때 투표 완주 화면이 통째로 오류가 된다.**

### 6.4 확정된 보상이 보이게 한다

네 안을 검토했다.

| 안 | 내용 | 판단 |
|---|---|---|
| A | `GET /api/users/me` 에 `tokenBalance` 추가 | **쓰지 않는다.** RPC 장애 시 전원 로그아웃 |
| B | 결과 화면이 기존 `/api/users/me/profile` 을 다시 읽는다 | **서버 변경이 없다.** 잔액은 이미 온다 |
| C | 결과 화면이 `finish` 를 폴링 | 멱등이라 안전하지만 보상 상태만 얻는다 |
| D | `GET /api/play/{sessionId}/reward` 신설 | 전용 경로. 지금 필요한 것에 비해 크다 |

**B 를 택한다.** `REWARD_PENDING` 을 받았을 때만 몇 초 뒤 프로필 잔액을 다시 읽어 결과
화면의 숫자를 갱신한다. 서버에 새 endpoint 를 만들지 않고, §6.3 으로 두 화면의 잔액 출처가
`TokenBalanceReader` 하나로 합쳐지므로 값이 어긋나지 않는다.

D 는 보상 상태 자체를 다른 화면에서도 조회할 일이 생기면 그때 만든다. 지금은 그런 화면이
없다.

재조회 횟수에는 상한을 둔다. 확정을 못 보고 끝나도 투표와 mint 는 이미 끝나 있으므로
화면은 「잠시 뒤 잔액에서 확인하세요」로 닫는다.

> FE 변경이 포함된다. `fix/FE/My_Work_Actions` 와 파일이 겹치지 않는지 머지 전에 확인한다
> — 이 작업은 `PlayDonePage.tsx` 만 건드린다.

### 6.6 장애 구간의 미지급분 〔소급 지급하기로 결정 — 2026-09-22〕

**복구가 과거를 되돌리지는 않는다.** 09-17 05:51 ~ 09-22 04:09 사이에 완주한 세션의
`blockchain_requests` 는 전부 `REJECTED` 로 남아 있고, **그것을 다시 보내는 경로가 없다.**

#### 대상은 둘이다

| 종류 | `request_type` | 멱등키 | 온체인 중복 방지 |
|---|---|---|---|
| 세션 보상 | `SESSION_REWARD` | `reward:session:{claimId}` | `rewardedSessions[id]` |
| **가입 보상 40 CREW** | `ACCRUED_REWARD` | `reward:accrued:{address}` | `accruedSettled[address]` |

**가입 보상이 더 급하다.** `AccruedSettled` 이벤트는 **생긴 이래 1건뿐**이고
(2026-09-17 04:10, `0x93f5Bf…`), 그 뒤 지갑을 연결한 사람은 **아무도 40 CREW 를 받지
못했다.** 세션 보상은 다시 투표하면 새 청구가 생기지만, 가입 보상은 주소당 한 번뿐이라
**스스로 회복할 방법이 없다.**

둘 다 온체인 중복 방지가 있어 **재청구가 이중 지급을 만들지 않는다.** `rewardedSessions`
와 `accruedSettled` 가 각각 막아 준다 — 실수로 두 번 돌려도 두 번째는 `AlreadyRewarded`·
`AlreadySettled` 로 거절되고, Spring 은 그것을 성공으로 정규화한다.

| 왜 스스로 낫지 않나 | 근거 |
|---|---|
| 재시도 스케줄러가 없다 | `next_retry_at` 은 영수증 폴링(`SUBMITTED`·`CONFIRMING`)만 쓴다 |
| 제출 준비가 막는다 | `prepareSessionReward` 는 `REQUESTED` 가 아니면 예외를 던진다 |
| 사용자가 다시 눌러도 안 된다 | 반복 `finish` 는 저장된 `REJECTED` 를 읽어 `failed()` 를 돌려줄 뿐이다 |

작품 온체인 등록도 같다. `WorkRegistrationSubmissionWorker` 가 집는 것은
`status = REQUESTED` 뿐이다.

`reward_claim_id` 는 보존돼 있고 컨트랙트의 `rewardedSessions` 에도 그 id 들이 없으므로
**다시 청구하면 지급된다.** 필요한 것은 `REJECTED` 를 `REQUESTED` 로 되돌려 재제출하는
일회성 경로다.

#### 설계

[blockchain-reward-design.md §4.2](blockchain-reward-design.md) 가 「과거 미지급 세션 일괄
보정 배치」를 제외 범위로 뒀지만, **2026-09-22 에 소급 지급하기로 정했다.** 가입 보상이
스스로 회복되지 않는다는 점이 결정적이었다.

**재제출 경로를 새로 만들지 않는다.** `REJECTED` 를 `REQUESTED` 로 되돌리면 기존
제출 경로가 그대로 집어 간다.

```
BlockchainRequest.reopen()            REJECTED → REQUESTED, next_retry_at = null
  ↓
RewardBackfillService (app, 일회성)    대상을 고르고 기존 SubmissionService 를 부른다
  ↓
SessionRewardSubmissionService.submit  기존 코드. 손대지 않는다
AccruedRewardSubmissionService.submit  기존 코드. 손대지 않는다
```

되돌리는 대상은 **`error_code` 로 좁힌다.** 장애 구간의 실패는 전부 `VALIDATION_ERROR`
(§4.3 이 권한 실패를 그렇게 기록했다)이므로, 진짜로 잘못된 요청까지 되살리지 않는다.

```sql
-- 먼저 센다
SELECT r.request_type, a.error_code, count(*) AS 건수,
       count(DISTINCT r.reference_id) AS 대상수,
       min(r.created_at) AS 처음, max(r.created_at) AS 마지막
  FROM blockchain_requests r
  JOIN blockchain_transaction_attempts a ON a.blockchain_request_id = r.id
 WHERE r.status = 'REJECTED'
   AND r.request_type IN ('SESSION_REWARD', 'ACCRUED_REWARD')
 GROUP BY r.request_type, a.error_code
 ORDER BY 건수 DESC;
```

#### 구현 — 1차: 가입 보상 (2026-09-22)

```text
modules/blockchain/application/
  RewardBackfillTransaction        REJECTED → REQUESTED (행 잠금)
  AccruedRewardBackfillService     대상 조회 → reopen → 기존 제출 서비스 호출
  RewardBackfillReport             대상·제출·건너뜀·실패

modules/blockchain/repository/
  BlockchainRequestRepository#findBackfillCandidates

app/blockchain/
  RewardBackfillRunner             BACKFILL_ACCRUED_ENABLED=true 일 때만 등록
```

**제출 경로는 한 줄도 건드리지 않았다.** `AccruedRewardSubmissionService.submit` 을 그대로
부른다. 마이그레이션도 없다.

`BlockchainRequest.reopen()` 은 **`REJECTED` 만 받는다.** `UNKNOWN` 은 listener 에 닿지
못한 것과 닿았는데 응답을 못 받은 것이 섞여 있어, 재전송하면 이미 체인에 올라간 트랜잭션을
두 번 보낼 수 있다. 되살릴 것은 **체인이 거절했다는 것이 확인된** 것뿐이다.

대상은 **마지막 시도의 `error_code`** 로 좁힌다 — `VALIDATION_ERROR`(이번 사고)와
`DAILY_CAP_EXCEEDED`(다음 날 다시 보내면 되는 것). 그 밖의 사유는 다시 보내도 결과가 같다.

여는 것과 보내는 것을 **다른 트랜잭션**으로 나눈다. listener 호출을 트랜잭션 안에 두면
외부 지연이 행 잠금을 그대로 붙잡는다 — `BlockchainSubmissionTransaction` 이 같은 이유로
같은 모양이다.

#### 진입점 — 운영 API 로 열지 않는다

`@Profile("local")` 도 쓸 수 없다. **배포 dev 스택은 `prod` 프로파일로 뜬다**
(`06_Infra/docker-compose.dev.yml:32`). 그래서 환경변수 하나로 켜고 기동할 때 한 번 돌린다.

```bash
cd /srv/a302/dev
# .env 에 BACKFILL_ACCRUED_ENABLED=true 를 넣고
docker compose --env-file .env --env-file .tags -p a302-dev \
  -f docker-compose.yml -f docker-compose.dev.yml up -d --no-deps backend

docker logs -f a302-dev-backend-1 | grep 소급
# 끝나면 .env 에서 그 줄을 지우고 다시 올린다
```

소급이 실패해도 **애플리케이션은 뜬다.** 보상은 다시 돌리면 되지만 서비스가 안 뜨는 것은
그 사이 모든 것을 멈춘다.

다 끝나면 이 코드는 **지운다.** 다시 쓸 일이 있다는 것은 같은 사고가 또 났다는 뜻이다.

#### 구현 — 2차: 세션 보상 (2026-09-22)

가입 보상과 갈리는 것은 **일일 한도** 하나다. 그래서 스위치도 따로 뒀다 — 가입 보상은 한 번,
세션 보상은 밀린 양만큼 여러 날이다.

```text
modules/blockchain/client/
  ChainRpcClient#tokenToday               CrewToken.today()
  ChainRpcClient#tokenDailyRewarded       dailyRewarded(address,uint32)
  ChainRpcClient#tokenDailyRewardCap      DAILY_REWARD_CAP()
  ChainRpcClient#tokenPairRewardRate      PAIR_REWARD_RATE()

modules/blockchain/application/
  SessionRewardBackfillService            지갑별 예산 계산 → 들어가는 만큼만 제출

app/blockchain/
  SessionRewardBackfillRunner             BACKFILL_SESSION_ENABLED
```

**한도를 먼저 읽고 들어가는 만큼만 보낸다.**

```text
day    = CrewToken.today()
used   = CrewToken.dailyRewarded(지갑, day)
budget = DAILY_REWARD_CAP - used

지갑별로, 오래된 것부터:
  amount = PAIR_REWARD_RATE × 쌍수
  amount > budget 이면 그 세션은 통째로 다음 날로 (쪼갤 수 없다)
  보냈으면 budget -= amount
```

거절될 트랜잭션을 보내지 않으므로 쓸데없는 Attempt 행이 쌓이지 않는다.

**일자와 단가를 서버에서 계산하지 않는다.** 식은 같지만
(`(block.timestamp + 9 hours) / 86400`, 쌍당 2) 자정 근처에서 한 칸 어긋나거나 상수가 한쪽만
바뀌면 한도를 잘못 세고 트랜잭션이 거절된다. **체인이 실제로 쓸 값을 체인에서 읽는다.**

selector 는 `keccak256` 앞 4바이트이고 배포된 컨트랙트에 직접 호출해 확인했다.

| 함수 | selector | 실측 |
|---|---|---|
| `today()` | `0xb74e452b` | 20718 |
| `dailyRewarded(address,uint32)` | `0x60b242ed` | 조회됨 |
| `DAILY_REWARD_CAP()` | `0x3a9a4530` | 100 CREW |
| `PAIR_REWARD_RATE()` | `0xb88dc057` | 2 CREW |

제출하면 확정을 기다리지 않고 **바로 예산을 깎는다.** 컨트랙트의 `dailyRewarded` 는
트랜잭션이 들어가는 순간 올라가므로, 영수증을 기다렸다가 깎으면 그 사이에 한도를 넘겨
보내게 된다.

#### 운영 절차

```bash
cd /srv/a302/dev

# ① 가입 보상 — 한 번이면 끝난다
#   .env 에 BACKFILL_ACCRUED_ENABLED=true
docker compose --env-file .env --env-file .tags -p a302-dev \
  -f docker-compose.yml -f docker-compose.dev.yml up -d --no-deps backend
docker logs a302-dev-backend-1 | grep 소급
#   끝나면 그 줄을 지우고 다시 올린다

# ② 세션 보상 — 「대상이 없다」가 나올 때까지 하루 한 번
#   .env 에 BACKFILL_SESSION_ENABLED=true 를 넣고 위와 같이 올린다
#   KST 자정이 지나면 예산이 차므로 다음 날 다시 올린다
```

확인은 §7.1 의 온체인 조회다. `RewardGranted` 와 `AccruedSettled` 가 늘어야 한다.

#### 실측 대상 (2026-09-22)

| 종류 | 건수 | 대상 | 비고 |
|---|---:|---|---|
| `ACCRUED_REWARD` | 5 | 5개 주소 | 200 CREW. **일일 한도 없음** |
| `SESSION_REWARD` | 17 | **2개 지갑** | 312 CREW |

**보상만 되살린다.** `WORK_REGISTRATION` 도 같은 사고로 1건 거절됐지만 이 절의 범위가
아니다 — 보상이 아니고, 프론트가 `GET /api/works/{workId}/provenance` 를 아직 부르지 않아
사용자에게 보이는 것이 없다. 지금 등록하나 나중에 하나 해시는 같고 블록 시각만 늦어진다.
§6.7 로 옮긴다.

**안목 게임은 소급 대상이 될 수 없다.** 문제의 모양이 다르다.

| | 투표 · 가입 | 안목 게임 |
|---|---|---|
| `blockchain_requests` | 행 있음, `REJECTED` | **행 없음** |
| 원인 | 서명 키 오류로 체인이 거절 | `NoopGameRewardPort` 가 요청을 안 만듦 |
| 복구 | `reopen` 후 재제출 | **되살릴 대상이 없다** |

`findBackfillCandidates` 는 `REJECTED` 를 찾으므로 `GAME_REWARD` 를 넣어도 0건이다.
게임 보상 연동 자체는 `fix/BE/Game_Chain_Reward` 로 해결됐고, 온체인에서 확인했다 —
2026-09-22 05:20 UTC, `GAME id=970` 23 CREW.

만들려면 `reopen` 이 아니라 `game_sessions` 를 훑어 요청을 **새로 만드는** 서비스가 필요한데,
일일 한도를 세션 소급과 나눠 써야 해서 두 러너가 같은 지갑의 예산을 서로 뺏는다.
**만들지 않는다.** 대상은 14건(4명, 253 CREW)이고 대부분 시험용 판이다.

**dev DB 정리도 필요 없어졌다.** §4.4 의 판정 기준(요청 행이 없으면 0)이 들어가면 이
판들은 화면에서 자동으로 0 이 된다. 지우지 않아도 거짓말하지 않는다.

> 다만 이 14건은 **영영 지급되지 않는다.** 어댑터가 없던 기간의 판이라 사용자 잘못이
> 아니지만, 요청을 새로 만드는 비용과 한도 경합을 고려해 그렇게 정했다. 화면이 0 을
> 보여주므로 사용자가 받을 것으로 오해하지는 않는다.

```sql
-- chain_status 가 비어 있는 행만 지운다. 요청이 있는 행은 이미 체인에 갔다
SELECT g.id, g.user_id, g.earned_tokens, g.reward_claim_id, b.status AS chain_status
  FROM game_sessions g
  LEFT JOIN blockchain_requests b ON b.request_id = 'reward:game:' || g.reward_claim_id
 WHERE g.earned_tokens > 0
 ORDER BY g.id;
```

전부 `error_code = VALIDATION_ERROR` 다. 다른 사유로 실패한 건이 섞여 있지 않아
필터 조건이 그대로 성립한다.

**B 안은 필요 없다.** 요청 행이 없는 완주 세션을 지갑 연결 사용자 기준으로 세어 보니
**0건**이었다. 09-17~09-21 구간에는 지갑을 연결한 사용자의 완주 세션이 아예 없었다.
그 구간은 `NoopRewardPort` 가 떠 있었고(사용자는 「연결 전입니다」를 봤다), 되살릴 청구가
애초에 없다.

#### 일일 한도 — 세션 보상만 해당

`claimAccruedReward` 는 `dailyRewarded` 를 건드리지 않는다. **가입 보상 5건은 한 번에
보내도 된다.** 한도를 받는 것은 `_claimReward` 를 타는 세션·게임 보상뿐이다.

한도는 **KST 자정에 리셋**된다 — `_today()` 가 `(block.timestamp + 9 hours) / 86400` 이다.

| 지갑 | 받을 CREW | 오늘 이미 받음 | 오늘 여유 |
|---|---:|---:|---:|
| `0xe03b…` (13세션) | 246 | 0 | 100 |
| `0x93f5…` (4세션) | 66 | 64 | 36 |

`0xe03b…` 는 246 CREW 라 **최소 3일**에 나눠야 한다. `0x93f5…` 는 오늘 이미 64 를 받아
36 만 남았다.

**세션은 쪼갤 수 없다.** 한 청구가 `쌍수 × 2` 를 통째로 지급하므로, 남은 여유에 들어가는
세션만 골라 보내야 한다.

#### 실행 설계 — 하루에 한 번, 다 빠질 때까지

날짜별 계획을 사람이 세우지 않는다. **스크립트가 온체인을 읽고 알아서 멈춘다.**

```text
대상 = REJECTED + VALIDATION_ERROR 인 SESSION_REWARD

지갑별로:
  used   = CrewToken.dailyRewarded(지갑, CrewToken.today())
  budget = DAILY_REWARD_CAP - used
  세션을 하나씩 보되, (누적 + 이번 세션 금액) > budget 이면 그 지갑은 오늘 중단
```

한도를 미리 읽으므로 **실패할 트랜잭션을 보내지 않는다.** 남은 것은 다음 날 같은
스크립트를 다시 돌리면 이어서 빠진다. 대상이 0건이 되면 끝이다.

가입 보상은 한도가 없으므로 첫 회차에 5건을 전부 보낸다.

> 그래도 `DAILY_CAP_EXCEEDED` 가 나면 `REJECTED` + 그 코드로 남는다. `VALIDATION_ERROR`
> 필터가 그것을 걸러 주므로 무한 재시도에 빠지지 않는다 — 다음 날 대상을 고를 때
> 조건에 `DAILY_CAP_EXCEEDED` 를 함께 넣으면 된다.

### 6.7 범위 밖

| | 왜 |
|---|---|
| 게임 보상 연동 | `fix/BE/Game_Chain_Reward` 가 이미 해결. 건드리지 않는다 |
| **게임 보상 소급** | 되살릴 행이 없다 — §6.6. dev DB 정리로 대신한다 |
| **작품 등록 소급** | 보상이 아니고 사용자에게 보이는 화면이 없다. 나중에 등록해도 해시는 같다 |
| **지갑 미연결 세션의 소급** | 아래 참조 |
| 오프체인 토큰 원장 도입 | 잔액의 정본은 체인이다 |
| 토큰 내역 표시 수정 | §4.4. 담당이 다르고 두 브랜치 머지 뒤에 한다 |

**「지갑을 나중에 연결하면 그 전 활동을 소급 지급」은 이 문서의 소급이 아니다.** 둘을
섞으면 안 된다.

| | 지갑 미연결 | 이 문서(§6.6) |
|---|---|---|
| 상황 | 지갑 없이 투표 | 지갑 있는데 체인이 거절 |
| 요청 행 | 없음 | `REJECTED` |
| 화면 문구 | 「지갑을 연결하면 받을 수 있습니다」 | 「토큰을 보내지 못했습니다」 |

지갑 미연결은 **하지 않기로 이미 정해져 있고**([blockchain-reward-design.md §6.5]
(blockchain-reward-design.md), `BlockchainGameRewardAdapter:55`), 실측 대상도 **0건**이다.
`CrewToken.sol` 주석이 이유를 적어 두었다 — 「팀 결정(B안)으로 **가입에 지갑이 필수**가
되면서」 지갑 없이 활동한 구간 자체가 생기지 않는다.

바꾸려면 팀 결정을 먼저 되돌려야 하므로 별도 브랜치의 일이다.

## 7. 검증

[AGENTS.md](../../AGENTS.md) 를 따라 자동 테스트를 새로 만들지 않고 수동으로 확인한다.

1. `/dev/blockchain-test` 에서 테스트 청구 ID 로 Request 멱등 저장 확인
2. 지갑을 연결한 계정으로 투표 세션 완주
3. `blockchain_requests` 에 `SESSION_REWARD` 1행, Attempt 에 txHash
4. **온체인 `RewardGranted` 이벤트 확인** — 아래 참조
5. 결과 화면이 `REWARD_PENDING` → 확정 문구로 바뀌는지 확인
6. 같은 `finish` 재호출로 추가 mint 가 없는지 확인
7. MetaMask 에 CrewToken 을 import 해 잔액 증가 확인

### 7.1 온체인 확인 — 서버 접근이 필요 없다

4번은 공개 RPC 로 누구나 확인할 수 있다. §5 의 실측이 이 방법으로 나왔다. 키도 인증도
필요 없고 읽기만 한다.

```js
// ethers v6. fromBlock 은 CrewToken 배포 블록 11242760 을 쓴다 —
// 0 부터 긁으면 1100만 블록이라 느리다(deployments/ssafy.json 의 deployBlocksNote)
const provider = new ethers.JsonRpcProvider("https://rpc.ssafy-blockchain.com", 31221)
const token = new ethers.Contract(
  "0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e",
  ["event RewardGranted(address indexed to, uint256 indexed id, uint256 amount, bytes32 indexed kind)"],
  provider,
)
const events = await token.queryFilter(token.filters.RewardGranted(), 11242760, "latest")
```

`id` 가 방금 완주한 세션의 `reward_claim_id` 와 같은 행이 있으면 지급된 것이다.
`hasRole`·`totalSupply` 도 같은 방식으로 읽는다.

## 8. 완료 조건

**복구 (§6.0)**

- [x] `/ops/health` 의 `relayerAddress` 가 `REWARD_MINTER_ROLE` 보유 주소다
- [x] `RewardGranted` 이벤트가 다시 발생한다 — 09-22 04:09·04:11
- [x] `deployments/ssafy.json` 의 `roles` 가 실제 서명 주소와 일치한다 — A 안이라 기록 그대로
- [x] prod 스택 확인 — **chain-listener 컨테이너가 없다**(§6.0 후속). 별도 확인 필요
- [ ] 작품 온체인 등록이 다시 도는지 확인했다 — 마지막 `WorkRegistered` 가 09-16 이다

**장애 구간 보정 (§6.6)**

- [x] 보정하기로 결정했다 — 가입 보상 포함
- [x] 미지급 건수와 대상을 셌다 — 가입 5 · 세션 17(지갑 2) · 작품 등록 1
- [x] B 안(요청 행이 없는 세션)은 불필요함을 확인했다 — 0건
- [x] `BlockchainRequest.reopen()` 과 일회성 진입점을 만들었다 — 가입 보상까지
- [ ] 가입 보상 5건을 보냈다 (한도 없음) — **서버에서 실행 대기**
- [x] 세션 보상 소급을 구현했다 — 온체인 `dailyRewarded` 로 예산을 계산한다
- [ ] 세션 보상을 한도 안에서 나눠 보냈다 — `0xe03b…` 는 최소 3일
- [ ] 재제출 뒤 `RewardGranted`·`AccruedSettled` 로 확인했다
- [ ] 게임 시험용 판을 dev DB 에서 지웠다 (체인에 안 간 행만)
- [ ] 끝난 뒤 소급 코드와 환경변수를 지웠다

**재발 방지 (§6.1·§6.2)**

- [ ] 모르는 revert 의 `errorName` 이 응답과 DB 에 남는다
- [ ] `AccessControlUnauthorizedAccount` 가 전용 코드로 구분된다
- [ ] listener 기동 로그가 역할 누락을 경고한다

**표시 결함 (§6.3·§6.4)**

- [ ] `CONFIRMED` 보상의 `tokenBalance` 가 실제 온체인 잔액이다
- [ ] 잔액 조회 실패가 보상 성공을 실패로 바꾸지 않는다
- [ ] 결과 화면이 확정을 사용자에게 보여준다
- [ ] 반복 `finish` 가 추가 mint 를 만들지 않는다
- [ ] 블록체인 비활성 환경에서 애플리케이션이 정상 기동한다

## 9. 남은 것과 확정하지 못한 것

**확정됐다.** 원인(§5.0), 발생 시점(§5.3), 영향 범위(§5.0 표). 온체인 실측과
`/ops/health` 로 확인했고 추측이 아니다.

**확정하지 못했다.**

| 미확인 | 비고 |
|---|---|
| `0x03A8…` 키 파일을 이연호가 아직 갖고 있는지 | §6.0 의 A/B 를 가른다. **먼저 물어볼 것** |
| `0x9ffC…`(admin) 키의 보관자 | A 가 불가능할 때 유일한 길 |
| 키를 누가·왜 교체했는지 | §5.5 가 「어떻게 가능했는지」는 설명한다 |
| prod 스택의 서명 주소 | 이 문서는 dev 만 봤다 |
| `error_code` 실측값 | §5.7 ②로 확인 예정. 원인 판정에는 더 이상 필요 없다 |

### 9.1 키 세 개를 혼동하지 않는다

이름 때문에 헷갈리기 쉬워 정리해 둔다. **서버에 있는 키 슬롯은 하나뿐이다.**

| 키 | 주소 | 어디 있나 | 권한 |
|---|---|---|---|
| 서버 `.env` 의 `ADMIN_PRIVATE_KEY` — **현재 값** | `0x8937…` | `/srv/a302/dev/.env` | **없음** |
| 릴레이어 키 — 원래 들어갔어야 할 값 | `0x03A8…` | 파일로 전달됨(§5.4) | sealer·minter·oracle |
| admin 키 | `0x9ffC…` | **설계상 서버에 두지 않는다** | admin·권한 부여·회수 |

- `ADMIN_PRIVATE_KEY` 라는 이름과 달리 **admin 키를 넣는 자리가 아니다**(§5.5)
- 현재 값은 admin 도 릴레이어도 아닌 **권한 0 의 빈 지갑**이다
- admin 키는 서버에 없는 것이 **정상이다.** 커밋 `8ca6b69` 가 의도적으로 분리했다
- `0x8937…` 은 `ADMIN_ROLE` 이 없어 **스스로에게 권한을 줄 수 없다**

## 10. 남기는 교훈

| | |
|---|---|
| 이름이 틀리면 사람이 틀린다 | `ADMIN_PRIVATE_KEY` 는 릴레이어 키 자리다. `.env.example` 은 「지갑이 정해지면 넣어라」라고만 하고 **권한이 필요하다는 말을 하지 않는다**(§5.5) |
| 기록과 실제가 갈라졌다 | `deployments/ssafy.json` 은 09-16 기준으로 맞았지만 `.env` 는 그 뒤 바뀌었다. **기록이 맞다고 실제가 맞은 것은 아니다** |
| 키 하나가 네 기능을 쥔다 | 보상·작품 등록·시즌 봉인·멘토링이 같은 키를 쓴다. 그 키가 틀리면 네 개가 동시에 조용히 멈춘다 |
| 조용한 실패가 9시간 갔다 | 컨테이너는 `Up`, 헬스체크도 통과. 실패는 요청 하나하나에만 있었다 |
| 오류가 원인을 지웠다 | §4.3 이 권한 실패를 「잘못된 요청」으로 바꿨다. 이것이 없었으면 첫 로그에서 끝났다 |
| 체인은 서버 없이도 읽힌다 | §7.1 의 공개 RPC 조회가 DB 접근 전에 범위를 좁혔다 |
| 커밋 메시지가 조사를 끝냈다 | `0x03A8…` 의 출처·생성 방법·전달 경로가 `8ca6b69` 하나에 다 있었다 |
