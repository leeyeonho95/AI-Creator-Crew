# chain-listener

블록체인 연동 서비스. **이 프로젝트에서 유일하게 프라이빗 키를 들고 있는 컴포넌트다.**

```
React (MetaMask)  ──▶  Nginx  ──▶  Spring Boot  ──▶  chain-listener  ──▶  Sepolia
                                        ◀── 이벤트 콜백 ──┘
```

`03_Chain/contracts` 와 다르다. contracts 는 **온체인에 배포되는 코드**로 CI 가 테스트만 돌리고,
이쪽은 **EC2 컨테이너**라 Jenkins 가 이미지를 굽고 배포한다 (`06_Infra/scripts/lib.sh` 참고).

---

## 담당 범위

| # | 항목 | 지라 | 상태 |
| --- | --- | --- | --- |
| 1 | EIP-712 서명 검증 + nonce/deadline + 가스 대납 | -155 | 미착수 |
| 2 | 머클루트 빌더 + 시즌 봉인 스케줄러 | -208 · -159 | 미착수 |
| 3 | 이벤트 구독 → Spring 콜백 (컨펌 대기 + backfill) | -154 | 미착수 |
| 4 | 트랜잭션 실패 시 DB 레코드 `voided` 처리 | -154 | 미착수 |
| — | 스캐폴딩 + 공개 조회 API | -153 | ✅ |

**현재는 조회만 동작한다.** 나머지는 각 컨트랙트가 배포되는 시점에 붙인다.

---

## 로컬 실행

```bash
cd 03_Chain/listener
npm install
cp .env.example .env      # 값을 채운다
npm run dev               # --watch
npm test                  # node:test, 9건
```

**개인키는 `.env` 에만 둔다.** `.gitignore` 에 들어가 있고, 커밋하면 즉시 폐기하고 새로 만들어야 한다.

---

## API

Nginx location 분리 기준과 이름을 맞췄다 (기술 스펙 6-2).

| 구분 | base path | 노출 | 인증 |
| --- | --- | --- | --- |
| 공개 조회 | `/chain/read/` | Nginx 경유, 완전 공개 | 없음 (IP 레이트리밋) |
| 공개 트랜잭션 | `/chain/tx/` | Nginx 경유, 공개 | Spring JWT + EIP-712 서명 |
| **내부 전용** | `/chain/ops/` | **Nginx 에서 `return 404`** | 내부망 + `X-Internal-Api-Key` |

> **`/chain/ops/` 를 외부에 열면 보상 위조가 가능해진다.** `claimSessionReward` 가 외부에서
> 호출되면 아무나 `sessionId` 를 만들어 토큰을 발행시킬 수 있다 — Node 는 세션 완주 사실을
> 모르고, 그 근거는 Spring 의 `vote_sessions` 에만 있다.
>
> `deny all`(403) 이 아니라 `return 404` 다. 403 은 그 엔드포인트가 존재한다는 사실을 노출한다.

### 동작하는 것

```
GET /chain/read/season/{styleId}/{seasonNo}      시즌 봉인값 (표시용)
GET /chain/read/checkpoint/{styleId}/{dayDate}   일 체크포인트
GET /chain/read/tx/{txHash}                      트랜잭션 상태
GET /chain/ops/health                            릴레이어 잔액·nonce·블록
```

**미봉인 시즌은 404 `SEASON_NOT_SEALED`** 를 반환한다. 컨트랙트는 revert 하지 않고
`sealedAt == 0` 인 빈 구조체를 주므로 여기서 변환한다.

### 501 로 막아둔 것

착수 전 엔드포인트는 **200 스텁을 두지 않는다.** Spring 이 성공으로 오인하면
그 상태로 통합 테스트가 통과해버린다.

```
POST /chain/ops/season/seal            -208
POST /chain/ops/season/checkpoint      -208
POST /chain/ops/reward/signup          -156
POST /chain/ops/reward/session-claim   -156
POST /chain/ops/reward/game            -156
POST /chain/ops/reward-eligibility     -156
POST /chain/ops/work/register          -157
POST /chain/ops/mentoring/release      -207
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

### 릴레이어 키를 2~3개로 분산해야 한다

단일 주소면 nonce 가 순차라 동시 요청이 줄을 선다. **시연 중 여러 명이 동시에 누르는
상황이 정확히 그 케이스다.** 현재는 `ADMIN_PRIVATE_KEY` 하나이고, 가스 대납(-155)
착수 시 `RELAYER_PRIVATE_KEYS`(쉼표 구분)로 바꾸는 것을 권한다.

### DB 에 직접 붙지 않는다

`CLAUDE.md` 규칙 1. 도메인 데이터는 Spring 을 경유한다.

---

## 컨트랙트 주소

정본은 `03_Chain/contracts/deployments/sepolia.json` 이다. 배포 때마다 갱신된다.

```
SeasonRegistry   0xf900e5BCA291637c31CC9D28C8AA93ff4de4fc61
CrewToken        미배포 (-156)
MentoringEscrow  미배포 (-207)
WorkRegistry     미배포 (-157)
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
  호스트 포트         열지 않는다 (Nginx·Spring 이 컨테이너 이름으로 붙는다)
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
