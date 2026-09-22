# 안목 게임 보상 체인 연동 설계

- 상태: 구현 완료 · **실제 체인 검증 대기**
- Jira: 미정
- 브랜치: `fix/BE/Game_Chain_Reward`
- 담당: 서동호
- 최종 수정일: 2026-09-22

## 1. 목적

안목 게임 한 판이 끝나면 화면은 「토큰을 받았다」고 알리는데 지갑 잔액은 움직이지 않는다.
이 문서는 그 원인을 코드에서 확인한 결과와, 끊긴 한 칸을 잇는 방법을 정한다.

**고칠 것은 한 칸뿐이다.** 게임 도메인도, 블록체인 모듈도, listener 도, 컨트랙트도 이미 다
있다. 없는 것은 그 둘을 잇는 `app` 조합 계층의 어댑터다.

```text
GameService.settle                    ✅ 있다
  └ FinishedGamePort.record           ✅ 있다 (game_sessions, V18)
  └ GameRewardPort.grant              ✅ 인터페이스는 있다
      └ NoopGameRewardPort            ✅ 블록체인을 껐을 때만 뜬다
      └ BlockchainGameRewardAdapter   ✅ 2026-09-22 추가  ← 이 문서가 만든 것
          └ GameRewardService         ✅ 있다
          └ GameRewardSubmissionService ✅ 있다
              └ POST /ops/reward/game ✅ 있다
                  └ CrewToken.claimGameReward ✅ 있다
```

## 2. 관련 문서와 정본

| 구분 | 문서/코드 | 이 설계에서 쓰는 내용 |
|---|---|---|
| 보상 연동 원형 | [blockchain-reward-design.md](blockchain-reward-design.md) | §6 확정 설계, §8.3 게임 보상 Java 계약, §10 오류 변환표 |
| 공통 블록체인 기반 | [blockchain-client-design.md](blockchain-client-design.md) | Request/Attempt 상태, listener 오류 정책, receipt 확정 기준 |
| 미결 계약 | [blockchain-open-items.md](blockchain-open-items.md) | Reward ID 공용 시퀀스 규칙, `UNKNOWN` 자동 재전송 금지 |
| 지갑 | [wallet-address-design.md](wallet-address-design.md) | 주소 정규화, 사용자당 한 주소, 미연결 상태 |
| 게임 도메인 | [evaluation/README.md](evaluation/README.md) | 결정 D16(공용 `reward_claim_id_seq`), 판 단위 정산 |
| Listener 계약 | `03_Chain/listener/src/routes/ops.js` | `/reward/game` 요청 검증과 응답 |
| 온체인 정본 | `03_Chain/contracts/contracts/CrewToken.sol` | `claimGameReward`, `DAILY_REWARD_CAP` |

문서와 코드가 충돌하면 실행 코드를 우선한다. **이 문서를 쓰는 시점에 실제로 충돌하는 주석이
있다 — §4.2 참조.**

## 3. 현재 구현 상태

기준 커밋 `ae0fc52`(dev). 아래는 문서가 아니라 파일을 열어 확인한 결과다.

### 3.1 Evaluation — 전부 있다

| 항목 | 근거 |
|---|---|
| 판이 끝나면 `game_sessions` 에 한 줄 남긴다 | `V18__create_game_sessions.sql` |
| 공용 `reward_claim_id_seq` 에서 청구 ID를 받는다 | `FinishedGamePort.record`, `JdbcFinishedGamePort` |
| 같은 판을 두 번 넣어도 같은 키를 준다 | `uk_game_sessions_game_key`, `uk_game_sessions_reward_claim` |
| 판마다 한 번 보상을 청구한다 | `GameService.settle` |
| 난이도별 단가 2·5·9 T 를 계산한다 | `GameDifficulty` |
| 보상이 터져도 채점을 되돌리지 않는다 | `GameService.settle` 의 `catch (RuntimeException)` |

### 3.2 Blockchain 모듈 — 전부 있다

`blockchain-reward-design.md` §8.3 이 설계한 것이 2026-09-21 커밋 `6d88cc8` 로 들어와 있다.

| 클래스 | 역할 |
|---|---|
| `GameRewardService` / `DefaultGameRewardService` | 멱등 Request 생성. insert-if-absent 후 payload 검증 |
| `GameRewardPayload` | `GAME_REWARD\|v1\|{claimId}\|{wallet}\|{amountTokens}`, 상한 1,000 T |
| `GameRewardSubmissionService` | listener 제출, 거절/불명 분류 |
| `GameRewardRequest` | `{playerAddress, setId, amount}`. `amount` 는 10진 **문자열** |
| `BlockchainSubmissionTransaction.prepareGameReward` | 제출 직전 상태 전이 |
| `BlockchainReceiptService` | `GAME_REWARD` → CrewToken 주소 매핑 (97줄) |

