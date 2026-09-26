# AICC 전체 API 명세

작성 기준일: 2026-09-21
업무 API Base URL: `http://localhost:8080` (local), 배포 환경은 동일한 `/api` 경로 사용

이 문서는 현재 Backend 코드와 프로젝트 설계 문서를 합친 전체 API 목록이다. 상태가 **구현**인 항목만 지금 호출할 수 있다. **로컬 전용**은 `local` profile에서만 제공하며, **구현 예정** 항목의 경로와 필드는 구현 과정에서 변경될 수 있다.

## 1. 공통 규칙

### 1.1 상태와 경로

| 상태 | 의미 |
|---|---|
| 구현 | 현재 Controller와 DTO가 존재하며 호출 가능 |
| 로컬 전용 | `local` profile에서만 Bean과 경로가 등록됨 |
| 구현 예정 | 설계 또는 Frontend 계약 초안만 있고 Backend Controller는 없음 |

- 외부 업무 API prefix는 `/api`이며 `/api/v1`을 사용하지 않는다.
- 응답의 이미지 URL은 **원본이 아니라 화면용 파생본**이다(V20). `thumbUrl`은 긴 변 512px, `mediumUrl`은 긴 변 1024px JPEG의 Presigned GET이다. 원본은 `GET /api/works/{workId}/download`에서만 나간다. 파생본이 없는 작품(V20 이전 등록, 파생 생성 실패)은 원본으로 떨어지므로 URL이 끊기지는 않는다.
- 응답의 영속 ID는 문자열로 표현한다. 일부 등록 요청의 ID는 현재 DTO 계약에 따라 JSON number이며, 토큰 보상 값도 현재 `long` DTO에 따라 JSON number다.
- 시간은 UTC ISO-8601 문자열을 사용한다. 예: `2026-09-14T02:25:19.949Z`
- 목록 API는 가능한 한 cursor pagination을 사용한다.

### 1.2 성공 응답

일반 JSON 응답은 `data` envelope로 감싼다.

```json
{
  "data": {}
}
```

Cursor 목록은 다음 구조를 사용한다. `total`은 화면에 전체 개수가 필요한 API에서만 제공할 수 있다.

```json
{
  "data": {
    "items": [],
    "nextCursor": null,
    "hasNext": false,
    "total": 0
  }
}
```

예외는 `204 No Content`, OAuth redirect, 작품 다운로드 redirect, Presigned URL 요청, 파일 응답과 Actuator 표준 응답이다.

### 1.3 오류 응답

```json
{
  "code": "VALIDATION_FAILED",
  "message": "요청 값이 올바르지 않습니다.",
  "traceId": "23571fb8-6b2f-4ecb-9fd0-676cf2344347",
  "fields": [],
  "details": null
}
```

현재 공통 오류 코드는 다음과 같다.

| HTTP | code | 의미 |
|---:|---|---|
| 400 | `INVALID_REQUEST` | 요청 형식 오류 |
| 400 | `VALIDATION_FAILED` | Bean Validation 실패 |
| 401 | `UNAUTHENTICATED` | 로그인 필요 또는 유효하지 않은 인증 토큰 |
| 403 | `FORBIDDEN` | 권한 부족 또는 CSRF 검증 실패 |
| 404 | `RESOURCE_NOT_FOUND` | 리소스 없음 |
| 405 | `METHOD_NOT_ALLOWED` | 지원하지 않는 HTTP method |
| 409 | `CONFLICT` | 현재 상태와 요청이 충돌 |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | 지원하지 않는 Content-Type |
| 429 | `RATE_LIMITED` | 요청 한도 초과 |
| 500 | `INTERNAL_SERVER_ERROR` | 처리되지 않은 서버 오류 |
| 503 | `EXTERNAL_SERVICE_UNAVAILABLE` | OAuth 등 외부 서비스 연결 실패 |

현재 인증 도메인 오류는 `NICKNAME_ALREADY_EXISTS`(409), `WALLET_ALREADY_LINKED`(409), `WALLET_MISMATCH`(409), `INVALID_OAUTH_STATE`(400), `SSAFY_AUTHENTICATION_FAILED`(401), `GOOGLE_AUTHENTICATION_FAILED`(401), `KAKAO_AUTHENTICATION_FAILED`(401)이다.

현재 작품 도메인 오류는 다음과 같다.

| HTTP | code | 의미 |
|---:|---|---|
| 400 | `INVALID_IMAGE` | 이미지 형식이 올바르지 않음 |
| 400 | `IMAGE_TOO_SMALL` | 이미지의 짧은 변이 1024px 미만 |
| 409 | `UPLOAD_OBJECT_NOT_FOUND` | 업로드 완료 시 Storage 객체가 없음 |
| 409 | `UPLOAD_DECLARATION_MISMATCH` | 사전 선언한 MIME·크기와 실제 객체가 다름 |
| 409 | `DUPLICATE_CONTENT` | 같은 사용자가 동일한 이미지 콘텐츠를 이미 등록함 |
| 409 | `REVIEW_NOT_PENDING` | 검수 대기 중이 아닌 작품에 승인·반려를 시도함 |
| 410 | `UPLOAD_EXPIRED` | 15분의 업로드 가능 시간이 만료됨 |
| 413 | `FILE_TOO_LARGE` | 이미지가 10MB를 초과함 |
| 415 | `UNSUPPORTED_IMAGE_TYPE` | PNG, JPEG, WebP가 아닌 이미지 |

현재 평가 도메인 오류는 `STYLE_NOT_FOUND`(404), `NOT_ENOUGH_ARTWORKS`(409), `VOTE_SESSION_EXPIRED`(410), `VOTE_SESSION_COMPLETED`(409), `PAIR_EXPIRED`(410), `INVALID_PAIR_SELECTION`(400), `PAIR_ALREADY_ANSWERED`(409)이다. 게임 관련 오류와 `INSUFFICIENT_BALANCE`는 해당 기능 구현 전까지 예정 계약이다.

### 1.4 인증, Cookie, CSRF

- Frontend는 JWT를 저장하거나 해석하지 않는다. 브라우저는 `credentials: include`로 HttpOnly Cookie를 전송한다.
- Access Cookie: `AICC_ACCESS_TOKEN`, Path `/`, 기본 유효기간 15분.
- Refresh Cookie: `AICC_REFRESH_TOKEN`, Path `/api/auth`, 기본 1일, 로그인 유지 시 14일.
- Cookie는 `HttpOnly`, `SameSite=Lax`이며 local에서는 `Secure=false`, prod에서는 `Secure=true`다.
- 상태 변경 요청(`POST`, `PUT`, `PATCH`, `DELETE`)은 현재 환경의 CSRF Cookie 값을 `X-XSRF-TOKEN` header로 함께 보낸다. Cookie 이름은 local·prod에서 `AICC_XSRF_TOKEN`, dev 배포에서 `AICC_DEV_XSRF_TOKEN`이다. Header 이름은 모든 환경에서 동일하다.
- `GET /api/users/me` 응답을 클라이언트 로그인 상태의 기준으로 사용한다.
- 공개: `/api/auth/**`, 아래 표에서 공개로 표시한 조회 API.
- USER: 로그인 필요. ADMIN: `ROLE_ADMIN` 필요.
- CORS 허용 origin은 환경변수로 관리하며 credential 요청을 허용한다.
- Rate limit 정책과 수치는 아직 구현되지 않았다.

## 2. 현재 구현된 API

### 2.1 전체 목록

