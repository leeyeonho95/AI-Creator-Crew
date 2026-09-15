# Spring Boot 애플리케이션 구조

이 문서는 API 구현에 적용할 구조와 설계 원칙을 설명한다. endpoint 목록과 상세 계약은 [전체 API 명세](api-specification.md)를 사용한다.

## 모듈 구조

```text
app/                    # 실행 애플리케이션, HTTP, Security, 환경 설정
modules/
  identity/             # User, AuthIdentity, 인증 token 도메인
  artwork/              # Artwork와 업로드
  evaluation/           # Vote, Rating, Ranking
  blockchain/           # 봉인과 검증 연동
shared/common/          # 응답, 오류, trace 등 공통 코드
```

- Controller는 HTTP 입력과 인증 정보를 application service에 연결한다.
- Entity를 HTTP 응답으로 직접 반환하지 않고 DTO로 변환한다.
- Application service가 transaction, 권한 확인, 외부 작업 예약을 조율한다.
- 업무 상태 전이는 domain 객체가 담당한다.
- 중복과 참조 무결성은 DB 제약으로 마지막 방어선을 둔다.
- 외부 시스템은 provider/client interface 뒤에 둔다.

## API 설계 원칙

- 업무 API는 `/api` prefix와 복수 명사 resource 경로를 사용한다.
- 상태 변경은 의미가 드러나는 행동 endpoint를 사용한다. 예: `/publish`, `/upload-complete`.
- 사용자 ID, 역할, 가격, 소유권과 경로의 상위 resource ID를 요청 본문 값만으로 신뢰하지 않는다.
- 목록은 cursor pagination과 안정적인 ID 보조 정렬을 기본으로 한다.
- 비동기 작업 접수는 `202 Accepted`와 조회 가능한 job 식별자를 반환한다.
- 생성·결제·보상처럼 재시도 가능한 작업은 멱등성을 설계한다.
- 외부 오류 원문, token, JWT, 비공개 prompt와 stack trace를 응답에 노출하지 않는다.

공통 JSON envelope와 Error Code는 [전체 API 명세](api-specification.md)의 공통 규칙을 사용하며 이 문서에서 복제하지 않는다.

## 주요 흐름

### 인증

OAuth 제공자마다 login/callback adapter를 두고 state를 Redis TTL과 HttpOnly Cookie로 함께 검증한다. 외부 identity를 표준화한 뒤 provider와 provider user ID로 사용자를 조회하거나 최초 생성한다. AICC token은 외부 제공자 token과 분리한다.

### Artwork upload

```text
작품 생성과 Presigned URL 발급
→ 브라우저가 Object Storage에 직접 PUT
→ upload-complete에서 객체 존재·크기·MIME 검증
→ 공개 가능한 상태로 전이
```

### 평가와 외부 작업

진행 중 session과 미완료 Pair는 Redis TTL로 관리하고 검증된 Vote만 PostgreSQL에 저장한다. AI, token provider와 blockchain 연동은 timeout과 실패 상태를 명시하며, 필요하면 request/outbox와 재시도 이력을 분리한다.

## 구현 시 확인할 문서

- [전체 API 명세](api-specification.md)
- [도메인 정책](domain-policy.md)
- [상태 머신](state-machine.md)
- [Flyway 계획](database/migration-plan.md)
- [연동 설계](integration-design.md)
- [Sprint 계획](sprint-plan.md)