### 3.3 Chain — 전부 있다

- `POST /ops/reward/game` 가 `playerAddress`·`setId`·`amount` 를 받아 `claimGameReward` 를 보낸다
  (`ops.js:259`). `parseTokenAmount` 가 10진 문자열만 통과시킨다.
- `CrewToken.claimGameReward(player, setId, amount)` — `REWARD_MINTER_ROLE` 전용, `setId` 당 1회,
  하루 누적 상한은 **투표 보상과 합산**된다(`DAILY_REWARD_CAP = 100e18`).

### 3.4 빠져 있던 것 — 세 가지 (2026-09-22 닫음)

| # | 빠진 것 | 근거 | 결과 | 닫은 커밋 |
|---|---|---|---|---|
| 1 | `GameRewardPort` 의 실제 구현 | `implements GameRewardPort` 는 `NoopGameRewardPort` 하나뿐이었다 | 체인에 아무것도 안 나갔다 | `7697af6` |
| 2 | `NoopGameRewardPort` 의 활성 조건 | `@ConditionalOnProperty` 가 없었다 | 실어댑터를 더하면 **Bean 이 둘이라 기동이 깨진다** | `7697af6` |
| 3 | 게임 금액용 `RewardOutcome` 생성자 | `confirmed(int completedPairs)` 가 `×2` 를 고정으로 곱한다 | 그대로 쓰면 9 T 가 18 T 로 보고된다 | `9147b60` |

3번은 놓치기 쉽다. 투표는 「쌍 수」를 받아 단가를 곱하는 것이 맞지만 게임은 이미 계산된
**금액**을 들고 있다. 같은 메서드를 재사용하면 조용히 두 배가 된다.

## 4. 조사 중 함께 확인한 것

### 4.1 화면이 「받았다」고 말하는 지점

`RatingAnswerResponse` · `PromptAnswerResponse` 의 `earned` · `totalEarned` 는
`GameService` 가 규칙대로 계산한 값을 그대로 싣는다. **체인 결과를 기다리지 않고, 보류 사유를
실을 칸도 없다.** 투표의 `finish` 응답이 `withheldReason` 을 돌려주는 것과 다르다.

즉 지금 증상은 두 겹이다.

| 겹 | 내용 | 이 브랜치 |
|---|---|---|
| 1 | 체인으로 아무것도 안 나간다 | **고친다** |
| 2 | 나갔는지와 무관하게 화면이 「받았다」고 말한다 | §8 미결정. FE 계약 변경이라 합의가 먼저다 |

1번만 고쳐도 지갑은 실제로 움직인다. 다만 지갑 미연결·일일 한도 초과처럼 **정당하게 지급되지
않는 경우에도 화면은 계속 「받았다」고 말한다.** 2번을 닫지 않으면 같은 신고가 다시 올라온다.

### 4.2 이미 낡은 주석

`GameRewardPort` 와 `NoopGameRewardPort` 의 javadoc 은 이렇게 적혀 있다.

> 컨트랙트 쪽 `claimGameReward(player, setId, amount)` 는 이미 있고 테스트도 있는데,
> **그걸 부르는 자바 창구가 없다.** 체인 담당에게 요청해 둔 건이다.

**같은 날(2026-09-21) 그 창구가 들어왔다**(`6d88cc8`). 주석만 남았다. 이 브랜치에서 함께
고친다 — 다음 사람이 이 주석을 읽고 「아직 체인 쪽이 안 됐구나」로 판단하면 또 멈춘다.

### 4.3 일일 한도는 투표와 합산된다

`DAILY_REWARD_CAP` 은 주소당 하루 100 T 이고 세션 보상과 게임 보상이 **같은 장부를 쓴다.**
투표를 많이 한 사용자는 게임 보상에서 `DAILY_CAP_EXCEEDED` 를 만난다. 버그가 아니라 정책이며,
이 경우 `REWARD_FAILED` 가 아니라 `DAILY_REWARD_CAP_EXCEEDED` 로 구분해야 한다.

### 4.4 금액 상한은 실제로 닿지 않는다

`GameRewardPayload.MAX_AMOUNT_TOKENS` 는 1,000 T 다. 한 판의 최대 획득은 문항 수 × 9 T 라
현재 규칙에서 상한에 닿지 않는다. 자릿수 사고를 막는 방어선으로 그대로 둔다.