| 상태 | Method | Path | 인증 | 설명 |
|---|---|---|---|---|
| 구현 | GET | `/api/system/status` | 공개 | Controller-Service-Repository-DB smoke 확인 |
| 구현 | GET | `/api/auth/check-nickname` | 공개 | 닉네임 중복 확인 |
| 구현 | POST | `/api/auth/refresh` | Refresh Cookie | 토큰 회전 |
| 구현 | POST | `/api/auth/logout` | 공개, Cookie 선택 | Refresh Session 폐기와 Cookie 만료 |
| 구현 | GET | `/api/users/me` | USER | 현재 사용자 조회 |
| 구현 | GET | `/api/users/me/profile` | USER | 내 프로필. 성적·활동·최근 작품·토큰 잔액 |
| 구현 | GET | `/api/users/me/settings` | USER | 내 정보(공개 범위·알림·멘토·프롬프트 기본값) |
| 구현 | PATCH | `/api/users/me/settings` | USER + CSRF | 보낸 칸만 수정 |
| 구현 | GET | `/api/users/me/wallet` | USER | 토큰 내역. `reason`·`page`·`size`(최대 50). **최근 1000건까지만** 쪽으로 볼 수 있고 `page×size>1000` 이면 400 `INVALID_REQUEST`(§2.11) |
| 구현 | GET | `/api/me/profile` · `/me/settings` · `/me/wallet` | USER | 전환기 별칭. 프론트는 `/api/users/me/*` 로 옮겼다(`ebc7040`). 새 프론트가 dev·prod 에 배포되고 접근 로그에 이 경로가 없으면 지운다(`msa-stage6-remaining.md` §7) |
| 구현 | PATCH | `/api/users/me` | USER + CSRF | 닉네임 수정 |
| 구현 | PATCH | `/api/users/me/wallet` | USER + CSRF | 최초 지갑 주소 연결 |
| 로컬 전용 | POST | `/api/auth/local/login` | 개발 key + CSRF | 로컬 개발 로그인 |
| 구현 | GET | `/api/auth/ssafy/login` | 공개 | SSAFY OAuth 시작 |
| 구현 | GET | `/api/auth/ssafy/callback` | 공개 + state | SSAFY OAuth callback |
| 구현 | GET | `/api/auth/google/login` | 공개 | Google OIDC 시작 |
| 구현 | GET | `/api/auth/google/callback` | 공개 + state | Google OIDC callback |
| 구현 | GET | `/api/auth/kakao/login` | 공개 | Kakao OAuth 시작 |
| 구현 | GET | `/api/auth/kakao/callback` | 공개 + state | Kakao OAuth callback |
| 로컬 전용 | GET | `/dev/auth-test` | 공개 | 인증과 작품 업로드·조회 확인 화면 |
| 로컬 전용 | GET | `/dev/blockchain-test` | 공개 | MetaMask와 사용자 지갑 연결 검증 화면 |
| 구현 | GET | `/api/styles` | 공개 | Style 목록과 공개 작품 수 |
| 구현 | GET | `/api/tags/suggest` | 공개 | Hashtag 추천 |
| 구현 | GET | `/api/works` | 공개 | 공개 작품 목록. `sort=recent`(기본) 또는 `sort=rating`(경기 20회 이상만) |
| 구현 | GET | `/api/works/{workId}` | 공개, Cookie 선택 | 공개 작품 상세와 소유 여부. Rating·경기 수·승률·스타일 순위 포함(커밋 7-5) |
| 구현 | GET | `/api/works/{workId}/download` | 공개 | 원본 파일명으로 다운로드하는 Presigned URL로 redirect |
| 구현 | GET | `/api/works/{workId}/provenance` | 공개 | WorkRegistry 요청·트랜잭션·컨펌 및 온체인 workId 조회 |
| 구현 | POST | `/api/works` | USER + CSRF | 작품 등록 준비와 Presigned PUT URL 발급 |
| 구현 | POST | `/api/works/{workId}/upload-url` | 소유자 + CSRF | Pending 작품의 Presigned PUT URL 재발급 |
| 구현 | POST | `/api/works/{workId}/upload-complete` | 소유자 + CSRF | Storage 이미지 검증과 AI Job 생성. 끝 상태는 `AI_ANALYSIS_ENABLED`에 따라 `ANALYSIS_PENDING` 또는 `ACTIVE` |
| 구현 | GET | `/api/works/{workId}/analysis` | 소유자 | 최신 분석 Job 상태, 적용 태그, 재시도 가능 여부 |
| 구현 | GET | `/api/admin/works` | ADMIN | 검수 대기열. `tab=pending\|appeal\|done` |
| 구현 | POST | `/api/admin/works/{workId}/decide` | ADMIN + CSRF | 승인·반려. 승인은 AI 태그를 함께 적용한다 |
| 구현 | GET | `/api/admin/users` | ADMIN | 회원 목록. `q`·`filter`. 조립 응답(§2.11) |
| 구현 | POST | `/api/admin/users/{handle}/sanction` | ADMIN + CSRF | 제재 단계 적용. 자기 자신에게는 어떤 단계도 403 `SELF_SANCTION_FORBIDDEN` |
| 구현 | GET | `/api/admin/dashboard` | ADMIN | 운영 대시보드. 조립 응답(§2.11) |
| 구현 | GET | `/api/admin/styles` | ADMIN | 화풍 지표. 조립 응답(§2.11) |
| 구현 | POST | `/api/admin/styles/{styleId}/active` | ADMIN + CSRF | 화풍 켜고 끄기. 바꾼 한 줄을 조립 응답으로 준다 |
| 구현 | GET | `/api/admin/rewards?kind=session\|game&status=` | ADMIN | 보상 청구 상태별 목록(기본 FAILED) |
| 구현 | POST | `/api/admin/rewards/{kind}/{claimId}/retry` | ADMIN + CSRF | 실패 청구를 같은 청구 번호로 다시 보낸다(체인에 이미 있으면 전달로 닫음) |
| 구현 | GET | `/api/admin/mentorings/chain-failures` | ADMIN | 체인에서 REJECTED·VOIDED 로 끝난 멘토링 지급·반환 목록(`threadId`·`kind` RELEASE\|REFUND·`escrowRequestId`·`chainFailureStatus`·`failedAt`·`lastOutcome`, 최대 200건) |
| 구현 | POST | `/api/admin/mentorings/{threadId}/chain-failures/reprocess` | ADMIN + CSRF | 본문 `{reason}`(1~500자). 체인 대조 뒤 미지급일 때만 같은 요청을 다시 연다. 응답 `outcome`: REOPENED·INVESTIGATE(체인이 미지급이 아님 — 바꾸지 않음)·NOT_FAILED·NOT_FOUND. 실패 표시가 없으면 409, 체인을 확인할 수 없으면 503. 감사 기록을 남긴다 |
| 구현 | POST | `/api/works/{workId}/analysis/retry` | 소유자 + CSRF | 최신 Job이 `FAILED`일 때 새 revision을 생성하고 `202` 반환 |
| 구현 | GET | `/api/works/{workId}/rating` | 공개 | 작품 Rating·경기 수·승률·티어. 10회 미만은 측정 중 |
| 구현 | GET | `/api/rankings/works` | 공개 | 스타일별 작품 랭킹. 경기 20회 이상, cursor 페이지 |
| 구현 | GET | `/api/rankings/creators` | 공개 | 스타일별 창작자 랭킹. 상위 3작 평균, 숨긴 작품도 점수에 포함 |
| 구현 | GET | `/api/rankings/monthly/works` | 공개 | 스타일별 **월별** 작품 랭킹. 그 달 경기만으로 1000부터 다시 계산한 Elo |
| 구현 | GET | `/api/rankings/monthly/creators` | 공개 | 같은 규칙의 창작자 월별 랭킹. 상위 3작 평균 |
| 구현 | GET | `/api/rankings/me` | USER | 내 최고 작품 순위와 남은 경기 수. `delta`는 커밋 8까지 null |
| 구현 | GET | `/api/play/availability` | USER | 스타일별 후보 수와 투표 가능 여부 |
| 구현 | GET | `/api/play/today` | USER | 오늘(KST) 저장된 투표 수와 토큰 현황 |
| 구현 | GET | `/api/play/demo` | 공개 | 비로그인 체험용 블라인드 Pair |
| 구현 | POST | `/api/play/start` | USER + CSRF | Redis TTL 투표 세션 생성 |
| 구현 | GET | `/api/play/{sessionId}/next` | USER | 미소비 Pair 재사용 + 부족분 발급 |
| 구현 | POST | `/api/play/{sessionId}/pick` | USER + CSRF | 선택 저장과 양쪽 Rating 갱신 |
| 구현 | POST | `/api/play/{sessionId}/finish` | USER + CSRF | 세션 완료, 결과 공개, 멱등 보상 청구 |
| 로컬 전용 | GET | `/dev/play-test` | 공개 | 실제 투표→완료→보상 업무 API 수동 검증 페이지 |
| 로컬 전용 | GET | `/dev/studio/ping` | 공개 | GPU 작업 큐 왕복 1회(`ops.health`). 터널·브로커·워커·AI를 한 번에 본다 |
| 로컬 전용 | GET | `/dev/studio/models-diff` | 공개 | AI 레지스트리 카탈로그와 `studio_models` 시드 대조 |

