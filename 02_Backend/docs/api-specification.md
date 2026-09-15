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

현재 인증 도메인 오류는 `NICKNAME_ALREADY_EXISTS`(409), `INVALID_OAUTH_STATE`(400), `SSAFY_AUTHENTICATION_FAILED`(401), `GOOGLE_AUTHENTICATION_FAILED`(401), `KAKAO_AUTHENTICATION_FAILED`(401)이다.

현재 작품 도메인 오류는 다음과 같다.

| HTTP | code | 의미 |
|---:|---|---|
| 400 | `INVALID_IMAGE` | 이미지 형식이 올바르지 않음 |
| 400 | `IMAGE_TOO_SMALL` | 이미지의 짧은 변이 1024px 미만 |
| 409 | `UPLOAD_OBJECT_NOT_FOUND` | 업로드 완료 시 Storage 객체가 없음 |
| 409 | `UPLOAD_DECLARATION_MISMATCH` | 사전 선언한 MIME·크기와 실제 객체가 다름 |
| 409 | `DUPLICATE_CONTENT` | 같은 사용자가 동일한 이미지 콘텐츠를 이미 등록함 |
| 410 | `UPLOAD_EXPIRED` | 15분의 업로드 가능 시간이 만료됨 |
| 413 | `FILE_TOO_LARGE` | 이미지가 10MB를 초과함 |
| 415 | `UNSUPPORTED_IMAGE_TYPE` | PNG, JPEG, WebP가 아닌 이미지 |

예정 도메인 오류는 `INVALID_PAIR_SELECTION`, `VOTE_SESSION_COMPLETED`, `NOT_ENOUGH_ARTWORKS`, `PAIR_ALREADY_ANSWERED`, `VOTE_SESSION_EXPIRED`, `PAIR_EXPIRED`, `DAILY_CAP_REACHED`, `INSUFFICIENT_BALANCE`이다. HTTP 상태와 `details` 구조는 구현 전에 별도 확정한다.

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
| 로컬 전용 | GET | `/dev/auth-test` | 공개 | 인증과 작품 업로드·조회 확인 화면 |
| 구현 | GET | `/api/styles` | 공개 | Style 목록과 공개 작품 수 |
| 구현 | GET | `/api/tags/suggest` | 공개 | Hashtag 추천 |
| 구현 | GET | `/api/works` | 공개 | 최신순 공개 작품 목록 |
| 구현 | GET | `/api/works/{workId}` | 공개, Cookie 선택 | 공개 작품 상세와 소유 여부 |
| 구현 | GET | `/api/works/{workId}/download` | 공개 | 원본 파일명으로 다운로드하는 Presigned URL로 redirect |
| 구현 | POST | `/api/works` | USER + CSRF | 작품 등록 준비와 Presigned PUT URL 발급 |
| 구현 | POST | `/api/works/{workId}/upload-complete` | 소유자 + CSRF | Storage 이미지 검증과 작품 활성화 |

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

`local` profile에서만 제공한다. 로컬·SSAFY·Google·Kakao 로그인, 현재 사용자 조회, 닉네임 확인·수정, 토큰 갱신과 로그아웃을 지원한다. 로그인 후에는 Style 조회, 작품 등록 준비, MinIO Presigned PUT, 업로드 완료, 작품 상세·갤러리 재조회, 반환 이미지 표시와 원본 다운로드를 한 화면에서 수행한다. 각 단계의 HTTP 상태와 응답을 진단 로그로 보여주며 운영 profile에는 경로가 등록되지 않는다.

### 2.9 Style과 Hashtag

#### `GET /api/styles`

활성·비활성 Style 전체를 표시 순서로 반환한다. `workCount`는 `ACTIVE`이면서 숨김 처리되지 않은 공개 작품 수다.

**200**

```json
{
  "data": [{
    "id": "1",
    "name": "사실적",
    "slug": "style-1",
    "sortOrder": 0,
    "isActive": true,
    "workCount": 42
  }]
}
```

