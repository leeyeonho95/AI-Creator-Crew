# 공통 Backend 기반

이 문서는 `S15P21A302-174`에서 시작해 현재까지 구현된 공통 기술 기반을 설명한다. API별 요청·응답은 [전체 API 명세](api-specification.md), Frontend 호출 방법은 [Frontend 연동 안내](frontend-api-contract.md)를 따른다.

## 구현 범위

- `ApiResponse<T>` 성공 envelope와 cursor 목록 응답
- 구조화된 오류, Bean Validation 변환, 안정적인 Error Code
- 요청 `X-Trace-Id` 전달 또는 UUID 생성
- Stateless Spring Security와 JWT Cookie 인증
- CSRF Double Submit Cookie, credential CORS allowlist
- Redis Refresh Session과 Refresh Token 회전·폐기
- 외부·내부 OpenAPI 그룹과 Swagger UI
- Controller → Service → Repository → PostgreSQL smoke 흐름

인증 도메인은 `modules/identity`, HTTP·보안 구성은 `app`, 공통 응답과 오류는 `shared/common`에 둔다. 외부 제공자 adapter는 제공자 응답을 공통 `AuthenticatedExternalIdentity`로 변환한 뒤 동일한 사용자 생성·token 발급 흐름을 호출한다.

## HTTP 영역

| 용도 | 경로 | 외부 접근 |
|---|---|---|
| 업무 API | `/api/**` | endpoint별 공개·USER·ADMIN 정책 |
| 내부 서비스 API | `/internal/**` | 내부 인증 구현 전까지 차단 |
| 운영 Health | `/actuator/health` | 공개 |
| 외부 OpenAPI | `/v3/api-docs/external-api` | 공개 |
| 내부 OpenAPI | `/v3/api-docs/internal-api` | 공개 문서, 내부 실행 경로는 차단 |
| Swagger UI | `/swagger-ui.html` | 공개 |

OpenAPI의 `/v3`는 명세 버전이며 업무 API 버전이 아니다. 업무 API prefix는 `/api`다.

## 보안 구조

- `/api/auth/**`는 로그인과 갱신 흐름을 위해 공개한다.
- `/api/admin/**`는 `ADMIN` 역할을 요구한다.
- 공개 조회 allowlist를 제외한 `/api/**`는 인증을 요구한다.
- 허용 origin은 `CORS_ALLOWED_ORIGINS`로 주입하고 credential 요청을 허용한다.
- 상태 변경 요청은 현재 환경의 CSRF Cookie와 `X-XSRF-TOKEN` header가 일치해야 한다. Cookie 이름은 local·prod에서 `AICC_XSRF_TOKEN`, dev 배포에서 `AICC_DEV_XSRF_TOKEN`이며 Header 이름은 모든 환경에서 동일하다.
- Access/Refresh Token은 HttpOnly Cookie로만 전달한다.
- local Cookie는 `Secure=false`, prod Cookie는 `Secure=true`, `SameSite=Lax`다.

구체적인 Cookie 이름과 수명, 공개 endpoint 목록은 [전체 API 명세](api-specification.md)를 따른다.

## DB smoke 흐름

```text
GET /api/system/status
→ SystemStatusController
→ SystemStatusService
→ DatabaseProbeRepository
→ PostgreSQL SELECT 1
```

운영 상태 판단의 정본은 `/actuator/health`다. `/api/system/status`는 애플리케이션 계층과 실제 DB 연결을 함께 확인하는 smoke API다.

## 관련 검증

- [S15P21A302-174 공통 구조 검증](verification/S15P21A302-174.md)
- [S15P21A302-175 인증 및 OAuth 검증](verification/S15P21A302-175.md)
