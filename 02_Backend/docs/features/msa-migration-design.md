# Spring Boot MSA 전환 설계

- 상태: Draft
- 대상: `02_Backend`
- 기준일: 2026-09-23
- 전환 방식: 모듈러 모놀리스에서 서비스별 독립 Spring Boot 애플리케이션으로 점진 전환

## 1. 목표

현재 하나의 `app`이 `identity`, `artwork`, `evaluation`, `blockchain`, `studio` 모듈을 모두 조립한다. 도메인 모듈 사이의 Gradle 직접 의존은 이미 막혀 있지만, `app`의 어댑터와 하나의 PostgreSQL이 모듈을 다시 강하게 묶고 있다.

이 작업의 목표는 다음과 같다.

1. 각 업무 영역을 독립적으로 빌드·실행·배포할 수 있는 Spring Boot 서비스로 만든다.
2. 한 서비스가 다른 서비스의 Java 클래스, Repository, 테이블을 직접 사용하지 않게 한다.
3. 기존 Frontend 계약인 `/api/**`, Cookie 인증, 응답 envelope와 오류 형식을 유지한다.
4. 동기 응답이 필요한 작업은 내부 HTTP로, 결과 전파와 후속 처리는 이벤트로 구분한다.
5. 서비스별 데이터 소유권, Flyway migration, 장애 범위와 관측 지점을 명확히 한다.
6. 전환 중에도 기존 모놀리스를 실행할 수 있게 하여 한 번에 전체를 교체하지 않는다.

### 완료 기준

- 각 서비스가 별도 `bootJar`와 컨테이너 이미지로 만들어진다.
- 서비스별 health check와 설정 파일이 존재한다.
- 서비스 코드에 다른 서비스 모듈의 `project(...)` 의존성과 package import가 없다.
- 다른 서비스 소유 테이블을 조회하거나 갱신하는 SQL/JPA 코드가 없다.
- 각 DB 계정은 자신의 schema만 쓰고 다른 schema에는 쓰기 권한이 없다.
- 외부 API의 경로와 주요 JSON 계약이 전환 전과 동일하다.
- 내부 호출에는 timeout, 오류 매핑, trace ID 전달이 적용된다.
- 비동기 이벤트에는 event ID, schema version, 발생 시각과 멱등 처리가 있다.

## 2. 이번 전환에서 하지 않는 것

- 기존 기능의 업무 규칙을 동시에 재작성하지 않는다.
- 모든 호출을 Kafka로 바꾸지 않는다.
- Entity나 Repository를 `shared`에 넣어 서비스끼리 공유하지 않는다.
- 첫 단계부터 저장소를 여러 Git repository로 나누지 않는다.
- 분산 트랜잭션(2PC)으로 서비스 간 원자성을 만들지 않는다.
- 기존 Mentoring 업무 규칙을 전환 과정에서 재작성하지 않는다.
- Node listener, FastAPI, GPU worker의 책임을 Spring 서비스로 흡수하지 않는다.

## 3. 현재 구조와 실제 결합 지점

현재 구조는 다음 장점을 이미 갖는다.

- `modules/*` 사이에 Gradle 직접 의존이 없다.
- Evaluation과 Studio가 필요한 외부 기능을 포트 인터페이스로 표현한다.
- AI 분석, Blockchain 제출, GPU 생성은 Job과 상태를 저장한다.

반면 다음 결합은 서비스 분리를 막는다.

| 결합 | 현재 구현 | 전환 방향 |
| --- | --- | --- |
| 공통 실행부 | `app` 하나가 모든 Controller, Security, Adapter를 보유 | 서비스별 실행 애플리케이션으로 이동 |
| 공통 DB | 모든 Flyway migration이 `app`에 있고 하나의 schema 사용 | 소유 서비스별 migration과 schema로 이동 |
| Artwork → Identity | 작품 조회 SQL이 `users`를 JOIN | creator 표시 정보를 Artwork read model에 복제 |
| Evaluation → Artwork | 후보·랭킹 SQL이 `artworks`, `artwork_tags`를 JOIN | Artwork 이벤트로 Evaluation 후보 read model 구성 |
| Evaluation → Identity | 창작자 랭킹이 `users`를 JOIN | 사용자 공개 프로필 이벤트를 read model에 반영 |
| Evaluation → Blockchain | `BlockchainRewardAdapter`가 Blockchain application service를 직접 호출 | Blockchain 내부 HTTP command 호출 |
| Studio → Artwork | 생성 성공 시 Artwork Repository로 직접 INSERT | Artwork 내부 생성 API 호출 |
| Studio → Identity/Blockchain | 사용자 조회와 RPC Client를 직접 사용 | Wallet/Token 내부 API 호출 |
| Identity → Blockchain | 지갑 연결 직후 가입 보상 service를 직접 호출 | 지갑 연결 이벤트 또는 Blockchain command 사용 |
| Identity 토큰 내역 → Blockchain | `JdbcMyWalletQuery`가 `blockchain_requests`·`blockchain_transaction_attempts`를 JOIN해 가입·투표·게임 보상 해시를 읽음 | Blockchain 소유 거래 결과를 내부 조회 API 또는 멱등 이벤트로 전달해 Identity 읽기 모델에서 내역을 조립. Blockchain DB 분리 전에 직접 JOIN 제거 |
| Identity 토큰 내역 → Evaluation/Studio/Mentoring | 한 SQL이 `play_sessions`·`game_sessions`·`studio_generate_jobs`·`mentoring_threads`를 UNION | 각 소유 서비스의 확정된 거래 내역을 수집하는 읽기 모델 또는 명시적 집계 API를 설계. 새 DB 권한으로 교차 조회를 유지하지 않음 |
| Evaluation 보상 자격 → 제재 | `PlayFinishService`의 `RewardEligibilityPort` 구현이 Admin 소유 `user_sanctions`를 직접 조회 | 변경 이벤트를 Evaluation의 보상 차단 읽기 모델에 반영하거나, 지급 전 최신 판정이 필요하면 timeout·장애 정책을 둔 Admin 내부 조회 사용 |
| 관리자 제재 → Identity | `AdminUserService`가 Admin 소유 `user_sanctions` 저장과 `users.status` 변경을 한 DB transaction에서 처리 | Identity 계정 정지는 멱등 command/이벤트로 전달. 두 DB의 원자적 갱신을 전제하지 않음 |
| 관리자 대시보드·화풍 관리 | 관리자 SQL이 `users`·`artworks`·`votes`·`artwork_ratings`·`ai_analysis_jobs`·`studio_generate_jobs`를 함께 조회하고 `TagRepository`를 직접 갱신 | 읽기는 서비스별 집계/읽기 모델로, 화풍 활성화 쓰기는 Artwork 소유 API로 분리. 관리자 API 실행 위치와 Gateway route를 먼저 결정 |
| Security | Cookie/JWT 검증과 CORS/CSRF가 `app` 한 곳에 있음 | Gateway 정책 + 각 서비스의 동일한 JWT/CSRF 검증 |

