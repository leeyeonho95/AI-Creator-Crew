# MSA 서비스 Infra 인계

상위 설계 §10: "Backend는 Infra에 서비스별 이미지, 내부 포트, 필수 환경 변수, health 경로와 Gateway route 계약을 전달한다."
이 문서가 그 계약이다. 로컬 compose(`infra/compose.msa.yml`, `infra/nginx/msa.conf`)로 검증한 구성을 운영 용어로 옮겼다.
실제 배포·운영 비밀값·Jenkins 는 Infra 몫이고, 이 브랜치는 배포 성공을 주장하지 않는다.

> **app(모놀리스)은 화면 조립만 맡는다(6단계 정책 1).** 관리자 회원·대시보드·화풍 지표, 내 정보의 프로필·설정·토큰 내역, 공개 프로필,
> 작품 리포트를 각 주인 서비스의 조각 API 로 모아 답한다(결정 #37). 멘토링은 mentoring-service 로 뺐다(결정 #39). MSA 스택의 app 은
> 전용 계정 `aicc_app` 으로 뜨고 자기 표 두 개(`user_profiles`·`identity_event_inbox`)만 읽고 쓴다(결정 #42).
>
> **운영 배포 구성은 `06_Infra` 에 있다**(`STACK_MODE=msa`, `06_Infra/README.md` 「MSA 전환(6단계)」). 이 문서는 서비스 계약이고,
> 운영 비밀값 입력·실데이터 이관·EC2 배포는 **실행하지 않았다**.

## 1. 이미지

한 Dockerfile(`02_Backend/Dockerfile.service`)로 여섯 서비스를 만든다. migration 은 `Dockerfile.migrator`(`tools/db-migrator`) 이미지 하나로
app DB 와 Blockchain DB 를 모두 올린다. 테스트는 이미지 빌드에서 돌지 않는다(CI 별도 단계).

```bash
docker build -f Dockerfile.service --build-arg SERVICE_NAME=identity-service --build-arg SERVICE_PORT=8081 -t aicc/identity-service:<tag> .
docker build -f Dockerfile.migrator -t aicc/db-migrator:<tag> .
```

| 서비스 | `SERVICE_NAME` | 내부 포트 | 주인 schema / DB | 런타임 계정 |
|---|---|---|---|---|
| Identity | `identity-service` | 8081 | `identity` (공용 DB) | `aicc_identity` |
| Artwork | `artwork-service` | 8082 | `artwork` | `aicc_artwork` |
| Evaluation | `evaluation-service` | 8083 | `evaluation` | `aicc_evaluation` |
| Blockchain | `blockchain-service` | 8084 | 전용 DB(V1~V5) | `aicc_blockchain_runtime` |
| Studio | `studio-service` | 8085 | `studio` | `aicc_studio` |
| Mentoring | `mentoring-service` | 8086 | `mentoring`(V53·V54) | `aicc_mentoring` |
| app(조립) | 기존 `02_Backend/Dockerfile` | 8080 | `public.user_profiles`·`identity_event_inbox` | `aicc_app` |

- **호스트 포트:** `06_Infra` 의 MSA 스택은 서비스 포트를 호스트에 열지 않는다. Gateway 가 backend 가 쓰던 호스트 포트(prod
  `127.0.0.1:8080`, dev `127.0.0.1:8081`)를 이어받아 호스트 nginx 설정을 바꾸지 않는다.
- **health:** 모든 서비스가 `GET /actuator/health`(내부 포트)를 연다. 이미지에 `HEALTHCHECK` 가 들어 있다(시작 유예 40초).
  - **Gateway `/actuator/health`** 는 nginx 가 고정 200 을 준다. **Gateway(nginx) 프로세스가 살아 있다는 뜻뿐**이고 뒤 서비스·DB 는 보지 않는다(compose healthcheck 용).
  - **Gateway `/actuator/health/ready/{identity,artwork,evaluation,studio,mentoring,legacy-app}`** 는 그 서비스의 `/actuator/health/readiness` 를 전달한다.
    readiness 그룹은 **애플리케이션 준비 상태(`readinessState`)와 DB 연결(`db`)** 을 본다(각 `application.yml` 의 `management.endpoint.health.group.readiness`).
    200 `{"status":"UP"}` 은 준비됨, 서비스가 준 503(예: DB 끊김)은 그대로, 연결이 안 되거나 3초 안에 답이 없으면 Gateway 가 503 `{"status":"DOWN"}` 을 준다.
    Redis·RabbitMQ·MinIO·Blockchain Service 같은 다른 의존성은 **보지 않는다** — 그 장애는 각 기능이 503 으로 알린다. 상세(`show-details`)는 싣지 않는다.
  - 한 번에 확인: `scripts/msa-verify/gateway_ready.sh [gateway 주소]` (하나라도 준비 안 되면 종료 코드 1). blockchain-service 는 Gateway 뒤에 없어 내부 포트로 직접 본다.
    운영에서는 `06_Infra/scripts/health-check.sh` 가 같은 것을 본다.

## 2. DB 와 migration

- **migration 은 배포 전 별도 단계다(결정 #42).** 런타임 DDL 은 없다 — app 과 blockchain-service 는 `FLYWAY_ENABLED=false`, 다른
  서비스는 Flyway 를 싣지 않고 `ddl-auto: validate`(app 은 `none`)다. 순서:
  1. `db-migrator`(`MIGRATION_TARGET=app`, 소유자 계정 `DB_OWNER_*`) — app DB V1~V54(identity·artwork·evaluation·studio·mentoring schema 포함)
  2. 계정 스크립트(소유자 계정) — `scripts/{identity,artwork,evaluation,studio,mentoring,app}-db-account.psql`
  3. `db-migrator`(`MIGRATION_TARGET=blockchain`, `BLOCKCHAIN_DB_OWNER_*`) — Blockchain DB V1~V5
  4. `scripts/blockchain-db-account.psql` — `aicc_blockchain_runtime`
  5. 서비스 교체: blockchain → identity → artwork → evaluation → studio → mentoring → backend(app) → gateway 재생성

  `06_Infra/scripts/deploy.sh` 가 이 순서로 돌리고, migration 이 하나라도 실패하면 서비스를 바꾸지 않는다. 로컬은 `infra/compose.msa.yml`
  의 `app-migrator`·`db-accounts`·`blockchain-migrator`·`blockchain-db-account` 가 같은 일을 한다.
- **계정 스크립트:** 비밀번호는 psql 변수로 넘긴다. 여러 번 실행해도 같다.
  ```bash
  psql 'service=aicc_app_owner' -v identity_password="$IDENTITY_DB_PASSWORD" -f scripts/identity-db-account.psql
  psql 'service=aicc_app_owner' -v app_password="$APP_RUNTIME_DB_PASSWORD" -f scripts/app-db-account.psql
  psql "$BLOCKCHAIN_OWNER_URL" -v blockchain_runtime_password="$BLOCKCHAIN_RUNTIME_DB_PASSWORD" -f scripts/blockchain-db-account.psql
  ```
  psql `-v` 값도 실행 중에는 프로세스 목록에 보인다. 공유 호스트에서는 만든 뒤 `ALTER ROLE` 로 한 번 더 바꾼다.
- **소유자 계정의 교차 schema 권한은 아직 거두지 않았다.** 서비스는 이미 자기 계정으로만 뜨지만, schema 소유자는 여전히 migration 계정
  하나다. 안정화 뒤 schema 소유권을 서비스별로 옮기고(`ALTER SCHEMA ... OWNER TO`) 공용 계정의 USAGE 를 거둔다(운영 작업, 미실행).
- **데이터 이관:** Blockchain 표 이관(`scripts/blockchain-export.psql` → `blockchain-import.psql`)과 읽기 모델 대조(`scripts/*-check.sql`)는
  로컬에서만 검증했다. 실데이터 적용은 Infra·운영 승인 뒤 한다. public 의 옛 blockchain 표는 이관 확인 뒤 지운다(미실행).

## 3. 환경 변수

공통(모든 Spring 서비스):

| 변수 | 비고 |
|---|---|
| `DB_HOST`·`DB_PORT`·`DB_NAME` | 공용 Postgres(blockchain 제외) |
| `<서비스>_DB_USERNAME`·`_PASSWORD` | 필수(2절). blockchain 은 `BLOCKCHAIN_DB_URL`·`_USERNAME`(`aicc_blockchain_runtime`)·`_PASSWORD`, app 은 `DB_USERNAME=aicc_app` |
| `FLYWAY_ENABLED` | app·blockchain-service 는 `false`(migration 은 2절 단계). 기본값 true 는 모놀리스용 |
| `AICC_SERVICE_INTERNAL_KEY` | 서비스 사이 내부 API 키. **모든 서비스와 app 이 같은 값**. 비면 내부 API 가 모두 거절된다 |
| `JWT_SECRET_BASE64` | 전환기 HS256 검증 키. app·identity-service 와 같은 값 |
| `JWT_ACCESS_*` | ES256 전환 시 공개키(`JWT_ACCESS_PUBLIC_KEY`, `KEY_ID`, 이전 키). 발급 쪽(identity-service)만 `JWT_ACCESS_PRIVATE_KEY` |
| `CSRF_COOKIE_SECURE` | 운영 기본 true(HTTPS) |
| `MINIO_PUBLIC_ENDPOINT`·`MINIO_ACCESS_KEY`·`MINIO_SECRET_KEY`·`MINIO_BUCKET` | 브라우저가 여는 주소를 서명한다. artwork-service 는 `MINIO_INTERNAL_ENDPOINT` 도 |
| `SCHEDULING_POOL_SIZE` | artwork·evaluation·studio 와 app 이 읽는다(기본 4) |

서비스별 주소·스위치:

| 서비스 | 필수 주소 | 한 프로세스에서만 켜는 스위치(기본값) |
|---|---|---|
| identity-service | `BLOCKCHAIN_SERVICE_BASE_URL`, `IDENTITY_PROFILE_CONSUMER_BASE_URL`(app), `IDENTITY_PROFILE_ARTWORK_CONSUMER_BASE_URL`, `IDENTITY_PROFILE_EVALUATION_CONSUMER_BASE_URL`, `REDIS_*`, 소셜 로그인 `GOOGLE_*`·`KAKAO_*`·`SSAFY_*` | `IDENTITY_OUTBOX_RELAY_ENABLED`, `IDENTITY_PROFILE_RELAY_ENABLED`, `SIGNUP_REWARD_WATCH_ENABLED`(모두 이 서비스에서 켠다). 프로필 이벤트 수신처에 `IDENTITY_PROFILE_MENTORING_CONSUMER_BASE_URL` 추가 |
| artwork-service | `EVALUATION_SERVICE_BASE_URL`, `BLOCKCHAIN_SERVICE_BASE_URL`(프롬프트 구매 확인·등록 상태), `ARTWORK_EVENT_CONSUMER_BASE_URL`(evaluation-service), `ML_BASE_URL`·`ML_INTERNAL_KEY`, `REDIS_*` | `AI_ANALYSIS_WORKER_ENABLED`, `AI_VOCABULARY_SYNC_ENABLED`, `ARTWORK_OUTBOX_RELAY_ENABLED`(true), `WORK_REGISTRATION_ENABLED`, `WORK_CONFIRMATION_RECEIVER_ENABLED`(작품 등록 요청·재확인·확정 수신, 결정 #36) |
| evaluation-service | `ARTWORK_SERVICE_BASE_URL`, `BLOCKCHAIN_SERVICE_BASE_URL`, `IDENTITY_SERVICE_BASE_URL`(제재·보상 자격 판정), `REDIS_*` | `REWARD_DISPATCH_ENABLED`(true) |
| studio-service | `ARTWORK_SERVICE_BASE_URL`, `IDENTITY_SERVICE_BASE_URL`, `BLOCKCHAIN_SERVICE_BASE_URL`, `RABBITMQ_*`, `GPU_JOB_QUEUE`·`GPU_RESULT_QUEUE`(환경마다 다름) | `STUDIO_RESULT_LISTENER_ENABLED`, `STUDIO_REAPER_ENABLED`, `STUDIO_RESULT_RETRY_ENABLED`(모두 true) |
| blockchain-service | `CHAIN_RPC_URL`, `CHAIN_LISTENER_BASE_URL`, `CONTRACT_*`, `INTERNAL_KEY`, `ARTWORK_SERVICE_BASE_URL`(작품 등록 확정 수신처 — artwork-service, 결정 #36) | `CHAIN_RECEIPT_POLL_ENABLED`, `WORK_REGISTRATION_ENABLED`, `WORK_CONFIRMATION_RELAY_ENABLED`, `MENTORING_RELEASE_ENABLED`, `MENTORING_REFUND_ENABLED` |
| mentoring-service | `ARTWORK_SERVICE_BASE_URL`, `EVALUATION_SERVICE_BASE_URL`(멘토 후보·상세), `IDENTITY_SERVICE_BASE_URL`, `BLOCKCHAIN_SERVICE_BASE_URL`, `MINIO_*`(첨부 이미지 서명) | `MENTORING_RELEASE_ENABLED`, `MENTORING_REFUND_ENABLED`(지급·반환 재확인) |

**MSA 스택의 app 은 worker 를 모두 끄고 조립만 한다**(켜 두면 같은 일을 두 곳에서 한다). 정본은 `06_Infra/docker-compose.msa.yml` 의 `backend`:

```
DB_USERNAME=aicc_app FLYWAY_ENABLED=false SPRING_JPA_HIBERNATE_DDL_AUTO=none
BLOCKCHAIN_ENABLED=false ARTWORK_INTERNAL_API_ENABLED=false ARTWORK_OUTBOX_RELAY_ENABLED=false
AI_ANALYSIS_WORKER_ENABLED=false AI_VOCABULARY_SYNC_ENABLED=false REWARD_DISPATCH_ENABLED=false
STUDIO_RESULT_LISTENER_ENABLED=false STUDIO_REAPER_ENABLED=false STUDIO_RESULT_RETRY_ENABLED=false
WORK_REGISTRATION_ENABLED=false WORK_CONFIRMATION_RECEIVER_ENABLED=false
MENTORING_RELEASE_ENABLED=false MENTORING_REFUND_ENABLED=false
IDENTITY_OUTBOX_RELAY_ENABLED=false IDENTITY_PROFILE_RELAY_ENABLED=false SIGNUP_REWARD_WATCH_ENABLED=false
BACKFILL_ACCRUED_ENABLED=false BACKFILL_SESSION_ENABLED=false
```

조립·원격 호출 스위치:

```
COMPOSITION_REMOTE_ENABLED=true              # 토큰 내역·관리자·프로필·리포트 조각을 각 서비스 내부 API 로(결정 #37)
IDENTITY_REMOTE_ENABLED=true                 # 사용자 조회를 Identity 내부 API 로
IDENTITY_SANCTIONS_REMOTE_ENABLED=true       # 관리자 제재를 identity-service 로(결정 #35)
IDENTITY_PREFERENCES_REMOTE_ENABLED=true     # 내 설정·사진·닉네임을 identity-service 로(결정 #32)
IDENTITY_EVENTS_LOCAL_READ_MODELS_ENABLED=false  # Identity 이벤트는 자기 user_profiles 에만 쓴다
BLOCKCHAIN_REMOTE_ENABLED=true
IDENTITY_SERVICE_BASE_URL ARTWORK_SERVICE_BASE_URL EVALUATION_SERVICE_BASE_URL
STUDIO_SERVICE_BASE_URL MENTORING_SERVICE_BASE_URL BLOCKCHAIN_SERVICE_BASE_URL
```

**정지 즉시 반영(결정 #38):** 인증이 필요한 요청마다 서비스가 Identity 에 사용자 상태를 묻는다. Identity 를 확인할 수 없으면 503 이다 —
Identity 가 멈추면 로그인이 필요한 모든 경로가 503 이 된다. 공개 경로는 영향이 없다.

## 4. Gateway route

정본은 `infra/nginx/msa.conf` 다(템플릿 — 컨테이너가 뜰 때 `LEGACY_APP_UPSTREAM` 을 채운다). `06_Infra` 의 `deploy.sh` 가 이 파일을 Gateway 에
그대로 올린다. 호스트 nginx(`06_Infra/nginx/conf.d/app.conf`)는 `/api/auth/local/`·`/internal/` 을 막는 것 말고는 바꾸지 않는다. 순서가 중요하다(정확 일치·정규식이 접두사보다 먼저).

| 경로 | 보낼 곳 |
|---|---|
| `/internal`, `/internal/**`, `/internal;…` | **막는다(404)**. 서비스 사이 호출은 Gateway 를 거치지 않는다 |
| `/api/auth/**`(local 프로필 전용 `/api/auth/local/**` 포함), `/api/users/me`, `PATCH /api/users/me/wallet` | identity-service |
| `/api/works/{id}/rating` | evaluation-service |
| `/api/users/me/works/{id}/report` | app |
| `/api/works`, `/api/works/**`(프롬프트 구매 보고·출처 포함, 결정 #36), `/api/styles`, `/api/tags/**`, `/api/admin/ai/**`, `/api/admin/works`, `/api/admin/works/**`(검수, 결정 #34), `/api/users/me/works`, `/api/users/me/works/**` | artwork-service |
| `/api/studio/classify`(본문 상한 16MB), `/api/studio/works/{id}/classification`, `/api/studio/works/{id}/submit` | artwork-service |
| `/api/studio/**`, `/api/coach/**`, `/api/tokens/balance` | studio-service |
| `/api/mentors`, `/api/mentors/**`, `/api/mentorings`, `/api/mentorings/**`, `/api/admin/mentorings/**`(지급·반환 실패 재처리, 결정 #40) | mentoring-service |
| `/api/play/**`, `/api/rankings/**`, `/api/seasons`, `/api/seasons/**`, `/api/game/**`, `/api/admin/rewards`, `/api/admin/rewards/**`(보상 운영 재처리, 결정 #33) | evaluation-service |
| `/actuator/health/ready/<서비스>` | 그 서비스의 readiness(3절 health) |
| 그 밖(`/api/users/*` 공개 프로필, `/api/users/me/{profile,settings,wallet,profile-image}`, `/api/me/**`, `/api/admin/{users,dashboard,styles}`, `/api/system/status`) | app(조립) |

**app 에 남은 경로는 모두 조립이다.** 관리자 조회(`/api/admin/users`·`dashboard`·`styles`), 토큰 내역(`GET /api/users/me/wallet`),
내 프로필·공개 프로필, 작품 리포트를 각 서비스 조각 API 로 모은다(결정 #37). app 은 다른 서비스 표를 SQL 로 읽지 않는다 — 전용 계정이
그 표를 볼 수 없다. 조각 하나가 빠지면 그 칸은 0 이 아니라 `null` 이고 응답의 `unavailable` 에 조각 이름이 실린다(6단계 정책 6).

- `/api/auth/local/**` 와 업무 `/dev/**` 는 local 프로필에서만 열린다. app 은 다른 프로필에서 404 다(`LocalOnlyRoutesTests`).
  개발 로그인은 identity 모듈에 있어 MSA 스택에서는 identity-service 가 답한다 — app 의 전용 계정은 `identity` schema 를 볼 수 없다.
  identity-service 는 local 이 아니면 컨트롤러가 없고 보안 설정도 이 경로를 거절한다(테스트는 없고 코드로만 확인). 호스트 nginx 도 막는다.
- `/api/me/**` 별칭은 프론트가 `/api/users/me/*` 로 옮긴 뒤(`ebc7040`)에도 옛 프론트 배포를 위해 남겼다. 새 프론트가 운영에 나간 뒤
  `MyProfileAliasController` 파일 하나를 지우면 된다.

- CORS 는 서비스가 하지 않는다(Gateway 가 맡는다고 설계했다). 운영 nginx 에 단일 Origin CORS 를 둔다.
- **되돌리기는 첫 전환과 일반 배포가 다르다**(정본: `06_Infra/README.md` 「MSA 전환」의 복구 기준 표).
  - 첫 전환(`deploy.sh --cutover`)은 이미지 롤백을 하지 않는다. MSA 이전 backend(V27 까지 앎, `ddl-auto: validate`)는 schema 로
    옮긴 표를 찾지 못해 뜨지 않는다(로컬 리허설에서 `Schema validation: missing table` 로 확인).
  - 확정 전에 실패하면 전진 수정하거나 `msa-cutover.sh restore --yes` 로 freeze 때 백업을 복원한다. 확정 뒤에는 전진 수정만 한다.
  - 확정 뒤 일반 배포는 Jenkins 가 직전 태그로 되돌린다. migration 은 확장만 한다.
  - 경로 대조는 `scripts/msa-verify/route_check.py`.

## 5. 서비스 사이 내부 API (Gateway 밖)

| 부르는 쪽 → 받는 쪽 | 경로 |
|---|---|
| artwork·evaluation·studio → identity | `GET /internal/v1/users/{id}` |
| app(관리자) → identity | `POST /internal/v1/users/{id}/sanctions`(제재, 결정 #35). `POST …/status` 는 남아 있지만 app 은 쓰지 않는다 |
| app(내 정보) → identity | `GET·PATCH /internal/v1/users/{id}/preferences`, `PUT /internal/v1/users/{id}/profile-image` |
| identity → app·artwork·evaluation·mentoring | `POST /internal/v1/identity-events` |
| 운영 점검 → identity | `GET /internal/v1/ops/signup-rewards/overdue`(가입 보상 PENDING 10분 초과·FAILED 수, 결정 #41. `06_Infra/scripts/signup-reward-check.sh`) |
| artwork → evaluation | `POST /internal/v1/artwork-events`, `GET /internal/v1/evaluation/artworks/{id}/rating`, `…/rank-eligible`, `POST …/standings:batch-get` |
| artwork → blockchain | `GET /internal/v1/prompt-unlocks/{artworkId}/access`, `GET /internal/v1/work-registrations/{artworkId}` |
| evaluation → artwork | `GET /internal/v1/artworks/styles` |
| evaluation → identity | `GET /internal/v1/users/{id}/reward-eligibility` |
| studio → artwork | `POST /internal/v1/artworks/generated`, `POST /internal/v1/artworks/summaries:batch-get` |
| evaluation·studio·identity·app → blockchain | `/internal/v1/rewards/**`, `/internal/v1/wallets/{w}/token-balance`, `/internal/v1/receipts/{tx}/studio-burn` 등 |
| blockchain → artwork | `POST /internal/v1/artworks/registrations/confirmed` |
| mentoring → evaluation | `GET /internal/v1/evaluation/mentor-candidates`, `POST /internal/v1/evaluation/mentor-details:batch-get` |
| app(내 설정) → evaluation | `GET /internal/v1/users/{id}/mentor-qualification`(기록으로 얻은 멘토 자격) |
| mentoring → artwork | `POST /internal/v1/artworks/summaries:batch-get` |
| mentoring → blockchain | `POST /internal/v1/mentorings/{releases,refunds}`, `GET /internal/v1/requests/{id}`, `GET /internal/v1/receipts/{tx}/mentoring-{escrow,decline}`, `POST /internal/v1/mentorings/{releases,refunds}/{escrowRequestId}/reprocess`(체인 대조 뒤 재처리, 결정 #40) |
| app(조립) → mentoring | `GET /internal/v1/users/{id}/mentoring-profile`, `PATCH …/mentor-settings`, `GET …/mentoring-wallet-entries` |
| app(조립, 결정 #37) → evaluation·studio·artwork | 토큰 내역 조각 `GET /internal/v1/users/{id}/evaluation-wallet-entries`, `…/studio-wallet-entries`, `…/artwork-wallet-entries` |
| app(조립, 결정 #37) → identity | `GET /internal/v1/admin/users`, `GET /internal/v1/admin/users/{id}`, `GET /internal/v1/users/{id}/profile-card` |
| app(조립, 결정 #37) → artwork·evaluation(프로필·리포트) | `GET /internal/v1/users/{id}/artwork-profile`, `GET …/evaluation-profile`, `POST /internal/v1/artworks/report-works:batch-get`, `GET /internal/v1/evaluation/artworks/{id}/report` |
| app(조립, 결정 #37) → artwork | `POST /internal/v1/admin/creator-stats`, `GET …/artwork-overview`, `GET …/artwork-style-stats`, `POST /internal/v1/admin/styles/{id}/active`(화풍 켜고 끄기) |
| app(조립, 결정 #37) → evaluation·studio | `POST /internal/v1/admin/voter-stats`, `GET …/evaluation-overview`, `GET …/evaluation-style-stats`, `GET …/studio-overview` |

모든 내부 API 는 `X-Internal-Api-Key` 를 컨트롤러 메서드 안에서 확인한다(경로 변형 `/%69nternal`, `;a=b` 로 우회되지 않는다).
