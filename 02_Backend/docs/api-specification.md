# AICC 전체 API 명세

작성 기준일: 2026-09-14  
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
- JSON의 ID와 토큰 금액은 정밀도 손실을 막기 위해 문자열로 표현하는 것을 원칙으로 한다.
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

예외는 `204 No Content`, OAuth와 Presigned URL redirect, 파일 응답, Actuator 표준 응답이다.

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

현재 인증 도메인 오류는 `NICKNAME_ALREADY_EXISTS`(409), `INVALID_OAUTH_STATE`(400), `SSAFY_AUTHENTICATION_FAILED`(401), `GOOGLE_AUTHENTICATION_FAILED`(401), `KAKAO_AUTHENTICATION_FAILED`(401)이다.

예정 도메인 오류는 `INVALID_PAIR_SELECTION`, `VOTE_SESSION_COMPLETED`, `NOT_ENOUGH_ARTWORKS`, `PAIR_ALREADY_ANSWERED`, `VOTE_SESSION_EXPIRED`, `PAIR_EXPIRED`, `FILE_TOO_LARGE`, `DAILY_CAP_REACHED`, `INSUFFICIENT_BALANCE`, `DUPLICATE_CONTENT`이다. HTTP 상태와 `details` 구조는 구현 전에 별도 확정한다.

### 1.4 인증, Cookie, CSRF

- Frontend는 JWT를 저장하거나 해석하지 않는다. 브라우저는 `credentials: include`로 HttpOnly Cookie를 전송한다.
- Access Cookie: `AICC_ACCESS_TOKEN`, Path `/`, 기본 유효기간 15분.
- Refresh Cookie: `AICC_REFRESH_TOKEN`, Path `/api/auth`, 기본 1일, 로그인 유지 시 14일.
- Cookie는 `HttpOnly`, `SameSite=Lax`이며 local에서는 `Secure=false`, prod에서는 `Secure=true`다.
- 상태 변경 요청(`POST`, `PUT`, `PATCH`, `DELETE`)은 `AICC_XSRF_TOKEN` Cookie 값을 `X-XSRF-TOKEN` header로 함께 보낸다.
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
| 구현 | PATCH | `/api/users/me` | USER + CSRF | 닉네임 수정 |
| 로컬 전용 | POST | `/api/auth/local/login` | 개발 key + CSRF | 로컬 개발 로그인 |
| 구현 | GET | `/api/auth/ssafy/login` | 공개 | SSAFY OAuth 시작 |
| 구현 | GET | `/api/auth/ssafy/callback` | 공개 + state | SSAFY OAuth callback |
| 구현 | GET | `/api/auth/google/login` | 공개 | Google OIDC 시작 |
| 구현 | GET | `/api/auth/google/callback` | 공개 + state | Google OIDC callback |
| 구현 | GET | `/api/auth/kakao/login` | 공개 | Kakao OAuth 시작 |
| 구현 | GET | `/api/auth/kakao/callback` | 공개 + state | Kakao OAuth callback |
| 로컬 전용 | GET | `/dev/auth-test` | 공개 | OAuth·Cookie 진단용 Mock Frontend |
| 로컬 전용 | GET | `/dev/rating-test` | 공개 | Rating 계산기 검증 페이지 |
| 로컬 전용 | GET | `/dev/rating/parameters` | 공개 | Elo 파라미터와 룩업테이블 해시 |
| 로컬 전용 | GET | `/dev/rating/expected` | 공개 | 점수차별 기대승률 조회 |
| 로컬 전용 | POST | `/dev/rating/simulate` | CSRF | 단일 경기 Rating 시뮬레이션 |
| 로컬 전용 | POST | `/dev/rating/replay` | CSRF | 연속 경기 재계산 |
| 로컬 전용 | GET | `/dev/play-test` | 공개 | 투표 세션·Pair 저장소 검증 페이지 |
| 로컬 전용 | GET | `/dev/play/candidates` | 공개 | 가짜 후보 작품 40개 |
| 로컬 전용 | POST | `/dev/play/sessions` | CSRF | Redis 세션 생성 |
| 로컬 전용 | GET | `/dev/play/sessions/{sid}` | 공개 | 세션 상태, 큐 길이, TTL |
| 로컬 전용 | GET | `/dev/play/sessions/{sid}/next` | 공개 | 미소비 Pair 재사용 + 부족분 발급 |
| 로컬 전용 | POST | `/dev/play/sessions/{sid}/consume` | CSRF | Pair 1회 소비 |
| 로컬 전용 | POST | `/dev/play/sessions/{sid}/complete` | CSRF | 세션 완료 |
| 로컬 전용 | GET | `/dev/play/sessions/{sid}/keys` | 공개 | 세션 Redis 키 덤프 |
| 로컬 전용 | POST | `/dev/play/distribution` | CSRF | 추첨 구간 분포와 골드 위치 집계 |

