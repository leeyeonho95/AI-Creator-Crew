# Frontend 전달용 API 응답 계약

이 문서는 AICC Backend와 Frontend가 사용할 공통 JSON 응답 형식을 정의한다. Frontend의 기존 mock과 API client를 실제 Backend에 연결하기 전에 이 계약에 맞춘다.

## 1. 성공 응답

JSON을 반환하는 성공 응답은 최상위 `data` 필드를 사용한다.

단건 예시:

```json
{
  "data": {
    "id": "123",
    "nickname": "도시산책"
  }
}
```

배열 예시:

```json
{
  "data": [
    {
      "id": "1",
      "name": "일러스트"
    }
  ]
}
```

Cursor 목록 예시:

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

`data` 값은 객체로 제한하지 않는다. endpoint에 따라 객체, 배열, 문자열, 숫자 또는 `null`이 될 수 있다.

## 2. 성공 envelope 예외

다음 응답에는 `{"data": ...}`를 적용하지 않는다.

- `204 No Content`: 응답 본문 없음
- CSV, 이미지 등 파일 다운로드: 파일 stream 자체를 반환
- 브라우저가 Presigned URL로 MinIO/S3에 전송하는 객체 upload 응답
- `/actuator/**`: Spring Actuator 표준 응답 유지

Presigned URL과 필수 Header를 발급하는 AICC JSON API 응답에는 성공 envelope를 적용한다. 실제 Presigned URL로 보내는 PUT 요청만 AICC 응답 계약의 대상이 아니다.

## 3. 오류 응답

오류는 `error` 또는 `data`로 한 번 더 감싸지 않고 최상위에 바로 둔다.

일반 오류 예시:

```json
{
  "code": "ARTWORK_NOT_FOUND",
  "message": "작품을 찾을 수 없습니다.",
  "traceId": "7b4f8d26c87a4ab3",
  "fields": [],
  "details": null
}
```

Validation 오류 예시:

```json
{
  "code": "VALIDATION_FAILED",
  "message": "요청 값이 올바르지 않습니다.",
  "traceId": "7b4f8d26c87a4ab3",
  "fields": [
    {
      "field": "nickname",
      "reason": "공백일 수 없습니다."
    }
  ],
  "details": null
}
```

필드 규칙:

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `code` | string | Frontend 분기 기준인 안정적인 `UPPER_SNAKE_CASE` 코드 |
| `message` | string | 사용자에게 표시 가능한 기본 메시지. 화면 로직의 분기 기준으로 사용하지 않음 |
| `traceId` | string | Backend 로그와 요청을 연결하는 식별자 |
| `fields` | array | 필드 검증 실패 목록. 해당 사항이 없으면 빈 배열 |
| `fields[].field` | string | JSON 요청 기준 필드 경로 |
| `fields[].reason` | string | 해당 필드가 거부된 이유 |
| `details` | object \| null | Error Code별 화면 문구 구성 값. 해당 사항이 없으면 `null` |

Backend 내부 예외명, stack trace, SQL, 비밀 값, JWT, Prompt 원문과 외부 서비스 오류 원문은 응답에 포함하지 않는다.

### 사용자 메시지 처리

Frontend는 알려진 `code`를 화면용 문구로 변환한다. Backend의 `message`는 내부 로그나 stack trace가 아니라 사용자에게 공개해도 안전한 일반 문구이지만, Frontend에 아직 등록되지 않은 code를 처리하기 위한 fallback으로만 사용한다.

- `code`: 화면 분기와 번역 문구 선택에 사용
- `message`: 알려지지 않은 code의 안전한 fallback
- `traceId`: 고객 문의와 Backend 로그 연결에 사용하며 오류 상세 설명으로 표시하지 않음
- `fields[].reason`: Form의 해당 입력란에 표시 가능

`500 INTERNAL_SERVER_ERROR`에는 원인을 설명하지 않고 `일시적인 오류가 발생했습니다.` 같은 일반 문구만 반환한다. 인터넷 단절, timeout처럼 Backend 응답 자체를 받지 못한 오류는 Frontend가 별도로 감지해 `인터넷 연결을 확인해 주세요.`와 같은 문구를 표시한다.

### 구조화된 오류 상세

