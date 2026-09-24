# MSA 서비스 Infra 인계

상위 설계 §10: "Backend는 Infra에 서비스별 이미지, 내부 포트, 필수 환경 변수, health 경로와 Gateway route 계약을 전달한다."
이 문서가 그 계약이다. 로컬 compose(`infra/compose.msa.yml`, `infra/nginx/msa.conf`)로 검증한 구성을 운영 용어로 옮겼다.
실제 배포·운영 비밀값·Jenkins 는 Infra 몫이고, 이 브랜치는 배포 성공을 주장하지 않는다.

> **app(모놀리스)은 아직 없앨 수 없다.** 멘토링·리포트와, 여러 도메인을 모으는 화면(관리자 회원·대시보드·화풍 지표, 내 정보의
> 프로필·설정·토큰 내역)은 app 이 답한다. 조립하는 화면은 각 주인 서비스의 조각 API 로 모은다(결정 #37). 프롬프트 열람권·작품 출처는
> artwork-service 로 옮겼다(결정 #36). 운영 전환 중에도 app 을 함께 배포한다.

## 1. 이미지

한 Dockerfile(`02_Backend/Dockerfile.service`)로 다섯 서비스를 만든다. 테스트는 이미지 빌드에서 돌지 않는다(CI 별도 단계).

```bash
docker build -f Dockerfile.service --build-arg SERVICE_NAME=identity-service --build-arg SERVICE_PORT=8081 -t aicc/identity-service:<tag> .
```

| 서비스 | `SERVICE_NAME` | 내부 포트 | 주인 schema / DB | 기존 app 이미지 |
|---|---|---|---|---|
| Identity | `identity-service` | 8081 | `identity` (공용 DB) | `02_Backend/Dockerfile` 그대로 |
| Artwork | `artwork-service` | 8082 | `artwork` | |
| Evaluation | `evaluation-service` | 8083 | `evaluation` | |
| Blockchain | `blockchain-service` | 8084 | 전용 DB(자기 Flyway V1~V5) | |
| Studio | `studio-service` | 8085 | `studio` | |

- **호스트 포트 충돌:** `06_Infra` 의 dev 백엔드가 호스트 `127.0.0.1:8081` 을 쓴다(`docker-compose.dev.yml`). 서비스 포트는 컨테이너
  네트워크 안에서만 쓰고 호스트에 열지 않는 편이 낫다. 열어야 하면 다른 호스트 포트로 옮긴다.
- **health:** 모든 서비스가 `GET /actuator/health`(내부 포트)를 연다. 이미지에 `HEALTHCHECK` 가 들어 있다(시작 유예 40초).
  - **Gateway `/actuator/health`** 는 nginx 가 고정 200 을 준다. **Gateway(nginx) 프로세스가 살아 있다는 뜻뿐**이고 뒤 서비스·DB 는 보지 않는다(compose healthcheck 용).
  - **Gateway `/actuator/health/ready/{identity,artwork,evaluation,studio,legacy-app}`** 는 그 서비스의 `/actuator/health/readiness` 를 전달한다.
    readiness 그룹은 **애플리케이션 준비 상태(`readinessState`)와 DB 연결(`db`)** 을 본다(각 `application.yml` 의 `management.endpoint.health.group.readiness`).
    200 `{"status":"UP"}` 은 준비됨, 서비스가 준 503(예: DB 끊김)은 그대로, 연결이 안 되거나 3초 안에 답이 없으면 Gateway 가 503 `{"status":"DOWN"}` 을 준다.
    Redis·RabbitMQ·MinIO·Blockchain Service 같은 다른 의존성은 **보지 않는다** — 그 장애는 각 기능이 503 으로 알린다. 상세(`show-details`)는 싣지 않는다.
  - 한 번에 확인: `scripts/msa-verify/gateway_ready.sh [gateway 주소]` (하나라도 준비 안 되면 종료 코드 1). blockchain-service 는 Gateway 뒤에 없어 내부 포트로 직접 본다.

## 2. DB 와 migration

- **migration 정본은 아직 app 이다.** app(Flyway)이 V1~V51 을 적용하며 `identity`·`artwork`·`evaluation`·`studio` schema 와 표를 만든다.
  서비스(identity·artwork·evaluation·studio)는 Flyway 를 싣지 않고 `ddl-auto: validate` 로 검사만 한다. **배포 순서는 app 먼저**다.
  blockchain-service 만 자기 DB 에 자기 Flyway 를 돌린다.
- **전용 계정이 필수다(결정 #31).** app 의 Flyway 계정(schema 소유자)으로 아래 스크립트를 실행하고, 서비스에 `<서비스>_DB_USERNAME`·
  `<서비스>_DB_PASSWORD` 를 준다. 없으면 서비스가 기동하지 않는다.
  ```bash
  psql 'service=aicc_app_owner' -v identity_password="$IDENTITY_DB_PASSWORD" -f scripts/identity-db-account.psql
  ```
  `artwork-db-account.psql`·`evaluation-db-account.psql`·`studio-db-account.psql` 도 같은 모양이다(변수 이름만 다르다). 각 계정은 자기 schema 만 읽고 쓴다.
- **공용 계정의 교차 schema 권한은 아직 거두지 않는다.** app 이 다섯 schema 를 모두 쓴다. app 을 걷어낼 때 schema 소유권을 서비스별
  소유 계정으로 옮기고(`ALTER SCHEMA ... OWNER TO`) 공용 계정의 USAGE 를 거둔다.
- **데이터 이관:** 이 브랜치의 이관 스크립트(`scripts/*-resync.sql`, `*-check.sql`, blockchain 이관)는 로컬에서만 검증했다. 실데이터 적용은
  Infra·운영 승인 뒤 한다. 적용 전후 대조는 `scripts/evaluation-read-model-check.sql` 등으로 한다.

## 3. 환경 변수

공통(모든 Spring 서비스):

| 변수 | 비고 |
|---|---|
| `DB_HOST`·`DB_PORT`·`DB_NAME` | 공용 Postgres(blockchain 제외) |
| `<서비스>_DB_USERNAME`·`_PASSWORD` | 필수(2절). blockchain 은 `BLOCKCHAIN_DB_URL`·`_USERNAME`·`_PASSWORD` |
| `AICC_SERVICE_INTERNAL_KEY` | 서비스 사이 내부 API 키. **모든 서비스와 app 이 같은 값**. 비면 내부 API 가 모두 거절된다 |
| `JWT_SECRET_BASE64` | 전환기 HS256 검증 키. app·identity-service 와 같은 값 |
| `JWT_ACCESS_*` | ES256 전환 시 공개키(`JWT_ACCESS_PUBLIC_KEY`, `KEY_ID`, 이전 키). 발급 쪽(identity-service)만 `JWT_ACCESS_PRIVATE_KEY` |
| `CSRF_COOKIE_SECURE` | 운영 기본 true(HTTPS) |
| `MINIO_PUBLIC_ENDPOINT`·`MINIO_ACCESS_KEY`·`MINIO_SECRET_KEY`·`MINIO_BUCKET` | 브라우저가 여는 주소를 서명한다. artwork-service 는 `MINIO_INTERNAL_ENDPOINT` 도 |
| `SCHEDULING_POOL_SIZE` | artwork·evaluation·studio 와 app 이 읽는다(기본 4) |

서비스별 주소·스위치:

| 서비스 | 필수 주소 | 한 프로세스에서만 켜는 스위치(기본값) |
|---|---|---|
| identity-service | `BLOCKCHAIN_SERVICE_BASE_URL`, `IDENTITY_PROFILE_CONSUMER_BASE_URL`(app), `IDENTITY_PROFILE_ARTWORK_CONSUMER_BASE_URL`, `IDENTITY_PROFILE_EVALUATION_CONSUMER_BASE_URL`, `REDIS_*`, 소셜 로그인 `GOOGLE_*`·`KAKAO_*`·`SSAFY_*` | `IDENTITY_OUTBOX_RELAY_ENABLED`, `IDENTITY_PROFILE_RELAY_ENABLED`(둘 다 이 서비스에서 켠다) |
| artwork-service | `EVALUATION_SERVICE_BASE_URL`, `BLOCKCHAIN_SERVICE_BASE_URL`(프롬프트 구매 확인·등록 상태), `ARTWORK_EVENT_CONSUMER_BASE_URL`(evaluation-service), `ML_BASE_URL`·`ML_INTERNAL_KEY`, `REDIS_*` | `AI_ANALYSIS_WORKER_ENABLED`, `AI_VOCABULARY_SYNC_ENABLED`, `ARTWORK_OUTBOX_RELAY_ENABLED`(true) |
| evaluation-service | `ARTWORK_SERVICE_BASE_URL`, `BLOCKCHAIN_SERVICE_BASE_URL`, `IDENTITY_SERVICE_BASE_URL`(제재·보상 자격 판정), `REDIS_*` | `REWARD_DISPATCH_ENABLED`(true) |
| studio-service | `ARTWORK_SERVICE_BASE_URL`, `IDENTITY_SERVICE_BASE_URL`, `BLOCKCHAIN_SERVICE_BASE_URL`, `RABBITMQ_*`, `GPU_JOB_QUEUE`·`GPU_RESULT_QUEUE`(환경마다 다름) | `STUDIO_RESULT_LISTENER_ENABLED`, `STUDIO_REAPER_ENABLED`, `STUDIO_RESULT_RETRY_ENABLED`(모두 true) |
| blockchain-service | `CHAIN_RPC_URL`, `CHAIN_LISTENER_BASE_URL`, `CONTRACT_*`, `INTERNAL_KEY`, `ARTWORK_SERVICE_BASE_URL`(작품 등록 확정 수신처 — artwork-service, 결정 #36) | `CHAIN_RECEIPT_POLL_ENABLED`, `WORK_REGISTRATION_ENABLED`, `WORK_CONFIRMATION_RELAY_ENABLED`, `MENTORING_RELEASE_ENABLED`, `MENTORING_REFUND_ENABLED` |

**서비스와 함께 띄우는 app 은 아래를 꺼야 한다**(켜 두면 같은 일을 두 곳에서 한다 — 결과 메시지를 나눠 가져가거나 이벤트를 두 번 보낸다):

```
AI_ANALYSIS_WORKER_ENABLED=false AI_VOCABULARY_SYNC_ENABLED=false ARTWORK_INTERNAL_API_ENABLED=false
ARTWORK_OUTBOX_RELAY_ENABLED=false REWARD_DISPATCH_ENABLED=false
STUDIO_RESULT_LISTENER_ENABLED=false STUDIO_REAPER_ENABLED=false STUDIO_RESULT_RETRY_ENABLED=false
IDENTITY_OUTBOX_RELAY_ENABLED=false IDENTITY_PROFILE_RELAY_ENABLED=false
```

그리고 app 이 서비스 대신 답하는 것·서비스로 보내는 것:

```
BLOCKCHAIN_REMOTE_ENABLED=true            # 체인은 blockchain-service 로
IDENTITY_SANCTIONS_REMOTE_ENABLED=true    # 관리자 제재를 identity-service 로 보낸다(결정 #35)
IDENTITY_PREFERENCES_REMOTE_ENABLED=true  # 내 정보 화면의 설정·사진·닉네임을 identity-service 로 쓴다(결정 #32)
IDENTITY_SERVICE_BASE_URL=http://identity-service:8081
COMPOSITION_REMOTE_ENABLED=true           # 토큰 내역·관리자 조회 조각을 각 서비스 내부 API 로 받는다(결정 #37)
ARTWORK_SERVICE_BASE_URL=http://artwork-service:8082 EVALUATION_SERVICE_BASE_URL=http://evaluation-service:8083
STUDIO_SERVICE_BASE_URL=http://studio-service:8085
WORK_CONFIRMATION_RECEIVER_ENABLED=false  # 작품 등록 확정은 artwork-service 가 받는다(결정 #36)
```

## 4. Gateway route

정본은 `infra/nginx/msa.conf` 다. 운영 nginx(`06_Infra/nginx/conf.d/app.conf`)에는 아직 없다. 순서가 중요하다(정확 일치·정규식이 접두사보다 먼저).

| 경로 | 보낼 곳 |
|---|---|
| `/internal`, `/internal/**`, `/internal;…` | **막는다(404)**. 서비스 사이 호출은 Gateway 를 거치지 않는다 |
| `/api/auth/**`(단 `/api/auth/local/**` 는 app), `/api/users/me`, `PATCH /api/users/me/wallet` | identity-service |
| `/api/works/{id}/rating` | evaluation-service |
| `/api/users/me/works/{id}/report` | app |
| `/api/works`, `/api/works/**`(프롬프트 구매 보고·출처 포함, 결정 #36), `/api/styles`, `/api/tags/**`, `/api/admin/ai/**`, `/api/admin/works`, `/api/admin/works/**`(검수, 결정 #34), `/api/users/me/works`, `/api/users/me/works/**` | artwork-service |
| `/api/studio/classify`(본문 상한 16MB), `/api/studio/works/{id}/classification`, `/api/studio/works/{id}/submit` | artwork-service |
| `/api/studio/**`, `/api/coach/**`, `/api/tokens/balance` | studio-service |
| `/api/play/**`, `/api/rankings/**`, `/api/seasons`, `/api/seasons/**`, `/api/game/**`, `/api/admin/rewards`, `/api/admin/rewards/**`(보상 운영 재처리, 결정 #33) | evaluation-service |
| `/actuator/health/ready/<서비스>` | 그 서비스의 readiness(3절 health) |
| 그 밖(`/api/users/*` 공개 프로필, `/api/users/me/{profile,settings,wallet,profile-image}`, `/api/me/**`, `/api/mentors/**`, `/api/mentorings/**`, `/api/admin/**`, `/api/system/status`) | app |

**`legacy_app` 에 남은 경로는 6단계 잔여 작업이다(완료 아님).** 관리자 조회(`/api/admin/users`·`dashboard`·`styles`), 토큰 내역(`GET /api/users/me/wallet`), 내 프로필·공개 프로필, 작품 리포트는
app 이 답하지만 다른 서비스 표를 읽지 않고 조각 API 로 조립한다(결정 #37). 아래는 **아직 app 이 다른 서비스 표를 SQL 로 직접 읽거나 주인 서비스로 옮기지 않은** 경로다.

| 경로 | 남은 일 |
|---|---|
| `/api/mentors/**`, `/api/mentorings/**` | 멘토링 소유(별도 서비스로 뺄지) 미정. 멘토 찾기가 artwork·evaluation 표를 읽는다 |
| (경로 아님) app 의 사용자 조회 | 내 프로필·설정·토큰 내역·멘토링 요청이 `CurrentUserQueryService` 로 `identity.users` 를 같은 프로세스에서 읽는다(handle·닉네임·지갑·상태) → Identity 내부 API(`GET /internal/v1/users/{id}`)로 |
| (경로 아님) app 의 작품 등록 재확인 worker | `RemoteWorkRegistrationCandidateRepository` 가 `artworks` 를 읽어 체인 등록 후보를 찾는다 → Artwork 조각이나 artwork-service 로 |
| `/api/auth/local/**`, `/api/me/**` 별칭, `/api/system/status` | 프론트 배포에 맞춰 정리 |

- CORS 는 서비스가 하지 않는다(Gateway 가 맡는다고 설계했다). 운영 nginx 에 단일 Origin CORS 를 둔다.
- **되돌리기:** 서비스 하나를 되돌리려면 그 서비스의 `location` 을 app upstream 으로 바꾸고, 3절의 app 스위치 중 그 서비스 몫을 다시 켠 뒤
  서비스의 같은 스위치를 끈다. app 은 모든 모듈을 싣고 있어 같은 경로·같은 응답을 준다(경로 대조: `scripts/msa-verify/route_check.py`).
  DB 는 같은 공용 DB 라 되돌려도 데이터가 이어진다.

## 5. 서비스 사이 내부 API (Gateway 밖)

| 부르는 쪽 → 받는 쪽 | 경로 |
|---|---|
| artwork·evaluation·studio → identity | `GET /internal/v1/users/{id}` |
| app(관리자) → identity | `POST /internal/v1/users/{id}/sanctions`(제재, 결정 #35). `POST …/status` 는 남아 있지만 app 은 쓰지 않는다 |
| app(내 정보) → identity | `GET·PATCH /internal/v1/users/{id}/preferences`, `PUT /internal/v1/users/{id}/profile-image` |
| identity → app·artwork·evaluation | `POST /internal/v1/identity-events` |
| artwork → evaluation | `POST /internal/v1/artwork-events`, `GET /internal/v1/evaluation/artworks/{id}/rating`, `…/rank-eligible`, `POST …/standings:batch-get` |
| artwork → blockchain | `GET /internal/v1/prompt-unlocks/{artworkId}/access`, `GET /internal/v1/work-registrations/{artworkId}` |
| evaluation → artwork | `GET /internal/v1/artworks/styles` |
| evaluation → identity | `GET /internal/v1/users/{id}/reward-eligibility` |
| studio → artwork | `POST /internal/v1/artworks/generated`, `POST /internal/v1/artworks/summaries:batch-get` |
| evaluation·studio·identity·app → blockchain | `/internal/v1/rewards/**`, `/internal/v1/wallets/{w}/token-balance`, `/internal/v1/receipts/{tx}/studio-burn` 등 |
| blockchain → artwork | `POST /internal/v1/artworks/registrations/confirmed` |
| app(조립, 결정 #37) → evaluation·studio·artwork | 토큰 내역 조각 `GET /internal/v1/users/{id}/evaluation-wallet-entries`, `…/studio-wallet-entries`, `…/artwork-wallet-entries` |
| app(조립, 결정 #37) → identity | `GET /internal/v1/admin/users`, `GET /internal/v1/admin/users/{id}`, `GET /internal/v1/users/{id}/profile-card` |
| app(조립, 결정 #37) → artwork·evaluation(프로필·리포트) | `GET /internal/v1/users/{id}/artwork-profile`, `GET …/evaluation-profile`, `POST /internal/v1/artworks/report-works:batch-get`, `GET /internal/v1/evaluation/artworks/{id}/report` |
| app(조립, 결정 #37) → artwork | `POST /internal/v1/admin/creator-stats`, `GET …/artwork-overview`, `GET …/artwork-style-stats`, `POST /internal/v1/admin/styles/{id}/active`(화풍 켜고 끄기) |
| app(조립, 결정 #37) → evaluation·studio | `POST /internal/v1/admin/voter-stats`, `GET …/evaluation-overview`, `GET …/evaluation-style-stats`, `GET …/studio-overview` |

모든 내부 API 는 `X-Internal-Api-Key` 를 컨트롤러 메서드 안에서 확인한다(경로 변형 `/%69nternal`, `;a=b` 로 우회되지 않는다).