### 2026-09-23 dev 병합으로 추가 확인된 경계

- 위 토큰 내역·제재·관리자 결합은 새 `dev` 변경으로 드러났다. Blockchain Service 자체의 코드·빌드 설정 변경은 없고 현재 `app`과 `blockchain-service`의 Java 컴파일은 통과했지만, 독립 DB에서의 동작을 검증한 것은 아니다.
- dev 병합 당시 `JdbcMyWalletQuery`의 `MENTORING_EARN`은 `ANSWERED`만으로 수입을 표시했다. 원격 멘토링 지급은 답변 후 비동기 확정되므로 지급 해시가 기록된 건만 수입으로 표시하도록 후속 수정했다. 예치·반환 내역도 제출 상태와 체인 확정 상태를 구분해야 한다.
- 후속 구현에서 원격 Blockchain 모드의 가입 보상 상태와 투표·게임 보상 해시는 Blockchain Service 내부 조회로 전환하고, 멘토링 수입은 지급 해시가 있을 때만 표시한다. 로컬 모드의 기존 SQL은 전환기 호환을 위해 유지한다. 이는 Blockchain 표 직접 조회 한 곳을 끊은 것이며, 토큰 내역의 Evaluation·Studio·Mentoring 테이블 UNION까지 분리한 것은 아니다.
- Evaluation의 보상 차단 조회도 전환기 내부 API로 분리한다. 제재 기록은 Admin 소유이며 Identity Service로 옮기지 않는다. 기본 설정에서는 기존 JDBC 조회를 유지하고, `SANCTION_INTERNAL_ENABLED=true`인 기존 app에서 `GET /internal/v1/users/{userId}/reward-eligibility`를 활성화한다. `SANCTION_REMOTE_ENABLED=true`인 호출자 인스턴스는 명시적으로 설정한 `ADMIN_SERVICE_BASE_URL`로 이 API를 조회한다. 아직 Admin Service가 없으므로 이 URL은 제재 수신부가 실행 중인 app의 내부 주소여야 한다. 두 인스턴스는 같은 `AICC_SERVICE_INTERNAL_KEY`를 설정해야 한다. 응답의 `data.rewardBlocked`는 필수 boolean이며, 연결·응답 오류나 필드 누락은 보상 가능으로 간주하지 않고 503으로 처리한다. 연결/읽기 timeout 기본값은 각각 2초/3초다.
- `user_sanctions`의 논리적 소유자는 Admin이다. 다만 별도 Admin Service의 생성 여부와 관리자 API의 최종 실행 위치는 아직 결정하지 않았다. 이 테이블과 Controller를 Identity Service로 복사하지 않는다.
- 위 제재 API는 현재 `app`의 `user_sanctions`를 읽는 과도기 계약이다. `AdminUserService`의 제재 기록·계정 정지 단일 DB 트랜잭션과 `users` FK는 아직 분리하지 않았다. Admin 실행 위치가 정해지면 API 제공자를 옮기고 URL 설정을 갱신해야 한다. 조회 장애 시 보상 요청은 제출하지 않지만, 완료된 투표 세션의 자동 재시도·사후 정산은 별도 설계가 필요하다.
- Identity 토큰 내역의 Evaluation 테이블 조회를 끊기 위한 제공자 계약을 `app`에 추가했다. `EVALUATION_WALLET_ENTRIES_INTERNAL_ENABLED=true`에서만 `GET /internal/v1/users/{userId}/evaluation-wallet-entries`가 열리며 `X-Internal-Api-Key`로 인증한다. `reason`은 생략하거나 `VOTE_SESSION`·`GAME`, `page`는 1 이상, `size`는 1~100이다. 응답 `data`는 `entries[{id,reason,amount,at,requestId}]`, 필터와 무관한 `earned`, 필터에 맞는 `total`, `page`, `size`로 구성한다. 투표액은 완료 쌍 수 × 2, 게임액은 기록된 `earned_tokens`를 사용하며, 둘 다 보상 청구 ID가 있는 행만 포함한다. 이 API는 체인 확정이나 해시를 판단하지 않는다. **현재 `JdbcMyWalletQuery`는 아직 이 API를 사용하지 않으므로 독립 DB에서 토큰 내역이 동작한다는 뜻이 아니다.** 다음 전환 단위에서 Identity가 여러 제공자의 페이지를 시간순으로 병합하고 전체 합계·필터·중복 없는 페이지 경계를 보존해야 한다.

