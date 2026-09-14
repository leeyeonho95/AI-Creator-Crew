# 공통 API 기반 구현 현황

이 문서는 `S15P21A302-174`에서 실제 구현한 공통 API 기반을 설명한다. Frontend와 공유하는 상세 JSON 계약은 [Frontend API 응답 계약](frontend-api-contract.md)을 정본으로 사용하고 여기서 중복 정의하지 않는다.

## 구현 범위

- 성공 응답 `{"data": ...}` envelope
- 구조화된 오류 응답과 공통 Error Code
- Bean Validation 오류의 필드별 변환
- 요청 `X-Trace-Id` 전달 또는 UUID 생성
- Spring Security 기본 접근 정책
- profile별 credential CORS allowlist
- Cookie 인증을 위한 SPA CSRF 기반
- 외부·내부 API별 OpenAPI 문서와 Swagger UI
- Controller → Service → Repository → PostgreSQL smoke 흐름

JWT 발급·검증과 인증 Cookie 기반 갱신·로그아웃은 `S15P21A302-175`에서 구현했다. SSAFY 로그인은 `GET /api/auth/ssafy/login`에서 시작하고 SSAFY에 등록한 `GET /api/auth/ssafy/callback`으로 인가 코드를 받는다.

SSAFY 어댑터는 인가 코드를 form-urlencoded 토큰 요청으로 교환하고 Bearer Access Token으로 `/ssafy/resources/userInfo`를 조회한다. SSAFY Access/Refresh Token은 AICC DB나 Redis에 저장하지 않는다. 표준화한 `AuthenticatedExternalIdentity`만 `ExternalLoginService`에 전달해 사용자 조회·최초 생성과 AICC JWT·Redis Refresh Session 발급을 연결한다.

로그인 시작 시 256-bit `state`를 생성해 5분 TTL로 Redis에 보관하고 HttpOnly Cookie에도 바인딩한다. Callback의 query `state`, Cookie, Redis 값을 모두 검증하고 한 번 사용한 상태는 삭제한다. SSAFY가 실제 Callback에서 `state`를 반환하지 않는다면 보안을 낮춰 우회하지 않고 공급자 지원 여부를 확인해야 한다.

SSAFY 설정은 `SSAFY_CLIENT_ID`, `SSAFY_CLIENT_SECRET`, `SSAFY_REDIRECT_URI` 환경변수로 주입한다. Secret은 설정 파일과 Git에 저장하지 않는다. 기본 Redirect URI는 `http://localhost:8080/api/auth/ssafy/callback`이다.

`local` profile에서는 개발 환경 검증을 위해 `POST /api/auth/local/login`을 제공한다. `LOCAL_AUTH_KEY`가 비어 있으면 모든 로그인을 거부하며 키 값은 설정 파일이나 Git에 저장하지 않는다. 이 Controller와 Service는 `prod` profile에서 bean으로 등록되지 않는다.

### 인증 Cookie

- Access Cookie: `AICC_ACCESS_TOKEN`, Path `/`, HttpOnly, SameSite `Lax`
- Refresh Cookie: `AICC_REFRESH_TOKEN`, Path `/api/auth`, HttpOnly, SameSite `Lax`
- local에서는 `Secure=false`, prod에서는 `Secure=true`를 기본값으로 사용한다.
- Access Token 기본 수명은 15분이다.
- Refresh Token 기본 수명은 1일이며 로그인 유지 선택 시 14일이다.
- `POST /api/auth/refresh`는 Refresh Token을 회전하고 새 Cookie를 발급한다.
- `POST /api/auth/logout`은 Refresh Session을 폐기하고 두 인증 Cookie를 만료시킨다.
- 두 endpoint 모두 Cookie를 사용하는 상태 변경 요청이므로 CSRF Header가 필요하다.
- Frontend는 JWT를 저장하거나 해석하지 않고 요청에 Cookie가 포함되도록 `credentials: 'include'`를 사용한다.

## HTTP 경로

| 용도 | 경로 |
| --- | --- |
| 외부 업무 API | `/api/**` |
| 내부 서비스 API | `/internal/**` |
| Health Check | `/actuator/health` |
| 외부 OpenAPI | `/v3/api-docs/external-api` |
| 내부 OpenAPI | `/v3/api-docs/internal-api` |
| Swagger UI | `/swagger-ui.html` |

OpenAPI의 `/v3`는 OpenAPI Specification 3 계열을 의미하며 AICC 업무 API의 URL 버전이 아니다. AICC 업무 API는 `/api/v1`이 아닌 `/api`를 사용한다.

## 보안과 CORS

- `OPTIONS /**`, Actuator Health와 OpenAPI 경로는 공개한다.
- `/api/auth/**`는 이후 로그인 구현을 위해 공개한다.
- 계약상 공개 조회 API만 GET allowlist로 허용한다.
- `/api/admin/**`는 `ADMIN` 역할을 요구한다.
- 나머지 `/api/**`는 인증을 요구한다.
- `/internal/**`는 내부 인증이 구현될 때까지 차단한다.
- 허용 Origin은 `CORS_ALLOWED_ORIGINS`로 주입하며 wildcard를 사용하지 않는다.
- Cookie 전달을 위해 `Access-Control-Allow-Credentials: true`를 사용한다.

상태 변경 요청은 CSRF token을 요구한다. CSRF token Cookie는 브라우저 코드가 읽어 `X-XSRF-TOKEN` Header로 보내야 하므로 HttpOnly가 아니다. 이후 JWT 인증 Cookie는 별개이며 HttpOnly로 구성한다. local 기본 Cookie는 `Secure=false`, prod 기본 Cookie는 `Secure=true`, `SameSite=Lax`다.

## DB 수직 흐름

`GET /api/system/status`는 공통 기반의 smoke endpoint다.

```text
SystemStatusController
→ SystemStatusService
→ DatabaseProbeRepository
→ JPA EntityManager
→ PostgreSQL SELECT 1
```

DB 조회가 성공하면 다음 응답을 반환한다.

```json
{
  "data": {
    "status": "UP"
  }
}
```

운영 인프라 상태 판단의 정본은 `/actuator/health`다. `/api/system/status`는 AICC 계층 구조와 공통 응답을 실제 DB까지 검증하기 위한 smoke API다.

## 로컬 확인

```powershell
cd 02_Backend
.\gradlew.bat :app:bootRun
```

```powershell
Invoke-RestMethod http://localhost:8080/api/system/status
```

브라우저에서 `http://localhost:8080/swagger-ui.html`을 열면 현재 구현된 API를 확인할 수 있다.