## 5. 범위

### 5.1 포함

1. `BlockchainGameRewardAdapter` 를 `app` 조합 계층에 추가한다
2. `NoopGameRewardPort` 에 비활성 조건을 붙여 두 구현을 배타적으로 만든다
3. `RewardOutcome` 에 금액을 그대로 싣는 생성자를 추가한다
4. 낡은 javadoc 세 곳을 현재 상태로 고친다
5. `blockchain-reward-design.md` §15 의 게임 보상 줄과 `docs/README.md` 색인을 갱신한다

### 5.2 제외

- **게임 API 응답에 보상 상태를 싣는 것** — FE 계약 변경이다. §8 에서 결정한 뒤 별도로 연다
- 게임 세트·문항 테이블, 난이도 단가 정책 변경
- 지급 실패한 과거 판의 일괄 보정 배치
- `UNKNOWN` 요청 자동 재전송 — [blockchain-open-items.md](blockchain-open-items.md) BC-OPEN-002 가 닫히기 전까지 하지 않는다
- `tokenBalance` 실제 조회. 게임 응답에는 잔액 칸 자체가 없다

## 6. 책임 경계

투표 보상과 같은 선을 쓴다. 새로 긋지 않는다.

| 계층 | 책임 | 하지 않는 일 |
|---|---|---|
| Evaluation | 채점, 금액 계산, `claimId` 확정 | 지갑·listener·컨트랙트 접근 |
| App adapter | `userId` → 지갑 조회, Evaluation ↔ Blockchain 연결 | 금액 재계산, 온체인 상태 머신 구현 |
| Blockchain | 멱등 Request, listener 제출, receipt 확정 | 게임 성적 재판정 |
| chain-listener | 인증, dry-run, relayer 서명·전송 | 보상 자격 판정 |
| CrewToken | `setId` 중복, 일일 한도, 총량 한도 | Spring 판정의 진위 확인 |

`modules:evaluation` 은 `modules:blockchain` 을 모른다. 둘을 아는 코드는 `app` 에만 둔다 —
`NoopGameRewardPort` 가 이미 그 자리에 있다.

## 7. 확정 설계

### 7.1 어댑터

`BlockchainRewardAdapter`(투표)와 같은 골격이다. 다른 것은 세 군데뿐이다.

```java
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
class BlockchainGameRewardAdapter implements GameRewardPort {

    @Override
    public RewardOutcome grant(long claimId, long userId, int tokens) {
        CurrentUserResult user = currentUserQueryService.findActiveUser(userId);
        if (user.walletAddress() == null) {
            return RewardOutcome.walletNotLinked();
        }

        GameRewardResult request = gameRewardService.request(claimId, user.walletAddress(), tokens);
        if (request.status() != BlockchainRequestStatus.REQUESTED) {
            return mapStoredStatus(request.status(), request.errorCode(), tokens);
        }

        try {
            GameRewardSubmission submission = submissionService.submit(request.requestId());
            return mapStoredStatus(submission.status(), submission.errorCode(), tokens);
        } catch (BlockchainSubmissionStateException exception) {
            // 다른 스레드가 먼저 제출했을 수 있다. 다시 읽어서 확정 상태면 그걸 쓴다
            GameRewardResult current = gameRewardService.request(claimId, user.walletAddress(), tokens);
            if (current.status() == BlockchainRequestStatus.REQUESTED) {
                throw exception;
            }
            return mapStoredStatus(current.status(), current.errorCode(), tokens);
        }
    }
}
```

| | 투표 어댑터 | 게임 어댑터 |
|---|---|---|
| 서비스 | `SessionRewardService` | `GameRewardService` |
| 세 번째 인자 | `completedPairs`(쌍 수) | `tokens`(금액) |
| 확정 시 금액 | `confirmed(pairs)` → `pairs × 2` | `confirmedTokens(tokens)` → **그대로** |

### 7.2 `RewardOutcome` 추가

```java
/** 게임처럼 오프체인에서 금액을 정하는 보상. 단가를 곱하지 않는다. */
public static RewardOutcome confirmedTokens(long tokens) {
    return new RewardOutcome(tokens, 0L, null);
}
```

기존 `confirmed(int completedPairs)` 는 **건드리지 않는다.** 투표 호출부가 그 의미에 기대고
있고, 인자 의미를 바꾸면 컴파일은 통과하면서 금액만 틀어진다.

### 7.3 `NoopGameRewardPort` 활성 조건

