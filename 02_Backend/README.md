# AICC Backend

AICC는 AI 이미지를 등록하고 A/B 비교로 평가받으며, Token으로 Prompt와 노하우를 배우는 Creator 성장 플랫폼이다.

## 현재 구현 상태

- Java 21, Spring Boot 4.1.1, Gradle 멀티 모듈
- PostgreSQL 17, Redis 8, MinIO 로컬 Docker Compose
- 공통 성공·오류 응답, Validation, Trace ID, Swagger/OpenAPI
- Spring Security, CORS, CSRF, JWT Access/Refresh Token
- HttpOnly 인증 Cookie와 Redis Refresh Session
- User/AuthIdentity 최초 로그인 처리와 닉네임 조회·수정
- local 개발 로그인과 인증 진단 화면
- SSAFY, Google, Kakao OAuth 로그인 및 Frontend redirect
- Flyway V1 계열의 `users`, `auth_identities`
- `GET /api/system/status` DB smoke 흐름

Topic, Artwork, Vote, Rating, Token, Mentoring, AI Studio와 Blockchain 업무 API는 설계 단계이며 기능 개발에 맞춰 새 Flyway migration으로 추가한다.

## 문서 안내

처음 참여한 개발자는 다음 순서로 읽는다.

1. [로컬 개발환경](docs/local-setup.md) — Docker, `.env`, Backend 실행
2. [전체 API 명세](docs/api-specification.md) — 구현 API와 예정 API의 정본
3. [Frontend 연동 안내](docs/frontend-api-contract.md) — Cookie, CSRF, redirect, 오류 처리
4. [애플리케이션 구조](docs/api-design.md) — 모듈 경계와 구현 원칙
5. [도메인 정책](docs/domain-policy.md)과 [상태 머신](docs/state-machine.md)
6. [DB 설계](docs/database/README.md)와 [Flyway 확장 계획](docs/database/migration-plan.md)
7. [외부 서비스 연동 설계](docs/integration-design.md)
8. [Evaluation 설계](docs/features/evaluation/README.md)와 [Evaluation API 명세](docs/features/evaluation/api.md) — 투표·Rating·Ranking·Snapshot·안목 게임
9. [설계 결정 기록](docs/decisions.md)과 [Sprint 계획](docs/sprint-plan.md)
10. [Jira 이슈별 검증 기록](docs/verification/README.md)

| 문서 | 역할 |
|---|---|
| `api-specification.md` | API 경로, 인증, 요청·응답, 상태의 단일 정본 |
| `features/<기능>/` | 기능별 설계(`README.md`)와 상세 API(`api.md`). 목록은 [docs/README.md](docs/README.md) |
| `frontend-api-contract.md` | Frontend 구현에 필요한 호출 규칙 |
| `common-api.md` | 공통 Backend 기반의 구조와 운영 endpoint |
| `api-design.md` | API 구현 구조와 설계 원칙 |
| `domain-policy.md`, `state-machine.md` | 업무 규칙과 상태 전이 |
| `database/*` | 목표 schema와 단계별 migration 계획 |
| `verification/*` | 완료된 Jira 작업의 검증 증거 |

API 경로나 JSON 계약이 다른 문서와 충돌하면 [전체 API 명세](docs/api-specification.md)와 실행 중인 OpenAPI를 우선한다. 구현 여부는 API 명세의 `구현`, `로컬 전용`, `구현 예정` 표시로 판단한다.

## 빠른 로컬 실행

```powershell
cd 02_Backend\infra
Copy-Item .env.example .env
docker compose up -d

cd ..
# 최초 실행이면 이 위치에 Git에서 제외되는 .env를 만들고 JWT/OAuth 값을 설정한다.
.\gradlew.bat :app:bootRun
```

Backend용 환경변수와 OAuth 설정은 [로컬 개발환경](docs/local-setup.md)을 따른다.

- Health: `http://localhost:8080/actuator/health`
- DB smoke: `http://localhost:8080/api/system/status`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- local 인증 화면: `http://localhost:8080/dev/auth-test`

## 검증 명령

변경 범위에 맞는 가장 작은 검증부터 실행한다.

```powershell
.\gradlew.bat :app:compileJava
.\gradlew.bat :app:test --tests "관련테스트클래스"
```

전체 회귀 검증이 필요할 때만 `.\gradlew.bat test`를 실행한다. 테스트용 PostgreSQL은 Testcontainers가 별도로 생성하며 로컬 Docker Compose 데이터와 분리된다.