투표 세션 업무 API(`/api/play/**`)는 커밋 6, Rating·랭킹 조회(`/api/works/{workId}/rating`, `/api/rankings/**`)는 커밋 7-1~7-4로 구현됐다. `GET /api/rankings/me`만 로그인이 필요하며 공개 목록보다 앞에서 잡는다. gallery 상세에 Rating을 채우는 연동은 커밋 7-5다. 상세는 [Evaluation API 명세](features/evaluation/api.md)를 따른다.

### 2.2 시스템 상태

#### `GET /api/system/status`

DB까지 연결되는 smoke API다.

**200**

```json
{
  "data": {
    "status": "UP"
  }
}
```

### 2.3 닉네임

#### `GET /api/auth/check-nickname?value={nickname}`

| Query | 필수 | 설명 |
|---|---|---|
| `value` | 예 | 확인할 닉네임 |

**200**

```json
{
  "data": {
    "available": false,
    "reason": "이미 사용 중인 닉네임입니다."
  }
}
```

사용 가능하면 `available=true`, `reason=null`이다.

#### `PATCH /api/users/me`

로그인과 CSRF header가 필요하다. 닉네임은 공백이 아니어야 하며 2~12자다.

```json
{
  "nickname": "새닉네임"
}
```

**200**

```json
{
  "data": {
    "id": "2",
    "nickname": "새닉네임",
    "role": "USER",
    "status": "ACTIVE",
    "walletAddress": "0x1234567890abcdef1234567890abcdef12345678"
  }
}
```

중복이면 `409 NICKNAME_ALREADY_EXISTS`, 형식이 맞지 않으면 `400 VALIDATION_FAILED`를 반환한다.

### 2.4 현재 사용자

#### `GET /api/users/me`

**200**

```json
{
  "data": {
    "id": "2",
    "nickname": "서동호",
    "role": "USER",
    "status": "ACTIVE",
    "walletAddress": null
  }
}
```

인증 Cookie가 없거나 만료되면 `401 UNAUTHENTICATED`다.

#### `PATCH /api/users/me/wallet`

로그인과 CSRF header가 필요하다. `0x` prefix를 포함한 42자 EVM 주소를 받으며 소문자로 정규화해 저장한다. 최초 연결만 허용하고 변경·해제는 지원하지 않는다.

```json
{
  "walletAddress": "0x1234567890abcdef1234567890abcdef12345678"
}
```

성공과 같은 주소 재요청은 모두 `204 No Content`다. 블록체인 연동이 활성화된 환경에서는 지갑 저장이 커밋된 뒤 주소당 한 번의 가입 보상 40 CREW Request를 만들고 listener에 제출한다. 가입 보상 처리 실패는 이미 성공한 지갑 연결을 롤백하거나 API를 실패로 바꾸지 않으며 `blockchain_requests`와 Attempt 상태 및 서버 로그로 추적한다. 현재 계정에 다른 주소가 있으면 `409 WALLET_MISMATCH`, 다른 계정이 사용 중이면 `409 WALLET_ALREADY_LINKED`, 형식 오류는 `400 VALIDATION_FAILED`를 반환한다.

### 2.5 토큰 갱신과 로그아웃

#### `POST /api/auth/refresh`

Refresh Cookie와 CSRF header가 필요하다. 기존 Refresh Session을 폐기하고 Access/Refresh Cookie를 모두 새로 발급한다.

**200**

```json
{
  "data": {
    "accessExpiresAt": "2026-09-14T02:25:19.949Z"
  }
}
```

#### `POST /api/auth/logout`

CSRF header가 필요하다. Refresh Token이 만료됐거나 이미 폐기됐어도 로그아웃은 멱등하게 처리한다.

**204 No Content**

응답 과정에서 Access/Refresh Cookie를 만료한다. SSAFY, Google, Kakao 제공자의 로그인 세션 자체를 종료하지는 않는다.

### 2.6 로컬 개발 로그인

#### `POST /api/auth/local/login`

`local` profile에서만 존재한다. `LOCAL_AUTH_KEY`가 비어 있으면 모든 요청을 거부한다. CSRF header가 필요하다.
다른 profile에서는 404다. MSA 스택에서는 Gateway가 identity-service로 보낸다. app의 전용 DB 계정은 `identity` schema를 볼 수 없다.

```json
{
  "key": "환경변수 LOCAL_AUTH_KEY와 같은 값",
  "rememberMe": false
}
```

**200**

```json
{
  "data": {
    "userId": "1",
    "role": "USER",
    "status": "ACTIVE",
    "newlyCreated": false,
    "accessExpiresAt": "2026-09-14T02:25:19.949Z"
  }
}
```

### 2.7 OAuth 로그인 공통 흐름

로그인은 브라우저 이동으로 시작해야 한다.

```text
GET /api/auth/{provider}/login
  -> 302 제공자 로그인/동의 화면
  -> GET /api/auth/{provider}/callback?code=...&state=...
  -> AICC 인증 Cookie 발급
  -> 302 Frontend 성공 URI
```

로그인 시작 query는 세 제공자가 같다.

| Query | 필수 | 기본값 | 설명 |
|---|---|---|---|
| `nickname` | 아니오 | 제공자 이름 또는 비식별 기본값 | 최초 가입 닉네임 후보 |
| `rememberMe` | 아니오 | `false` | Refresh Token을 14일로 연장 |

Backend는 5분 TTL의 무작위 state를 Redis에 저장하고 제공자별 HttpOnly state Cookie도 설정한다. callback에서는 query state, Cookie state, Redis state를 모두 검증하고 한 번 사용한 state를 소비한다.

Callback 성공 시 환경변수의 로그인 성공 URI로 다음 query를 붙여 `302` 응답한다.

```text
?result=success&provider=google
```

취소, 동의 거부, code 누락, state 불일치, 토큰 교환 실패 시 실패 URI로 redirect한다.

```text
?result=failure&provider=google&reason={안정적인 오류 코드}
```

`code`, OAuth access token, AICC JWT는 성공·실패 redirect URI에 포함하지 않는다.

| Provider | 시작 | Callback | state Cookie | 요청 정보 |
|---|---|---|---|---|
| SSAFY | `GET /api/auth/ssafy/login` | `GET /api/auth/ssafy/callback` | `AICC_SSAFY_OAUTH_STATE` | SSAFY 설정의 사용자 정보 |
| Google | `GET /api/auth/google/login` | `GET /api/auth/google/callback` | `AICC_GOOGLE_OAUTH_STATE` | `openid profile email` |
| Kakao | `GET /api/auth/kakao/login` | `GET /api/auth/kakao/callback` | `AICC_KAKAO_OAUTH_STATE` | Kakao Console 동의 항목 |