#### `GET /api/tags/suggest?with=야경,도시`

`with`는 쉼표로 구분한 Hashtag code이며 선택 항목은 최대 10개다. 값이 없으면 공개 작품에서 많이 사용된 Hashtag를, 값이 있으면 선택한 모든 Hashtag와 함께 사용된 항목을 최대 5개 반환한다.

**200**

```json
{
  "data": [
    {"tag": "네온", "count": 12}
  ]
}
```

### 2.10 공개 작품 목록

#### `GET /api/works`

`ACTIVE`이면서 숨김 처리되지 않은 작품만 반환한다. 이미지 URL은 private Storage 객체에 대한 짧은 수명의 Presigned GET URL이다. 현재 `thumbUrl`은 별도 축소 이미지가 아니라 업로드된 이미지 객체를 가리킨다.

| Query | 필수 | 기본값 | 설명 |
|---|---|---|---|
| `style` | 아니오 | 전체 | 대표 Style ID |
| `tags` | 아니오 | 전체 | 쉼표로 구분한 Hashtag code. 최대 10개, AND 조건 |
| `sort` | 아니오 | `recent` | 현재 `recent`만 지원. 다른 값은 `400 INVALID_REQUEST` |
| `cursor` | 아니오 | 첫 페이지 | 이전 응답의 불투명 cursor |
| `limit` | 아니오 | `20` | 1~100 |

정렬은 `(created_at DESC, id DESC)`다.

**200**

```json
{
  "data": {
    "items": [{
      "workId": "101",
      "title": "여름밤 도시",
      "thumbUrl": "http://localhost:9000/aicc-artworks/works/1/example.png?...",
      "width": 1024,
      "height": 1200,
      "styleId": "1",
      "creator": {
        "userId": "1",
        "nickname": "도시산책"
      }
    }],
    "nextCursor": null,
    "hasNext": false,
    "total": 1
  }
}
```

### 2.11 공개 작품 상세

#### `GET /api/works/{workId}`

공개 작품의 이미지·창작자·분류·Prompt 공개 상태를 반환한다. Cookie가 유효하고 현재 사용자가 창작자이면 `isMine=true`다. 비로그인 또는 다른 사용자는 `false`다. 공개 대상이 아니거나 존재하지 않으면 `404 RESOURCE_NOT_FOUND`다.

Rating 서비스가 연결되기 전에는 `rating`, `winRate`, `styleRank`가 `null`이고 `matchCount`가 `0`이다. `status`는 현재 공개 검수 상태를 나타내는 `approved`, `isHidden`은 공개 조회 특성상 `false`다.

**200**

```json
{
  "data": {
    "workId": "101",
    "title": "여름밤 도시",
    "mediumUrl": "http://localhost:9000/aicc-artworks/works/1/example.png?...",
    "originalUrl": null,
    "width": 1024,
    "height": 1200,
    "creator": {
      "userId": "1",
      "nickname": "도시산책",
      "profileImage": null,
      "isMentor": false
    },
    "styleId": "1",
    "subStyleIds": ["2"],
    "hashtags": ["야경", "도시"],
    "description": "빛의 대비를 표현",
    "rating": null,
    "matchCount": 0,
    "winRate": null,
    "styleRank": null,
    "prompt": {"visibility": "private"},
    "status": "approved",
    "isHidden": false,
    "isMine": true,
    "createdAt": "2026-09-14T02:25:19.949Z"
  }
}
```

Prompt 응답은 공개 정책에 따라 달라진다.

- `PUBLIC`: `visibility=public`, `text`, `model` 제공
- `FOR_SALE`: `visibility=for_sale`, 정수형 `price` 제공
- `PRIVATE`: `visibility=private`만 제공

### 2.12 작품 다운로드

#### `GET /api/works/{workId}/download`

