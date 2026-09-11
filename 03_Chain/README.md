# 03_Chain

아크크 블록체인 파트. 상세 스펙은 `블록체인_기술_스펙.md`(별도 관리)를 따른다.

```
03_Chain
├── contracts/   Hardhat 프로젝트. Solidity 소스와 배포·테스트
└── listener/    Node 이벤트 구독 + 릴레이 서비스 (Day 5~ 착수)
                 06_Infra/docker-compose.yml 의 chain-listener 빌드 컨텍스트
```

## 컨트랙트 4종

| 컨트랙트 | 역할 | 이슈 |
| --- | --- | --- |
| `CrewToken` | ERC-20. 활동 보상 mint, 스튜디오 소비, 프롬프트 열람권 판매 | -156 |
| `SeasonRegistry` | 시즌(스타일 x 월) 머클루트와 Elo 파라미터 해시 봉인 | -159 |
| `MentoringEscrow` | 멘토링 예치·지급·72시간 자동 반환 | -207 |
| `WorkRegistry` | 작품 파일 해시와 메타데이터 해시 기록 | -157 |

## 시작하기

```powershell
cd 03_Chain\contracts
npm install
Copy-Item .env.example .env      # 그리고 .env 를 채운다
```

`.env` 에 채울 것은 두 개다.

| 항목 | 값 |
| --- | --- |
| `CHAIN_RPC_URL` | 기본값(`https://rpc.ssafy-blockchain.com`)으로 그냥 두어도 동작한다 |
| `DEPLOYER_PRIVATE_KEY` | MetaMask 배포용 계정의 개인키. **커밋 금지, 공유 금지** |

## 명령어

```powershell
npm run build        # 컴파일
npm test             # 로컬 인메모리 체인에서 테스트
npm run check:local  # 로컬 연결 확인
npm run check        # SSAFY 네트워크 연결과 배포 지갑 상태 확인
npm run node         # 로컬 체인을 띄워둔다 (다른 창에서 붙일 때)
```

## 네트워크

| 이름 | 용도 | chainId |
| --- | --- | --- |
| `hardhat` | 개발·테스트 기본. 가스 없음, **시간 조작 가능** | 31337 |
| `ssafy` | 배포·시연 | **31221** |

개발과 테스트는 로컬에서 한다. **에스크로 72시간 자동 반환처럼 시간이 걸리는 로직은
로컬에서만 검증할 수 있다**(`evm_increaseTime`). `test/smoke.test.js` 의 네 번째 테스트가
그 방법을 보여준다.

### SSAFY 네트워크 (2026-09-10 Sepolia 에서 이전)

```
RPC        https://rpc.ssafy-blockchain.com     인증·API 키 불필요
WebSocket  wss://ws.ssafy-blockchain.com        ★ 호스트가 다르다 (rpc 가 아니라 ws)
chainId    31221
클라이언트   Hyperledger Besu v22.7.2            허가형 체인
gasPrice   0
블록 타임    10초
블록 탐색기  없음
```

> **WebSocket 호스트를 헷갈리기 쉽다.** `wss://rpc.ssafy-blockchain.com` 은 업그레이드하지
> 않고 201 을 돌려준다. 이벤트 구독은 `wss://ws.` 를 써야 한다. 실시간 블록 수신과
> 컨트랙트 조회를 확인했다.

**`gasPrice` 가 0 이라 잔액이 없어도 배포·전송이 된다.** 실측으로 확인한 것들이다.

| 확인 | 결과 |
| --- | --- |
| 잔액 0 · 미등록 계정 전송 | 성공 |
| 잔액 0 · 미등록 계정 컨트랙트 배포 | 성공 |
| 계정 화이트리스트 | 없음 |
| 외부에서 인증 없이 조회 | 가능 |
| `eth_getLogs` (이벤트 조회) | 지원 |

Sepolia 를 버린 이유는 **유저마다 faucet 을 통과해야 했기 때문**이다. 외부 피드백
참여자에게 *"faucet 에서 테스트 ETH 받아오세요"* 를 요구할 수 없다. SSAFY 네트워크는
아무 준비 없이 바로 쓴다. 그래서 **가스 대납(메타 트랜잭션)도 불필요해졌다** — 유저가
직접 호출해도 0원이다.

**대신 블록 탐색기가 없다.** `/verify` 화면은 RPC 로 동작하므로 기능은 성립하지만,
*"Etherscan 에서도 보입니다"* 라는 카드는 없다. 검증 화면에서 RPC 원본 요청·응답을
그대로 노출해 보완한다. 배포 스크립트도 `curl` 명령을 출력한다.

## 배포 후 할 일

배포하면 컨트랙트 주소가 나온다. `06_Infra/.env` 에 옮겨 적어야 listener 가 붙는다.
**정본은 `contracts/deployments/ssafy.json` 이다.**

### 배포된 것

```
SeasonRegistry  0x2364449C3B15644e1196e63e6D563999fD077104   블록 11235380
CrewToken       미배포 (-156)      ※ 온체인 여부 미결
MentoringEscrow 미배포 (-207)
WorkRegistry    미배포 (-157)
```

> Sepolia 시절 `SmokeTest` 주소와 문자열이 같다. 같은 배포자가 nonce 0 에서 배포해
> 주소 계산 결과가 겹친 것이고 **다른 체인의 다른 컨트랙트다.** chainId 로 구분한다.

### 인프라와 맞춰야 할 것

| 인프라 환경변수 | 담을 값 | 상태 |
| --- | --- | --- |
| `CONTRACT_SEASON_ADDRESS` | SeasonRegistry | **이름 정리 필요** (현재 `CONTRACT_VOTE_ADDRESS`) |
| `CONTRACT_TOKEN_ADDRESS` | CrewToken | 미배포 |
| `CONTRACT_ESCROW_ADDRESS` | MentoringEscrow | 미배포 |
| `CONTRACT_WORK_ADDRESS` | WorkRegistry | **추가 필요** |
| `CHAIN_RPC_URL` | `https://rpc.ssafy-blockchain.com` | **네트워크 이전** |
| `CHAIN_RPC_WS` | `wss://ws.ssafy-blockchain.com` | **네트워크 이전** — 호스트가 `ws.` 다 |
| `VITE_CHAIN_ID` | `31221` | **네트워크 이전** (구 11155111) |

1. `CONTRACT_VOTE_ADDRESS` 는 투표를 온체인에 건별로 기록하던 초기 설계에서 나온 이름이다.
   현재 설계는 배치 앵커링이라 컨트랙트가 `SeasonRegistry` 로 바뀌었다.
2. `WorkRegistry` 주소를 담을 환경변수가 없다.
3. **`VITE_` 접두사는 빌드 인자라 프론트 이미지 재빌드가 필요하다.** backend·chain-listener 는
   런타임 환경변수라 재시작으로 충분하다.
4. **`CHAIN_RPC_WS` 는 `wss://ws.ssafy-blockchain.com` 이다.** `rpc.` 가 아니라 `ws.` 다 —
   `wss://rpc.` 는 업그레이드하지 않고 201 을 돌려준다. 실시간 블록 수신을 확인했다.

### 확인된 값

- `TZ=Asia/Seoul` — 일일 한도의 KST 경계와 일치한다