Callback 입력은 제공자가 보내는 `code`, `state`, 또는 실패 시 `error`, `error_description`이다. callback은 브라우저 왕복용이므로 Frontend가 직접 호출하지 않는다.

### 2.8 작품 카탈로그와 업로드

#### 이미지 URL의 종류

| 필드 | 크기 | 쓰는 화면 |
|---|---|---|
| `thumbUrl` | 긴 변 512px JPEG | 갤러리 격자, 내 작품, 랭킹 목록, 프로필 최근 작품, 투표 완료 화면 |
| `mediumUrl` | 긴 변 1024px JPEG | 작품 상세, 투표 비교 화면, 업로드 완료 응답, 관리자 검수 |
| (없음) | 원본 | `GET /api/works/{workId}/download` 뿐 |

업로드 완료 시 원본에서 두 파생본을 만들어 저장소에 올린다. **생성 실패는 등록을 막지 않는다** — 그림은 이미 저장소에 있고, 썸네일이 없다고 등록을 거부하면 사용자가 잃는 것이 더 크다. 그때는 해당 URL이 원본을 가리킨다.

형식이 JPEG인 것은 JDK `ImageIO`에 WebP writer가 없어서다. 네이티브 라이브러리를 배포 이미지에 넣는 위험에 비해 얻는 것이 작다 — 줄어드는 양의 대부분은 크기를 줄이는 데서 온다. WebP 업로드는 reader도 없어 파생본이 생기지 않고 원본으로 떨어진다.

#### 공개 조회

| Method | Path | Query | 응답 요약 |
|---|---|---|---|
| GET | `/api/styles` | 없음 | 활성 Style의 `id`, `name`, `slug`, `sortOrder`, `isActive`, 공개 `workCount` |
| GET | `/api/tags/suggest` | `with` 선택, 쉼표 구분 | 최대 5개의 `{tag,count}` 추천 |
| GET | `/api/works` | `style`, `tags`, `sort`, `cursor`, `limit` 선택 | 공개 작품 cursor 페이지 |
| GET | `/api/works/{workId}` | 없음 | 작품 상세. 로그인 Cookie가 있으면 `isMine` 계산 |
| GET | `/api/works/{workId}/download` | 없음 | 원본 다운로드 Presigned URL로 `302` redirect |
| GET | `/api/works/{workId}/provenance` | 없음 | 작품 hash, WorkRegistry 요청·트랜잭션·온체인 확정 상태 |

`GET /api/works`는 현재 `sort=recent`만 지원하며 기본 `limit=20`, 허용 범위는 1~100이다. `tags`는 쉼표로 구분하고 최대 10개까지 지정할 수 있다. 응답은 `items`, `nextCursor`, `hasNext`, `total`을 포함한다.

상세 조회는 `ACTIVE`이면서 숨김 처리되지 않은 작품만 반환한다. Prompt는 공개 범위에 따라 `public`, `for_sale`, `private` 형태로 제한하며 객체 저장소 key는 노출하지 않는다. `for_sale`의 `prompt.price`는 JavaScript 안전 정수 범위를 넘을 수 있으므로 양의 정수 문자열로 반환한다.

#### `GET /api/works/{workId}/provenance`

공개 중인 작품의 원본·메타데이터 hash와 WorkRegistry 등록 진행 상태를 반환한다. 등록 요청이
아직 없으면 `status`는 `NOT_REQUESTED`이고 요청·트랜잭션 필드는 `null`이다. Listener의 202를
받은 `SUBMITTED`는 온체인 확정이 아니며, `CONFIRMED`이면서 `onchainWorkId`와
`onchainConfirmedAt`이 있어야 최종 등록 완료다.

```json
{
  "data": {
    "workId": "12",
    "origin": "uploaded",
    "contentHash": "0x...",
    "metadataHash": "0x...",
    "metadataUri": "s3://aicc-artworks/works/12/metadata-v1.json",
    "requestId": "work:register:12",
    "status": "CONFIRMED",
    "txHash": "0x...",
    "contractAddress": "0x...",
    "blockNumber": 1234,
    "confirmationCount": 3,
    "onchainWorkId": "7",
    "onchainConfirmedAt": "2026-09-21T12:00:00Z"
  }
}
```

#### `POST /api/works`

로그인과 CSRF header가 필요하다. DB에 `UPLOAD_PENDING` 작품을 만들고 15분 동안 유효한 Presigned PUT URL을 반환한다.

```json
{
  "title": "작품 제목",
  "description": "작품 설명",
  "prompt": "generation prompt",
  "model": "model-name",
  "seed": "42",
  "promptVisibility": "PRIVATE",
  "promptPriceRaw": null,
  "primaryStyleId": 1,
  "subStyleIds": [2],
  "hashtags": ["portrait"],
  "file": {
    "filename": "work.png",
    "contentType": "image/png",
    "sizeBytes": 1048576
  }
}
```

`promptVisibility`는 `PUBLIC`, `FOR_SALE`, `PRIVATE` 중 하나다. `FOR_SALE`일 때만 `promptPriceRaw`에 양의 정수 문자열을 넣는다. 보조 Style은 최대 2개, Hashtag는 최대 10개다. 파일은 PNG, JPEG, WebP만 허용하며 최대 10MB다.

#### `POST /api/works/{workId}/upload-url`

작품 소유자와 CSRF header가 필요하다. `UPLOAD_PENDING` 작품의 기존 object key와 선언한 Content-Type을 재사용해 15분 동안 유효한 Presigned PUT URL을 다시 발급하고 `upload_expires_at`을 갱신한다. 요청 body는 없으며 응답 구조는 `POST /api/works`의 업로드 준비 응답과 같다. URL이 만료됐거나 PUT이 실패한 경우 새 작품을 만들지 않고 이 API로 같은 `workId`의 업로드를 재시도한다.

이미 `ACTIVE`인 작품은 `409 UPLOAD_ALREADY_COMPLETED`, 그 밖의 재발급 불가능 상태는 `409 UPLOAD_NOT_REFRESHABLE`을 반환한다. 작품이 없거나 다른 사용자의 작품이면 `404 RESOURCE_NOT_FOUND`다.

#### `POST /api/works/{workId}/upload-complete`

작품 소유자와 CSRF header가 필요하다. Storage 객체의 MIME·크기·실제 이미지 내용을 검증하고 SHA-256을 계산한 뒤 최초 AI 분석 Job을 같은 DB 트랜잭션에서 생성한다. 같은 완료 요청을 다시 보내면 Job을 추가 생성하지 않고 기존 완료 응답을 반환한다. Presigned URL 만료는 PUT 권한의 만료일 뿐 이미 저장된 객체의 완료 기한이 아니므로, 객체 검증에 성공하면 `upload_expires_at`이 지난 뒤에도 완료할 수 있다.

**끝 상태는 `AI_ANALYSIS_ENABLED`에 따라 갈린다.**

| `aicc.ai.enabled` | 응답 `status` | AI Job | 뜻 |
|---|---|---|---|
| `true` | `ANALYSIS_PENDING` | `QUEUED` | 후속 Worker가 FastAPI `/analyze`를 거쳐 `ACTIVE`·`REVIEW_NEEDED`·`REJECTED`로 옮긴다. 이 응답은 분석 완료를 의미하지 않는다 |
| `false` | `ACTIVE` | `SUCCEEDED` (`tagger_model`·`moderator_model` = `disabled`) | 태깅·유해 검사를 **하지 않고** 곧장 공개한다 |