`ACTIVE`이면서 숨김 처리되지 않은 공개 작품만 다운로드할 수 있다. Backend는 공개 여부를 확인하고 원본 파일명과 MIME이 지정된 10분짜리 Presigned GET URL을 만든 뒤 MinIO로 `302 Found` redirect한다. 이미지 binary는 Backend 메모리를 통과하지 않는다.

```http
GET /api/works/101/download

HTTP/1.1 302 Found
Location: http://localhost:9000/aicc-artworks/works/1/example.png?...
```

MinIO 응답에는 `Content-Disposition: attachment`와 업로드 당시의 원본 파일명이 지정된다. 공개 대상이 아니거나 존재하지 않으면 `404 RESOURCE_NOT_FOUND`다. JSON 성공 envelope는 사용하지 않는다.

### 2.13 작품 업로드

업로드는 작품 등록 준비 → Object Storage 직접 PUT → 업로드 완료의 3단계다. 두 Backend POST 요청에는 로그인 Cookie와 CSRF header가 필요하다.

#### 1단계: `POST /api/works`

```json
{
  "title": "여름밤 도시",
  "description": "빛의 대비를 표현",
  "prompt": "사용자 입력 원문",
  "model": "사용한 모델",
  "seed": "42",
  "promptVisibility": "PRIVATE",
  "promptPriceRaw": null,
  "primaryStyleId": 1,
  "subStyleIds": [2],
  "hashtags": ["야경", "도시"],
  "file": {
    "filename": "city.png",
    "contentType": "image/png",
    "sizeBytes": 2450123
  }
}
```

입력 규칙:

- `title`: 필수, 최대 150자
- `description`: 선택, 최대 500자
- `prompt`: 필수
- `model`: 필수, 최대 150자
- `seed`: 선택, 최대 100자
- `promptVisibility`: `PUBLIC`, `FOR_SALE`, `PRIVATE`
- `promptPriceRaw`: `FOR_SALE`일 때만 양의 정수 문자열로 지정
- `primaryStyleId`: 필수인 활성 Style ID
- `subStyleIds`: 선택, 대표 Style과 중복 없이 최대 2개
- `hashtags`: 선택, 중복 없이 최대 10개
- 파일: PNG/JPEG/WebP, 선언 크기 최대 10MB

**200**

```json
{
  "data": {
    "workId": "201",
    "status": "UPLOAD_PENDING",
    "upload": {
      "method": "PUT",
      "url": "http://localhost:9000/aicc-artworks/works/1/example.png?...",
      "expiresAt": "2026-09-14T02:40:19.949Z",
      "requiredHeaders": {"Content-Type": "image/png"}
    }
  }
}
```

#### 2단계: Presigned URL PUT

`upload.url`로 파일 본문을 직접 전송한다. `requiredHeaders`를 그대로 적용해야 하며 이 요청에는 AICC JSON envelope를 사용하지 않는다.

#### 3단계: `POST /api/works/{workId}/upload-complete`

요청 본문은 없다. 작품 소유자만 완료할 수 있다. Backend는 Storage 객체의 존재, 선언한 MIME·크기, 실제 이미지 형식, 최대 10MB, 짧은 변 1024px 이상을 확인하고 SHA-256과 해상도를 저장한 뒤 작품을 `ACTIVE`로 전환한다. 같은 완료 요청을 다시 보내면 기존 완료 결과를 반환한다.

**200**

```json
{
  "data": {
    "workId": "201",
    "status": "ACTIVE",
    "mediumUrl": "http://localhost:9000/aicc-artworks/works/1/example.png?...",
    "width": 1024,
    "height": 1200
  }
}
```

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
| GET | `/api/users/me/works` | USER | 본인 작품과 분석 상태 |
| GET | `/api/works/{workId}/prompt` | 소유자/열람권 | 비공개 prompt 원문. 첫 구현은 소유자만 허용 |
| GET | `/api/works/{workId}/analysis` | 소유자 | 분석 job 상태, 태그, 재시도 가능 여부 |
| POST | `/api/users/me/works/{workId}/hidden` | 소유자 + CSRF | `{isHidden}` → 숨김 상태 |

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
| GET | `/api/users/me/missions/daily` | USER | 일일 미션 진행도; 조회만으로 DB 행을 만들지 않음 |
| GET | `/api/works/{workId}/rating` | 공개 | Rating, 비교 수, 알고리즘 버전 |

