# Spring Boot 구조 및 API 초안

이 문서의 업무 기능 API는 구현 계약 **제안**이다. 실제 구현 상태는 [공통 API 기반 구현 현황](common-api.md)과 실행 중인 OpenAPI를 따른다. 외부 업무 API는 `/api` prefix를 일관되게 사용한다. `/internal`, `/actuator`, OpenAPI 문서 경로는 외부 업무 API prefix와 분리한다. 외부 인증 제공자별 실제 프로토콜은 D02 확정 후 별도 작성한다.

## 애플리케이션 구조

```text
<base-package>/
  common/        # error, response, validation, pagination
  config/        # security, JPA, OpenAPI, profile
  auth/, user/, topic/, artwork/, tag/
  vote/, rating/, ranking/, token/, prompt/, mentoring/, portfolio/
  integration/ai/, integration/blockchain/, integration/storage/
  job/           # DB 기반 재시도/Outbox 처리
```

각 기능 안에 controller/dto/service/domain/repository를 둔다. Controller는 입력·인증을 Service에 연결하고 Entity를 직접 응답하지 않는다. Service가 트랜잭션·권한·외부 작업 예약을 조율한다. Provider/Client 경계를 통해 외부 구현을 교체한다. Redis는 Vote 단계에서 미완료 Pair TTL 저장소로 도입하고, 별도 메시지 브로커는 실제 필요가 확인될 때 추가한다.

## 공통 응답/오류

JSON 성공 응답은 `{"data": ...}` envelope로 통일한다. 단건은 `{"data": {...}}`, 목록은 `{"data":{"items":[],"nextCursor":null,"hasNext":false,"total":0}}` 형태를 사용한다. 사용자 무한 스크롤 목록은 cursor pagination을 기본으로 하며, 정렬 필드는 allowlist와 ID 보조 정렬을 사용한다.

오류 응답은 성공 envelope와 달리 중첩하지 않고 `{"code":"TOPIC_SUBMISSION_CLOSED","message":"작품 등록 기간이 아닙니다.","traceId":"...","fields":[],"details":null}` 형태를 사용한다. `fields`는 요청 필드 검증 오류가 없으면 빈 배열이고, `details`는 Error Code별 화면 문구 구성 값이 없으면 null이다.

`204 No Content`, CSV·이미지 같은 파일 응답, Presigned URL을 사용한 객체 업로드, Actuator 응답에는 JSON 성공 envelope를 적용하지 않는다. 상세 Frontend 반영 계약은 [Frontend API 응답 계약](frontend-api-contract.md)을 따른다.

| HTTP | 예시 code | 의미 |
| --- | --- | --- |
| 400 | VALIDATION_FAILED / INVALID_CHOICE | 형식·입력 조건 오류 |
| 401 | UNAUTHENTICATED | 인증 없음/만료 |
| 403 | FORBIDDEN / PROMPT_ACCESS_REQUIRED | 권한/소유권 부족 |
| 404 | RESOURCE_NOT_FOUND | 조회 가능한 대상 없음 |
| 409 | TOPIC_SUBMISSION_CLOSED / PAIR_ALREADY_ANSWERED / IDEMPOTENCY_CONFLICT / INSUFFICIENT_BALANCE | 현재 업무 상태와 충돌 |
| 413/415 | FILE_TOO_LARGE / UNSUPPORTED_MEDIA_TYPE | 파일 검증 실패 |
| 429 | RATE_LIMITED | 한도 초과 |
| 503 | EXTERNAL_SERVICE_UNAVAILABLE | 동기 외부 의존성 장애 |

비동기 Job 접수는 202와 상태 조회 위치를 반환한다. 외부 오류 원문·Prompt·토큰을 응답/로그에 노출하지 않는다.

## 첫 Sprint API

| Method / path | 인증 | 입력 / 응답 핵심 |
| --- | --- | --- |
| POST /api/auth/{provider}/login | 공개 | 제공자 검증 가능한 code와 합의된 callback 정보 → 서비스 토큰; 상세 교환 흐름 D02 |
| POST /api/auth/local/login | local 전용 | 개발 계정 키 → 서비스 토큰; 운영 라우트 미등록 |
| GET /api/users/me | USER | 내 프로필 |
| PATCH /api/users/me | USER | nickname 등 allowlist; role/userId 변경 금지 |
| GET /api/styles | 공개 | 고정 Style 목록·표시 순서·공개 작품 수 |
| GET /api/tags/suggest | 공개 | 선택 Hashtag와 함께 쓰인 Hashtag 최대 5개 |
| GET /api/works | 공개 | style, tags, sort, cursor → Topic 없는 공개 작품 요약 |
| GET /api/topics | 공개 | status, keyword, page, size → 목록·작품 수 |
| GET /api/topics/{topicId} | 공개 | 목적·규칙·기간·canSubmit/canVote |
| GET /api/topics/{topicId}/works | 공개 | tag, sort, page, size → 공개 작품 요약 |
| POST /api/works | USER | 일반 작품·파일 정보 → `UPLOAD_PENDING` Artwork, Presigned URL과 필수 Header |
| POST /api/topics/{topicId}/works | USER | `topic_id`가 설정된 `UPLOAD_PENDING` Artwork와 Presigned URL |
| POST /api/works/{artworkId}/upload-complete | 소유자 | S3 객체 존재·크기·MIME 확인 → `ACTIVE` |
| GET /api/works/{artworkId} | 공개/소유자 | 공개 메타데이터·이미지·태그; 원문 Prompt 제외 |
| GET /api/users/me/works | USER | 본인 작품·분석 상태 |
| GET /api/works/{artworkId}/prompt | 소유자/열람권 | 비공개 원문; 첫 Sprint는 소유자만 |
| GET /api/works/{artworkId}/analysis | 소유자 | Stretch: Job 상태/태그/재시도 가능 여부 |