`false` 분기가 필요한 이유는 Job을 넣는 쪽이 스위치와 무관하게 늘 돌고 꺼내는 쪽(`AiAnalysisWorker`)만 `@ConditionalOnProperty(aicc.ai.enabled=true)`이기 때문이다. 분기가 없으면 AI를 끈 환경에서 작품이 `ANALYSIS_PENDING`에 영구히 갇히고, 갤러리·투표·랭킹이 모두 `status = 'ACTIVE'`를 보므로 아무 데도 나오지 않는다.

태그는 비지 않는다. 업로드 1단계(`POST /api/works`)에서 사용자가 고른 대표 화풍과 해시태그가 이미 `TagSource.USER`로 저장돼 있고, AI는 그것을 덮어쓰는 쪽이다.

**`false` 분기에서는 온체인 등록이 일어나지 않는다.** `WorkRegistrationRequestTransaction`이 대표 화풍 Tag의 `source`가 `AI`인 작품만 후보로 잡는다 — 사용자가 스스로 선언한 화풍을 `WorkRegistry`에 기록할 수 없기 때문이다. 이 경로는 ML 없이 도는 로컬·데모용이고, 검사를 실제로 거치는 운영 경로는 `AI_ANALYSIS_ENABLED=true`와 관리자 검토다.

```json
{
  "data": {
    "workId": "15",
    "status": "ANALYSIS_PENDING",
    "mediumUrl": "https://storage.example/presigned-get",
    "width": 1536,
    "height": 1536
  }
}
```

#### `GET /api/works/{workId}/analysis`

작품 소유자만 조회할 수 있다. 업로드 완료 후 최신 revision의 Job을 반환한다. 다른 사용자의 작품, 없는 작품 또는 분석 Job이 아직 없는 작품은 `404 RESOURCE_NOT_FOUND`다. `tags`는 `ACTIVE` 작품에 실제 적용된 Tag만 담고, 검토·차단·대기 중에는 빈 배열이다. moderation 점수·flags와 내부 오류 메시지는 반환하지 않는다.

```json
{
  "data": {
    "workId": "15",
    "artworkStatus": "ANALYSIS_PENDING",
    "jobStatus": "RUNNING",
    "revision": 1,
    "taggingStatus": null,
    "moderationDecision": null,
    "retryable": false,
    "updatedAt": "2026-09-18T12:00:00Z",
    "tags": []
  }
}
```

#### `POST /api/works/{workId}/analysis/retry`

작품 소유자와 CSRF header가 필요하다. 작품이 `ANALYSIS_PENDING`이고 최신 Job이 `FAILED`일 때만 새 revision의 `QUEUED` Job을 생성해 `202`와 위 응답 형식을 반환한다. 연동 실패가 아닌 moderation `review`는 재시도 대상이 아니다. 다른 상태는 `409 ANALYSIS_NOT_RETRYABLE`, AI 분석 비활성화 상태는 `503 AI_ANALYSIS_UNAVAILABLE`다. 동시 요청은 작품 행 잠금과 `(artwork_id, revision)` 제약으로 중복 생성을 막는다.

### 2.9 평가와 세션 보상

| Method | Path | 입력·응답 요약 |
|---|---|---|
| GET | `/api/play/demo?count=3` | 공개 체험 Pair. DB 세션과 Vote를 만들지 않음 |
| GET | `/api/play/availability` | 스타일별 후보 수, 최대 Pair, 가능 여부 |
| GET | `/api/play/today` | KST 기준 오늘 저장된 Pair와 보상 현황 |
| POST | `/api/play/start` | `{styleId,mode,targetPairs}`로 Redis TTL 세션 시작 |
| GET | `/api/play/{sessionId}/next?count=3` | 미소비 Pair를 재사용한 뒤 부족분 발급 |
| POST | `/api/play/{sessionId}/pick` | `{pairId,winnerId,elapsedMs}` 저장과 Rating 반영 |
| POST | `/api/play/{sessionId}/finish` | 세션 완료, 선택 작품 공개, 보상 요청 |

`start`의 `mode`는 `RECOMMENDED`, `RECENT`, `TOP`이고 `targetPairs`는 1~20 또는 `null`이다. 횟수를 지정하면 쌍당 서로 다른 작품 2개가 필요하고, `null`인 계속 모드는 설정된 최소 후보 수(기본 8개)를 적용한다. `sessionId`는 UUID v4다. `next`의 블라인드 작품은 `workId`, `mediumUrl`, `width`, `height`만 포함한다. `pick` 응답은 `{donePairs}`뿐이다.

`finish`는 `pairsDone`, `tokensEarned`, `tokenBalance`, `withheldReason`, `picked`를 반환한다. 블록체인 비활성 환경은 `REWARD_NOT_CONNECTED`, 지갑 미연결은 `WALLET_NOT_LINKED`, 제출·확정 대기는 `REWARD_PENDING`, 결과 불명은 `REWARD_STATUS_UNKNOWN`을 반환한다. 확정된 보상은 `tokensEarned=completedPairs*2`와 `withheldReason=null`로 표현한다. 같은 세션의 반복 `finish`는 동일 `rewardClaimId`의 저장 상태를 반환하며 listener에 중복 제출하지 않는다. 상세 요청·응답과 상태 전이는 [Evaluation API 명세](features/evaluation/api.md)를 따른다.

### 2.11 서버 측 조립 응답 (결정 #37)

토큰 내역, 관리자 회원·대시보드·화풍, 화풍 켜고 끄기·제재 적용의 한 줄 응답은 여러 서비스가 준 조각을 app 이 모은 것이다.
계약 전체는 [조립 API](features/msa-composition-api.md)를 따른다.

- 응답에 `unavailable: string[]` 가 있다. 응답하지 않아 비운 조각의 이름이다 — 토큰 내역은 사유(`STUDIO_GENERATE` 등,
  해시 조회 실패는 `CHAIN_HASH`), 관리자 화면은 서비스(`IDENTITY`·`ARTWORK`·`EVALUATION`·`STUDIO`). 비어 있으면 전부 모았다.
- **비운 칸은 0 이 아니라 `null` 이다.** 관리자 회원의 `works`·`votes`·`goldPassRate`·`secPerPair`, 화풍의 `matches`·
  `avgRating`, 대시보드 `today.uploads`·`today.sessions`·`today.generates`·`queue.review`·`queue.appeals`. 조각을 받았는데 기록이
  없으면 0 이다. 기존 필드는 그대로 있고 값만 null 이 될 수 있다.
- 토큰 내역: 필터가 걸린 사유의 주인이 응답하지 않으면 503. `page×size` 가 1000 을 넘으면 400 `INVALID_REQUEST` — 최근
  1000건까지만 쪽으로 본다(커서 조회는 아직 없다).
- 바탕 조각이 없으면 503 이다 — 회원 목록은 Identity, 화풍은 Artwork. 대시보드는 503 을 내지 않는다.
- 내 프로필·공개 프로필·작품 리포트는 조각 하나라도 응답하지 않으면 503 이다(숫자가 한 문장에 얽힌다). 비공개·없는 사람은 404.

### 2.10 로컬 Mock Frontend

#### `GET /dev/auth-test`

`local` profile에서만 제공한다. 로컬·SSAFY·Google·Kakao 로그인, 현재 사용자 조회, 닉네임 확인·수정, 토큰 갱신, 로그아웃, 작품 업로드·조회를 지원한다. 로그인 뒤에는 공개 갤러리 최근 100개에서 현재 사용자의 작품 수와 스타일별 수를 요약하고, 상세 입력은 접힌 상태로 제공한다. 테스트 로그에는 개발 진단 정보가 포함될 수 있으므로 운영 profile에는 경로가 등록되지 않는다.

