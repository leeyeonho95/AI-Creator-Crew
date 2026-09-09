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
| `SEPOLIA_RPC_URL` | 기본값(공개 RPC)으로 그냥 두어도 동작한다. Alchemy 키가 있으면 교체 |
| `DEPLOYER_PRIVATE_KEY` | MetaMask 배포용 계정의 개인키. **커밋 금지, 공유 금지** |

## 명령어

```powershell
npm run build        # 컴파일
npm test             # 로컬 인메모리 체인에서 테스트
npm run check:local  # 로컬 연결 확인
npm run check        # Sepolia 연결과 배포 지갑 잔액 확인
npm run node         # 로컬 체인을 띄워둔다 (다른 창에서 붙일 때)
```

## 네트워크

| 이름 | 용도 | chainId |
| --- | --- | --- |
| `hardhat` | 개발·테스트 기본. 가스 없음, **시간 조작 가능** | 31337 |
| `sepolia` | 배포·시연 | 11155111 |

개발과 테스트는 로컬에서 한다. Sepolia 는 블록이 12초라 테스트를 돌리기에 느리고 가스를 쓴다.
**에스크로 72시간 자동 반환처럼 시간이 걸리는 로직은 로컬에서만 검증할 수 있다**
(`evm_increaseTime`). `test/smoke.test.js` 의 네 번째 테스트가 그 방법을 보여준다.

## 배포 후 할 일

배포하면 컨트랙트 주소가 나온다. `06_Infra/.env` 에 옮겨 적어야 listener 가 붙는다.

| 인프라 환경변수 | 담을 값 |
| --- | --- |
| `CONTRACT_TOKEN_ADDRESS` | CrewToken |
| `CONTRACT_VOTE_ADDRESS` | SeasonRegistry — **이름 정리 필요** (아래) |
| `CONTRACT_ESCROW_ADDRESS` | MentoringEscrow |
| (없음) | WorkRegistry — **추가 필요** (아래) |

### 인프라와 맞춰야 할 것 2건

1. `CONTRACT_VOTE_ADDRESS` 는 투표를 온체인에 건별로 기록하던 초기 설계에서 나온 이름이다.
   현재 설계는 배치 앵커링이라 컨트랙트가 `SeasonRegistry` 로 바뀌었다.
   `CONTRACT_SEASON_ADDRESS` 로 바꾸는 편이 혼동이 없다.
2. `WorkRegistry` 주소를 담을 환경변수가 없다. `CONTRACT_WORK_ADDRESS` 추가가 필요하다.

### 확인된 값

`06_Infra/.env.example` 의 아래 값은 스펙과 일치한다.

- `CHAIN_RPC_WS=wss://ethereum-sepolia-rpc.publicnode.com` — 이벤트 구독은 `wss://` 여야 한다
- `VITE_CHAIN_ID=11155111` — Sepolia
- `TZ=Asia/Seoul` — 일일 한도의 KST 경계와 일치한다
