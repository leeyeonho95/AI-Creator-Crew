# Frontend 연동 안내

이 문서는 Frontend가 Backend API를 호출할 때 필요한 구현 규칙만 설명한다. endpoint별 요청·응답과 Error Code 목록은 [전체 API 명세](api-specification.md)를 정본으로 사용한다.

## API client

- 업무 API base path는 `/api`다.
- 모든 요청은 `credentials: 'include'`를 사용한다.
- JSON 성공 응답은 `{data: ...}`를 확인한 뒤 `data`를 feature schema에 전달한다.
- `204 No Content`, 파일, OAuth redirect와 Presigned PUT은 JSON parser를 거치지 않는다.
- 응답의 `X-Trace-Id`, `Location`, `Retry-After` header를 보존한다.

## 로그인 상태

JWT는 HttpOnly Cookie에 있으므로 JavaScript에서 읽거나 localStorage에 저장하지 않는다. 앱 시작과 OAuth redirect 복귀 후 `GET /api/users/me`로 로그인 상태를 판단한다.

- `200`: 응답 사용자로 로그인 상태 갱신
- `401 UNAUTHENTICATED`: 비로그인 상태로 갱신
- `role=ADMIN`: 관리자 UI 노출 가능. Backend 권한 검사는 별도로 수행

Frontend의 기존 `/api/me` mock과 `handle`, `tokenBalance`, `profileImage`, `walletAddress`는 현재 Backend 계약이 아니다.

## OAuth redirect

브라우저를 다음 주소로 이동한다.

```text
GET /api/auth/ssafy/login
GET /api/auth/google/login
GET /api/auth/kakao/login
```

Backend는 callback 처리 후 설정된 Frontend URI로 redirect한다.

```text
성공: ?result=success&provider=ssafy|google|kakao
실패: ?result=failure&provider=ssafy|google|kakao&reason={오류 코드}
```

Frontend는 안내를 표시한 뒤 `/api/users/me`로 실제 로그인 여부를 확인한다. URL 처리 후 OAuth 결과 query를 제거한다. OAuth code, state, 제공자 token과 AICC JWT를 저장하거나 운영 console에 출력하지 않는다.

## CSRF와 인증 갱신

- 상태 변경 요청은 `AICC_XSRF_TOKEN` Cookie 값을 `X-XSRF-TOKEN` header로 보낸다.
- 인증 API가 `401`이면 `/api/auth/refresh`를 한 번 호출한 뒤 원래 요청을 한 번만 재시도한다.
- 동시 `401` 요청의 refresh는 하나로 합친다.
- refresh 실패 시 사용자 cache를 비우고 로그인 화면으로 이동한다.
- logout `204` 응답 후 사용자 cache를 즉시 비운다.

## 오류 처리

- `code`: 화면 분기와 번역
- `message`: 모르는 code의 안전한 fallback
- `fields`: form 입력 오류
- `details`: code별 정의 값
- `traceId`: 문의와 Backend 로그 연결

개발 환경에서는 schema 불일치를 기록할 수 있다. 운영에서는 응답 본문, OAuth query, token과 개인정보를 진단 로그에 출력하지 않는다.

## 아직 맞춰야 하는 Frontend 경로

| Frontend 초안 | 사용할 계약 |
|---|---|
| `/api/me` | `/api/users/me` |
| `/api/works` | `/api/artworks` |
| `/api/me/works` | `/api/users/me/artworks` |
| `POST /api/auth/oauth/{provider}` | `GET /api/auth/{provider}/login`으로 브라우저 이동 |
| `/api/rank/*` | 랭킹 구현 전 API 명세의 최종 경로 확정 필요 |

Mock handler와 Zod schema도 endpoint 구현 순서에 맞춰 갱신한다.
