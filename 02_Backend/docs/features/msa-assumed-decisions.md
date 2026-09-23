# MSA 전환 — 추천안으로 정한 결정

작업 지시서 §4 에 따라 사람의 결정을 기다리지 않고 추천안으로 구현한 것들이다. 결정마다 한 행.
바꾸려면 "바꾸려면" 열을 따른다. 이미 합의된 것(`identity/msa-identity-service.md` §6.3 B1~B4, `../decisions.md`)은 여기서 뒤집지 않는다.

| # | 결정 | 택한 안 | 다른 안 | 적용한 파일 | 바꾸려면 |
|---|---|---|---|---|---|
| 1 | 작업 위치 | 메인 체크아웃(`C:\workspace\S15P21A302`)에서 `refactor/BE/msa-structure` 로 작업 | 지시서대로 `.claude/worktrees/msa-main` 워크트리 | 없음(작업 방식) | 메인 체크아웃을 다른 브랜치로 옮긴 뒤 `git worktree add .claude/worktrees/msa-main refactor/BE/msa-structure`. 메인이 이미 같은 브랜치라 같은 브랜치 워크트리를 만들 수 없었다 |
| 2 | 영수증 판정 테스트 위치 | 판정 사례(남의 지갑·금액·사유·컨트랙트·되돌림)를 `modules/blockchain` 디코더 단위 테스트로 옮기고, app 통합 테스트는 `BlockchainRemoteClient` 목으로 app 쪽 동작만 본다 | blockchain-service 에 컨트롤러 통합 테스트(RPC 목)를 새로 둔다 | `modules/blockchain/src/test/.../SpentEventDecoderTest.java`, `MentoringRequestedEventDecoderTest.java`, `app/src/test/.../StudioSettleApiTests.java`, `MentoringApiTests.java` | 컨트롤러 계층까지 묶어 보려면 blockchain-service 에 `@WebMvcTest(BlockchainInternalController)` + `ChainRpcClient` 목 테스트를 추가한다 |
| 5 | Identity 내부 API 를 누가 답하나 | 컨트롤러를 `modules/identity` 에 두고 `aicc.identity.internal-api.enabled` 로 identity-service 만 연다(기본 켜짐, app 꺼짐) | identity-service 모듈에만 두기 / app 도 같이 답하기 | `modules/identity/.../internal/IdentityInternalController.java`, `services/identity-service/.../application.yml`, 두 SecurityConfig | app 에서도 답하게 하려면 app 설정에 `aicc.identity.internal-api.enabled=true`·`key` 를 준다. 모듈 밖으로 빼려면 컨트롤러를 identity-service 소스로 옮기고 app SecurityConfig 의 두 permit 을 지운다 |
| 6 | Admin 제재가 Identity 상태 변경을 원격으로 부르는 시점 | 6단계(본점 정리)로 미룬다. 지금은 `UserSanctionSync` 가 같은 프로세스의 `UserStatusService` 를 부른다 | 2a 에서 HTTP 호출로 바꾼다 | 없음(현상 유지) | 제재 기록과 상태 변경이 한 트랜잭션이라, 원격으로 바꾸려면 Admin outbox(상태 변경 의도) → Identity 내부 API 로 가야 한다. 트랜잭션 안에서 HTTP 를 기다리면 🔴 |
| 7 | `profile-changed` 이벤트 식별자와 순서 | `eventId = identity:profile-changed:<userId>:<users.version>`. raw SQL 로 사진을 바꿀 때도 `version` 을 올린다. 값이 그대로면 같은 id 라 새로 쌓이지 않는다 | 이벤트마다 UUID + 발생 시각으로 순서 판정 | `IdentityOutbox`, `JdbcMySettingsQuery` | 소비자가 버전 대신 시각으로 판정하게 하려면 payload 의 `version` 을 무시하고 `occurredAt` 을 쓰게 바꾼다 |
| 3 | 스택 검증 환경값 | 저장소 밖 임시 env 파일에 로컬 전용 값, 체인 RPC·listener 는 닿지 않는 주소(`http://127.0.0.1:1`), 컨트랙트는 더미 주소 | 실제 테스트넷 값 | 없음(검증 절차, 작업 일지에 기록) | 실제 체인까지 보려면 테스트넷 RPC·listener·컨트랙트 주소를 넣는다. 운영 값은 넣지 않는다(지시서 §8) |
| 4 | 멘토링 수입을 토큰 내역에 싣는 기준 (dev 병합 충돌) | dev 규칙: `ANSWERED` 면 싣고, 지급 해시가 없으면 `txHash` 가 null | MSA 커밋 `be959a0` 규칙: 지급 해시(`settle_tx_hash`)가 기록된 것만 싣는다 | `app/.../identity/adapter/JdbcMyWalletQuery.java` (MENTORING_EARN 갈래) | `AND thread.settle_tx_hash IS NOT NULL` 을 되살리고 `MyWalletApiTests.showsMentoringOnBothSides` 에 지급 해시를 넣는다. 설계 §2 "전환 중 업무 규칙을 다시 쓰지 않는다"에 따라 dev 쪽을 택했다 |