Rating 계산기(`RatingCalculator`, `elo-int-v1`), Pair 추첨기(`PairDrawer`), Redis 세션 저장소(`RedisPlaySessionStore`)는 구현되어 빈으로 등록됐다. 이를 사용하는 업무 API(`/api/play/**`, `/api/rankings/**`)는 구현 예정이며 상세는 [Evaluation API 명세](features/evaluation/api.md)를 따른다.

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
    "status": "ACTIVE"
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
    "status": "ACTIVE"
  }
}
```

인증 Cookie가 없거나 만료되면 `401 UNAUTHENTICATED`다.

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

### 2.8 로컬 Mock Frontend

#### `GET /dev/auth-test`

`local` profile에서만 제공한다. 로컬·SSAFY·Google·Kakao 로그인, 현재 사용자 조회, 닉네임 확인·수정, 토큰 갱신, 로그아웃과 진단 로그 복사를 지원한다. 테스트 로그에는 개발 진단 정보가 포함될 수 있으므로 운영 profile에는 경로가 등록되지 않는다.

#### `GET /dev/rating-test`

`local` profile에서만 제공한다. 실제 `RatingCalculator` 빈을 호출해 Elo 파라미터와 테이블 해시, 단일 경기 시뮬레이션(기술 스펙 실측 예시 프리셋 포함), 점수차별 기대승률, 연속 경기 재계산과 동일성 확인을 제공한다. 뒷단 JSON API는 다음이며 모두 `local` 전용이다.

| Method | Path | 설명 |
|---|---|---|
| GET | `/dev/rating/parameters` | 알고리즘 버전, 초기값, K, 경계, 테이블 SHA-256 |
| GET | `/dev/rating/expected?diffPoints=` | 점수차에 대한 기대승률(ppm) |
| POST | `/dev/rating/simulate` | `{winnerRatingMilli, winnerMatchCount, loserRatingMilli, loserMatchCount}` → 양쪽 전후 값, K, 티어 |
| POST | `/dev/rating/replay` | `{matches:[{winnerId, loserId}]}` → 순서 적용 후 작품별 최종 상태 |

#### `GET /dev/play-test`

`local` profile에서만 제공한다. 실제 `RedisPlaySessionStore`와 `PairDrawer`를 가짜 후보 40개로 돌려 세션 시작, 새로고침 복원(같은 요청에 같은 Pair), 1회 소비 차단, 완료 후 차단, Redis 키·TTL 덤프, 추첨 구간 분포를 확인한다. 개발 도구이므로 Pair 응답에 Rating·창작자를 노출하며 업무 API의 블라인드 규칙과 다르다. 뒷단 API 8개는 2.1 목록에 있고 요청·응답은 [Evaluation API 명세 12절](features/evaluation/api.md)에 있다.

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

### 4.2 주제, 스타일, 태그, 갤러리

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/topics` | 공개 | `status`, `keyword`, `cursor`, `size` → 주제 목록과 작품 수 |
| GET | `/api/topics/{topicId}` | 공개 | 목적, 규칙, 기간, `canSubmit`, `canVote` |
| GET | `/api/topics/{topicId}/artworks` | 공개 | `tag`, `sort`, `cursor`, `size` → 공개 작품 목록 |
| GET | `/api/styles` | 공개 | 스타일 목록 |
| GET | `/api/tags/suggest?with=밤,도시` | 공개 | 함께 사용된 태그를 빈도순 반환 |
| GET | `/api/artworks` | 공개 | `style`, `tags`, `sort`, `cursor` → 작품 목록 |
| GET | `/api/artworks/{artworkId}` | 공개/소유자 | 공개 메타데이터, 이미지, 태그; 권한 없는 원문 prompt 제외 |

스타일 응답 초안:

```json
{
  "data": [{
    "id": "style-1",
    "name": "시네마틱",
    "slug": "cinematic",
    "sortOrder": 1,
    "isActive": true,
    "workCount": 42
  }]
}
```

작품 카드 초안은 `workId`, `thumbUrl`, `width`, `height`, `styleId`다. 작품 상세는 creator, 대표·보조 스타일, hashtag, description, rating, matchCount, winRate, styleRank, prompt 공개 상태, 검수 상태, 숨김 여부, 소유 여부, 생성 시각을 포함한다.