`fields`는 Form Validation에만 사용한다. 잔액·필요 작품 수·초기화 시각처럼 화면 문구에 삽입할 값은 `details`로 전달한다. `details`는 임의의 내부 상태를 노출하는 공간이 아니며 Error Code별로 정해진 필드만 사용한다.

```json
{
  "code": "INSUFFICIENT_BALANCE",
  "message": "토큰이 부족합니다.",
  "traceId": "7b4f8d26c87a4ab3",
  "fields": [],
  "details": {
    "required": "120",
    "balance": "40"
  }
}
```

| Error Code | `details` | 비고 |
| --- | --- | --- |
| `INSUFFICIENT_BALANCE` | `{required: string, balance: string}` | 큰 정수 안전성을 위해 Token 값은 문자열 |
| `NOT_ENOUGH_ARTWORKS` | `{styleTagId: string, currentCount: number, requiredCount: number}` | 평가 가능한 현재·필요 작품 수 |
| `DAILY_CAP_REACHED` | `{resetAt: string}` | ISO-8601 UTC, Frontend가 사용자 시간대로 표시 |
| `DUPLICATE_CONTENT` | `{artworkId: string}` | 같은 사용자의 기존 작품일 때만 ID 제공 |

다른 사용자가 소유한 중복 작품 ID, 어뷰징 판정 기준, 내부 서비스 상태와 비밀 값은 `details`에 포함하지 않는다. `DAILY_CAP_REACHED`와 기술적 rate limit에는 필요에 따라 `Retry-After` Header도 함께 제공한다.

### Error Code 변경

Frontend의 임시 Error Code를 Backend 공통 명칭에 맞춘다.

| Frontend 임시 코드 | 확정 코드 | 비고 |
| --- | --- | --- |
| `UNAUTHORIZED` | `UNAUTHENTICATED` | 로그인 정보 없음 또는 만료. HTTP 401 |
| `NOT_FOUND` | `RESOURCE_NOT_FOUND` | 공통 404. 기능별로 `ARTWORK_NOT_FOUND`처럼 구체화 가능 |
| `VALIDATION_ERROR` | `VALIDATION_FAILED` | 요청 DTO 또는 parameter 검증 실패 |
| `INSUFFICIENT_TOKEN` | `INSUFFICIENT_BALANCE` | Token 잔액 부족 |
| `DUPLICATE_IMAGE` | `DUPLICATE_CONTENT` | 같은 content hash의 중복 등록 |
| `STYLE_CHANGE_USED` | `STYLE_OVERRIDE_USED` | 허용된 대표 Style 변경 기회 소진 |
| `DAILY_QUOTA_EXCEEDED` | `DAILY_CAP_REACHED` | 일일 보상 한도 도달 |
| `SESSION_EXPIRED` | `VOTE_SESSION_EXPIRED` | Redis Vote Session 만료. HTTP 410 |
| `SESSION_ALREADY_FINISHED` | `VOTE_SESSION_COMPLETED` | 완료 Session에 새 Pair 또는 Vote 요청. HTTP 409 |
| `NOT_ENOUGH_WORKS` | `NOT_ENOUGH_ARTWORKS` | 평가 가능한 Artwork 부족. HTTP 409 |

`MENTORING_EXPIRED`는 Mentoring API 계약에서 최종 명칭과 HTTP status를 확정한다. 그 전에는 Frontend의 기존 임시 명칭을 유지한다. Frontend의 `ApiErrorCode`는 아직 알지 못하는 Backend code를 `UNKNOWN`으로 안전하게 처리하되, 원래 code 문자열을 `rawCode`로 보존해야 한다.

공통·투표 관련 Error Code와 HTTP status는 다음을 사용한다.