```java
@Component
@ConditionalOnProperty(
        prefix = "aicc.blockchain",
        name = "enabled",
        havingValue = "false",
        matchIfMissing = true
)
class NoopGameRewardPort implements GameRewardPort { ... }
```

`NoopRewardPort` 와 같은 조건이다. `matchIfMissing = true` 라 설정이 없는 로컬·테스트 환경은
지금처럼 no-op 으로 뜬다.

### 7.4 상태 변환표

`blockchain-reward-design.md` §6.6 을 금액 기준으로 옮긴 것이다. `tokenBalance` 는 게임 응답에
칸이 없으므로 항상 0 이다.

| Request 상태 | `tokensEarned` | `withheldReason` |
|---|---:|---|
| 지갑 미연결 | 0 | `WALLET_NOT_LINKED` |
| `REQUESTED`·`SUBMITTING`·`SUBMITTED`·`CONFIRMING` | 0 | `REWARD_PENDING` |
| `CONFIRMED` | `tokens` | `null` |
| `REJECTED` + `ALREADY_REWARDED` | `tokens` | `null` |
| `REJECTED` + `DAILY_CAP_EXCEEDED` | 0 | `DAILY_REWARD_CAP_EXCEEDED` |
| 그 밖의 `REJECTED`·`VOIDED` | 0 | `REWARD_FAILED` |
| `UNKNOWN` | 0 | `REWARD_STATUS_UNKNOWN` |
| 블록체인 비활성 | 0 | `REWARD_NOT_CONNECTED` |

`ALREADY_REWARDED` 를 성공으로 보는 근거는 투표와 같다 — 컨트랙트가 같은 `setId` 의 과거 지급을
보장하는 충돌이기 때문이다.

### 7.5 멱등성

새로 만들 것이 없다. 세 겹이 이미 있다.

1. `game_sessions.game_key` unique — 같은 판은 한 줄, 같은 `claimId`
2. `blockchain_requests.request_id` = `reward:game:{claimId}` unique — 요청 한 건
3. `CrewToken.rewardedSessions[setId]` — 온체인 1회

금액이 canonical payload 에 들어 있어, 같은 판을 다른 금액으로 재요청하면 조용히 통과하지 않고
`BlockchainIdempotencyConflictException` 으로 드러난다.

## 8. 결정이 필요한 항목

**§5.2 로 뺀 「응답에 보상 상태 싣기」는 이 브랜치에서 결정하지 않는다.** FE 와 합의가 필요하다.

| 선택지 | 내용 | 비용 |
|---|---|---|
| A | 지금처럼 계산값만 준다 | 0. 다만 지갑 미연결·한도 초과가 계속 「받았다」로 보인다 |
| B | 마지막 문항 응답(`done=true`)에 `withheldReason` 을 더한다 | BE 소폭 + FE 문구 분기. 투표 `finish` 와 모양이 맞는다 |
| C | 보상 상태 조회 endpoint 를 따로 판다 | 가장 정확하나 화면이 한 번 더 부른다 |

B 를 권한다. 투표가 이미 그 모양이고, 게임의 마지막 응답이 사실상 결과 화면이라 붙일 자리가 있다.
다만 `settle` 이 **동기 호출**이라 listener 왕복이 응답 시간에 들어온다 — 지금도 그렇지만,
값을 쓰기 시작하면 체인이 느릴 때 마지막 채점이 같이 느려지는 것이 눈에 띈다. 결정할 때 함께 본다.

## 9. 예상 변경 파일

```text
02_Backend/app/src/main/java/com/ssafy/aicc/evaluation/adapter/
  BlockchainGameRewardAdapter.java          # 신규
  NoopGameRewardPort.java                   # @ConditionalOnProperty 추가, javadoc 갱신

02_Backend/modules/evaluation/src/main/java/com/ssafy/aicc/evaluation/
  application/RewardPort.java               # confirmedTokens 추가
  game/GameRewardPort.java                  # javadoc 갱신(창구 없다 → 있다)

02_Backend/docs/
  README.md                                 # 색인에 이 문서 추가
  features/blockchain-reward-design.md      # §15 게임 보상 줄 갱신
```

migration 은 없다. 새 테이블도 새 컬럼도 필요하지 않다.

## 10. 구현 순서

1. `RewardOutcome.confirmedTokens` 를 더한다
2. `NoopGameRewardPort` 에 비활성 조건을 붙인다
3. `BlockchainGameRewardAdapter` 를 만든다
4. 낡은 javadoc 을 고친다
5. `app` 모듈 컴파일로 Bean 조건이 배타적인지 확인한다
6. 문서를 갱신한다

