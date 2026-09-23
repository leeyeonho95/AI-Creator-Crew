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
| 2026-09-23 | 0 마일스톤 검증 | `2d6acba..90b536d` | **진행 가능.** 검증 에이전트가 새 DB·새 지갑으로 독립 재현: 컨테이너 7개 healthy, 89/89 상태·본문·`Location` 일치, `/internal` 변형 10여 종 nginx 404, outbox 재시도 10→20→40초 뒤 DELIVERED·요청 1건, 강제 재전달에도 1건(소비 쪽 멱등). 🟡 3·⚪ 2 (아래) |
| 2026-09-23 | 0 전체 테스트 | `90b536d` | 672건 통과 (app 503, evaluation 123, blockchain 18, identity 18, artwork 8, blockchain-service 2), `verifyServiceBoundaries` 통과 |

## 막힘·보류
| 무엇 | 왜 | 시도한 것 |
|---|---|---|
| (없음) | | |

## 1단계로 넘긴 것
- 원격 모드 동작 확인: 투표·게임 보상, 작품 등록(요청→확정 outbox→Artwork 수신), 멘토링 지급·반환. 0단계에서는 가입 보상만 끝까지 확인했다
- 기존 `blockchain_requests`·`blockchain_transaction_attempts` 를 app DB 에서 Blockchain DB 로 옮기는 이관 스크립트(작성·로컬 검증까지, 실행 안 함). **`scripts/blockchain-export.psql`·`blockchain-import.psql` 이 이미 있다(`5701e62`).** 새로 쓰기 전에 이것을 로컬에서 검증하고 빠진 것(시퀀스 재설정, 건수 대조, 롤백 절차 등)만 채운다
- 이슈 3번: Blockchain 장애 시 투표 완료가 503. `RemoteBlockchainRewardAdapter`·`RemoteBlockchainGameRewardAdapter`·`PlayFinishService` 에 catch 가 없다
- 이슈 11번: 멘토링 지급 REJECTED/VOIDED 가 reconciler 에 영원히 남아 warn 만 반복
- 이슈 6번 잔여: app 이 원격 모드·outbox 꺼짐이면 `RemoteSignupRewardTrigger` 가 실패 시 로그만 남긴다. 원격 모드면 outbox 를 강제하고 이 클래스를 지우는 것이 맞다. 원격 모드도 꺼지면 `DisabledSignupRewardTrigger` 가 보상을 조용히 버린다
- `JdbcMyWalletQuery` 의 로컬 모드 SQL 이 아직 app DB 의 `blockchain_requests`·`blockchain_transaction_attempts` 를 읽는다. app 로컬 체인 모드는 `20e5a7b` 에서 없어졌으니 원격 전용으로 정리
- `services/identity-service/.../SignupRewardModeCheck` 주석이 없어진 "app 로컬 블록체인 모드"를 말한다
- ⚪ gateway `/actuator/health` 는 nginx 고정 200 이라 upstream 이 죽어도 healthy 다
- 🟠 테스트 부족: blockchain-service `GET /internal/v1/prompt-unlocks/{id}/access`·`promptHasAccess` 오류 변환 테스트 없음, `MyWalletApiTests` 에 `PROMPT_BUY`·`PROMPT_SELL`·원격 모드 사례 없음 (이슈 7번)

## 2a단계로 넘긴 것
- 🟡 identity-service 설정이 기존 app 과 다르다. `infra/.env.example` 에 OAuth 키(`SSAFY_*`·`GOOGLE_*`·`KAKAO_*`)가 없고, `compose.msa.yml` 이 `*_REDIRECT_URI`·`*_LOGIN_SUCCESS_URI`·`*_LOGIN_FAILURE_URI`·`JWT_ISSUER`·`JWT_AUDIENCE`·토큰 TTL·쿠키 이름을 넘기지 않는다. 그래서 gateway 뒤에서 소셜 로그인 3종(`GET /api/auth/{ssafy,google,kakao}/login`)이 500 이다. 호스트 app 은 `application-local.yml` 의 `optional:file:.env` 로 **실행 디렉터리의** `.env` 를 읽어 값을 받으므로, `02_Backend` 에서 띄우면 302 가 난다
- ⚪ 검증 메시지 언어가 로케일을 따른다: `Accept-Language` 가 없으면 호스트 app 은 한국어, 컨테이너 identity-service 는 영어. 컨테이너에 기본 로케일을 주거나 기본 메시지 로케일을 고정한다

## 검증 스크립트
- `scripts/msa-verify/route_check.py <폴더>` — gateway 로 로컬 로그인한 뒤 app `/v3/api-docs` 의 `/api/**` 전부를 gateway 와 소유 서비스(nginx 규칙대로 identity-service 또는 app)에 보내 상태 코드를 비교한다. 마지막에 로그아웃·CSRF 없는 쓰기를 확인한다. 소유 서비스가 identity 인 경로는 identity-service 직접 응답과만 비교하므로, **기존 app 과 같은지는 따로 봐야 한다**(위 OAuth 차이가 이렇게 가려졌다)
- `scripts/msa-verify/wallet_link.py <폴더> <지갑>` — gateway 로 로컬 로그인 후 지갑을 연결한다. blockchain-service 컨테이너를 멈추고 부르면 outbox 재시도를 볼 수 있다
- `<폴더>` 는 저장소 밖에 둔다. `local-auth.env` 에 `LOCAL_AUTH_KEY=...` 한 줄

## 환경 메모 (이 PC)
- JDK: `C:\Users\sdh53\.jdks\ms-21.0.11` — Git Bash 에서는 `export JAVA_HOME=/c/Users/sdh53/.jdks/ms-21.0.11 PATH=$JAVA_HOME/bin:$PATH`
- Docker Desktop: `C:\Users\sdh53\AppData\Local\Programs\DockerDesktop\resources\bin` 이 Git Bash PATH 에 없다. 직접 붙인다
- 워크트리 없이 메인 체크아웃에서 작업한다 (결정 #1)
- 호스트 app 은 **실행한 디렉터리의 `.env`** 를 읽는다(`application-local.yml` 의 `optional:file:.env`). 어디서 띄웠는지에 따라 설정이 달라지니 비교할 때 적어 둔다
- 스택 점검 절차: `infra/.env.example` 을 저장소 밖에 복사해 로컬 전용 값(체인 RPC·listener 는 `http://127.0.0.1:1`)을 채우고 `--env-file` 로 `compose.yml` → 호스트 app(18080, `BLOCKCHAIN_REMOTE_ENABLED=true`, `IDENTITY_OUTBOX_WALLET_LINKED_ENABLED=true`, `IDENTITY_OUTBOX_RELAY_ENABLED=false`, `LOCAL_AUTH_KEY`) → `compose.msa.yml` 순서로 띄운다. CSRF 쿠키는 `AICC_XSRF_TOKEN`, 헤더는 `X-XSRF-TOKEN`
- 호스트 app 의 `/actuator/health` 는 RabbitMQ 가 없어 503 이다. 업무 API 는 응답한다