#### `GET /dev/blockchain-test`

`local` profile에서만 제공한다. 로그인 사용자 조회, MetaMask 계정 연결, 실제 `PATCH /api/users/me/wallet` 호출과 그에 따른 가입 보상 요청 흐름만 확인한다. 업무 흐름을 우회하던 세션 보상 DB 단독 저장 및 listener 직접 호출 API는 제거했다.

#### `GET /dev/play-test`

`local` profile에서만 제공한다. 현재 로그인 사용자의 실제 `/api/play/availability`, `today`, `start`, `next`, `pick`, `finish`만 호출한다. 스타일별로 현재 사용자의 작품을 제외한 평가 가능 작품 수와 가능한 최대 쌍 수를 먼저 표시하고 사용자가 1쌍 이상 원하는 수를 정해 작품을 직접 선택한다. 정한 수를 `targetPairs`로 전달해 세션을 시작하고 투표한 뒤 `finish`를 호출하여 Vote DB 저장, Redis 완료, 지갑 조회, 멱등 보상 요청의 실제 배포 파이프라인을 확인한다. 제출 직후 `REWARD_PENDING`이면 지급 예정액과 확정 대기 상태를 표시하고, 멱등인 `finish`를 잠시 재조회해 온체인 확정 결과를 반영한다. Redis 단독 완료, 내부 Pair 정보 노출, 추첨 분포 등 업무 흐름을 우회하는 개발 API는 제공하지 않는다.

## 3. 운영·문서 Endpoint

| 상태 | Method | Path | 설명 |
|---|---|---|---|
| 구현 | GET | `/actuator/health` | 운영 상태 확인 정본, Spring Actuator 형식 |
| 구현 | GET | `/actuator/info` | Actuator info. 노출 설정은 존재하나 보안 정책상 현재 공개 허용 경로는 health뿐임 |
| 구현 | GET | `/v3/api-docs/external-api` | 외부 API OpenAPI JSON |
| 구현 | GET | `/v3/api-docs/internal-api` | 내부 API OpenAPI JSON |
| 구현 | GET | `/swagger-ui.html` | Swagger UI |

`/internal/**` 요청은 외부 SecurityFilterChain에서 모두 거부한다.

## 4. 구현 예정 API

아래 API는 기존 Backend 설계와 Frontend schema를 합쳐 정리한 목표 계약이다. 요청·응답이 아직 합의되지 않은 값은 `TBD`로 둔다.

### 4.1 인증 확장

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| POST | `/api/auth/signup` | 공개 + CSRF | `{handle,password,nickname}` → 가입 후 로그인 상태 |
| POST | `/api/auth/login` | 공개 + CSRF | `{handle,password,remember}` → 로그인 상태 |
| GET | `/api/auth/check-id?value=` | 공개 | `{available,reason}` |

일반 ID/Password 인증 도입 여부 자체가 아직 확정되지 않았다. 소셜 로그인은 이미 구현된 `GET /api/auth/{provider}/login` 흐름을 사용한다.

### 4.2 Topic 조회와 출품

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/topics` | 공개 | `status`, `keyword`, `cursor`, `size` → 주제 목록과 작품 수 |
| GET | `/api/topics/{topicId}` | 공개 | 목적, 규칙, 기간, `canSubmit`, `canVote` |
| GET | `/api/topics/{topicId}/works` | 공개 | `tag`, `sort`, `cursor`, `size` → Topic 공개 작품 목록 |
| POST | `/api/topics/{topicId}/works` | USER + CSRF | Topic 출품용 `UPLOAD_PENDING` 작품 생성 |

Style·Hashtag·일반 갤러리와 일반 작품 업로드는 2장의 현재 구현 API를 사용한다.

### 4.3 내 작품과 작품 후속 기능

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/users/me/works` | USER | 본인의 `ACTIVE` 작품과 Rating 요약 |
| GET | `/api/works/{workId}/prompt` | 소유자/열람권 | 비공개 prompt 원문. 첫 구현은 소유자만 허용 |
| GET | `/api/works/{workId}/analysis` | 소유자 | 구현. 최신 분석 job 상태, 공개 적용 태그, 재시도 가능 여부 |
| POST | `/api/works/{workId}/analysis/retry` | 소유자 + CSRF | 구현. 최신 Job이 `FAILED`이고 작품이 `ANALYSIS_PENDING`일 때만 새 revision 생성 |
| PATCH | `/api/users/me/works/{workId}` | 소유자 + CSRF | 구현. 해시태그·설명·프롬프트 공개 범위 부분 수정 |
| POST | `/api/users/me/works/{workId}/hidden` | 소유자 + CSRF | `{isHidden}` → 숨김 상태 |

`GET /api/users/me/works`는 `tab=submitted|archive`, 1부터 시작하는 `page`, `size`(기본 10, 최대 50),
`filter=all|ranked|measuring|review|hidden`, `style`을 받는다. 현재 DB에는 Studio 출품 여부와 AI 검수
상태가 없으므로 `submitted`의 `ACTIVE` 작품만 실제 목록으로 제공하며 `archive`와 `review`는 빈 목록이다.
미완료 `UPLOAD_PENDING` 행을 보관 작품으로 간주하지 않는다. 응답은
`{items,total,page,size}`이고 각 행은 `workId`, `thumbUrl`, 이미지 크기, `styleId`, `status`, Rating 요약,
`isHidden`, `createdAt`을 담는다.

`PATCH /api/users/me/works/{workId}`는 출품한 작품의 메타데이터를 고친다. `description`(500자),
`hashtags`(최대 10개), `promptVisibility`(`PUBLIC`·`FOR_SALE`·`PRIVATE`), `promptPriceRaw`를 받으며
**보낸 필드만 바꾼다.** 빠진 키와 `null`은 「건드리지 말라」는 뜻이고, 비우려면 `description`에는
빈 문자열, `hashtags`에는 `[]`를 보낸다. 응답은 수정 후의 실제 값
`{workId, description, hashtags, promptVisibility, promptPrice}`이며 `promptVisibility`는 **소문자**다 —
해시태그를 서버가 정규화하므로(`#새벽 ` → `새벽`) 화면은 응답을 그대로 그려야 한다. 대표 스타일은
이 경로에 없다(1회 제한과 D19 때문에 실패 사유를 따로 말해야 한다). 오류는 숨김과 같다. 계약 상세는
[작품 상세의 수정·숨김 버튼](features/artwork/work-actions.md)에 있다.

`POST /api/users/me/works/{workId}/hidden`은 `{ "isHidden": true|false }`를 받아 본인의 `ACTIVE`
작품만 숨기거나 다시 공개한다. 같은 상태의 반복 요청은 성공하며 `{ "isHidden": ... }`를 반환한다.
숨긴 작품은 공개 갤러리와 투표 후보에서 제외되지만 기존 경기와 Rating은 유지된다. 다른 사용자의 작품은
존재 여부를 노출하지 않고 `404 RESOURCE_NOT_FOUND`, 활성 상태가 아닌 작품은 `409 CONFLICT`를 반환한다.

