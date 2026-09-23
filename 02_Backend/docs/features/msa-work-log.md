# MSA 전환 작업 일지

세션이 바뀌어도 이 파일만 읽고 이어갈 수 있게 적는다. 결정은 [`msa-assumed-decisions.md`](msa-assumed-decisions.md), 설계는 [`msa-migration-design.md`](msa-migration-design.md) §9.

## 현재 위치
- 진행 중: 0단계 완료 → 다음은 **1단계 Blockchain 마무리**
- 마지막 커밋: 이 일지를 올린 커밋 (`git log -1 -- 02_Backend/docs/features/msa-work-log.md`)
- 다음 할 일: 새 세션에서 `origin/dev` 새 커밋 병합 확인 → 아래 "1단계로 넘긴 것"을 커밋 단위로 처리 → 설계 §9 1단계 완료 기준(원격 모드에서 보상·작품 등록·멘토링 정산 동작)을 로컬 스택으로 확인

## 완료
| 날짜 | 단계 | 커밋 | 검증 결과 |
|---|---|---|---|
| 2026-09-23 | 0 dev 병합 | `6163df7` (이전 세션) | 마이그레이션 app V1~V30·blockchain-service V1~V5 중복 없음 |
| 2026-09-23 | 0 병합 보정 | `f68bae5` 프롬프트 열람권 확인을 blockchain-service 원격 호출로 | 🔴 1건(트랜잭션 안 원격 대기) → `285ceea` 로 해소, 재검증 진행 가능 |
| 2026-09-23 | 0 테스트 복구 | `f27deb5` 깨진 테스트를 원격 계약 기준으로 | 컴파일 복구, 관련 50개 통과 |
| 2026-09-23 | 0 병합 결함 | `596ee60` 토큰 내역 500 수정 | `MyWalletApiTests` 18/18 |
| 2026-09-23 | 0 병합 결함 | `285ceea` 열람권 확인 트랜잭션 제거 + 문서 정정 | 회귀 테스트가 변이(`@Transactional` 복원)를 잡는 것까지 실행 확인 |
| 2026-09-23 | 0 스택 점검 | (코드 변경 없음) | 이슈 5번: gateway 경유 89/89 = 직접 응답, 502 0. 이슈 6번: blockchain-service 중단→복구 뒤 outbox DELIVERED, 요청 1건 |

## 막힘·보류
| 무엇 | 왜 | 시도한 것 |
|---|---|---|
| (없음) | | |

## 1단계로 넘긴 것
- 원격 모드 동작 확인: 투표·게임 보상, 작품 등록(요청→확정 outbox→Artwork 수신), 멘토링 지급·반환. 0단계에서는 가입 보상만 끝까지 확인했다
- 기존 `blockchain_requests`·`blockchain_transaction_attempts` 를 app DB 에서 Blockchain DB 로 옮기는 이관 스크립트(작성·로컬 검증까지, 실행 안 함)
- 이슈 3번: Blockchain 장애 시 투표 완료가 503. `RemoteBlockchainRewardAdapter`·`RemoteBlockchainGameRewardAdapter`·`PlayFinishService` 에 catch 가 없다
- 이슈 11번: 멘토링 지급 REJECTED/VOIDED 가 reconciler 에 영원히 남아 warn 만 반복
- 이슈 6번 잔여: app 이 원격 모드·outbox 꺼짐이면 `RemoteSignupRewardTrigger` 가 실패 시 로그만 남긴다. 원격 모드면 outbox 를 강제하고 이 클래스를 지우는 것이 맞다. 원격 모드도 꺼지면 `DisabledSignupRewardTrigger` 가 보상을 조용히 버린다
- `JdbcMyWalletQuery` 의 로컬 모드 SQL 이 아직 app DB 의 `blockchain_requests`·`blockchain_transaction_attempts` 를 읽는다. app 로컬 체인 모드는 `20e5a7b` 에서 없어졌으니 원격 전용으로 정리
- `services/identity-service/.../SignupRewardModeCheck` 주석이 없어진 "app 로컬 블록체인 모드"를 말한다
- 🟠 테스트 부족: blockchain-service `GET /internal/v1/prompt-unlocks/{id}/access`·`promptHasAccess` 오류 변환 테스트 없음, `MyWalletApiTests` 에 `PROMPT_BUY`·`PROMPT_SELL`·원격 모드 사례 없음 (이슈 7번)

## 환경 메모 (이 PC)
- JDK: `C:\Users\sdh53\.jdks\ms-21.0.11` — Git Bash 에서는 `export JAVA_HOME=/c/Users/sdh53/.jdks/ms-21.0.11 PATH=$JAVA_HOME/bin:$PATH`
- Docker Desktop: `C:\Users\sdh53\AppData\Local\Programs\DockerDesktop\resources\bin` 이 Git Bash PATH 에 없다. 직접 붙인다
- 워크트리 없이 메인 체크아웃에서 작업한다 (결정 #1)
- 스택 점검 절차: `infra/.env.example` 을 저장소 밖에 복사해 로컬 전용 값(체인 RPC·listener 는 `http://127.0.0.1:1`)을 채우고 `--env-file` 로 `compose.yml` → 호스트 app(18080, `BLOCKCHAIN_REMOTE_ENABLED=true`, `IDENTITY_OUTBOX_WALLET_LINKED_ENABLED=true`, `IDENTITY_OUTBOX_RELAY_ENABLED=false`, `LOCAL_AUTH_KEY`) → `compose.msa.yml` 순서로 띄운다. CSRF 쿠키는 `AICC_XSRF_TOKEN`, 헤더는 `X-XSRF-TOKEN`
- 호스트 app 의 `/actuator/health` 는 RabbitMQ 가 없어 503 이다. 업무 API 는 응답한다
