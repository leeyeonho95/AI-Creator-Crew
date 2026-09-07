# aI love it — Spring Boot 백엔드 설계

AI 이미지를 등록하고 A/B 비교로 평가받으며, Token으로 Prompt와 노하우를 배우는 Creator 성장 플랫폼이다. 이전 기획의 서비스명은 아크크(ARKK)이며, 이 문서에서는 상세 백엔드 계획의 `aI love it`을 사용한다. 최종 브랜드명은 팀 확인이 필요하다.

## 현재 저장소 상태

2026-09-07 현재 체크아웃에는 설계 Markdown과 DBML만 있다. Java 소스, Gradle/Maven 빌드 파일, 실행 설정, Flyway SQL, Docker Compose, 테스트는 없다. 아래 내용은 **구현할 설계**이며 실행 완료 기능이 아니다. 다른 브랜치나 원격 저장소의 구현 여부는 확인하지 않았다.

## 담당 범위

Spring Boot는 User/Auth, Topic, Artwork, Vote/Session, Rating/Ranking, Token 업무 이력, Prompt 열람, Mentoring, Profile/Portfolio를 소유한다. 이미지 저장소·FastAPI·Blockchain Service를 연동하며 Smart Contract와 AI 모델 내부 구현은 각 담당자가 맡는다.

첫 Sprint 필수 완료선은 **로그인 → Topic 조회 → 이미지 업로드 및 Artwork 등록/조회**이다. AI Tagging은 Stretch이고 Vote는 다음 Sprint다. 전체 서비스 P0와 첫 Sprint 범위를 혼동하지 않는다.

## 문서 읽는 순서

1. [변경 근거와 결정 목록](docs/decisions.md)
2. [도메인 정책](docs/domain-policy.md)
3. [상태 머신](docs/state-machine.md)
4. [현재 ERD와 DB 제약](docs/database/README.md)
5. [단계별 DB 확장 및 Flyway 계획](docs/database/migration-plan.md)
6. [애플리케이션 구조와 API 초안](docs/api-design.md)
7. [AI·Blockchain·Token 연동 계약](docs/integration-design.md)
8. [Spring Boot Story 및 완료 조건](docs/sprint-plan.md)
9. [로컬 환경 준비](docs/local-setup.md)

Java/Spring Boot/PostgreSQL 버전, 로그인 제공자, Storage, Chain은 미정이다. 기존 PostgreSQL·Flyway·JPA validate·UTC 방향은 유지한다.

이전 편집 내용을 포함한 문서는 [변경 전 이력](docs/history/2026-09-07-before-topic-redesign/README.md)에 보존했다. 과거 문서는 현재 구현 기준이 아니다.