### 4.3 작품 업로드와 내 작품

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| POST | `/api/artworks` | USER + CSRF | 파일 정보와 작품 정보 → `UPLOAD_PENDING`, Presigned PUT URL·필수 header |
| POST | `/api/topics/{topicId}/artworks` | USER + CSRF | Topic 출품용 `UPLOAD_PENDING` 작품 생성 |
| POST | `/api/artworks/{artworkId}/upload-complete` | 소유자 + CSRF | S3 객체 크기·MIME 확인 후 `ACTIVE` 전이 |
| GET | `/api/users/me/artworks` | USER | 본인 작품과 분석 상태 |
| GET | `/api/artworks/{artworkId}/prompt` | 소유자/열람권 | 비공개 prompt 원문. 첫 구현은 소유자만 허용 |
| GET | `/api/artworks/{artworkId}/analysis` | 소유자 | 분석 job 상태, 태그, 재시도 가능 여부 |
| POST | `/api/users/me/artworks/{artworkId}/hidden` | 소유자 + CSRF | `{isHidden}` → 숨김 상태 |

업로드는 Backend에 파일 본문을 보내는 방식이 아니라 생성 API → Object Storage 직접 PUT → 완료 API의 3단계로 설계한다.

### 4.4 AI Studio

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/studio/models` | USER | 생성 모델, 단가, 지원 비율·해상도, 활성 상태 |
| POST | `/api/studio/generate` | USER + CSRF | 모델, prompt, negative prompt, 비율, 해상도 → `202` job |
| GET | `/api/studio/jobs/{jobId}` | USER | 생성 job의 `queued/running/done/failed` 상태 |
| POST | `/api/studio/upload` | USER + CSRF | `multipart/form-data` 파일 업로드 → 작품 초안 |
| GET | `/api/studio/creations` | USER | 오늘 생성·업로드한 작품 초안 |
| GET | `/api/studio/works/{workId}/classification` | 소유자 | AI 스타일·태그·안전성 분류 결과 |
| POST | `/api/studio/works/{workId}/submit` | 소유자 + CSRF | 작품 출품 |

지원 비율 초안은 `1:1`, `4:5`, `3:2`, `16:9`, `9:16`, 해상도는 `1024`, `1536`, `2048`이다. 모델별 지원 조합과 가격은 서버가 반환한다.

### 4.5 평가와 보상

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/play/demo` | 공개 | 로그인 전 체험용 블라인드 Pair |
| GET | `/api/play/availability` | USER | 스타일별 작품 수, 최대 Pair, 가능 여부와 사유 |
| GET | `/api/play/today` | USER | 오늘 완료 Pair, 획득 토큰, 일일 한도 |
| POST | `/api/play/start` | USER + CSRF | `{styleId,mode,targetPairs}` → Redis TTL session |
| GET | `/api/play/{sessionId}/next?count=3` | USER | 미완료 Pair 재사용 또는 다음 블라인드 Pair 묶음 |
| POST | `/api/play/{sessionId}/pick` | USER + CSRF | `{pairId,winnerId,elapsedMs}` → `{donePairs}` |
| POST | `/api/play/{sessionId}/finish` | USER + CSRF | 완료 조건 검증, 결과와 멱등 보상 |
| GET | `/api/artworks/{artworkId}/rating` | 공개 | Rating, 비교 수, 알고리즘 버전 |
| POST | `/api/games/sets` | USER + CSRF | `{gameType,styleId}` → 확정 Snapshot 기반 안목 게임 세트와 문항 |
| POST | `/api/games/sets/{setId}/answers` | USER + CSRF | `{questionNo,answerWorkId}` → 정답 여부와 실제 Rating |
| POST | `/api/games/sets/{setId}/finish` | USER + CSRF | 세트 완료, 정답 수, 멱등 보상 요청 |

`next` 응답의 작품에는 `workId`, `mediumUrl`, `width`, `height`만 포함해 창작자·rating·tag·prompt를 투표 종료 전 노출하지 않는다. `finish`에서 완료 Pair 수, 획득 토큰, 잔액, 보상 보류 사유, 선택한 작품과 창작자 정보를 반환한다. Token 연동 전까지 획득 토큰과 잔액은 0이고 보류 사유는 `REWARD_NOT_CONNECTED`다.

