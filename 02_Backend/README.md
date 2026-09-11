# AICC — Spring Boot 백엔드

AICC는 AI Creator Crew의 약자다. AI 이미지를 등록하고 A/B 비교로 평가받으며, Token으로 Prompt와 노하우를 배우는 Creator 성장 플랫폼이다.

## 현재 구현 상태

- Java 21, Spring Boot 4.1.1, Gradle 멀티 모듈 프로젝트
- PostgreSQL 17, Redis 8, MinIO 로컬 Docker Compose 환경
- `local`, `prod` Spring Profile과 환경변수 기반 연결 설정
- Flyway V1: `users`, `auth_identities`
- 공통 응답·오류·Validation·Trace ID 처리
- Spring Security, CORS, CSRF 기본 정책
- Swagger/OpenAPI 문서
- `GET /api/system/status` Controller → Service → Repository → DB smoke 흐름
- Testcontainers 기반 Spring Context 및 DB 제약조건 테스트

목표 ERD의 나머지 테이블은 기능 개발 단계에 맞춰 새 Flyway migration으로 추가한다. 인증, Topic, Artwork 등 실제 업무 API와 JPA Entity는 아직 구현하지 않았다.

## 담당 범위

Spring Boot는 User/Auth, Topic, Artwork, Vote/Session, Rating/Ranking, Token 업무 이력, Prompt 열람, Mentoring, Profile/Portfolio를 소유한다. 이미지 저장소·FastAPI·Blockchain Service를 연동하며 Smart Contract와 AI 모델 내부 구현은 각 담당자가 맡는다.

첫 Sprint 필수 완료선은 **로그인 → Topic 조회 → 이미지 업로드 및 Artwork 등록/조회**이다. AI Tagging은 Stretch이고 Vote는 다음 Sprint다. 전체 서비스 P0와 첫 Sprint 범위를 혼동하지 않는다.

## 문서 읽는 순서

1. [변경 근거와 결정 목록](docs/decisions.md)
2. [도메인 정책](docs/domain-policy.md)
3. [상태 머신](docs/state-machine.md)
4. [현재 ERD와 DB 제약](docs/database/README.md)
5. [단계별 DB 확장 및 Flyway 계획](docs/database/migration-plan.md)
6. [공통 API 기반 구현 현황](docs/common-api.md)
7. [애플리케이션 구조와 API 초안](docs/api-design.md)
8. [AI·Blockchain·Token 연동 계약](docs/integration-design.md)
9. [Spring Boot Story 및 완료 조건](docs/sprint-plan.md)
10. [로컬 환경 준비](docs/local-setup.md)

## 빠른 로컬 실행

Docker Desktop을 실행하고 로컬 인프라를 시작한다.

```powershell
cd 02_Backend\infra
Copy-Item .env.example .env
docker compose up -d
docker compose ps
```

다른 PowerShell에서 Spring Boot를 실행한다.

```powershell
cd 02_Backend
.\gradlew.bat :app:bootRun
```

애플리케이션 상태는 `http://localhost:8080/actuator/health`에서 확인한다.
Swagger UI는 `http://localhost:8080/swagger-ui.html`, DB 수직 흐름은 `http://localhost:8080/api/system/status`에서 확인한다.

## 테스트

Docker Desktop을 실행한 상태에서 다음 명령을 사용한다. 테스트는 Testcontainers로 별도의 PostgreSQL을 생성하고 종료 시 자동 정리한다. 로컬 개발용 PostgreSQL·Redis·MinIO와는 별개다.

```powershell
cd 02_Backend
.\gradlew.bat compileJava
.\gradlew.bat compileTestJava
.\gradlew.bat test
```

`BUILD SUCCESSFUL`이 출력되면 정상이다. 환경변수, DB 확인 및 종료 방법은 [로컬 환경 준비](docs/local-setup.md)를 참고한다.