| HTTP status | Error Code | 상황 |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | JSON·parameter 등 요청 형식 오류 |
| 400 | `VALIDATION_FAILED` | 요청 값 검증 실패 |
| 400 | `INVALID_PAIR_SELECTION` | 선택 Artwork가 발급 Pair에 없음 |
| 401 | `UNAUTHENTICATED` | 로그인 정보 없음 또는 만료 |
| 403 | `FORBIDDEN` | 인증됐지만 권한 부족 |
| 404 | `RESOURCE_NOT_FOUND` | 공통 리소스 없음 |
| 409 | `NICKNAME_ALREADY_EXISTS` | 대소문자를 무시해 이미 사용 중인 닉네임 |
| 409 | `VOTE_SESSION_COMPLETED` | 완료 Session에 새 Pair 또는 Vote 요청 |
| 409 | `NOT_ENOUGH_ARTWORKS` | 평가 가능한 Artwork 부족 |
| 409 | `PAIR_ALREADY_ANSWERED` | 이미 처리한 Pair에 다른 선택 제출 |
| 410 | `VOTE_SESSION_EXPIRED` | Vote Session TTL 만료 |
| 410 | `PAIR_EXPIRED` | 미완료 Pair TTL 만료 |
| 413 | `FILE_TOO_LARGE` | 업로드 파일 크기 초과 |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | 지원하지 않는 파일 형식 |
| 429 | `RATE_LIMITED` | 기술적인 요청 빈도 제한 |
| 429 | `DAILY_CAP_REACHED` | 업무 정책상 일일 보상 한도 도달 |
| 500 | `INTERNAL_SERVER_ERROR` | 예상하지 못한 서버 오류 |
| 503 | `EXTERNAL_SERVICE_UNAVAILABLE` | 외부 의존 서비스 장애 |

## 4. Frontend 변경 지점

현재 `src/shared/api/client.ts`는 성공 JSON을 그대로 schema로 검증하고 있다. 공통 client에서 응답을 `{ data: schema }`로 검증한 뒤 `data`만 반환하도록 변경하면 각 feature hook은 기존 반환 타입을 유지할 수 있다.

개념 예시:

```ts
const envelope = z.object({ data: schema })
const parsed = envelope.parse(json)
return parsed.data
```

오류 parser는 다음 구조를 읽도록 맞춘다.

```ts
type ApiErrorBody = {
  code: string
  message: string
  traceId: string
  fields: Array<{
    field: string
    reason: string
  }>
  details: Record<string, unknown> | null
}
```

Frontend 수정 대상:

- `src/shared/api/client.ts`: 성공 envelope 해제 및 오류 필드 반영
- `src/shared/api/client.ts`: `traceId`, `fields`, `details`, `rawCode`를 보존
- `src/shared/api/client.ts`: 임시 Error Code를 확정 명칭으로 교체하고 알려진 code별 사용자 문구 매핑
- `src/shared/api/schema.ts`: 공통 envelope schema가 필요하면 추가
- `src/mocks/handlers.ts`: JSON 성공 mock을 `{ data: ... }`로 감쌈
- API client 및 feature 테스트: 성공 envelope와 flat 오류 응답 fixture 반영

`204` endpoint와 파일 다운로드 endpoint는 공통 JSON parsing 경로를 우회해야 한다.

Mock 개발 중 schema 불일치를 console에 기록하는 정책은 유지할 수 있다. 실제 Backend 연동 이후에는 잘못된 JSON을 `as T`로 그대로 반환하지 않고 별도의 API 계약 오류로 처리한다.

## 5. HTTP status 사용

Frontend는 `code`와 함께 HTTP status도 보존한다.

| HTTP status | 용도 |
| --- | --- |
| 200 | 정상 조회·변경 |
| 201 | 리소스 생성 |
| 202 | 비동기 작업 접수 |
| 204 | 본문 없는 성공 |
| 400 | 잘못된 요청 또는 Validation 실패 |
| 401 | 인증 필요 또는 인증 만료 |
| 403 | 권한 부족 |
| 404 | 리소스 없음 |
| 409 | 현재 업무 상태와 충돌 |
| 413 | 파일 크기 초과 |
| 415 | 지원하지 않는 미디어 타입 |
| 429 | 요청 또는 업무 한도 초과 |
| 500 | 예상하지 못한 서버 오류 |
| 503 | 외부 의존 서비스 장애 |

같은 HTTP status라도 사용자 행동이 다를 수 있으므로 화면 분기는 가능한 한 `message`가 아닌 `code`를 사용한다.

## 6. API 경로와 CORS

외부 업무 API prefix는 `/api`로 확정한다. `/api/v1`을 사용하지 않으며 Frontend의 `VITE_API_BASE`, mock handler와 Infra의 현재 `/api` proxy 경로를 유지한다. 내부 서비스 API, Actuator와 OpenAPI 문서는 외부 업무 API prefix에 포함하지 않는다.