### 4.4 AI Studio

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/studio/models` | USER | 생성 모델, 단가, 지원 비율·해상도, 활성 상태 |
| POST | `/api/studio/generate` | USER + CSRF | 모델, prompt, negative prompt, 비율, 해상도 → `202` job |
| GET | `/api/studio/jobs/{jobId}` | USER | 생성 job의 `queued/running/done/failed` 상태 |
| POST | `/api/studio/upload` | USER + CSRF | `multipart/form-data` 파일 업로드 → 작품 초안 |
| GET | `/api/studio/creations` | USER | 오늘(KST) 생성한 작품. 파일 업로드분은 아직 포함하지 않는다 |
| POST | `/api/studio/classify` | USER + CSRF | `multipart/form-data`의 `file` → 출품 전 대표 화풍 미리보기 |
| GET | `/api/studio/works/{workId}/classification` | 소유자 | AI 스타일·태그·안전성 분류 결과 |
| POST | `/api/studio/works/{workId}/submit` | 소유자 + CSRF | 작품 출품 |

지원 비율 초안은 `1:1`, `4:5`, `3:2`, `16:9`, `9:16`, 해상도는 `1024`, `1536`, `2048`이다. 모델별 지원 조합과 가격은 서버가 반환한다.

#### `POST /api/studio/classify` — 출품 전 대표 화풍 미리보기

확인 화면이 제목·프롬프트를 받는 동안 「이 그림은 이 화풍으로 보인다」를 적어 주기 위한 경로다.
**아무것도 저장하지 않는다** — 작품 행도 Storage 객체도 만들지 않는다.

출품 전이라 아직 객체 주소가 없으므로 파일을 그대로 받는다. 요청은
`multipart/form-data`에 `file` 하나이고, 규격 검사는 업로드와 같은 자(10MB 이하, 짧은 변
1024px 이상, PNG·JPEG·WebP)를 쓴다. 여기서 통과한 그림이 출품에서 거부되면 사용자가 이유를
알 수 없기 때문이다.

응답은 `GET /api/works/{workId}/analysis`의 `classification`과 **같은 모양**이다
(프론트 `ClassificationSchema`). 두 화면이 같은 스키마를 읽어야 한편만 바뀌는 일이 없다.

```json
{"data":{"primary":{"styleId":"style-1","confidence":0.9528},"candidates":[],
         "secondary":["subject-3"],"tags":["사실적","인물"],
         "safety":{"verdict":"review","reason":"사람 확인이 필요합니다."},"styleChangeLeft":1}}
```

`aicc.ai.enabled=false`이면 `503 AI_ANALYSIS_UNAVAILABLE`이다. 빈 결과를 주지 않는다 — 화면이
`primary: null`을 「AI가 판단하지 못함」으로 읽어 사용자에게 직접 고르게 하는데, 그것은 판단에
실패한 것이지 기능이 꺼진 것이 아니다.

결과는 이미지 sha256을 열쇠로 캐시에 남고(`aicc:ai:analysis:`, 기본 TTL 1시간), 출품 뒤
`AiAnalysisWorker`가 같은 열쇠로 찾아 쓴다. 같은 그림을 두 번 분석하지 않기 위해서다. 캐시가
비었거나 Redis가 죽었으면 원래대로 분석한다 — 캐시는 빠르게 하는 장치이지 정답의 근거가 아니다.

### 4.5 평가 후속 기능과 게임 보상

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/works/{workId}/rating` | 공개 | Rating, 비교 수, 알고리즘 버전 |
| POST | `/api/games/sets` | USER + CSRF | `{gameType,styleId}` → 확정 Snapshot 기반 안목 게임 세트와 문항 |
| POST | `/api/games/sets/{setId}/answers` | USER + CSRF | `{questionNo,answerWorkId}` → 정답 여부와 실제 Rating |
| POST | `/api/games/sets/{setId}/finish` | USER + CSRF | 세트 완료, 정답 수, 멱등 보상 요청 |

투표 세션 API는 2.9에 구현 계약을 기록한다. 이 절에는 아직 Controller가 없는 Rating 조회와 안목 게임만 둔다. 세션 보상 Chain 연동은 기존 `/api/play/{sessionId}/finish` 계약을 유지하면서 내부 Reward adapter를 교체한다.

### 4.6 랭킹과 시즌

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/rankings/works` | 공개 | `style`, `cursor`, `limit` → 작품 랭킹. 경기 20회 이상만 |
| GET | `/api/rankings/creators` | 공개 | `style`, `cursor`, `limit` → 창작자 랭킹. 상위 3작 평균 |
| GET | `/api/rankings/monthly/works` | 공개 | `style`, `month`(생략 시 이번 달), `cursor`, `limit` → 월별 작품 랭킹. 응답에 `month`·`ongoing` 포함 |
| GET | `/api/rankings/me` | USER | `style` → 내 최고 작품 순위와 직전 Snapshot 대비 변화 |
| GET | `/api/seasons/{seasonId}/rankings` | 공개 | 확정 순위 entries |
| GET | `/api/seasons` | 공개 | `style` → 스타일별 Snapshot 목록과 현재 진행 기간 |
| GET | `/api/seasons/{seasonId}` | 공개 | 시즌 기간, 상태, 봉인 정보 |

작품 랭킹은 작품 ID, thumbnail, rating, 경기 수, 승률, 창작자, tier를 반환한다. 창작자 랭킹 점수는 자격을 갖춘 상위 3개 작품 rating의 평균이며 작품 3장 미만은 제외한다. `rating`은 1/1000 정수 값을 점수 단위로 절단한 정수이고, 경기 10회 미만이면 null이다. `/api/topics/{topicId}/rankings`는 Topic 보류(2026-09-14 결정)로 함께 보류한다.

### 4.7 토큰과 Prompt 구매

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/tokens/balance` | USER | **구현됨(2026-09-21).** `{balance, held, available, provider, asOf}`. `balance`·`available` 은 모를 때 `null` 이고 `provider` 는 `chain`\|`none` 이다 |
| GET | `/api/tokens/transactions` | USER | `cursor`, `size`, 상태 filter → 거래 내역 |
| POST | `/api/works/{workId}/prompt-purchases` | USER + CSRF | 서버 가격 기준 멱등 구매. 처리 중이면 `202` |

잔액 부족 시 `INSUFFICIENT_BALANCE`와 `{required,balance}` details를 반환하는 계약을 제안한다.

`/api/tokens/balance` 는 **0과 「모른다」를 가른다.** 지갑 미연결·주소 미설정은 `null` 이다 —
0으로 내리면 화면이 「토큰이 없다」로 읽고 투표하러 보내는데, 정작 할 일은 지갑 연결이다.
체인 RPC 장애는 `EXTERNAL_SERVICE_UNAVAILABLE`(503)로 올린다. 스튜디오가 이 값으로
생성 버튼을 잠그므로 「모른다」로 뭉개면 장애 동안 유료 게이트가 사라진다.
`held` 는 생성이 잡아둔 홀드 합계이고 `available` 이 그것을 뺀 값이다 — 화면이 빼지 않는다.

`GET /api/users/me` 에는 잔액을 싣지 않는다. 그 경로는 모든 화면이 세션 판정에 쓰는데
거기에 체인을 물리면 RPC 가 흔들릴 때 전원이 로그아웃된다.