2번과 3번은 한 커밋으로 묶는다. 나눠서 머지되면 그 사이 커밋에서 Bean 이 둘이 되거나 하나도
없게 된다.

## 11. 검증 계획

프로젝트 작업 지침(`02_Backend/AGENTS.md` §2)에 따라 자동 테스트를 새로 만들지 않는다.
변경 모듈 컴파일과 수동 확인으로 대신한다.

### 11.1 기동 확인 (설정만으로)

| 설정 | 기대 |
|---|---|
| `BLOCKCHAIN_ENABLED` 없음 | `NoopGameRewardPort` 하나만 뜬다. 기존 동작 그대로 |
| `BLOCKCHAIN_ENABLED=false` | 위와 같다 |
| `BLOCKCHAIN_ENABLED=true` | `BlockchainGameRewardAdapter` 하나만 뜬다 |

셋 다 애플리케이션이 정상 기동해야 한다. Bean 중복은 기동 실패로 즉시 드러난다.

### 11.2 업무 흐름 확인

1. `BLOCKCHAIN_ENABLED=true` 와 listener·RPC·contract 환경 변수를 설정한다
2. 테스트 사용자에게 지갑을 연결한다
3. 안목 게임 한 판을 끝까지 푼다 (최소 한 문제는 맞힌다)
4. `game_sessions` 에 판이 남고 `reward_claim_id` 가 채워졌는지 확인한다
5. `blockchain_requests` 에 `request_id = reward:game:{claimId}` 가 **한 행** 있는지 확인한다
6. Attempt 의 txHash 로 explorer 에서 `RewardClaimed` 이벤트와 잔액 증가를 확인한다
7. 같은 판의 마지막 채점을 다시 호출해 추가 mint 가 없는지 확인한다

### 11.3 보류 경로 확인

| 상황 | 기대 |
|---|---|
| 지갑 미연결 사용자 | `blockchain_requests` 에 행이 생기지 않는다. 채점은 정상 |
| 하루 100 T 소진 후 | `REJECTED` + `DAILY_CAP_EXCEEDED`. 채점은 정상 |
| listener 정지 | `UNKNOWN` 으로 남는다. **자동 재전송하지 않는다** |

세 경우 모두 **채점 응답이 5xx 가 되면 안 된다.** `GameService.settle` 의 `catch` 가 그것을
보장하고 있는지 함께 확인한다.

## 12. 완료 조건

코드로 확인한 것과 **실제로 돌려봐야 아는 것**을 나눈다. 아래 체크는 앞의 것만이다.

- [x] 금액이 난이도 합계와 같다. **두 배가 되지 않는다** — `confirmedTokens` 를 쓴다
- [x] 지갑 미연결·한도 초과·실패·불명이 서로 구분된다 — §7.4 변환표대로 구현
- [x] listener 202 를 지급 확정으로 오인하지 않는다 — `SUBMITTED` 는 `pending()` 이다
- [x] 보상 실패가 채점을 롤백하지 않는다 — `GameService.settle` 의 `catch` 가 그대로다
- [x] `GameRewardPort` 구현이 설정으로 배타적이다 — `havingValue` 가 `true` ↔ `false`+`matchIfMissing`
- [x] 낡은 javadoc 이 남아 있지 않다
- [x] `:app:compileJava` · `:modules:evaluation:compileJava` 가 통과한다

실제 체인에서 확인해야 닫히는 것:

- [ ] 판이 끝나면 `POST /ops/reward/game` 이 정확한 payload 로 한 번 호출된다
- [ ] `setId` 로 `game_sessions.reward_claim_id` 를 쓴다
- [ ] 같은 판의 Request 와 제출이 중복 생성되지 않는다
- [ ] receipt polling 이 최종 상태를 기록한다
- [ ] `BLOCKCHAIN_ENABLED` 세 경우 모두 정상 기동한다 (§11.1)

## 13. 관련 문서

- [블록체인 보상 연동 설계](blockchain-reward-design.md) — 이 문서의 원형. §8.3 이 게임 보상 계약
- [블록체인 연동 후속 확인 사항](blockchain-open-items.md) — 공용 Reward ID, `UNKNOWN` 정책
- [Blockchain Client 설계](blockchain-client-design.md) — Request/Attempt 상태 기계
- [Evaluation 설계](evaluation/README.md) — 결정 D16, 게임 판 정산
- `03_Chain/listener/src/routes/ops.js` — `/reward/game` 구현
- `03_Chain/contracts/contracts/CrewToken.sol` — `claimGameReward`, `DAILY_REWARD_CAP`