`next` 응답의 작품에는 `workId`, `mediumUrl`, `width`, `height`만 포함해 창작자·rating·tag·prompt를 투표 종료 전 노출하지 않는다. `finish`에서 완료 Pair 수, 획득 토큰, 잔액, 보상 보류 사유, 선택한 작품과 창작자 정보를 반환한다.

### 4.6 랭킹과 시즌

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/topics/{topicId}/rankings` | 공개 | Topic별 잠정/최종 순위와 자격 미달 표시 |
| GET | `/api/rankings/works` | 공개 | `style`, `cursor`, `limit` → 작품 랭킹 |
| GET | `/api/rankings/creators` | 공개 | `style`, `cursor`, `limit` → 창작자 랭킹 |
| GET | `/api/rankings/me` | USER | `style` → 내 최고 작품 순위와 이전 기간 대비 변화 |
| GET | `/api/seasons` | 공개 | 시즌 목록과 현재 시즌 |
| GET | `/api/seasons/{seasonId}` | 공개 | 시즌 기간, 상태, 봉인 정보 |

작품 랭킹은 작품 ID, thumbnail, rating, 경기 수, 승률, 창작자, tier를 반환한다. 창작자 랭킹 점수 초안은 자격을 갖춘 상위 3개 작품 rating의 평균이다.

### 4.7 토큰과 Prompt 구매

| Method | Path | 인증 | 계약 요약 |
|---|---|---|---|
| GET | `/api/tokens/balance` | USER | 잔액, provider, 기준 시각 |
| GET | `/api/tokens/transactions` | USER | `cursor`, `size`, 상태 filter → 거래 내역 |
| POST | `/api/works/{workId}/prompt-purchases` | USER + CSRF | 서버 가격 기준 멱등 구매. 처리 중이면 `202` |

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

## 5. 경로 기준과 남은 결정

현재 구현된 경로는 다음 기준으로 확정한다. Frontend mock과 후속 API도 이 기준에 맞춘다.

| 기능 | 사용 경로 | 비고 |
|---|---|---|
| 내 정보 | `/api/users/me` | `/api/me` 사용 안 함 |
| 작품 | `/api/works` | Java·DB 내부 명칭은 Artwork/artworks |
| 내 작품 | `/api/users/me/works` | 후속 구현 시 사용 |
| 작품 랭킹 | 미정 | 전체/Topic 범위를 분리해 결정 |
| 창작자 랭킹 | `/api/rankings/creators` 제안 | Rating 구현 전에 확정 |
| 내 랭킹 | `/api/rankings/me` 제안 | Rating 구현 전에 확정 |
| OAuth | `GET /api/auth/{provider}/login` | 브라우저 redirect 방식 |

Ranking의 전체·Topic 범위와 최종 경로는 Rating 구현 전에 결정한다.

## 6. 구현 순서

1. 기존 로컬 인증 확인 화면에 작품 업로드·조회 흐름을 연결한다.
2. Topic 조회와 Topic 작품 출품 계약을 확정한다.
3. 평가 session, Pair 소비, Rating과 일일 보상을 구현한다.
4. 랭킹·시즌과 token 원장을 구현한다.
5. Prompt 구매, 멘토링, Portfolio를 구현한다.
6. Snapshot과 Vote proof 등 블록체인 검증 API를 구현한다.
7. AI Studio 생성·분류 API와 관리자 운영 API를 확정한다.

관련 설계 문서: [API 설계](api-design.md), [Frontend 계약](frontend-api-contract.md), [공통 API](common-api.md), [Sprint 계획](sprint-plan.md)