본문의 사용자·가격·상태·`topic_id`는 신뢰하지 않는다. 일반 API는 `topic_id = null`, Topic 경로 API는 경로의 Topic ID를 서버가 설정한다. 기존 일반 작품을 Topic에 참가시키거나 생성 후 Topic을 바꾸는 API는 없다. Artwork 생성만으로 공개·투표 가능한 작품이 되지 않으며 완료 API에서 S3 객체를 확인한 뒤 `ACTIVE`로 전환한다.

등록 예시:

```json
{"title":"여름밤 도시","prompt":"사용자 입력 원문","model":"사용한 모델","seed":"42","description":"빛의 대비를 표현","promptVisibility":"PRIVATE","primaryStyleId":"1","subStyleIds":["2"],"hashtags":["야경","도시"],"file":{"filename":"city.png","contentType":"image/png","sizeBytes":2450123}}
```

응답 예시:

```json
{"data":{"workId":"201","status":"UPLOAD_PENDING","upload":{"method":"PUT","url":"https://s3.example/presigned","expiresAt":"2026-09-07T15:30:00Z","requiredHeaders":{"Content-Type":"image/png"}}}}
```

완료 API는 사전 선언과 실제 객체의 MIME·크기가 같은지 확인하고, 실제 이미지의 짧은 변 1024px·최대 10MB·PNG/JPEG/WebP 형식을 재검증한다. 성공하면 SHA-256과 해상도를 저장하고 `ACTIVE`로 전환한다.

```json
{"data":{"workId":"201","status":"ACTIVE","mediumUrl":"https://s3.example/presigned-get","width":1024,"height":1200}}
```

JSON에서 bigint ID는 문자열로 표현하는 안이다. Token 금액도 최소 단위의 정수 문자열을 사용한다.

## 다음 Sprint 및 후속 API

| 단계 | Method / path | 핵심 조건 |
| --- | --- | --- |
| 평가 | POST /api/play/start | 범위·Style·목표 수를 가진 Redis TTL Vote Session 생성 |
| 평가 | GET /api/play/{sessionId}/next | 기존 미완료 Pair 재사용 또는 최대 3개 Pair와 token 발급 |
| 평가 | POST /api/play/{sessionId}/pick | pairId, winnerId, elapsedMs; Pair 검증·1회 소비 후 Vote 즉시 저장 |
| 평가 | POST /api/play/{sessionId}/finish | 완료 조건 확인·결과 반환·멱등 보상 요청 |
| 보상 | GET /api/users/me/missions/daily | 행이 없으면 진행도 0을 계산해 반환하며 조회만으로 DB 행을 만들지 않음 |
| 평가 | GET /api/works/{id}/rating | 현재 Rating·비교 수·알고리즘 버전 |
| 평가 | GET /api/topics/{id}/rankings | 잠정/최종 구분, 자격 미달 표시 |
| Token | GET /api/tokens/balance, GET /api/tokens/transactions | 내 잔액·Provider·기준 시각·거래 상태 |
| 학습 | POST /api/works/{id}/prompt-purchases | 서버 가격 확정, 멱등 구매; 진행 중은 202 |
| 학습 | POST /api/mentoring/questions | 본인 자료·공개 범위 |
| 학습 | POST /api/mentoring/questions/{id}/answers | 유효 Mentor 자격 |
| 학습 | POST /api/mentoring/questions/{id}/adoption | 질문 소유자, answerId가 같은 질문에 속함 |
| Portfolio | GET /api/creators/{id}/portfolio | 공개 결과·Snapshot 버전·봉인 상태 |
| 검증 | GET /api/ranking-snapshots/{id}/verification | payload hash, schema, chain, contract, tx, 상태 |
| 검증 | GET /api/votes/{id}/proof | 본인 표의 leaf/index/proof·봉인 정보; 개인정보 제한 |

관리자 Topic 생성/공개는 `/api/admin/topics`, `/api/admin/topics/{id}/publish`를 제안한다. 첫 Sprint는 관리자 최소 API 또는 명시적 개발 seed로 데모 Topic을 준비한다. 범용 상태 변경 API 대신 의미 있는 행동 API를 사용한다.

## 검증 기준

공통 보안 체인, 잘못된 입력, 다른 사용자의 Artwork 완료 요청, Prompt 응답 누출, Topic 마감 경계, S3 객체 불일치, 완료 요청 재전송을 첫 Sprint 통합 테스트 대상으로 한다. 구현 시 PostgreSQL/Flyway 실제 통합 테스트와 OpenAPI 문서가 이 초안을 대체해야 한다.