### 4.7-1 AI 가이드 프록시

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/coach/taxonomy` | USER | `category` → 질문 기준과 선택지 |
| POST | `/api/coach/parse` | USER + CSRF | 첫 입력 분석 (LLM) |
| POST | `/api/coach/classify` | USER + CSRF | 답변 분류 (LLM) |
| POST | `/api/coach/subject-count` | USER + CSRF | 주어 개수 변환 (LLM) |
| POST | `/api/coach/assemble` | USER + CSRF | 프롬프트 조립 |

AI 서버 `/coach/*` 로 그대로 넘긴다. **저장하지 않고 가공하지 않는다** — 몸통은 ML 이 준
JSON 그대로이고 키 이름을 바꾸지 않는다(스네이크케이스가 그대로 나간다). 봉투만 우리 것이다.
정본은 `docs/coaching-api.md` 이고 응답 모양은 `05_ML/coaching/router.py` 다.

프록시가 필요한 이유는 키다. 셋이 `X-Internal-Key` 를 요구하는데 브라우저에 두면
devtools 에서 그대로 보인다. 읽기 제한은 LLM을 타는 셋(`COACH_LLM_READ_TIMEOUT`, 기본 60초)과
나머지(`COACH_READ_TIMEOUT`, 기본 5초)가 다르다.

### 4.8 멘토링과 Portfolio

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| POST | `/api/mentoring/questions` | USER + CSRF | 본인 자료, 질문 내용, 공개 범위로 질문 생성 |
| POST | `/api/mentoring/questions/{questionId}/answers` | MENTOR + CSRF | 유효한 Mentor가 답변 생성 |
| POST | `/api/mentoring/questions/{questionId}/adoption` | 질문 소유자 + CSRF | `{answerId}` 채택, 같은 질문 소속 검증 |
| GET | `/api/creators/{creatorId}/portfolio` | 공개 | 공개 결과, snapshot 버전, 봉인 상태 |

MENTOR 권한을 role로 둘지 별도 자격으로 둘지는 구현 전에 확정해야 한다.

### 4.9 블록체인 검증

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/chain/sign-payload` | USER | `action`, `amount` → 서명할 payload와 만료 시각 |
| POST | `/api/chain/relay` | USER + CSRF | `{action,payload,signature}` → relay 상태·transaction hash |
| GET | `/api/ranking-snapshots/{snapshotId}/verification` | 공개 | payload hash, schema, chain, contract, transaction, 상태 |
| GET | `/api/votes/{voteId}/proof` | 투표 소유자 | leaf, index, proof, 봉인 정보; 개인정보 제외 |

클라이언트는 Node나 chain에 직접 relay하지 않고 Spring API를 통한다.

### 4.10 관리자

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/admin/works?tab=pending\|appeal\|done` | ADMIN | 검수 대기열. `{items, counts}` |
| POST | `/api/admin/works/{workId}/decide` | ADMIN + CSRF | `{approved, reason, note}`로 승인·반려. 처리한 건을 돌려준다 |
| POST | `/api/admin/topics` | ADMIN + CSRF | Topic 생성 |
| POST | `/api/admin/topics/{topicId}/publish` | ADMIN + CSRF | Topic 공개 상태 전이 |
| POST | `/api/admin/ai/vocabulary/sync` | ADMIN + CSRF | FastAPI vocabulary를 검증해 Tag taxonomy에 추가·갱신·비활성 반영 |

범용 상태 변경 endpoint보다 `publish`처럼 의미가 드러나는 행동 endpoint를 사용한다.

#### 작품 검수 (SC-30)

**업로드 흐름의 마지막 관문이다.** 배포 기본값인 `TAG_ENGINE=clip`에는 유해 판정기가 없어 ML이 `moderation.status=failed`·`decision=review`를 돌려주고, 그래서 올라온 작품이 전부 `REVIEW_NEEDED`로 쌓인다. 여기서 승인하지 않으면 갤러리에 아무것도 올라가지 않는다.

`decide`는 **상태만 바꾸지 않는다.** 승인하면 보류 중 계산해 둔 AI 태그를 `ai_analysis_job_tags`에서 `artwork_tags`로 옮긴다. `AiAnalysisResultService`가 판정이 `allow`로 곧장 `ACTIVE`가 될 때만 태그를 적용하기 때문에, 보류된 작품은 사용자가 선언한 `TagSource.USER` 화풍만 달고 있다. 옮기지 않으면 `WorkRegistrationRequestTransaction`이 대표 화풍 Tag의 `source`가 `AI`인 것만 후보로 잡으므로 **온체인 등록이 영영 일어나지 않는다.** 해시태그는 사용자의 것이므로 남긴다.

| 항목 | 값 |
|---|---|
| 전이 | `REVIEW_NEEDED` → `ACTIVE`(승인) 또는 `REJECTED`(반려) |
| 반려 사유 | `SEXUAL`·`VIOLENCE`·`HATE`·`COPYRIGHT`·`NOT_AI`·`DUPLICATE`·`OTHER`. 반려에는 **필수**이고 없으면 `400 INVALID_REQUEST` |
| 재판정 | 하지 않는다. 이미 처리한 작품은 `409 REVIEW_NOT_PENDING` |
| 기록 | `artwork_review_decisions`(V19). 작품당 한 행이며 누가·언제·왜가 남는다 |

`scores`는 잡의 `response_payload`에서 꺼낸 ML moderation 점수다. **`0`은 「안전하다」가 아니라 「판정이 없다」는 뜻일 수 있다** — `engine=clip`에는 판정기가 없어 점수 자체가 오지 않는다. 이 숫자만으로 승인을 자동화해서는 안 된다.

`appeal`은 늘 `null`이고 `tab=appeal`은 늘 빈 목록이다. 이의신청 테이블이 없다.

```json
{
  "data": {
    "items": [
      {
        "workId": "15",
        "mediumUrl": "https://storage.example/presigned-get",
        "width": 1024,
        "height": 1024,
        "creator": { "handle": "u7", "nickname": "창작자" },
        "styleId": "3",
        "source": "UPLOAD",
        "scores": { "sexual": 0.42, "violence": 0.10, "hate": 0.00 },
        "priorRejections": 0,
        "submittedAt": "2026-09-21T12:00:00Z",
        "appeal": null,
        "decision": null
      }
    ],
    "counts": { "pending": 1, "appeal": 0, "done": 0 }
  }
}
```

Vocabulary 동기화 응답:

```json
{
  "taxonomyVersion": "0.2",
  "createdCount": 27,
  "updatedCount": 7,
  "deactivatedCount": 2,
  "activeCount": 34
}
```

이 API는 `AI_ANALYSIS_ENABLED=true`일 때만 등록된다. FastAPI 호출은 DB 트랜잭션 밖에서 실행하고, 유효한 전체 응답만 하나의 DB 트랜잭션으로 반영한다.

## 5. 경로 기준과 남은 결정

현재 구현된 경로는 다음 기준으로 확정한다. Frontend mock과 후속 API도 이 기준에 맞춘다.

| 기능 | Backend 설계 | Frontend 초안 | 권장 기준 |
|---|---|---|---|
| 내 정보 | `/api/users/me` | `/api/me` | 이미 구현된 `/api/users/me` |
| 작품 | `/api/artworks` | `/api/works` | 이미 구현된 `/api/works` |
| 내 작품 | `/api/users/me/artworks` | `/api/me/works` | 작품 경로와 맞춘 `/api/users/me/works` 제안 |
| 작품 랭킹 | `/api/topics/{id}/rankings` | `/api/rank/works` | 전체/Topic 범위를 분리해 최종 결정 |
| 창작자 랭킹 | 미정 | `/api/rank/users` | `/api/rankings/creators` 제안 |
| 내 랭킹 | 미정 | `/api/rank/me` | `/api/rankings/me` 제안 |
| OAuth | `/api/auth/{provider}/login` GET | `/api/auth/oauth/{provider}` POST | 이미 구현된 GET redirect 흐름 |

Ranking의 전체·Topic 범위와 최종 경로는 Ranking 구현 전에 결정한다.

## 6. 구현 순서

1. 투표 세션 완료 보상과 가입 누적 보상을 Chain listener에 연결한다.
2. 작품 지문 생성과 WorkRegistry 등록 상태를 작품 API에 연결한다.
3. AI Studio 생성·분류가 준비되면 생성 비용 hold와 정산 계약을 확정한다.
4. Rating 조회, 랭킹 Snapshot과 시즌 봉인을 구현한다.
5. 안목 게임, Prompt 구매, 멘토링, Portfolio를 구현한다.
6. Snapshot과 Vote proof 등 블록체인 검증 API를 구현한다.

관련 설계 문서: [API 설계](api-design.md), [Frontend 계약](frontend-api-contract.md), [공통 API](common-api.md), [Sprint 계획](sprint-plan.md)