## 4. 목표 서비스 경계

### 4.1 Identity Service

책임:

- OAuth 로그인, Access/Refresh Token, Refresh Session
- 사용자 상태·권한·닉네임·지갑 주소
- `GET /api/users/me`, `/api/auth/**`, 닉네임과 지갑 연결 API

소유 데이터:

- `users`
- `auth_identities`
- Identity 전용 Redis key

발행 이벤트:

- `identity.user-created.v1`
- `identity.profile-changed.v1`
- `identity.wallet-linked.v1`

토큰 내역은 가입·투표·게임 보상, Studio 소각, 멘토링 예치·지급·반환을 한 화면에 모으므로 단일 서비스의 SQL JOIN으로 만들 수 없다. Identity가 외부 API를 유지하더라도 각 거래의 소유 서비스가 확정 이벤트/조회 계약을 제공해야 한다. 최종 표시용 읽기 모델의 위치와 갱신 지연 허용 범위는 구현 전에 확정한다.

주의점:

- 현재 대칭 JWT secret을 여러 서비스에 배포하는 방식보다 Identity만 private key를 보유하고 나머지 서비스는 public key/JWK로 검증하는 방식을 목표로 한다.
- 다른 서비스는 요청마다 Identity에 인증 확인을 호출하지 않는다. JWT를 로컬 검증한다.

### 4.2 Artwork Service

책임:

- 작품 업로드·완료·재시도, 갤러리, 내 작품 관리
- Style·Tag와 작품 공개 상태
- MinIO presigned URL과 이미지 검증
- FastAPI 분석 Job, vocabulary 동기화, moderation 결과 적용
- Studio 생성물을 작품으로 등록하는 내부 command

소유 데이터:

- `artworks`
- `artwork_generation_metadata`
- `tags`, `artwork_tags`
- `ai_analysis_jobs`, `ai_analysis_job_tags`
- creator 공개 프로필 read model

발행 이벤트:

- `artwork.activated.v1`
- `artwork.visibility-changed.v1`
- `artwork.primary-style-changed.v1`
- `artwork.withdrawn.v1`
- `artwork.updated.v1` (제목·이미지·해시태그·공개 프롬프트처럼 위 넷에 안 드는 변화. payload 는 모두 스냅샷 전체라 받는 쪽은 종류와 무관하게 버전으로 판정한다 — 3a 결정 기록 #14)

내부 API 예시:

- `POST /internal/v1/artworks/generated`
- `GET /internal/v1/artworks/{id}/summary`
- `POST /internal/v1/artworks/summaries:batch-get`

### 4.3 Evaluation Service

책임:

- 투표 세션, Pair 추첨, Vote, Rating, Ranking
- Evaluation Redis session과 pair
- 시즌 Snapshot과 향후 안목 게임
- 보상 지급 의도를 Blockchain Service에 전달
- 제재에 따른 보상 차단 판정을 `RewardEligibilityPort`로 받되 다른 서비스의 `user_sanctions` 테이블을 직접 읽지 않음

소유 데이터:

- `play_sessions`
- `votes`
- `artwork_ratings`
- `rating_history`
- 향후 season/snapshot/game 테이블
- 후보 작품과 creator의 로컬 read model

핵심 원칙:

- 투표 처리 시 Artwork Service를 매번 호출하지 않는다. `artwork.*` 이벤트로 후보 read model을 유지해 현재 추첨 성능과 장애 격리를 보존한다.
- 이미지 URL처럼 호출 시점에 새로 만들어야 하는 값은 서비스 안에서 같은 버킷·키로 직접 서명한다(서명은 로컬 계산이라 Artwork 장애와 무관하다, 결정 #26). 작품 칸 자체는 Evaluation 읽기 모델에서 읽는다.
- Vote 저장과 Rating 갱신은 계속 Evaluation DB의 한 로컬 트랜잭션으로 처리한다.

### 4.4 Blockchain Integration Service

책임:

- Spring과 Node listener/public RPC 사이의 anti-corruption layer
- 가입·세션 보상, 작품 등록, 향후 시즌/체크포인트 봉인 요청
- 요청 멱등성, 제출 시도, receipt polling과 최종 상태
- 온체인 잔액 조회를 위한 내부 API
- Identity 토큰 내역에 필요한 가입·세션·게임 보상 확정 상태와 거래 해시의 소유자

소유 데이터:

- `blockchain_requests`
- `blockchain_transaction_attempts`

내부 API 예시:

- `POST /internal/v1/rewards/signup`
- `POST /internal/v1/rewards/sessions`
- `POST /internal/v1/work-registrations`
- `GET /internal/v1/requests/{requestId}`
- `GET /internal/v1/wallets/{walletAddress}/token-balance`
- `GET /internal/v1/receipts/{txHash}/studio-burn`
- `GET /internal/v1/receipts/{txHash}/mentoring-escrow`
- `GET /internal/v1/receipts/{txHash}/mentoring-decline`
- `POST /internal/v1/mentorings/releases` (답변 커밋 후 지급 의도 저장 → Blockchain Service 제출·영수증 확정 → 앱 지급 해시 동기화; 양쪽 설정으로 활성화)
- `POST /internal/v1/mentorings/refunds` (만료 재확인 후 반환 의도 저장 → Blockchain Service 제출·영수증 확정 → 앱 `EXPIRED` 반영; 양쪽 설정으로 활성화)

요청에는 업무에 필요한 불변 snapshot을 담는다. 처리 도중 Identity나 Artwork DB를 조회하지 않는다. 예를 들어 세션 보상 요청에는 `userId`, `walletAddress`, `claimId`, `completedPairs`를 전달한다.

Spring 서비스 사이의 상세 HTTP 계약은 [Blockchain Service 내부 API 계약](blockchain-internal-api.md)을 따른다.

### 4.5 Studio Service

책임:

- 생성 모델 조회와 이미지 생성 Job
- AMQP `gpu_queue` 발행과 `gpu_result_queue` 소비
- 작업 polling, deadline/reaper, 향후 token hold/settle 조율

소유 데이터:

- `studio_models`
- `studio_generate_jobs`

외부 협력:

- Wallet/잔액: Blockchain Service
- 생성물의 작품 등록: Artwork Service
- GPU 작업: 기존 RabbitMQ와 ML worker

생성 성공 처리에서 Studio DB와 Artwork DB를 하나의 트랜잭션으로 묶지 않는다. Studio Job을 `RESULT_RECEIVED`로 보존하고, 고정된 idempotency key로 Artwork 등록을 재시도한 뒤 `SUCCEEDED`로 전이한다.

2026-09-23 변경된 Studio 작품 출품에는 사용자가 수정한 `title`도 포함된다. 생성물 등록/출품을 Artwork 내부 command로 옮길 때 제목·대표 화풍·설명·태그·공개 범위의 현재 의미와 멱등 규칙을 함께 보존한다.

## 5. 요청 경로와 인증

```text
Browser
  -> Nginx/API Gateway (/api 경로 유지, CORS, rate limit)
      -> Identity Service
      -> Artwork Service
      -> Evaluation Service
      -> Studio Service

Spring services
  -> Blockchain Integration Service -> Node listener / Ethereum RPC
  -> FastAPI / RabbitMQ / MinIO
```

Gateway routing 예시:

| 외부 경로 | 대상 |
| --- | --- |
| `/api/auth/**`, `/api/users/**` | Identity |
| `/api/users/me/works/**` | Artwork. 더 넓은 `/api/users/**`보다 우선 |
| `/api/works/**`, `/api/styles`, `/api/tags/**`, `/api/admin/ai/**` | Artwork |
| `/api/works/{workId}/rating` | Evaluation. 더 넓은 `/api/works/**`보다 우선 |
| `/api/play/**`, `/api/rankings/**`, `/api/seasons/**`, `/api/games/**` | Evaluation |
| `/api/studio/**` | Studio |
| `/api/admin/**` (`/api/admin/ai/**` 제외) | 소유 서비스 결정 전. 관리자 API의 인증·집계 경계를 확정한 뒤 route 지정 |

현재 모놀리스의 `/api/system/status`는 공용 DB 연결을 확인하는 endpoint라 database-per-service 목표와 맞지 않는다. 각 서비스의 `/actuator/health`로 대체하고, 외부에 집계 상태가 필요하면 Gateway 전용 상태 API를 별도 설계한다.

보안 책임은 다음처럼 나눈다.

- Gateway: 단일 Origin, CORS, TLS, 기본 rate limit, route
- Identity: 로그인·token 발급·refresh·폐기
- 각 업무 서비스: JWT 서명/만료/role 로컬 검증, endpoint 권한, CSRF 검증
- 내부 API: 외부 route에서 차단하고 서비스 인증(mTLS 또는 별도 service token) 적용

Cookie를 쓰므로 Gateway만 인증하고 신뢰 헤더로 사용자 ID를 넘기는 구조는 피한다. 내부망 우회 호출이 생기면 권한 검증이 무너질 수 있다.

## 6. 서비스 통신 원칙

### 동기 HTTP를 사용하는 경우

- 현재 요청의 성공 여부를 즉시 결정해야 한다.
- 최신 값이 반드시 필요하다.
- 호출 결과가 사용자 응답에 직접 포함된다.

규칙:

- connect/read timeout을 명시한다.
- 무조건 재시도하지 않는다. 쓰기 요청은 idempotency key가 있을 때만 재시도한다.
- DB transaction을 연 채 외부 HTTP를 기다리지 않는다.
- `X-Trace-Id`를 전달하고 외부 오류를 공통 오류 계약으로 변환한다.

### 이벤트를 사용하는 경우

- 다른 서비스의 read model 갱신
- 현재 요청과 분리 가능한 후속 작업
- 한 이벤트를 여러 소비자가 사용할 가능성이 있는 상태 변경

규칙:

- 생산 서비스 DB에 업무 변경과 outbox를 한 transaction으로 저장한다.
- event envelope에 `eventId`, `eventType`, `schemaVersion`, `occurredAt`, `aggregateId`, `traceId`, `payload`를 둔다.
- 소비자는 `eventId`를 저장해 중복 전달을 멱등 처리한다.
- 이벤트 순서는 aggregate 단위로만 가정한다.
- Kafka 도입 전에는 outbox + relay 계약부터 만든다. Broker 선택이 도메인 코드를 바꾸지 않게 한다.

## 7. 데이터 분리 원칙

최종 목표는 database-per-service다. 비용과 운영 편의상 같은 PostgreSQL 인스턴스를 사용할 수 있지만 최소한 서비스별 database 또는 schema와 계정을 분리한다.

| 서비스 | schema 예시 | 쓰기 소유권 |
| --- | --- | --- |
| Identity | `identity` | 사용자·인증 |
| Artwork | `artwork` | 작품·Tag·AI 분석 |
| Evaluation | `evaluation` | Vote·Rating·Ranking |
| Blockchain | `blockchain` | 온체인 요청·시도 |
| Studio | `studio` | 생성 모델·Job |

`user_sanctions`는 Admin 소유 데이터지만 현재 `app`의 V25 migration에 있고 `users`를 FK로 참조한다. DB 분리 전에 Admin 실행 위치와 이관 방식을 결정하고 서비스 간 FK를 제거한다. 관리자 대시보드용 숫자는 각 서비스의 소유 데이터에서 산출한다.

- 서비스 간 FK를 만들지 않는다. 외부 aggregate ID만 값으로 저장한다.
- 다른 서비스의 표시용 데이터는 read model에 복제하고 원본 서비스 이벤트로 갱신한다.
- 각 서비스가 자신의 Flyway migration만 실행한다.
- 서비스 DB 계정에 다른 schema 쓰기 권한을 주지 않는다.
- 초기 데이터 이관은 검산 가능한 SQL/도구로 하고, 기존 migration 파일을 수정하지 않는다.

## 8. 저장소 목표 구조

전환 중에는 기존 domain module을 보존하고 실행부부터 나눈다.

```text
02_Backend/
  services/
    identity-service/       # Spring Boot main, HTTP/OAuth/Security adapter
    artwork-service/        # Spring Boot main, HTTP/MinIO/FastAPI adapter
    evaluation-service/     # Spring Boot main, HTTP/Redis/internal clients
    blockchain-service/     # Spring Boot main, listener/RPC clients/workers
    studio-service/         # Spring Boot main, HTTP/AMQP/internal clients
  modules/
    identity/               # 기존 domain/application/repository
    artwork/
    evaluation/
    blockchain/
    studio/
  shared/
    common/                 # 오류 envelope, trace 등 기술 공통 코드만
  app/                      # 전환 기간의 모놀리스 실행부, 최종 제거
```

서비스별 `build.gradle`은 자기 domain module과 기술 의존성만 가진다. 예를 들어 `evaluation-service`가 `modules:artwork`, `modules:identity`, `modules:blockchain`에 의존하면 분리가 완료된 것이 아니다.

`shared/common`에 허용하는 것:

- `ApiResponse`, 공통 오류 body
- trace ID filter와 header 상수
- 서비스 인증/JWT 검증의 기술 지원 코드
- event envelope처럼 매우 작은 기술 계약

허용하지 않는 것:

- JPA Entity와 Repository
- 서비스별 request/response DTO 전체
- 업무 enum과 상태 전이
- 공통이라는 이름의 원격 서비스 facade

### 자동 경계 검증

`verifyServiceBoundaries` Gradle task가 다음 project dependency 규칙을 검사한다.

- `services/<name>-service`는 `shared:common`과 같은 이름의 `modules/<name>`만 의존할 수 있다.
- `modules/*`는 `shared:common`만 의존할 수 있다.
- `shared:common`은 `services/*`와 `modules/*`에 의존할 수 없다.
- 전환 기간의 `app`은 기존 모듈을 조립해야 하므로 검사 대상에서 제외한다.

```powershell
.\gradlew.bat verifyServiceBoundaries
```

각 서비스의 `check` task도 이 검증을 먼저 실행한다. 다른 서비스의 코드를 사용해야 한다면 Gradle 의존성을 추가하는 대신 내부 HTTP client나 이벤트 계약을 설계한다.

## 9. 단계별 전환 순서

### 단계 0 — 경계 보호와 실행 기반

- `services/*` Boot application 골격과 공통 실행 규약을 만든다.
- 현재 외부 API route와 서비스 소유권 표를 확정한다.
- ArchUnit 또는 Gradle 규칙으로 서비스 간 직접 의존을 막는다.
- trace, health, 공통 오류, 환경 변수 naming을 통일한다.
- 기존 `app`은 그대로 동작시킨다.

완료 조건: 빈 서비스가 아니라 최소 health와 설정 검증이 독립적으로 실행되고, 기존 app 빌드가 깨지지 않는다.

### 단계 1 — Blockchain Service 추출

현재 코드 상태(2026-09-23): `app`의 `:modules:blockchain` 빌드 의존성과 로컬 listener/RPC·보상·작품 등록·멘토링 어댑터를 제거했다. 이 절 아래의 로컬 모드 설명은 전환 과정의 기록이며 현재 실행 계약이 아니다. `app`은 `BLOCKCHAIN_REMOTE_ENABLED=true`일 때만 Blockchain Service에 접속한다. `false`인 개발 환경에서는 보상 미연결·잔액 미확인·등록 상태 없음으로 응답하고 실제 체인 요청은 하지 않는다. 기존 `BLOCKCHAIN_ENABLED=true`를 `app`에 주면 기동을 중단한다. 실제 서비스의 `BLOCKCHAIN_ENABLED`는 별도 설정이다. 이전 app DB의 Blockchain Flyway 이력은 적용된 DB와의 호환을 위해 남기며, 전용 DB 이관·운영 설정 변경은 별도 작업이다.

- 가장 독립적인 `modules/blockchain`과 관련 worker/client를 먼저 옮긴다.
- Evaluation과 Identity의 직접 Java 호출을 내부 HTTP client로 바꾼다.
- Blockchain migration과 계정을 분리한다.
- 기존 요청·거래 시도를 전용 DB로 옮길 때는 [Blockchain DB 이관 절차](../database/blockchain-db-cutover.md)에 따라 쓰기 중지, 빈 Target 확인, 원본 ID·참조 보존, CSV 대조를 수행한다. 실제 DB 이관은 코드 병합과 별개 작업이다.
- 기존 request ID와 canonical payload 멱등 계약을 유지한다.
- `JdbcMyWalletQuery`의 Blockchain 테이블 직접 조회를 내부 조회/확정 이벤트 기반으로 전환한다. 보상 해시와 상태가 DB 분리 후에도 유지되는지 검산한다.
- 원격 모드에서는 가입 보상 상태를 기존 request 조회로, 표시 페이지의 투표·게임 보상 해시를 `POST /internal/v1/requests/confirmed-tx-hashes:batch-get`로 읽는다. 나머지 토큰 내역의 교차 DB 조회는 Identity 전환 단계에서 계속 제거한다.
- Studio 생성 소각 영수증 검증은 `StudioBurnVerifier` 경계로 분리한다. 원격 모드는 Blockchain Service의 영수증 API로만 검증하고, 로컬 모드는 기존 RPC·이벤트 검증을 유지한다. 이는 Studio 업무 서비스의 직접 Blockchain 의존을 한 곳 줄인 것이며 `app`의 Blockchain 모듈 의존성 제거 완료를 뜻하지 않는다.
- Mentoring의 예치·거절 영수증 검증도 `MentoringReceiptVerifier`로 분리한다. 원격 모드는 Blockchain Service 내부 영수증 API를 사용하고, 로컬 모드는 기존 RPC·이벤트 검증을 유지한다. 답변 후 지급·만료 반환과 재시도는 이번 경계에 포함하지 않는다.
- Mentoring 답변 후 지급 전달은 `MentoringReleaseDispatcher` 경계로 분리한다. 원격 모드는 커밋 후 이벤트와 재검사 경로를 사용하고, 로컬 모드는 listener 호출과 실패 시 reaper 재시도를 유지한다. 만료 반환은 이미 로컬 reaper/원격 reconciler로 갈려 있지만 최종 DB 경계 검증이 남았다.
- 후속으로 로컬 Mentoring 지급도 답변 DB 커밋 뒤 이벤트에서 listener를 호출하도록 바꾼다. 영수증 해시는 별도 트랜잭션에 기록하고 실패한 답변은 기존 reaper가 다시 찾는다. 따라서 로컬 모드에서도 답변 직후 응답에는 지급 해시가 없을 수 있다.
- 로컬 reaper의 만료 반환·미지급 답변 재시도는 후보 조회와 짧은 상태 확인 후 DB 트랜잭션 밖에서 listener를 호출하고, 지급/반환 해시를 각자 별도 트랜잭션으로 기록한다. 호출 timeout 뒤 제출 여부가 불명확하거나 여러 인스턴스가 같은 후보를 집는 경우에는 온체인 중복 거절에 의존하며, 정확히 한 번 제출·해시 복구가 보장되는 것은 아니다. 독립 DB 전환 시 Blockchain Service의 멱등 요청/상태 조회를 정본으로 사용해야 한다.
- Blockchain 원격 클라이언트는 명령·조회·영수증 API의 연결 실패 및 필수 응답 누락을 503으로 취급한다. 멱등 명령의 409는 기존 충돌로, 400은 요청 검증 오류로 전달하고, 존재하지 않는 요청·작품 등록의 404만 조회 결과 없음으로 해석한다. 원격 명령 timeout은 이미 Blockchain Service에 저장됐을 수 있으므로 새로운 업무 ID나 다른 payload로 자동 재요청하지 않는다.
- 작품 등록 원격 요청은 `app` 소유 `WorkRegistrationRequest` 스냅샷으로 전송한다. 로컬 등록 경로에서만 Blockchain module의 `WorkRegistrationCommand`로 변환하며, 원격 HTTP 클라이언트는 해당 module의 명령 타입에 의존하지 않는다. 다만 로컬 호환 경로와 다른 연동 때문에 `app`의 Blockchain module 의존성은 아직 남아 있다.
- 작품 등록 후보 판정과 요청 스냅샷 준비는 Blockchain module을 모르는 `WorkRegistrationRequestTransaction`이 맡는다. 로컬 등록에서만 `LocalWorkRegistrationRequestService`가 같은 DB 트랜잭션으로 후보 잠금과 Blockchain 요청 저장을 묶고, 원격 등록은 스냅샷 준비 트랜잭션이 끝난 뒤 HTTP를 호출한다.
- `GET /api/works/{workId}/provenance`의 등록 상태 조회는 `WorkRegistrationStatusReader`로 분리한다. 원격 모드에서는 Blockchain Service 내부 HTTP 조회만 사용하고, 로컬 모드에서만 기존 Blockchain module 상태 서비스를 주입한다. 응답 계약은 유지한다.
- 원격 작품 등록 재검사는 `RemoteWorkRegistrationCandidateRepository`에서 Artwork 테이블만 조회한다. `blockchain_requests`를 JOIN하는 누락 요청·확정 projection 재검사는 로컬 Blockchain 모드의 `WorkRegistrationReconciliationRepository`에만 남긴다. 이는 원격 worker의 교차 DB SQL 의존 제거이며, 앱 전체의 JPA entity/repository 스캔과 기존 Flyway migration을 분리한 것은 아니다.
- Blockchain module의 로컬 요청·제출·영수증 트랜잭션 빈은 `BLOCKCHAIN_ENABLED=true`에서만 생성한다. 작품 등록 상태 조회는 보상 제출을 끈 기존 모놀리스에서도 필요하므로 원격 모드가 아닐 때 유지한다. `app`의 로컬 작품 확정 projection도 로컬 Blockchain 모드에서만 생성한다. Identity 지갑 연결의 가입 보상은 (MSA 1단계부터) `identity.wallet-linked.v1` outbox 하나로만 간다. (이 문단은 전환 과정의 기록이다. 2026-09-23 기준 `app`의 Blockchain module Gradle 의존성은 제거됐고 — 실행 jar 에도 없다 — 기존 Flyway migration 은 적용된 DB 호환을 위해 남긴다. MSA 1단계 마일스톤에서 확인)

완료 조건: 기존 app에서 Blockchain module 의존성을 제거해도 보상 요청이 동작한다.

### 단계 2 — Identity Service 추출

- OAuth, Cookie/JWT, refresh Redis와 사용자 API를 이동한다.
- 비대칭 JWT 검증 또는 JWK 배포를 적용한다.
- 사용자 공개 프로필·지갑 연결 이벤트를 발행한다.
- 토큰 내역의 교차 DB UNION을 소유 서비스별 계약과 읽기 모델로 전환한다. Admin의 제재 기록에서 Identity 계정 상태를 변경하는 command와 관리자 API 위치를 확정한다.
- 지갑 연결 후 가입 보상은 `identity.wallet-linked.v1` 소비 또는 명시적 command로 전환한다.

완료 조건: 다른 서비스가 Identity Repository를 import하거나 `users`를 JOIN하지 않는다.

### 단계 3 — Artwork Service 추출

- 작품·Tag·MinIO·AI 분석 Worker와 migration을 이동한다. 작품 등록 확정 수신 코드는 `modules/artwork`로 옮겼지만, 수신부 실행과 inbox migration은 아직 `app`에 남아 있다.
- creator 공개 프로필 read model을 도입해 `users` JOIN을 제거한다.
- 작품 상태 이벤트와 내부 summary/generated-artwork API를 제공한다.
- 관리자 화풍 활성화는 Artwork 소유 쓰기로 옮기고 Studio 출품의 제목 입력 계약을 보존한다.

완료 조건: 작품 업로드부터 AI 분석·공개까지 독립 서비스에서 끝나고 다른 schema를 쓰지 않는다.

### 단계 4 — Evaluation Service 추출

- Artwork 이벤트를 소비하는 후보 read model을 먼저 구성하고 기존 DB 결과와 대조한다.
- 후보 조회·창작자 랭킹의 교차 JOIN을 read model 기반 쿼리로 바꾼다.
- Controller, Redis, Vote/Rating migration을 이동한다.
- 보상은 Blockchain Service 내부 API로 요청한다.
- 제재로 차단된 사용자의 보상은 원격 판정/읽기 모델에서도 기존과 같게 보류하고, 판정 지연·장애 시 지급 정책을 명시한다.

완료 조건: 투표와 Rating transaction이 Evaluation DB 안에서만 끝나며 Artwork 장애가 이미 발급된 pair의 투표 저장을 막지 않는다.

### 단계 5 — Studio Service 추출

- 모델·Job·AMQP·reaper를 이동한다.
- 생성물 등록을 Artwork 내부 API로 바꾸고 idempotency/retry 상태를 추가한다.
- Wallet/잔액 조회를 Blockchain 내부 API로 바꾼다.

완료 조건: Studio가 Artwork, Identity, Blockchain Java module과 테이블을 직접 사용하지 않는다.

### 단계 6 — 모놀리스 제거와 운영 전환

- `app`의 route가 모두 새 서비스로 이동했는지 확인한다.
- 관리자 목록·대시보드의 교차 SQL을 제거하고 합의된 관리자 API route와 제재 상태 전파를 검증한다.
- Gateway route를 서비스별로 전환하고 rollback route를 준비한다.
- 기존 공용 DB 계정과 교차 schema 권한을 제거한다.
- `app`과 중복된 configuration/adapter/migration을 제거한다.

## 10. 이 브랜치의 범위와 MR 완료 기준

이 브랜치의 최종 목표는 Spring Boot 코드를 실제로 서비스별 독립 실행 구조로 전환하는 것이다. 2026-09-21에 만든 실행 골격만으로는 MSA 전환이 아니다. 기능 코드, 소유 DB와 migration, 서비스 간 통신, 인증 및 외부 API 호환성을 전환하고 검증해야 MR을 완료로 표시한다.

Infra 담당자는 컨테이너 배포·프록시·Jenkins·운영 비밀값을 적용한다. Backend는 Infra에 서비스별 이미지, 내부 포트, 필수 환경 변수, health 경로와 Gateway route 계약을 전달한다. 이 브랜치에서 실제 배포 성공을 주장하지 않는다.

2026-09-23 기준 새로 구현된 Mentoring, Coach, Token, Admin, 내 정보, Game, Report API도 서비스 소유권과 Gateway route에 반영해야 한다. 기존 다섯 서비스의 소유권 표만으로는 모든 `app` API를 이관할 수 없다. 소유권이 정해지지 않은 API를 임의로 한 서비스에 묶지 않고 전환 전에 확정한다.

### 2026-09-21에 완료된 기반

- 다섯 서비스의 독립 Boot application과 `bootJar` 구성을 추가했다.
- 공통 Trace ID·오류 응답·health·graceful shutdown 규약을 적용했다.
- Gradle project dependency 경계 검증을 추가했다.
- 서비스별 이미지를 만드는 `Dockerfile.service`와 로컬 MSA Compose를 추가했다.
- Nginx Gateway의 외부 API route와 `/internal/**` 차단 규칙을 추가했다.
- Blockchain Service 내부 HTTP 계약을 문서화했다.

이 기반만으로는 업무 Controller가 새 서비스에서 동작하지 않는다. 2026-09-23부터 Blockchain Service의 도메인 모듈 및 전용 migration을 연결하는 첫 코드 단위를 시작했다. 기존 모놀리스의 Blockchain 호출과 데이터는 아직 분리되지 않았으므로 두 실행 파일을 같은 운영 DB에 동시에 연결하거나 둘 다 worker를 켜면 안 된다.

로컬 Gateway는 업무 Controller 이관 전까지 `host.docker.internal:18080`에서 실행 중인 기존 `app`으로 모든 외부 업무 API를 전달한다. `compose.msa.yml`의 다섯 서비스는 실행 골격으로 함께 뜨지만, Gateway가 아직 해당 서비스로 업무 요청을 보내지는 않는다. 따라서 app을 호스트의 18080 포트에서 별도로 실행해야 하며, 실행하지 않으면 Gateway의 업무 API는 502가 된다. `/internal/**`와 `/internal;...`은 폴백 대상에서 제외한다. 서비스의 Controller·인증·소유 DB 이관이 끝날 때 해당 upstream을 하나씩 실제 서비스 주소로 바꾸고, 마지막에 app 폴백을 제거한다. 첫 교체는 Identity다. `identity_service` upstream은 `identity-service:8081`을 가리키고 인증·`/api/users/me`·지갑 연결(PATCH)만 받는다. 경로 목록은 [Identity 전환 설계](identity/msa-identity-service.md) §7을 따른다. 이 설정은 로컬 전환 검증용이며 운영 배포 설정을 대신하지 않는다.

작품 등록 확정 알림도 Gateway를 통과하지 않는다. 로컬 Compose의 Blockchain Service는 `ARTWORK_SERVICE_BASE_URL`을 기본적으로 `http://host.docker.internal:18080`으로 받아 기존 app의 내부 수신부를 직접 호출한다. 실제 체인 연동을 검증할 때만 app의 `WORK_CONFIRMATION_RECEIVER_ENABLED=true`, Blockchain Service의 `WORK_CONFIRMATION_RELAY_ENABLED=true`를 켜고 양쪽에 같은 `AICC_SERVICE_INTERNAL_KEY`를 넣는다. 두 플래그는 기본값이 false다. 이후 Artwork Service로 수신부와 inbox DB를 옮기면 `ARTWORK_SERVICE_BASE_URL`을 `http://artwork-service:8082`로 변경한다. app과 새 Artwork Service에서 수신부를 동시에 켜지 않는다.

## 11. 주요 위험과 대응

| 위험 | 대응 |
| --- | --- |
| 네트워크 호출 증가로 응답 지연·연쇄 장애 | batch API, local read model, 짧은 timeout, 장애 격리 |
| DB 분리 뒤 JOIN 불가 | 이벤트 기반 read model과 명시적 내부 batch API |
| JWT secret 확산 | Identity private key + 서비스 public key/JWK |
| 이벤트 유실·중복 | transactional outbox + event ID 멱등 소비 |
| 생성 성공 후 Artwork 등록 실패 | Studio 중간 상태 + 같은 idempotency key 재시도 |
| 보상 요청 timeout 뒤 중복 지급 | 기존 requestId/canonical payload 계약 유지, 상태 조회 후 판단 |
| 제재 전파 지연 중 보상 지급 | 판정 소유자·최신성 요구·장애 시 지급 보류 여부를 먼저 정하고 Evaluation에서 검증 |
| 비동기 멘토링 지급을 완료 수입으로 표시 | 답변 상태와 체인 지급 확정을 분리해 거래 내역 읽기 모델에 반영 |
| 관리자 기능의 교차 DB 조회·쓰기 | 소유 서비스별 집계/command로 나누고 서비스 간 FK와 공용 transaction 제거 |
| migration 순서 충돌 | 서비스별 Flyway history와 baseline/이관 검산 절차 |
| 전환 중 API 계약 변화 | Gateway의 외부 경로 유지, 기존 API 명세를 contract 기준으로 사용 |
| `shared`가 새 모놀리스가 됨 | 기술 공통 코드만 허용하고 업무 DTO/Entity 공유 금지 |

## 12. 설계 검토 체크리스트

새 기능 또는 코드 이동 시 아래 질문에 모두 답한다.

- 이 데이터의 유일한 쓰기 소유 서비스는 어디인가?
- 다른 서비스 테이블을 JOIN하거나 Repository를 import하고 있지 않은가?
- 동기 호출이 정말 현재 응답에 필요한가, 이벤트로 늦춰도 되는가?
- 쓰기 HTTP는 멱등 키와 상태 조회 방법이 있는가?
- 외부 호출을 DB transaction 안에서 기다리지 않는가?
- 이벤트 재전달과 순서 역전을 처리할 수 있는가?
- 서비스 장애 시 사용자에게 어떤 오류가 보이고 재시도해도 안전한가?
- 기존 `/api/**` 계약과 Cookie/CSRF 동작이 유지되는가?
- trace ID로 Gateway부터 외부 연동까지 한 요청을 추적할 수 있는가?
- 이전 배포로 되돌릴 수 있는 route와 데이터 호환성이 있는가?

## 13. 관련 문서

- [Spring Boot 애플리케이션 구조](../api-design.md)
- [외부 서비스 연동 설계](../integration-design.md)
- [Identity](identity/README.md)
- [Artwork](artwork/README.md)
- [Evaluation](evaluation/README.md)
- [Blockchain 보상 연동](blockchain-reward-design.md)
- [Blockchain Service 내부 API 계약](blockchain-internal-api.md)
- [Studio 이미지 생성](studio-image-generation.md)
- [전체 API 명세](../api-specification.md)
