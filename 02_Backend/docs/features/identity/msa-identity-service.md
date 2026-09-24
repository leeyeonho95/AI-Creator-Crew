# Identity Service 전환 설계 (MSA 2단계)

- 상태: 제안
- 브랜치: `refactor/BE/msa-identity-service` → `refactor/BE/msa-structure`로 병합
- 기준: `origin/refactor/BE/msa-structure` @ `ffbd37c`, 2026-09-23 코드
- 상위 설계: [MSA 전환 설계](../msa-migration-design.md) §4.1 Identity, §9 단계 2

## 0. 요약

- **순수 Identity API만 먼저 옮긴다.** 로그인·토큰·`/api/users/me`·닉네임은 identity-service로 가고, 다른 도메인 데이터를 조립하는 프로필·설정·토큰 내역은 그 데이터를 줄 서비스가 생길 때까지 `app`에 남는다.
- **DB는 전환기 동안 기존 DB를 같이 쓴다.** `users`를 JOIN하는 11개 파일과 `app`에 남는 API가 같은 테이블을 계속 읽고 쓰기 때문이다. 쓰기 범위는 전용 DB 계정의 테이블 권한으로 좁히고, 실제 분리는 read model이 생긴 뒤에 한다.
- **Access Token은 ES256, Refresh Token은 Identity 전용 HS256으로 나눈다.** 다른 서비스는 공개키로 Access Token만 검증한다. Refresh Token은 Identity만 읽으므로 비밀키를 나눠 줄 필요가 없고, 서명 방식을 안 바꾸니 기존 로그인이 풀리지 않는다.
- **`users` JOIN 제거는 MSA 2b단계에서 끝났다.** 2a단계는 read model이 구독할 이벤트와 조회 API를 제공했고, 2b단계가 Identity 밖 조회를 모두 `user_profiles` 읽기 모델로 바꿨다(`msa-assumed-decisions.md` #9·#13).
- **계정 정지가 로그인 중인 사용자에게 반영되지 않는 기존 문제를 함께 고친다.** Refresh 전담이 Identity로 모이는 이번 단계가 고칠 자리다.

## 1. 이 문서의 위치

MSA 설계 문서와 골격은 `refactor/BE/msa-structure`(Blockchain 전환 흐름)가 소유한다. 이 브랜치는 그 위에서 Identity 전환을 따로 진행하고 같은 브랜치로 병합한다.

[문서 안내](../../README.md)의 규칙대로 다른 브랜치가 크게 고친 파일(`msa-migration-design.md`, `blockchain-internal-api.md`)은 병합 전에 고치지 않는다. 이 문서의 결정은 병합 뒤 상위 설계의 §4.1·§9·§10으로 옮긴다.

## 2. 현재 결합

2026-09-23 코드 기준이다. 경로는 모두 `02_Backend/` 기준이다.

### 2.1 다른 도메인이 Identity를 쓰는 곳

| 방식 | 위치 | 목적 | 전환 방향 |
| --- | --- | --- | --- |
| `CurrentUserQueryService` 호출 | 보상 어댑터 4(`evaluation/adapter/*RewardAdapter`), `mentoring/service/MentoringAsk*` 2, `studio/*TokenBalanceAdapter`·`StudioSettle*` 4 | 지갑 주소·상태 조회 | Identity 내부 조회 API(§6.1). 전환기에는 `app` 안의 Java 호출을 유지한다 |
| `UserRepository` + `User` 직접 사용 | `admin/service/UserSanctionSync`, `blockchain/WorkRegistrationRequestTransaction` | 계정 정지 쓰기, 지갑 조회 | **이번 단계에서 제거한다**(§8 커밋 3). 상위 설계 2단계 완료 조건이다 |
| SQL로 `users` JOIN | 아래 표 | 표시용 창작자·멘토 정보 | 소비 서비스의 read model(§6.2 이벤트). 2b단계에서 `user_profiles` 로 바꿨다 |

**(MSA 2b단계, 2026-09-23 해소)** 아래 파일들은 이제 `users` 대신 사용자 읽기 모델 `user_profiles`(V33)을 읽는다. 멘토 설정(`mentor_price`·`mentor_daily_limit`·`mentor_opted_out`)은 Mentoring 소유 `mentor_settings`(V35)로 옮겼다(D21, 결정 기록 #10). `users` 를 읽는 SQL 은 Identity 코드(`modules/identity`, `app/.../identity/adapter`)에만 남는다.

당시 `users`를 JOIN하던 파일과 읽던 컬럼:

| 파일 | 읽는 컬럼 |
| --- | --- |
| `modules/artwork/.../ArtworkDetailRepository` | `nickname`, `is_mentor`, `profile_image`, `status` |
| `modules/artwork/.../ArtworkGalleryRepository` | `nickname`, `status` |
| `app/.../evaluation/adapter/JdbcArtworkCreatorLookup` | `id`, `nickname`, `is_mentor`, `profile_image` |
| `app/.../evaluation/adapter/JdbcArtworkSummaryLookup` | `id`, `nickname`, `is_mentor` |
| `app/.../evaluation/adapter/JdbcCreatorRankingSource` | `id`, `nickname`, `is_mentor`, `profile_image` |
| `app/.../mentoring/adapter/JdbcMentorQuery` | 위 공개 필드 + `mentor_price`, `mentor_daily_limit`, `mentor_opted_out`, `wallet_address` |
| `app/.../mentoring/adapter/JdbcMentoringQuery` | `id`, `nickname`, `handle`, `mentor_daily_limit` |
| `app/.../report/adapter/JdbcWorkReportQuery` | `id`, `nickname`, `handle` |
| `app/.../artwork/service/PromptUnlockService` (dev 병합으로 추가, JOIN 아닌 단건 조회) | `wallet_address` |
| `app/.../admin/adapter/JdbcAdminDashboardQuery`, `JdbcAdminUserQuery`, `JdbcReviewQueueQuery` | `id`, `nickname`, `handle`, `status` 등 |

표시용 공개 필드는 `id`, `nickname`, `handle`, `profile_image`, `is_mentor`, `status` 여섯 개로 모인다. 멘토링만 멘토 설정과 지갑을 더 읽는다.

### 2.2 Identity가 다른 도메인을 쓰는 곳

Identity 경로 중 상당수가 여러 도메인을 조립하는 화면용 API다.

| 경로 | 조립하는 데이터 | 근거 |
| --- | --- | --- |
| `GET /api/users/me/profile`, `/api/me/profile` | `artworks`, `votes`, `artwork_ratings`, `tags`, `mentoring_threads`, Evaluation `RatingTier`·`RatingDisclosure`, 멘토 가격(Mentoring `MentorSettingsStore` 포트) | `JdbcMyProfileQuery`, `MyProfileService` |
| `GET /api/users/{userId}` | Evaluation `RatingTier`, Artwork 이미지 URL | `PublicProfileService` |
| `GET/PATCH /api/users/me/settings`, `/api/me/settings` | `users` 컬럼 + 멘토 설정 읽기·쓰기와 **멘토 자격 계산**(Mentoring `MentorSettingsStore` 포트가 `mentor_settings`·`artwork_ratings`·`artworks`·`artwork_tags` 를 읽는다) | `JdbcMySettingsQuery`, `JdbcMentorSettingsStore` |
| `POST/DELETE /api/users/me/profile-image` | Artwork 모듈의 `ArtworkObjectStorage`·`ArtworkImageInspector`. 응답이 설정 전체라 위 멘토 자격 계산도 탄다 | `ProfileImageService` |
| `GET /api/users/me/wallet`, `/api/me/wallet` | Blockchain·투표·게임·멘토링·스튜디오 테이블 6개 | `JdbcMyWalletQuery`. **Blockchain 전환 흐름이 고치는 중이다** |
| `GET /api/users/me` | 사진 주소를 Artwork 저장소로 서명 | `ProfileImageService.urlOf` |
| `PATCH /api/users/me/wallet` | 지갑 연결 직후 가입 보상 요청 | `WalletLinkOrchestrationService`. **Blockchain 전환 흐름도 고친 파일이다** |

### 2.3 `users`에 섞인 다른 도메인 데이터

| 컬럼 | 추가 | 개념상 소유자 |
| --- | --- | --- |
| `nickname`, `handle`, `role`, `status`, `wallet_address`, `profile_image` | V1·V8·V16·V17 | Identity |
| `public_profile`, `notify_*` | V16 | Identity(사용자 설정) |
| `rank_visible` | V16 | 값은 사용자 설정, 쓰는 곳은 Evaluation 랭킹 |
| `prompt_default` | V16 | 값은 사용자 설정, 쓰는 곳은 Artwork 업로드 |
| `is_mentor`, `mentor_opted_out`, `mentor_price`, `mentor_daily_limit` | V5·V16·V23·V24 | Mentoring. 자격 판정의 입력은 Evaluation Rating. **소유권 미정(D21)** |

### 2.4 인증

- Access·Refresh Token이 **같은 HS256 비밀키**로 서명된다(`JwtConfiguration`, `JwtAuthTokenService`). 서비스가 나뉘면 모든 서비스가 이 비밀키를 가져야 한다.
- Refresh Token도 JWT다. 서명 방식을 통째로 바꾸면 기존 Refresh Token이 모두 무효가 되어 로그인 유지(최대 14일) 사용자가 전부 로그아웃된다.
- `shared/common`에 `AuthenticatedPrincipal`이 이미 있다. 다른 기능의 컨트롤러는 모두 이것만 받고(40곳), Identity 구현체 `TokenSubject`를 받는 곳은 `UserController`·`MyProfileAliasController` 두 파일(13곳)뿐이다. 공통 검증기를 `shared`로 빼기 쉽다.
- **기존 결함:** Refresh 회전(`JwtAuthTokenService.rotate`)이 옛 Refresh Token 안의 `status` 클레임으로 새 토큰을 만들고 DB를 다시 읽지 않는다. 관리자 제재(`UserSanctionSync`)는 `users.status`만 바꾸고 Redis 세션을 지우지 않는다. 그래서 **정지된 사용자도 갱신만 계속하면 로그인이 유지된다.** 회전할 때마다 만료가 연장되므로 기한도 없다.

## 3. 이번 단계의 범위

### 3.1 identity-service로 옮기는 API

| 경로 | 비고 |
| --- | --- |
| `GET /api/auth/{ssafy,google,kakao}/login`, `/callback` | 공개 경로가 같으므로 OAuth 제공자의 redirect URI를 바꾸지 않는다 |
| `POST /api/auth/refresh`, `/logout` | Refresh 회전 시 DB 상태 재확인을 여기서 추가한다(§5.4) |
| `GET /api/auth/check-nickname` | |
| `GET /api/auth/check-id`, `POST /api/auth/signup`, `POST /api/auth/login` | ID/PW 계정(`LocalAccountController`) |
| `GET /api/users/me`, `PATCH /api/users/me` | 사진 주소 서명을 위해 `avatars/` 접두사 전용 저장소 어댑터를 identity-service에 둔다(§4.3) |

`@Profile("local")` 개발 로그인(`/api/auth/local/login`)과 `/dev/auth-test`는 `app`에 남긴다.

### 3.2 `app`에 남기는 API

| 경로 | 남기는 이유 | 옮기는 조건 |
| --- | --- | --- |
| ~~`PATCH /api/users/me/wallet`~~ | **옮김(커밋 6b).** `WalletLinkController`(identity 모듈). identity-service는 outbox 모드로만 처리한다 | — |
| `GET/PATCH /api/users/me/settings`, `/api/me/settings`, `POST/DELETE /me/profile-image` | 멘토 자격 계산이 Rating 테이블을 읽는다 | 멘토 자격이 이벤트나 조회 API로 제공될 때(D21) |
| `GET /api/users/me/profile`, `/api/me/profile`, `GET /api/users/{userId}` | 작품·투표·Rating 조립 | Artwork·Evaluation 서비스가 조회 API를 제공할 때 |
| `GET /api/users/me/wallet`, `/api/me/wallet` | 토큰 내역. Blockchain 전환 흐름 담당 | 그쪽 결정을 따른다 |

### 3.3 하지 않는 것

- 다른 서비스 코드의 `users` JOIN 제거. 이 단계(2a)는 이벤트와 조회 API만 제공했고, 제거는 2b단계에서 했다(§6).
- Identity 전용 DB·schema로의 데이터 이관(§4.1).
- 멘토 컬럼의 소유권 결정(D21).
- 토큰 내역·잔액 조회. Blockchain 전환 흐름의 범위다.

**상위 설계와 다른 점:** §9 단계 2의 완료 조건은 "다른 서비스가 `users`를 JOIN하지 않는다"인데, 단계 3 본문은 Artwork의 `users` JOIN 제거를 단계 3의 일로 적는다. 11개 파일의 JOIN을 이번에 없애려면 Artwork·Evaluation·Mentoring 코드를 함께 고쳐야 하고, 그 서비스들은 아직 빈 골격이다. 병합 뒤 단계 2 완료 조건을 다음처럼 고칠 것을 제안한다.

> 다른 서비스가 Identity Repository·Entity를 import하지 않는다. `users` JOIN은 소비 서비스의 read model로 대체한다. 2a단계가 그 read model이 구독할 이벤트와 조회 API를 제공했고, 2b단계에서 대체를 마쳤다.

## 4. 데이터

### 4.1 전환기에는 기존 DB를 같이 쓴다

identity-service는 `app`과 같은 PostgreSQL database의 `users`, `auth_identities`를 쓴다.

- **이유:** 지금 DB를 나누면 `users`가 두 벌이 된다. `app`에 남는 설정·프로필 API가 `users`를 쓰고, 11개 파일이 `users`를 JOIN한다.
- **Flyway:** identity-service는 migration을 실행하지 않는다(`spring.flyway.enabled=false`, `ddl-auto=validate`). `users`의 migration 정본은 분리 전까지 `app`이다. 두 실행 파일이 같은 테이블에 migration을 걸면 history가 충돌한다.
- **동시 쓰기:** `users.version`과 `@Version`이 이미 있다. 두 프로세스가 같은 코드 경로로 같은 DB에 쓰므로 동시성 특성은 지금 모놀리스와 같다.
- **Worker:** Identity에는 스케줄러·worker가 없어 Blockchain 전환의 "두 실행 파일이 worker를 함께 켜면 안 된다" 제약에 해당하지 않는다. 이벤트 outbox relay를 추가하면(§6.2) relay는 identity-service에서만 켠다.

### 4.2 쓰기 권한은 DB 계정으로 제한한다

identity-service 전용 계정을 만들고 자기 테이블에만 권한을 준다. 운영 적용은 Infra 담당이다.

```sql
CREATE ROLE aicc_identity LOGIN PASSWORD '...';
GRANT CONNECT ON DATABASE aicc TO aicc_identity;
GRANT USAGE ON SCHEMA public TO aicc_identity;
GRANT SELECT, INSERT, UPDATE ON users, auth_identities, identity_outbox TO aicc_identity;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO aicc_identity;
```

**(MSA 2b단계)** 표를 `identity` schema 로 옮겼다(app V36). 전용 계정은 `scripts/identity-db-account.psql` 로 만든다 — `identity` schema 표만 SELECT·INSERT·UPDATE 하고 `public` 은 못 본다. identity-service 는 `currentSchema=identity` 로 붙는다. 다른 도메인 표에서 `users` 로 걸린 FK 는 V36 이 끊었다(서비스 간 FK 없음).

`app` 계정은 전환기 동안 기존 권한을 유지한다(`currentSchema=public,identity`). 상위 설계 완료 기준의 "각 DB 계정은 자신의 schema만 쓴다"는 §4.4의 분리 시점에 충족한다.

### 4.3 Redis와 객체 저장소

- **Redis:** 같은 인스턴스와 같은 키를 쓴다(`aicc:auth:refresh:*`, `auth:oauth:*`). Gateway를 `app`으로 되돌려도 로그인 세션과 진행 중인 OAuth state가 그대로 유효하다.
- **프로필 사진:** 키는 `avatars/{userId}/{uuid}.{ext}`이고 Artwork 버킷에 있다. `avatars/` 접두사를 Identity 소유로 정하고, identity-service에 이 접두사만 다루는 저장소 어댑터(서명 URL·쓰기)를 둔다. 버킷은 전환기 동안 공유한다. `ArtworkObjectStorage`를 import하지 않는다.

### 4.4 DB 분리 시점

다음이 모두 끝나면 `users`, `auth_identities`를 Identity 전용 schema로 옮기고 `app` 계정의 권한을 회수한다.

1. 11개 JOIN 파일이 read model로 바뀌었다.
2. §3.2의 API가 모두 옮겨졌거나 조회 API로 조립한다.
3. 멘토 컬럼의 소유권이 정해지고(D21) 옮겨졌다.

## 5. 인증

### 5.1 토큰 서명 분리

| 토큰 | 서명 | 검증하는 곳 | 키 |
| --- | --- | --- | --- |
| Access(15분) | **ES256**, `kid` 헤더 | 모든 서비스(공통 검증기) | 개인키는 Identity, 공개키는 모든 서비스 |
| Refresh(1일·14일) | **HS256 유지** | Identity만 | 기존 `JWT_SECRET_BASE64`. Identity 밖으로 나가지 않는다 |

Refresh Token은 Identity만 읽으므로 대칭키라도 "비밀키를 여러 서비스에 배포"하는 문제가 생기지 않는다. 서명 방식을 바꾸지 않으니 기존 Refresh Token이 그대로 유효하다.

### 5.2 전환 순서

순서를 지키지 않으면 사용자가 401 루프에 빠진다. 검증기가 새 토큰을 모르는 상태에서 Identity가 먼저 ES256을 발급하면, 갱신해도 다시 거절되기 때문이다.

1. **모든 검증기가 두 형식을 받는다.** 공통 검증기가 헤더의 `alg`로 HS256(기존)·ES256(신규) 디코더를 고른다. Identity는 아직 HS256을 발급한다.
2. **Identity가 Access Token을 ES256으로 발급한다.** 남아 있던 HS256 Access Token은 최대 15분 안에 만료된다.
3. **15분 뒤 검증기에서 HS256 Access Token 수용을 끈다.** 설정 플래그로 끄고, 다음 정리 커밋에서 코드를 지운다.

**구현됨 (커밋 5b).** 세 단계를 환경 변수만으로 바꾼다. 아무것도 넣지 않으면 기존 HS256 그대로다. `app`과 identity-service에 **같은 값을 같은 순서로** 넣는다.

| 단계 | 설정 | 발급 | 받는 Access Token |
| --- | --- | --- | --- |
| 0 (지금) | 없음 | HS256 | HS256 |
| 1 | `JWT_ACCESS_KEY_ID`, `JWT_ACCESS_PRIVATE_KEY`, `JWT_ACCESS_PUBLIC_KEY` | HS256 | HS256, ES256 |
| 2 | 위 + `JWT_ACCESS_SIGNING_ALGORITHM=ES256` | **ES256** | HS256, ES256 |
| 3 (2단계 15분 뒤) | 위 + `JWT_ACCESS_ACCEPT_LEGACY_HS256=false` | ES256 | **ES256만** |

- 한 단계를 모든 실행 파일에 배포한 뒤 다음 단계로 간다. 특히 **1단계를 건너뛰고 2단계로 가면 안 된다** — 아직 ES256을 모르는 실행 파일이 새 토큰을 거절해 401 루프가 생긴다.
- 모순된 설정은 기동 단계에서 멈춘다: ES256 발급인데 개인키가 없음, HS256 발급인데 HS256 수용을 끔, HS256 수용을 끄는데 ES256 공개키가 없음, 개인키와 공개키가 한 쌍이 아님.
- 되돌릴 때는 역순이다. 3단계에서 바로 0단계로 가면 이미 나간 ES256 토큰이 거절돼 한 번씩 갱신이 일어난다(로그아웃은 아니다 — Refresh Token은 HS256 그대로다).
- Refresh Token은 어느 단계에서도 HS256이다. ES256으로 서명된 토큰을 Refresh Token으로 내밀면 거절된다.

사용자에게는 로그아웃이 보이지 않는다. 거절된 Access Token은 401이 되고, 프론트가 한 번 갱신한 뒤 재시도한다(`01_Frontend/src/shared/api/client.ts` 3번 규칙). 갱신은 HS256 Refresh Token으로 성공하고 새 ES256 Access Token을 받는다.

### 5.3 공개키 배포

- 공개키는 설정으로 배포한다. 현재 키(`JWT_ACCESS_KEY_ID`, `JWT_ACCESS_PUBLIC_KEY`)와 교체 중인 옛 키(`JWT_ACCESS_PREVIOUS_KEY_ID`, `JWT_ACCESS_PREVIOUS_PUBLIC_KEY`)를 함께 받는다. 토큰 헤더의 `kid`로 고른다. 옛 키는 교체 전 토큰이 모두 만료된 뒤(15분) 뺀다.
- 키는 P-256 EC이고 `openssl`로 만든다. 개인키는 PKCS#8, 공개키는 X.509 PEM이다. 환경 변수에는 머리·꼬리 줄을 뺀 본문 한 줄을 넣어도 된다.

```bash
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out access-private.pem
openssl pkey -in access-private.pem -pubout -out access-public.pem
# 환경 변수용 한 줄
grep -v '^-----' access-private.pem | tr -d '\n'
grep -v '^-----' access-public.pem | tr -d '\n'
```

- **개인키는 발급하는 실행 파일만 가진다**(Identity, 그리고 전환기의 `app`). 검증만 하는 서비스에는 공개키와 `kid`만 준다. 공통 부품은 `AccessTokenDecoders`(알고리즘별 디코더)와 `EcPemKeys`(PEM 읽기)다.
- 다른 서비스는 요청마다 Identity를 부르지 않는다(상위 설계 §4.1). 설정 배포를 택한 이유도 이것이다 — JWKS를 실시간으로 받으면 Identity 장애가 다른 서비스의 인증 장애로 번진다.
- JWKS endpoint는 필요해지면 추가한다. 추가해도 서비스는 캐시한 키로 검증한다.
- **전환기 예외:** 롤백 때 `app`이 다시 토큰을 발급해야 하므로, 단계 2를 닫을 때까지 `app`도 같은 개인키와 Refresh 비밀키를 가진다. 단계 2를 닫는 커밋에서 `app`의 발급 코드와 키를 함께 지운다.

### 5.4 공통 검증기 (`shared/common`)

상위 설계 §8이 `shared/common`에 허용한 "서비스 인증/JWT 검증의 기술 지원 코드"에 해당한다.

| `shared/common`에 둔다 | Identity에 남긴다 |
| --- | --- |
| Cookie에서 Access Token 읽기, 서명·`iss`·`aud`·`exp`·`typ=access` 검증 | 토큰 발급, Refresh 회전·폐기, Redis 세션 |
| `AuthenticatedPrincipal` 구현체(`userId`, 역할 문자열) | `UserRole`, `UserStatus` enum(업무 enum은 shared 금지) |
| 역할 → `ROLE_*` 권한 변환 | OAuth 흐름, 사용자 조회 |
| CSRF Double Submit 설정, 401·403 JSON 응답 | |

`TokenSubject`를 받는 두 컨트롤러는 Identity 안에 있으므로 그대로 둔다.

### 5.5 계정 정지 즉시 반영 (기존 결함 수정)

**구현됨 (커밋 5a).**

- `TokenRefreshService`가 Refresh 회전 때마다 DB의 사용자를 다시 읽는다. 정지·탈퇴했거나 사라진 사용자면 그 세션을 폐기하고 401로 거절한다.
- 새 토큰은 옛 클레임이 아니라 **DB의 현재 역할·상태**로 만든다. 권한을 바꾸면 다음 갱신부터 반영된다.
- 계정 정지는 Identity의 `UserStatusService`로 한다(커밋 3). 관리자 기능은 `users`에 직접 쓰지 않는다. Identity가 분리되면 §6.1의 내부 API가 이 자리를 대신한다.
- **남는 위험:** 이미 발급된 Access Token은 만료까지 최대 15분 유효하다. 요청마다 Identity를 부르지 않는다는 원칙과 맞바꾼 것이다. 더 짧아야 한다면 Access TTL을 줄인다.
- **사용자별 세션 일괄 폐기는 두지 않았다.** 정지된 사용자는 다음 갱신(최대 15분 뒤)에 끊기고 그때 세션도 지워진다. 정지 순간 세션을 모두 지워도 이미 나간 Access Token이 만료까지 유효해서 끊기는 시점이 앞당겨지지 않는다. 이득 없이 Redis에 `userId → sessionId` 색인과 만료 관리를 더하게 된다.

## 6. 서비스 간 계약

### 6.1 내부 API

`http://identity-service:8081/internal/v1/**`. Gateway가 `/internal/**`을 차단하므로 사설망에서만 호출한다.

| 경로 | 용도 | 응답·동작 |
| --- | --- | --- |
| `GET /internal/v1/users/{userId}` | 지갑·상태 조회. §2.1의 `CurrentUserQueryService` 호출 10곳을 대체 | `{userId, status, role, walletAddress, nickname, handle}` |
| `POST /internal/v1/users/{userId}/status` | 관리자 계정 정지·복구. 호출자는 Admin(전환기 `app`) | 본문 `{status, reason}`. 상태 변경. 같은 상태 재요청은 멱등 성공. 세션은 다음 갱신에서 끊긴다(§5.5) |

`/internal/v1/users/` 아래의 다른 경로는 Identity 소유가 아니다(§6.3 B1). `reward-eligibility`는 Admin, `evaluation-wallet-entries`는 Evaluation 소유로 전환기 동안 `app`에 있다.

**인증:** 전환기에는 `X-Internal-Api-Key`(`AICC_SERVICE_INTERNAL_KEY`)를 쓴다. **라우팅이 끝난 뒤 컨트롤러 메서드 안에서** 키를 비교한다(`IdentityInternalController`, MSA 2a단계 구현). 원본 URI 접두사(`getRequestURI().startsWith("/internal/")`)로 대상을 고르면 `/%69nternal/...`, `/internal;a=b/...` 같은 경로가 필터를 건너뛰고 컨트롤러에 닿는다. Blockchain 내부 필터에서 키 없이 보상 요청이 저장되는 것을 재현했고, Artwork 내부 필터도 같은 코드다(기준 커밋 `ffbd37c`). 두 필터를 복사하지 않는다.

여러 사용자를 한 번에 읽는 batch 조회는 소비자가 생길 때 추가한다.

### 6.2 이벤트

상위 설계 §6의 envelope를 따른다.

```json
{
  "eventId": "identity:profile-changed:42:7",
  "eventType": "identity.profile-changed.v1",
  "schemaVersion": 1,
  "occurredAt": "2026-09-23T12:00:00Z",
  "aggregateId": "42",
  "traceId": "…",
  "payload": { }
}
```

| 이벤트 | 발생 | payload |
| --- | --- | --- |
| `identity.user-created.v1` | 최초 로그인(OAuth)·ID/PW 가입 | 아래 스냅샷 |
| `identity.profile-changed.v1` | 닉네임 변경, 상태가 실제로 바뀐 정지·복구, 사진 설정·삭제, 지갑 최초 연결 | 아래 스냅샷 |

두 이벤트의 payload 는 같은 스냅샷이다: `userId`, `nickname`, `handle`, `profileImageKey`, `status`, `isMentor`(`users.is_mentor` 원값 — 이 값을 바꾸는 코드는 아직 없다), `walletAddress`, `version`, `createdAt`. `version` 은 `users.profile_version`(V34)이고 `profile-changed` 를 남길 때마다 1 오른다. JPA 의 `users.version` 은 쓰지 않는다 — raw SQL 로 바꾸는 사진까지 그 값을 올리면 JPA 변경과 낙관적 잠금이 부딪힌다(2a 검증에서 재현, MSA 2b단계에서 바꿈).
| `identity.wallet-linked.v1` | 지갑 최초 연결 | `userId`, `walletAddress`, `linkedAt` |

- 업무 변경과 outbox 기록을 한 트랜잭션에 쓴다. 소비자는 `eventId`로 중복을 거른다.
- `eventId`에 aggregate 버전을 넣어 같은 변경의 재전달과 새 변경을 구분한다. 소비자는 aggregate 단위로 더 낮은 버전을 버린다.
- 멘토 설정(`mentor_price` 등)은 payload에 넣지 않는다(Mentoring 소유, 결정 기록).
- **전달 방식:** Blockchain 전환 흐름의 작품 등록 확정 전달과 같은 방식(outbox → HTTP relay → 수신부 inbox 중복 제거)을 따른다. 합의됨(§6.3 B2).
- **envelope는 JSON 계약만 공유한다.** `shared/common`에 범용 Java record를 지금 만들지 않는다. Identity 이벤트에 필요한 타입을 먼저 만들고, 두 번째 서비스가 재사용할 때 공통화한다(§6.3 B2).
- **첫 소비자는 가입 보상이다.** 지금은 지갑 연결 직후 동기 HTTP로 보상을 요청하고, 실패하면 로그만 남겨 보상이 영구히 사라질 수 있다. `wallet-linked`를 outbox로 남기면 전달이 보장되고, 보상 요청 ID(`reward:accrued:<wallet>`)가 결정적이라 재전달해도 안전하다. 수신부는 기존 `POST /internal/v1/rewards/signup`이다(§6.3 B3).
- **받는 쪽:** `user-created`·`profile-changed` 는 MSA 2a단계부터 기록하고, 2b단계부터 `ProfileEventRelay` 가 `app` 의 사용자 읽기 모델(`user_profiles`, `POST /internal/v1/identity-events`)로 보낸다. Identity 가 app 안에서 도는 단독 배포에서는 `LocalIdentityEventSink`(shared/common, 읽기 모델마다 하나 — app `user_profiles`, Artwork `creator_profiles`)로 기록 트랜잭션 안에서 바로 반영하고, 프로필 relay 가 꺼져 있으면 outbox 행을 DELIVERED 로 닫는다(`msa-assumed-decisions.md` #9).

### 6.3 Blockchain 전환 흐름과의 합의 (2026-09-23)

| # | 주제 | 합의 |
| --- | --- | --- |
| B1 | 제재 데이터 소유권 | `user_sanctions`는 **Admin 소유**, 전환기에는 `app`에 둔다. `reward-eligibility`는 Identity로 옮기지 않고 `app`의 Admin 경계로 정리한다(Blockchain 흐름 담당). `/internal/v1/users/{id}`와 `/status`는 Identity 소유. 계정 정지·복구는 Admin이 Identity의 상태 변경 계약을 부른다. `evaluation-wallet-entries`는 경로에 `users`가 있어도 Evaluation 소유 |
| B2 | 이벤트 전달 | outbox → HTTP relay → 수신부 inbox 멱등 처리를 공통으로 쓴다. envelope는 필드·JSON 계약만 공유하고 `shared/common` 공통 record는 두 번째 사용처가 생길 때 만든다 |
| B3 | 가입 보상 | `POST /internal/v1/rewards/signup` 멱등 계약 유지. 요청 ID는 정규화된 지갑 주소로 정해지고 재호출은 `200 created:false`. Identity는 지갑 연결과 outbox 기록을 같은 트랜잭션으로 한다. **2xx는 Blockchain Service가 요청을 저장했다는 뜻**이라 relay 전달 완료로 처리하되 체인 지급 확정과는 구분한다. **400·409는 무한 재시도하지 않고 별도 오류 상태와 알림**을 둔다. `WalletLinkOrchestrationService`는 Identity 흐름이 고치고 Blockchain 흐름은 건드리지 않는다 |
| B4 | Gateway·compose | 커밋 7에서 Identity 흐름이 `msa.conf`·`compose.msa.yml`을 고친다. 이미 `legacy_app` 폴백이 있고 서비스 upstream도 임시로 `app`을 가리킨다. 실제로 옮긴 `/api/auth/**`(local 제외)와 `= /api/users/me`만 identity-service로 돌린다. `/api/users/**`, `/api/me/**`, `/api/users/me/works**`는 `app`에 남기고 `/internal/**` 차단은 유지한다. 그 전까지 Blockchain 흐름은 두 파일의 Identity 라우팅을 고치지 않는다 |
| — | migration | 병합할 때 `app` Flyway 버전 중복을 확인한다. 새 번호는 병합 시점의 양쪽 파일 목록을 보고 정한다. **2026-09-23 현재 dev와 Blockchain 흐름이 V26·V27을 서로 다른 내용으로 쓰고 있다**(dev: `raise_studio_model_prices`, `create_prompt_unlocks` / Blockchain: `make_studio_settle_hash_case_insensitive`, `create_artwork_registration_inbox`). dev 쪽은 적용됐을 수 있어 Blockchain 쪽이 V28·V29로 옮길 것으로 보고, Identity outbox는 V30을 쓴다 |
| — | 공유 파일 | Blockchain 흐름은 옛 보안 클래스 경로와 `UserRepository` 직접 import를 새로 추가하지 않는다 |

## 7. Gateway·배포

- **기본 경로는 `app`이다.** `infra/nginx/msa.conf`에 `legacy_app` 폴백이 있다(Blockchain 흐름 `00b45fe`). 커밋 7에서 `identity_service` upstream을 `identity-service:8081`로 바꾸고, 그 upstream으로 가는 경로를 아래로 좁혔다(§6.3 B4). 같은 경로의 메서드 분리는 `map $request_method`로 한다.
- 라우트:

| 외부 경로 | 대상 |
| --- | --- |
| `/api/auth/**` (단 `/api/auth/local/**` 제외) | identity-service |
| `= /api/users/me` (GET·PATCH) | identity-service |
| `= /api/users/me/wallet` **PATCH만** | identity-service. 같은 경로의 GET(토큰 내역)은 `app`이라 메서드로 나눈다 |
| `/api/users/me/works`, `/api/users/me/works/**` | `app`(Artwork 소유, 아직 이전 전) |
| 그 밖의 `/api/users/**`, `/api/me/**` | `app` |
| `/internal/**` | 차단(404) |

- **가입 보상 경로는 하나다 (2026-09-23 MSA 1단계):** `app`과 identity-service 어느 쪽이 지갑을 연결하든 같은 트랜잭션에 `identity.wallet-linked.v1`을 기록하고, relay만 Blockchain Service로 보낸다. `app`의 로컬 블록체인 모드는 `20e5a7b`에서 없어졌고, 원격 직접 호출(`RemoteSignupRewardTrigger`)과 보상 없음(`DisabledSignupRewardTrigger`) 구현도 지웠다 — 둘 다 실패·설정 누락 때 보상이 조용히 사라졌다. relay를 아무 데서도 켜지 않으면 이벤트는 PENDING으로 남았다가 켜는 순간 나간다.

- identity-service 환경 변수는 `app`과 **같은 이름**을 쓴다. 같은 `.env`로 두 실행 파일을 띄울 수 있어야 되돌릴 수 있다. 로컬 compose 는 `env_file: ../.env`(선택)로 호스트 `app`과 같은 파일을 읽는다 — 전에는 OAuth 키를 빈 값으로 덮어 gateway 뒤 소셜 로그인이 500 이었다(MSA 2a단계에서 고침). 기본 로케일은 `app`과 같이 `ko_KR`(`spring.web.locale`)

| 변수 | 기본값 | 비고 |
| --- | --- | --- |
| `DB_HOST`, `DB_NAME` | 없음(필수) | `DB_PORT`는 5432 |
| `IDENTITY_DB_USERNAME`, `IDENTITY_DB_PASSWORD` | `DB_USERNAME`, `DB_PASSWORD` | §4.2 전용 계정. 없으면 `app` 계정으로 떨어진다 |
| `REDIS_HOST`, `REDIS_PASSWORD` | 없음(필수) | `REDIS_PORT`는 6379 |
| `JWT_SECRET_BASE64` | 없음(필수) | `app`과 같은 값. 비어 있으면 임의 키가 생겨 `app`이 토큰을 검증하지 못하므로 기본값을 두지 않았다 |
| `SSAFY_*`, `GOOGLE_*`, `KAKAO_*` | `app`과 같음 | 클라이언트 ID가 비어 있으면 해당 로그인 시작이 500이다(기존 동작) |
| `AUTH_COOKIE_SECURE`, `CSRF_COOKIE_SECURE` | `true` | 로컬 HTTP에서만 `false` |
| `MINIO_PUBLIC_ENDPOINT`, `MINIO_ACCESS_KEY`, `MINIO_SECRET_KEY`, `MINIO_BUCKET` | 없음(필수) | 프로필 사진 서명용. `app`과 같은 값. 서명 URL 유효 시간은 `app`처럼 10분 고정 |
| `JWT_ACCESS_SIGNING_ALGORITHM` | `HS256` | `ES256`이면 Access Token을 ES256으로 발급(§5.2 2단계) |
| `JWT_ACCESS_ACCEPT_LEGACY_HS256` | `true` | `false`이면 HS256 Access Token 거절(§5.2 3단계) |
| `JWT_ACCESS_KEY_ID`, `JWT_ACCESS_PRIVATE_KEY`, `JWT_ACCESS_PUBLIC_KEY` | 없음 | ES256 현재 키. 넣으면 ES256 검증을 시작한다(§5.2 1단계). `app`과 같은 값 |
| `JWT_ACCESS_PREVIOUS_KEY_ID`, `JWT_ACCESS_PREVIOUS_PUBLIC_KEY` | 없음 | 키 교체 중인 옛 공개키 |
| `IDENTITY_OUTBOX_RELAY_ENABLED` | `false` | 전달 worker. **한 실행 파일에서만** 켠다(전환기에는 identity-service) |
| `BLOCKCHAIN_SERVICE_BASE_URL`, `AICC_SERVICE_INTERNAL_KEY` | `http://blockchain-service:8084`, 없음 | relay 를 켜면 필수. Blockchain 흐름의 원격 클라이언트와 같은 이름 |
| `BLOCKCHAIN_SERVICE_CONNECT_TIMEOUT`, `BLOCKCHAIN_SERVICE_READ_TIMEOUT` | `2s`, `10s` | |
| `IDENTITY_OUTBOX_RELAY_DELAY`, `IDENTITY_OUTBOX_LEASE_DURATION` | `10s`, `30s` | 임대 시간은 연결+응답 timeout 보다 길어야 한다 |
| `IDENTITY_OUTBOX_RETRY_BASE_DELAY`, `IDENTITY_OUTBOX_RETRY_MAX_DELAY`, `IDENTITY_OUTBOX_BATCH_SIZE` | `10s`, `10m`, `20` | 재시도 간격은 두 배씩 늘어 최대값에서 멈춘다 |
- health: `/actuator/health`. 내부 포트 8081.
- 로컬 compose(`infra/compose.msa.yml`): identity-service는 `compose.yml`이 호스트에 게시한 PostgreSQL·Redis에 `host.docker.internal`로 붙는다. `.env`의 `DB_HOST`·`REDIS_HOST`(localhost)는 호스트 `app`용이라 compose가 덮어쓴다. `JWT_SECRET_BASE64`·`AICC_SERVICE_INTERNAL_KEY`는 필수이며 호스트 `app`과 같은 값을 넣는다. relay는 identity-service에서 켜고(`IDENTITY_OUTBOX_RELAY_ENABLED=true`), 대상은 `http://blockchain-service:8084`다. 쿠키 `Secure`는 로컬 HTTP라 기본 `false`다.
- 호스트 `app`은 `BLOCKCHAIN_REMOTE_ENABLED=true`, `IDENTITY_OUTBOX_RELAY_ENABLED=false`(기본값)로 띄운다.

## 8. 커밋 계획

각 커밋은 바꾼 부분과 관련된 테스트로 검증하고, 전체 테스트는 push 전에 한 번 돌린다.

| # | 내용 | 완료 확인 |
| --- | --- | --- |
| 1 | 이 문서, [결정 기록](../../decisions.md) | — |
| 2 | 공통 검증기를 `shared/common`에 추가, `app`이 사용. 동작 변경 없음(HS256만) | `app` 컴파일, 기존 인증 동작 |
| 3 | `UserRepository` 직접 사용 2곳을 Identity application 서비스로 교체 | `modules/*`·`app` 밖에서 Identity Repository import 0건 |
| 4a | 웹 계층(OAuth·인증 컨트롤러, 인증 Cookie, `/api/users/me`)을 `modules/identity`로 이동. `app`은 그대로 동작 | `app`의 인증 관련 테스트 통과 |
| 4b | identity-service가 공유 DB·Redis로 기동하고 §3.1 경로 응답 | identity-service 기동, §3.1 경로 응답이 `app`과 같다 |
| 4c | `avatars/` 전용 저장소 어댑터로 `ProfileImageUrlProvider` 구현 | identity-service의 `/api/users/me`에 사진 주소 |
| 5a | Refresh DB 상태 재확인과 세션 폐기(§5.5) | 정지 뒤 갱신 거절, 정상 사용자 갱신 유지 |
| 5b | ES256 발급·두 형식 검증(§5.2) | 기존 로그인 유지, 새 토큰 ES256 |
| 6a | `wallet-linked` outbox·relay로 가입 보상 이전(400·409는 별도 오류 상태) | 보상 요청 재전달·중복 제거, 400·409에서 재시도 중단 |
| 6b | 지갑 연결 API(`PATCH /api/users/me/wallet`)를 identity 모듈로 이전 | identity-service가 지갑 연결 처리 |
| — | 내부 API(§6.1)와 `user-created`·`profile-changed` 이벤트 | **MSA 2a단계(2026-09-23)에 구현**. 아래 진행 현황 참고 |
| 7 | Gateway upstream·라우트, compose | 로컬 스택에서 §7 라우트 확인 |

### 진행 현황

| # | 상태 | 비고 |
| --- | --- | --- |
| 1 | 완료 (2026-09-23) | |
| 2 | 완료 (2026-09-23) | `shared/common`의 보안 부품은 Security 의존성이 `compileOnly`다. 쓰는 서비스가 직접 선언한다. 빈 골격 서비스는 Security 없이 그대로 뜬다(health 200 확인) |
| 3 | 완료 (2026-09-23) | 계정 상태 변경은 `UserStatusService`, 상태와 무관한 조회는 `CurrentUserQueryService.findUser`. Identity 밖에서 `identity.domain`·`identity.repository` import 0건. 두 호출처에 기존 테스트가 없어 임시 통합 테스트로 확인하고 지웠다 |
| 4a | 완료 (2026-09-23) | 32개 파일을 패키지 이름 그대로 옮겼다. `UserController`는 `/me` 두 경로만 `CurrentUserController`로 떼어 냈다. 사진 주소는 `ProfileImageUrlProvider` 포트로, 전환기 구현은 `app`의 `ProfileImageService`다. 옮긴 뒤 `@RequestParam` 이름 누락으로 요청 시 500이 나는 문제를 테스트로 잡아 17곳에 이름을 적었다. ID/PW 가입·로그인은 테스트가 없어 임시 통합 테스트로 확인하고 지웠다 |
| 4b | 완료 (2026-09-23) | identity-service가 `modules/identity`로 기동한다. Flyway 없음, `ddl-auto=validate`. 보안 설정은 §3.1 경로만 열고 나머지는 막는다. CORS는 Gateway 몫이라 두지 않았다. 사진 주소는 4c 전까지 비어 있었다(4c에서 해소). 임시 Postgres(`app` migration 30개 적용)·Redis로 실제 기동해 가입·조회·닉네임 수정·로그인·갱신·CSRF 거절·로그아웃, OAuth 시작 302, 맡지 않은 경로 차단, Redis 키 형식이 `app`과 같음을 확인했다 |
| 4c | 완료 (2026-09-23) | `AvatarUrlProvider`가 `users.profile_image` 키를 `app`과 같은 방식(MinIO public 주소, path-style, 10분)으로 서명한다. **`avatars/` 접두사만 서명**하고 다른 키는 사진 없음으로 답한다. 사진 올리기·지우기는 `app`에 남으므로 서명기만 두고 S3 클라이언트는 두지 않았다. 4b의 임시 구현을 지웠다. 임시 MinIO에 사진을 올려 서명 주소로 내려받은 파일이 원본과 같음, `avatars/` 밖 키는 null, 서명 없는 직접 접근은 403임을 확인했다 |
| 5a | 완료 (2026-09-23) | `TokenRefreshService`가 갱신마다 DB 상태를 본다. 기존 `rotate(String)`은 테스트 호환을 위해 남기고 DB 상태를 받는 `rotate(String, TokenSubject)`를 추가했다. DB에 없는 사용자로 갱신하던 `AuthHttpIntegrationTests` 한 건을 실제 사용자로 바꿨다(이번 수정이 막는 바로 그 경우였다). 정지 뒤 갱신 거절·세션 폐기(정지를 풀어도 옛 토큰 재사용 불가)·역할 변경 반영·삭제 사용자 거절·정상 갱신을 임시 통합 테스트로 확인했고, 사용자 요청으로 `RefreshStatusIntegrationTests`로 정식 추가했다 |
| 5b | 완료 (2026-09-23) | ES256 발급·검증을 설정 플래그로 넣었다. 기본값은 HS256이라 동작 변경이 없다. `JwtAuthTokenService`의 기존 5인자 생성자는 테스트 호환을 위해 남겼다. 전환 3단계·키 교체·모르는 키 거절·Refresh 자리의 ES256 거절·모순 설정의 기동 중단을 임시 단위 테스트로 확인하고 지웠다. `openssl`로 만든 실제 키로 identity-service를 띄워 발급 헤더(`ES256`, `kid`)와 Refresh의 HS256 유지, 1단계에서 ES256 수용, 3단계에서 HS256 거절(401)·ES256 수용(200)을 확인했다. 검증 테스트는 사용자 요청으로 `AccessTokenEs256TransitionTest`로 정식 추가했다 |
| 6a | 완료 (2026-09-23) | `identity_outbox`(V30)에 지갑 최초 연결과 같은 트랜잭션으로 `identity.wallet-linked.v1`을 쓰고, `WalletLinkedRelay`가 `/rewards/signup`으로 보낸다. 2xx는 DELIVERED, 400·404·409·422는 FAILED + `IDENTITY_OUTBOX_FAILED` 로그(2026-09-24 에 좁힘: 400 `VALIDATION_FAILED`·`INVALID_REQUEST`, 409 `IDEMPOTENCY_CONFLICT` 처럼 받는 쪽이 준 구체적인 오류 코드가 맞을 때만 FAILED, 404 는 수신 경로 없음·배포 중이라 재시도 — `PermanentRejections`), 나머지(연결 실패·timeout·5xx·401·403·429)는 두 배씩 늘리는 간격으로 재시도한다. 두 플래그 모두 기본 꺼짐이라 동작 변경이 없다. 로컬 블록체인 모드와 outbox를 함께 켜면 기동하지 않는다. 테스트 안에 가짜 Blockchain Service(HTTP 서버)를 띄워 기록·전달·재연결 중복 없음·500 재시도·409 중단·간격 계산·동시 활성화 차단을 임시 테스트로 확인하고 지웠다. `app`·identity 전체 테스트 524개 통과. 검증 테스트는 사용자 요청으로 `WalletLinkedOutboxIntegrationTests`로 정식 추가했다 |
| 6b | 완료 (2026-09-23) | `PATCH /api/users/me/wallet`을 identity 모듈의 `WalletLinkController`로 옮겼다. 연결 뒤 가입 보상은 `SignupRewardTrigger` 포트로 나눴다 — outbox 모드는 아무것도 하지 않고(`OutboxSignupRewardTrigger`), 그 밖은 `app`의 기존 동작(`WalletLinkOrchestrationService` → `LegacySignupRewardTrigger`로 이름만 바꿈)이다. 컨트롤러가 한 곳에만 있어 같은 경로가 두 번 매핑되지 않는다. identity-service는 outbox 모드만 지원해 기본값이 켜짐이고, 끄면 기동하지 않는다. 로컬 모드와 outbox 동시 활성화 차단은 `SignupRewardModeGuard`로 옮겼다. `WalletLinkedOutboxIntegrationTests`가 실제 API로 연결하도록 바꿨다. 기본 모드의 연결·검증 오류·인증·CSRF를 임시 테스트로 확인하고 지웠다. 전체 테스트 527개 통과. identity-service를 띄워 지갑 연결 204·outbox 기록·토큰 내역 GET 차단(403)·outbox를 끄면 기동 실패를 확인했다 **(MSA 1단계에서 바뀜)** `SignupRewardTrigger` 포트와 구현, `SignupRewardModeGuard`·`SignupRewardModeCheck`, `IDENTITY_OUTBOX_WALLET_LINKED_ENABLED`를 지웠다. 지갑 연결은 항상 outbox에 기록한다 |
| 7 | 완료 (2026-09-23) | `identity_service` upstream을 `identity-service:8081`로 바꾸고 §7 라우트로 좁혔다. `/api/auth/local/**`와 그 밖의 `/api/users/**`는 `legacy_app`, `/api/users/me/wallet`은 PATCH만 identity-service다. compose에 identity-service 환경 변수를, `.env.example`에 `JWT_SECRET_BASE64`·`IDENTITY_OUTBOX_RELAY_ENABLED`를 넣었다. `Dockerfile.service`는 이미 모든 모듈을 복사해 바꾸지 않았다. 기존 `location ~ ^/internal; {`는 따옴표 없는 `;`가 지시어를 끝내 nginx가 기동하지 못했다(Blockchain 흐름 설정). 정규식을 따옴표로 감쌌다. 임시 Postgres·Redis와 호스트 `app`(18080)으로 Gateway·identity-service·blockchain-service를 띄워 확인했다: identity 발급 토큰을 `app`이 받고(프로필 200), `app` 개발 로그인 토큰·Refresh를 identity-service가 받는다(`/me`·갱신 200). 지갑 연결 204 뒤 outbox가 1회 시도로 DELIVERED, blockchain-service `blockchain_requests`에 가입 보상 요청이 생겼다. `/internal`·`/internal/**`·`/internal;x`는 404. identity-service를 멈추면 identity 경로 7개만 504이고, 나머지 `/api/users/**`·`/api/auth/local/**`·지갑 GET은 `app`이 응답했다 |

| 2a | 완료 (2026-09-23, MSA 2a단계) | **내부 API:** `IdentityInternalController`(`modules/identity`)가 `GET /internal/v1/users/{id}`·`POST /internal/v1/users/{id}/status` 를 답한다. `aicc.identity.internal-api.enabled` 로 identity-service 만 연다(기본 켜짐, `app` 은 꺼짐 → 404). 키는 컨트롤러 메서드 안에서 `MessageDigest.isEqual` 로 본다. 상태 변경은 `UserStatusService` 를 부르고, 같은 상태 재요청은 성공, 규칙상 갈 수 없는 전이(탈퇴 → 활성)는 409, 모르는 상태는 400. `reason` 은 저장하지 않는다(제재 근거 정본은 Admin). **이벤트:** `identity.user-created.v1`(OAuth 최초 로그인·ID/PW 가입), `identity.profile-changed.v1`(닉네임·상태 실제 변경·사진 설정/삭제)을 변경과 같은 트랜잭션에 `identity_outbox` 로 쓴다. payload 는 공개 필드 여섯 개 + `version` + `createdAt`. `eventId` 는 `identity:profile-changed:<id>:<users.version>` — 사진은 raw SQL 이라 `version = version + 1` 을 같이 올린다. 전달(relay)과 받는 쪽은 2b(사용자 읽기 모델). Admin 제재가 이 계약을 원격으로 부르는 것은 제재 기록과 상태 변경이 한 트랜잭션이라 outbox 없이는 🔴 가 되어 6단계로 미뤘다(결정 기록 #6). `IdentityContractTests` 9건 |

**기준 커밋의 migration 중복:** `app`에 V25가 두 개 있다 — `V25__create_user_sanctions.sql`(dev)과
`V25__create_artwork_registration_inbox.sql`(Blockchain 전환 흐름). 이 상태로는 `app`이 기동할 때
Flyway가 실패하고 통합 테스트도 모두 깨진다. dev의 V25는 dev 스택에 이미 적용됐을 수 있으므로
Blockchain 전환 흐름 쪽 번호를 바꿔야 한다. 이 브랜치에서는 고치지 않는다. 커밋 2의 통합 테스트는
해당 파일을 임시로 다른 번호로 옮겨 실행하고 되돌렸다.

커밋 4a로 `modules/identity`에 OAuth·인증 컨트롤러가 들어왔다. 전환기에 `app`과 identity-service가 같은 컨트롤러를 쓰게 하려는 선택이고, `app`에서 Identity를 걷어낼 때 identity-service로 옮긴다. 패키지 이름을 그대로 두었으므로 `identity.controller`·`identity.dto` 패키지가 전환기 동안 `app`과 모듈 양쪽에 걸쳐 있다.

## 9. 위험과 대응

| 위험 | 대응 |
| --- | --- |
| 전환 순서를 어겨 401 루프 | §5.2 순서. 검증기 배포를 먼저 확인한 뒤 발급 형식을 바꾼다 |
| 두 실행 파일이 같은 테이블에 migration | identity-service는 Flyway를 끈다(§4.1) |
| 롤백 시 세션 유실 | Redis 키·Refresh 비밀키·개인키를 전환기 동안 공유(§4.3, §5.3) |
| `app`에 남은 API가 404 | Gateway 기본 경로를 `app`으로(§7) |
| Blockchain 전환 흐름과 같은 파일 충돌 | 공유 파일 목록(아래)을 커밋 전에 확인하고, Codex 쪽 변경은 푸시된 커밋만 병합으로 받는다 |
| 정지 후 Access Token 잔존 | 최대 15분 허용(§5.5) |
| 내부 API 필터 우회 | 모든 경로에 키 요구(§6.1) |

두 흐름이 같이 고치는 파일: `settings.gradle`, `Dockerfile.service`의 COPY 목록, `infra/compose.msa.yml`, `infra/nginx/msa.conf`, `app/src/main/resources/application.yml`, `SecurityConfig`, `WalletLinkOrchestrationService`, 상위 설계 §10.

## 10. 이 브랜치의 완료 조건

1. §3.1 경로를 identity-service가 처리하고, 경로·Cookie·응답 envelope·오류 형식이 `app`과 같다.
2. Identity 밖 코드가 Identity Repository·Entity를 import하지 않는다.
3. Access Token이 ES256이고 모든 서비스가 공통 검증기로 로컬 검증한다. `app`의 서명키 보유는 §5.3 예외로 문서에 남는다.
4. §6의 내부 API와 이벤트 계약이 있고, Identity 밖 `users` JOIN 이 `user_profiles` 읽기 모델로 바뀌어 있다(2b).
5. 정지된 사용자는 다음 갱신에서 로그아웃된다.

## 11. 미결

| ID | 항목 | 제안 |
| --- | --- | --- |
| D20 | Identity 전환기 DB 공유와 분리 시점 | §4 — 공유 + 테이블 권한, 분리는 §4.4 조건 충족 뒤 |
| D21 | 멘토 컬럼(`is_mentor`, `mentor_*`) 소유권 | **추천안으로 결정(MSA 2b단계, 결정 기록 #10)**: `mentor_*` 는 Mentoring 소유 `mentor_settings`(V35). `is_mentor`(수동 부여 표시)는 공개 프로필 필드라 Identity 에 남긴다 |
| D22 | 서비스 간 이벤트 전달 방식 | **결정(2026-09-23)**: outbox → HTTP relay → inbox를 공통으로 쓴다. envelope는 JSON 계약만 공유(§6.3 B2) |

## 12. 관련 문서

- [MSA 전환 설계](../msa-migration-design.md)
- [Blockchain Service 내부 API 계약](../blockchain-internal-api.md)
- [Identity 기능 안내](README.md)
- [공통 API — Cookie·CSRF·CORS](../../common-api.md)
- [설계 결정](../../decisions.md)