`/api/users/me/missions/daily`는 기능목록의 TKN-02·TKN-03이 일일 미션 개념을 대체했으므로 제거했다. 요청·응답 JSON, 오류 코드, Redis·DB 모델은 [Evaluation 설계](features/evaluation/README.md) 7절을 따른다.

### 4.6 랭킹과 시즌

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/rankings/artworks` | 공개 | `style`, `cursor`, `limit` → 작품 랭킹. 경기 20회 이상만 |
| GET | `/api/rankings/creators` | 공개 | `style`, `cursor`, `limit` → 창작자 랭킹. 상위 3작 평균 |
| GET | `/api/rankings/me` | USER | `style` → 내 최고 작품 순위와 직전 Snapshot 대비 변화 |
| GET | `/api/seasons` | 공개 | `style` → 스타일별 Snapshot 목록과 현재 진행 기간 |
| GET | `/api/seasons/{seasonId}` | 공개 | 기간, 상태, payload hash, 봉인 정보 |
| GET | `/api/seasons/{seasonId}/rankings` | 공개 | 확정 순위 entries |

작품 랭킹은 작품 ID, thumbnail, rating, 경기 수, 승률, 창작자, tier를 반환한다. 창작자 랭킹 점수는 자격을 갖춘 상위 3개 작품 rating의 평균이며 작품 3장 미만은 제외한다. `rating`은 1/1000 정수 값을 점수 단위로 절단한 정수이고, 경기 10회 미만이면 null이다. `/api/topics/{topicId}/rankings`는 Topic 보류(2026-09-14 결정)로 함께 보류한다.

### 4.7 토큰과 Prompt 구매

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/tokens/balance` | USER | 잔액, provider, 기준 시각 |
| GET | `/api/tokens/transactions` | USER | `cursor`, `size`, 상태 filter → 거래 내역 |
| POST | `/api/artworks/{artworkId}/prompt-purchases` | USER + CSRF | 서버 가격 기준 멱등 구매. 처리 중이면 `202` |

잔액 부족 시 `INSUFFICIENT_BALANCE`와 `{required,balance}` details를 반환하는 계약을 제안한다.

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
| POST | `/api/admin/topics` | ADMIN + CSRF | Topic 생성 |
| POST | `/api/admin/topics/{topicId}/publish` | ADMIN + CSRF | Topic 공개 상태 전이 |

범용 상태 변경 endpoint보다 `publish`처럼 의미가 드러나는 행동 endpoint를 사용한다.

## 5. 경로 확정이 필요한 항목

Backend 설계와 Frontend 초안 사이에 다음 차이가 있다. 구현 전에 한 경로로 통일하고 나머지는 제거해야 한다.

| 기능 | Backend 설계 | Frontend 초안 | 권장 기준 |
|---|---|---|---|
| 내 정보 | `/api/users/me` | `/api/me` | 이미 구현된 `/api/users/me` |
| 작품 | `/api/artworks` | `/api/works` | 도메인 명칭인 `/api/artworks` |
| 내 작품 | `/api/users/me/artworks` | `/api/me/works` | `/api/users/me/artworks` |
| 작품 랭킹 | `/api/rankings/artworks` | `/api/rank/works` | `/api/rankings/artworks`로 확정. Topic 범위 랭킹은 Topic 보류와 함께 보류 |
| 창작자 랭킹 | 미정 | `/api/rank/users` | `/api/rankings/creators` 제안 |
| 내 랭킹 | 미정 | `/api/rank/me` | `/api/rankings/me` 제안 |
| OAuth | `/api/auth/{provider}/login` GET | `/api/auth/oauth/{provider}` POST | 이미 구현된 GET redirect 흐름 |

이 문서의 구현 예정 표는 일관성을 위해 `users`, `artworks`, `rankings` 복수 명사 경로를 우선 사용했다.

## 6. 구현 순서

1. 인증 API와 Frontend의 `/api/me`, OAuth mock 경로를 현재 구현 계약에 맞춘다.
2. Topic·Style·Artwork 조회와 Presigned upload를 구현한다.
3. 평가 session, Pair 소비, rating, 일일 보상을 구현한다.
4. 랭킹·시즌과 token 원장을 구현한다.
5. Prompt 구매, 멘토링, Portfolio를 구현한다.
6. Snapshot과 Vote proof 등 블록체인 검증 API를 구현한다.
7. AI Studio 생성·분류 API와 관리자 운영 API를 확정한다.

관련 설계 문서: [API 설계](api-design.md), [Frontend 계약](frontend-api-contract.md), [공통 API](common-api.md), [Sprint 계획](sprint-plan.md)
