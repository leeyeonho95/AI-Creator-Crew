# AI 이미지 아레나 백엔드

AI 이미지 아레나의 오프체인 서비스 로직을 담당하는 Spring Boot 백엔드이다.

## 담당 범위

- 사용자 인증 및 역할 관리
- 콘테스트 생성, 조회 및 승인
- 이미지 출품과 객체 저장소 연동
- 블라인드 비교 쌍 배정
- 투표 커밋·리빌 상태 관리
- 블록체인 트랜잭션 및 이벤트 동기화
- 결과, 보상 및 상금 상태 조회
- 관리자 기능

## 기술 스택

| 구분 | 선택 |
| --- | --- |
| Language | Java |
| Framework | Spring Boot |
| ORM | Spring Data JPA |
| Database | PostgreSQL (버전 미정) |
| Migration | Flyway |
| Local Database | Docker Compose |
| Database Client | pgAdmin 4 |
| ERD | dbdiagram.io |
| Authentication | 외부 인증 제공자(SSAFY·Google·Kakao 등) + 서비스 JWT |
| Object Storage | 미정 |
| Blockchain | EVM 계열, 세부 네트워크 미정 |

Java, Spring Boot와 PostgreSQL의 정확한 버전은 인프라 및 팀 환경을 확인한 후 고정한다.

## 문서

- [기술 결정](./docs/decisions.md)
- [로컬 개발환경](./docs/local-setup.md)
- [핵심 도메인 정책](./docs/domain-policy.md)
- [도메인 상태 머신](./docs/state-machine.md)
- [데이터베이스 설계](./docs/database/README.md)

API와 상세 블록체인 연동 문서는 각 설계가 시작될 때 추가한다.