```text
/api/**          외부 업무 API
/internal/**     서비스 간 내부 API
/actuator/**     상태 확인
/v3/api-docs/**  OpenAPI 명세
/swagger-ui/**   Swagger UI
```

배포 환경은 Frontend와 Backend를 같은 origin으로 제공한다. CORS는 wildcard를 사용하지 않고 profile별 allowlist로 제한한다. Cookie 인증을 사용하므로 허용 origin과 함께 credential 전송, 허용 method/header 및 preflight 요청을 명시적으로 설정한다. 로컬 직접 연결이 필요할 때만 `http://localhost:5173`을 허용한다.

## 7. 기능별 연동 계약

### Vote Session과 Pair

투표 진행 상태와 미완료 Pair는 Redis TTL로 관리하고 실제 선택이 제출됐을 때만 PostgreSQL `votes`에 저장한다. 영구 `vote_sessions`, `vote_pairs` 테이블은 만들지 않는다.

```text
POST /api/play/start
  → Redis Vote Session 생성

GET /api/play/{sessionId}/next?count=3
  → Session에 속한 미완료 Pair를 Redis에 발급

POST /api/play/{sessionId}/pick
  → Pair와 선택을 검증하고 실제 Vote를 PostgreSQL에 즉시 저장

POST /api/play/{sessionId}/finish
  → 완료 조건을 확인하고 결과·보상 처리
```

- Pair prefetch는 요청당 최대 3개를 지원하는 방향으로 구현한다.
- 각 Pair는 별도 불투명 `pairId`와 1회용 token을 가진다.
- Session이 만료돼도 이미 PostgreSQL에 저장된 Vote는 유지한다.
- 같은 선택의 재전송은 기존 성공 결과를 반환할 수 있도록 멱등 처리한다.
- 같은 Pair에 다른 선택을 다시 제출하면 `PAIR_ALREADY_ANSWERED`를 반환한다.
- 동일 Session의 `finish` 재요청은 중복 보상 없이 기존 완료 결과를 반환한다.
- 완료된 Session에 새 Pair나 Vote를 요청하면 `VOTE_SESSION_COMPLETED`를 반환한다.

### Artwork Presigned upload

Frontend가 Backend에 이미지 binary를 multipart로 보내지 않는다.

```text
1. POST /api/artworks
   → UPLOAD_PENDING Artwork와 Presigned URL 발급

2. PUT <presigned URL>
   → 브라우저가 MinIO/S3에 직접 upload

3. POST /api/artworks/{artworkId}/upload-complete
   → Backend가 객체 존재·크기·MIME을 확인하고 ACTIVE로 전환
```

등록 준비 응답 예시:

```json
{
  "data": {
    "artworkId": "201",
    "status": "UPLOAD_PENDING",
    "upload": {
      "method": "PUT",
      "url": "https://storage.example/presigned",
      "expiresAt": "2026-09-09T07:00:00Z",
      "requiredHeaders": {
        "Content-Type": "image/png"
      }
    }
  }
}
```

Frontend는 `requiredHeaders`의 key/value를 고정 목록으로 가정하지 않고 Presigned PUT에 그대로 적용한다. `Content-Type` 외에 서명 조건에 따른 `x-amz-*` Header가 포함될 수 있다.

### 배열·202·204 응답

- `GET /api/styles`: `data`가 Style 배열
- `GET /api/tags/suggest`: `data`가 TagSuggestion 배열
- Artwork·Ranking 등 큰 목록: cursor 객체
- `202 Accepted`가 JSON을 반환하면 `{data: ...}` envelope 적용
- 현재 예상되는 `204 No Content`는 `POST /api/auth/logout`
- 이후 `204` endpoint는 기능 API 계약과 함께 추가

Style은 Backend에서 `tags.category = 'STYLE'`인 Tag로 저장하지만 Frontend 조회 API는 `/api/styles`를 사용할 수 있다.

### 사용자 정보와 관리자 권한

내 사용자 정보 조회 경로는 `GET /api/users/me`를 사용하고 다음 응답을 반환한다.

```json
{
  "data": {
    "id": "1",
    "nickname": "도시산책",
    "role": "USER",
    "status": "ACTIVE"
  }
}
```

