# Identity — 사용자, JWT, OAuth 로그인

S15P21A302-175에서 구현이 끝난 기능이다. 상세 계약은 이미 [전체 API 명세](../../api-specification.md) 2.3~2.8절에 실제 응답으로 기록되어 있어 여기서 중복하지 않는다. 이 문서는 구조와 읽을 곳을 안내한다.

## 범위

- `User`, `AuthIdentity` 기반 최초·재로그인. `(provider, provider_user_id)`가 신원 기준이며 이메일로 계정을 병합하지 않는다.
- AICC JWT Access(15분)·Refresh(1일, 로그인 유지 14일) Token과 Redis Refresh Session. 회전 방식 갱신.
- HttpOnly Cookie 인증, CSRF Double Submit Cookie, `GET /api/users/me`.
- 닉네임 중복 확인·수정. trim 기준 2~12자, 대소문자 무시 유일성(V1_1).
- SSAFY·Google·Kakao OAuth. state는 Redis 5분 TTL + HttpOnly Cookie 이중 검증, 성공·실패 302 redirect.
- `local` 프로필 전용 개발 로그인과 Mock Frontend(`/dev/auth-test`).

## 구조

```text
modules/identity/                      Identity 서비스로 옮길 것 전부. 전환기에는 app 도 같이 쓴다
  domain/        User, AuthIdentity, UserRole, UserStatus, AuthProvider
  application/   ExternalLoginService, IdentityProvisioningService(+Transaction),
                 NicknameService(+Transaction), CurrentUserQueryService, UserStatusService,
                 TokenRefreshService, WalletLinkService,
                 ExternalAuthenticationProvider(port), ProfileImageUrlProvider(port),
                 SignupRewardTrigger(port, 지갑 연결 뒤 가입 보상),
                 AuthenticatedExternalIdentity
  token/         JwtAuthTokenService, RefreshSessionStore(Redis), TokenSubject, TokenSubjectFactory,
                 AccessTokenSigning, AccessTokenKeyProperties(ES256 전환 설정)
  repository/    UserRepository, AuthIdentityRepository
  error/         IdentityErrorCode
  controller/    AuthController, CurrentUserController(/api/users/me), LocalAccountController,
                 NicknameAvailabilityController, WalletLinkController(PATCH /api/users/me/wallet)
  oauth/         OAuthLoginFlow(세 제공자 공통 begin/callback), OAuthLoginStateService
  ssafy/ google/ kakao/   제공자별 Controller, Properties, AuthenticationProvider
  web/           AuthCookieService, AuthCookieProperties, IdentityWebConfiguration(설정 바인딩)
  outbox/        IdentityOutbox(identity_outbox), WalletLinkedRelay(가입 보상 전달), IdentityOutboxProperties

app/.../identity/                      다른 도메인을 조립하는 HTTP 어댑터 (전환 설계 §3.2)
  controller/    UserController(프로필·설정·지갑·공개 프로필), MyProfileAliasController,
                 LocalAuthController(@Profile local)
  service/       MyProfileService, MySettingsService, MyWalletService, PublicProfileService,
                 ProfileImageService(ProfileImageUrlProvider 구현),
                 LegacySignupRewardTrigger(로컬 Blockchain 모드),
                 RemoteSignupRewardTrigger(outbox 없이 원격 직접 호출), SignupRewardModeGuard
app/.../config/security/               SecurityConfig(인가 규칙·조립)

shared/common/.../common/security/     서비스가 같이 쓰는 인증 부품. 빈이 아니라 각 서비스가 조립한다
  AccessTokenVerifier, AccessTokenCookieAuthenticationFilter, AccessTokenPrincipalFactory,
  AccessTokenDecoders(ES256·HS256 선택), EcPemKeys(PEM 키 읽기),
  CsrfCookieRepositories, SpaCsrfTokenRequestHandler, 401·403 JSON 응답
```

Access Token 검증은 한 경로다. 요청 필터와 `JwtAuthTokenService.parseAccessToken`이 모두
`AccessTokenVerifier` + `TokenSubjectFactory`를 탄다.

`modules/identity`의 컨트롤러는 `@RequestParam(name = ...)`처럼 **이름을 반드시 적는다.** 이 모듈은
Spring Boot 플러그인이 없어 `-parameters`로 컴파일되지 않는다. 이름을 빼면 컴파일은 되고
요청 시 500이 난다. Artwork 모듈도 같은 규칙을 쓴다.

다른 기능이 따르는 패턴이 여기서 정해졌다.

- Entity는 Lombok 없이 정적 팩토리 `create(..., Instant now)`, 검증 실패는 `IllegalArgumentException`.
- `Service`는 `DataIntegrityViolationException`을 잡아 `BusinessException`으로 바꾸고, 패키지 비공개 `*Transaction`이 `@Transactional`을 가진다.
- 외부 제공자는 포트 인터페이스로 정규화해 같은 유스케이스를 탄다.
- 컨트롤러는 `@AuthenticationPrincipal TokenSubject`로 사용자를 받는다.

## 읽을 곳

| 내용 | 문서 |
| --- | --- |
| API 요청·응답 | [api-specification.md](../../api-specification.md) 1.4, 2.3~2.8 |
| Cookie·CSRF·CORS 규칙 | [common-api.md](../../common-api.md) |
| 결정 근거(D02) | [decisions.md](../../decisions.md) |
| 개발 과정과 검증 | [verification/S15P21A302-175.md](../../verification/S15P21A302-175.md) |
| 닉네임 정책 | [domain-policy.md](../../domain-policy.md) User/Auth 절 |
| MSA 전환 (Identity Service 분리) | [msa-identity-service.md](msa-identity-service.md) |

## 후속

- 운영 도메인의 Secure Cookie와 실제 redirect URI 검증.
- Google·Kakao 실계정 왕복 검증.
- 제공자 간 동일 사용자 연결 정책(별도 요구사항).
- 최초 관리자 부여 방식(D02-1).
- Identity Service 분리. 범위·데이터·인증 전환 순서는 [msa-identity-service.md](msa-identity-service.md).
- ~~계정 정지가 로그인 중인 사용자에게 반영되지 않는다.~~ 해결(2026-09-23). `TokenRefreshService`가 갱신마다 DB 상태를 보고 정지된 사용자의 세션을 폐기한다. 이미 발급된 Access Token은 만료까지(최대 15분) 유효하다. 위 문서 §5.5.
