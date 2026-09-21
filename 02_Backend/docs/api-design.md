# Spring Boot 애플리케이션 구조

이 문서는 API 구현에 적용할 구조와 설계 원칙을 설명한다. Endpoint 목록과 상세 계약은 [전체 API 명세](api-specification.md)를 사용하고, 현재 작품 연동 세부사항은 [Frontend 연동 안내](frontend-api-contract.md)를 함께 확인한다.

## 모듈 구조

```text
app/                    # 실행 애플리케이션, HTTP, Security, 환경 설정
modules/
  identity/             # User, AuthIdentity, 인증 token 도메인
  artwork/              # Artwork 조회와 업로드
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
- 작품 외부 resource 경로는 Java/DB 명칭인 Artwork와 무관하게 `/api/works`를 사용한다.
- 상태 변경은 의미가 드러나는 행동 endpoint를 사용한다. 예: `/publish`, `/upload-complete`.
- 사용자 ID, 역할, 가격, 소유권을 요청 본문 값만으로 신뢰하지 않는다.
- 목록은 cursor pagination과 안정적인 ID 보조 정렬을 기본으로 한다.
- 생성·결제·보상처럼 재시도 가능한 작업은 멱등성을 설계한다.
- 외부 오류 원문, token, JWT, 비공개 prompt와 stack trace를 응답에 노출하지 않는다.

공통 JSON envelope와 Error Code는 [전체 API 명세](api-specification.md)의 공통 규칙을 사용한다.

## 주요 흐름

### 인증

OAuth 제공자마다 login/callback adapter를 두고 state를 Redis TTL과 HttpOnly Cookie로 함께 검증한다. 외부 identity를 표준화한 뒤 provider와 provider user ID로 사용자를 조회하거나 최초 생성한다. AICC token은 외부 제공자 token과 분리한다.

Frontend는 JWT를 직접 읽거나 저장하지 않는다. Cookie 인증을 사용하고 `GET /api/users/me`로 로그인 상태를 확인한다. 상태 변경 요청은 CSRF token을 header에 함께 보낸다.

### Artwork 조회

| Method / path | 인증 | 핵심 계약 |
| --- | --- | --- |
| `GET /api/styles` | 공개 | 고정 Style 목록, 표시 순서와 공개 작품 수 |
| `GET /api/tags/suggest` | 공개 | 선택 Hashtag와 함께 쓰인 Hashtag 제안 |
| `GET /api/works` | 공개 | Style, Tag, 정렬, cursor 기반 공개 작품 목록 |
| `GET /api/works/{workId}` | 공개 | 공개 작품 상세. 비공개 Prompt 원문 제외 |

Rating 서비스 연결 전에는 작품 상세의 `rating`, `winRate`, `styleRank`가 `null`, `matchCount`가 `0`이다.

### Artwork upload

```text
POST /api/works
→ UPLOAD_PENDING 작품과 Presigned PUT URL 발급
→ 브라우저가 Object Storage에 직접 PUT
→ POST /api/works/{workId}/upload-complete
→ 객체와 이미지를 검증하고 AI 분석 Job 생성
→ aicc.ai.enabled=true  : ANALYSIS_PENDING (Worker가 이어서 판정)
→ aicc.ai.enabled=false : ACTIVE (검사 없이 곧장 공개. 로컬·데모용)
```

등록 요청 예시:

```json
{"title":"여름밤 도시","prompt":"사용자 입력 원문","model":"사용한 모델","seed":"42","description":"빛의 대비를 표현","promptVisibility":"PRIVATE","primaryStyleId":"1","subStyleIds":["2"],"hashtags":["야경","도시"],"file":{"filename":"city.png","contentType":"image/png","sizeBytes":2450123}}
```

등록 준비 응답 예시:

```json
{"data":{"workId":"201","status":"UPLOAD_PENDING","upload":{"method":"PUT","url":"https://storage.example/presigned","expiresAt":"2026-09-07T15:30:00Z","requiredHeaders":{"Content-Type":"image/png"}}}}
```

완료 API는 사전 선언과 실제 객체의 MIME·크기를 비교하고, 짧은 변 1024px 이상·최대 10MB·PNG/JPEG/WebP 형식을 재검증한다. 성공하면 SHA-256과 해상도를 저장하고 최초 AI 분석 Job을 함께 생성한다. FastAPI 분석은 Worker가 비동기로 수행하므로 완료 API는 분석 결과를 기다리지 않는다.

```json
{"data":{"workId":"201","status":"ANALYSIS_PENDING","mediumUrl":"https://storage.example/presigned-get","width":1024,"height":1200}}
```

### 평가와 외부 작업

진행 중 session과 미완료 Pair는 Redis TTL로 관리하고 검증된 Vote만 PostgreSQL에 저장한다. AI, token provider와 blockchain 연동은 timeout과 실패 상태를 명시하며, 필요하면 request/outbox와 재시도 이력을 분리한다.

## 구현 시 확인할 문서

- [전체 API 명세](api-specification.md)
- [Frontend 연동 안내](frontend-api-contract.md)
- [도메인 정책](domain-policy.md)
- [상태 머신](state-machine.md)
- [Flyway 계획](database/migration-plan.md)
- [연동 설계](integration-design.md)
- [Sprint 계획](sprint-plan.md)
