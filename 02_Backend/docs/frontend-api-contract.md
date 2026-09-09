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
  "fields": []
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
  ]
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

Backend 내부 예외명, stack trace, SQL, 비밀 값, JWT, Prompt 원문과 외부 서비스 오류 원문은 응답에 포함하지 않는다.

### 사용자 메시지 처리

Frontend는 알려진 `code`를 화면용 문구로 변환한다. Backend의 `message`는 내부 로그나 stack trace가 아니라 사용자에게 공개해도 안전한 일반 문구이지만, Frontend에 아직 등록되지 않은 code를 처리하기 위한 fallback으로만 사용한다.

- `code`: 화면 분기와 번역 문구 선택에 사용
- `message`: 알려지지 않은 code의 안전한 fallback
- `traceId`: 고객 문의와 Backend 로그 연결에 사용하며 오류 상세 설명으로 표시하지 않음
- `fields[].reason`: Form의 해당 입력란에 표시 가능

`500 INTERNAL_SERVER_ERROR`에는 원인을 설명하지 않고 `일시적인 오류가 발생했습니다.` 같은 일반 문구만 반환한다. 인터넷 단절, timeout처럼 Backend 응답 자체를 받지 못한 오류는 Frontend가 별도로 감지해 `인터넷 연결을 확인해 주세요.`와 같은 문구를 표시한다.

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

`SESSION_EXPIRED`, `SESSION_ALREADY_FINISHED`, `NOT_ENOUGH_WORKS`, `MENTORING_EXPIRED`는 해당 기능의 Backend 도메인 규칙이 확정될 때 최종 명칭과 HTTP status를 함께 확정한다. Frontend의 `ApiErrorCode`는 아직 알지 못하는 Backend code를 `UNKNOWN`으로 안전하게 처리하되, 원래 code 문자열을 로그에서 확인할 수 있어야 한다.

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
}
```

Frontend 수정 대상:

- `src/shared/api/client.ts`: 성공 envelope 해제 및 오류 필드 반영
- `src/shared/api/client.ts`: 임시 Error Code를 확정 명칭으로 교체하고 알려진 code별 사용자 문구 매핑
- `src/shared/api/schema.ts`: 공통 envelope schema가 필요하면 추가
- `src/mocks/handlers.ts`: JSON 성공 mock을 `{ data: ... }`로 감쌈
- API client 및 feature 테스트: 성공 envelope와 flat 오류 응답 fixture 반영

`204` endpoint와 파일 다운로드 endpoint는 공통 JSON parsing 경로를 우회해야 한다.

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

## 7. 아직 별도로 확정할 계약

다음 항목은 이 응답 형식 결정에 포함하지 않는다.

- Access/refresh token 수명과 갱신 정책
- JWT Cookie 이름, Path, SameSite 정책
- Cursor payload와 정렬 snapshot의 세부 구현

이 항목들이 확정되기 전에도 성공·오류 응답 형식 변경은 진행할 수 있다.