Frontend는 JWT를 저장하거나 해석하지 않고 이 응답을 로그인·권한 표시의 기준으로 사용한다. V1 DB에 아직 없는 `tokenBalance`, `profileImage`, `walletAddress`는 임시 값으로 반환하지 않으며 관련 DB와 기능이 구현될 때 계약을 확장한다. Frontend의 기존 `/api/me` mock과 `MeSchema`는 이 경로와 현재 필드에 맞춰야 한다.

닉네임은 앞뒤 공백을 제거한 2~12자이며 대소문자를 구분하지 않고 중복을 금지한다. `Artist`와 `artist`는 같은 닉네임으로 취급한다.

SSAFY 로그인은 브라우저를 다음 Backend endpoint로 이동해 시작한다.

```text
GET /api/auth/ssafy/login?nickname={최초 가입 닉네임}&rememberMe=false
```

Backend가 SSAFY 로그인 화면으로 302 응답하며, SSAFY는 등록된 `/api/auth/ssafy/callback`으로 돌아온다. Callback 성공 시 AICC Access/Refresh HttpOnly Cookie가 설정된다. 기존 사용자는 `nickname`을 생략할 수 있고, 최초 사용자가 생략하면 SSAFY 이름 또는 비식별 기본 닉네임을 사용한다. 중복이면 `409 NICKNAME_ALREADY_EXISTS`이므로 사용 가능한 닉네임으로 로그인 흐름을 다시 시작한다.

현재 Callback 성공 응답은 공통 `LoginResponse` JSON이다. 실제 Frontend 화면으로 다시 보내는 성공 Redirect 경로는 Frontend routing 경로가 확정된 뒤 추가한다. Frontend는 SSAFY 인가 코드나 SSAFY Token을 직접 저장하거나 처리하지 않는다.

```text
GET /api/auth/check-nickname?value={nickname}
  → {"data":{"available":true,"reason":null}}

PATCH /api/users/me
  body: {"nickname":"새닉네임"}
  → 변경된 사용자 정보
```

중복 확인 결과는 입력 편의를 위한 사전 안내이며 예약 기능이 아니다. 동시에 같은 닉네임을 선택하면 DB unique 제약에 따라 한 요청만 성공하고 나머지는 `409 NICKNAME_ALREADY_EXISTS`를 받는다. 외부 인증 최초 로그인에서도 닉네임이 중복되면 같은 오류를 반환하며 Frontend는 사용 가능한 AICC 닉네임을 다시 입력받는다.

관리자 API는 인증 정보가 없으면 `401 UNAUTHENTICATED`, 인증된 일반 사용자가 요청하면 `403 FORBIDDEN`을 반환한다. 관리자 경로의 존재를 숨기기 위한 일괄 404 처리는 사용하지 않는다.

## 8. 인증 Cookie 계약

인증 Token은 응답 JSON에 포함하거나 Frontend 저장소에서 관리하지 않는다. Backend가 다음 HttpOnly Cookie로 발급한다.

| 용도 | Cookie 이름 | Path | 기본 수명 |
| --- | --- | --- | --- |
| Access Token | `AICC_ACCESS_TOKEN` | `/` | 15분 |
| Refresh Token | `AICC_REFRESH_TOKEN` | `/api/auth` | 1일, 로그인 유지 시 14일 |

두 Cookie 모두 `HttpOnly`, `SameSite=Lax`이며 prod에서는 `Secure=true`다. Frontend 요청은 `credentials: 'include'`를 사용한다. 상태 변경 요청인 갱신과 로그아웃에는 `AICC_XSRF_TOKEN` Cookie 값을 `X-XSRF-TOKEN` Header로 전달한다.

```text
POST /api/auth/refresh
  → Refresh Token 회전, 새 Access/Refresh Cookie 발급
  → {"data":{"accessExpiresAt":"ISO-8601 UTC"}}

POST /api/auth/logout
  → Refresh Session 폐기, 인증 Cookie 만료
  → 204 No Content
```

Refresh Token이 없거나 만료·폐기·재사용된 경우 `401 UNAUTHENTICATED`를 반환한다. 로그아웃은 이미 만료되거나 폐기된 상태에서도 `204`를 반환하는 멱등 동작이다.

Cursor payload와 정렬 snapshot의 세부 구현은 목록 기능별 계약에서 확정한다.
