# 데이터베이스 설계

[erd.dbml](erd.dbml)은 **핵심 기능 완료 시점의 목표 누적 스키마**다. 실제 DB는 [단계별 DB 확장 및 Flyway 계획](migration-plan.md)에 따라 기능 개발 순서로 확장한다. ERD에 보인다는 이유만으로 모든 테이블을 첫 migration에서 한꺼번에 생성하지 않는다.

DBML은 핵심 기능 완료 시점의 검토용 설계이며 실행 스키마가 아니다. 현재 실제 DB에는 Flyway V1으로 `users`, `auth_identities`가 구현되어 있다. 나머지 테이블은 해당 기능 개발 단계에서 순서대로 추가한다. JPA Entity는 아직 구현하지 않았다. `erd.png`는 변경 전 공모전 ERD이므로 현재 설계 기준으로 사용하지 않는다.

## 핵심 테이블과 책임

| 테이블 | 책임 |
| --- | --- |
| `users` | 서비스 사용자, 역할, 계정 상태 |
| `auth_identities` | 외부 로그인 제공자의 사용자 식별자 |
| `topics` | 평가 주제, 등록·투표 기간, 평가와 업로드 규칙 |
| `artworks` | 작품 정보, 선택적 Topic 참가, Presigned Upload 상태와 이미지 객체 메타데이터 |
| `artwork_generation_metadata` | 비공개 Prompt, Model, Seed |
| `tags`, `artwork_tags` | 태그 정본과 작품의 N:M 분석 결과; 태그 필터·순위·Pair 후보 조회 지원 |
| `ai_analysis_jobs` | 외부 AI 분석 요청, revision, 재시도와 실패 상태 |
| `votes` | 실제 제출된 불변 투표 원본과 단일 Batch 회원 정보 |
| `artwork_ratings` | 작품별 자주 갱신되는 현재 Rating·승패·비교 수 |
| `rating_history` | Vote별 두 작품의 Rating 전후 값과 적용 순서 |
| `user_mission_progress` | 사용자 행동 시 지연 생성되는 기간별 퀘스트 진행·보상 상태 |
| `ranking_snapshots`, `ranking_snapshot_entries` | Topic 종료 시 고정한 최종 순위와 작품별 결과 |
| `vote_batches` | 블록체인에 봉인할 Vote 집합의 순서·Merkle Root |
| `blockchain_requests` | 한 번의 논리적 봉인 요청과 종합 상태·최종 Attempt 포인터 |
| `blockchain_transaction_attempts` | 재시도/replacement를 포함한 실제 tx 전송 이력 |

```mermaid
erDiagram
  USERS ||--|| AUTH_IDENTITIES : authenticates
  USERS ||--o{ TOPICS : creates
  USERS ||--o{ ARTWORKS : creates
  TOPICS o|--o{ ARTWORKS : owns_new_uploads
  ARTWORKS ||--|| ARTWORK_GENERATION_METADATA : protects
  ARTWORKS ||--o{ ARTWORK_TAGS : classified_as
  TAGS ||--o{ ARTWORK_TAGS : assigned
  ARTWORKS ||--|| ARTWORK_RATINGS : has_current
  VOTES ||--o{ RATING_HISTORY : produces
  VOTE_BATCHES ||--o{ VOTES : contains
  BLOCKCHAIN_REQUESTS ||--o{ BLOCKCHAIN_TRANSACTION_ATTEMPTS : tries
```

## Stage 1 Flyway 분리안

```text
V1__create_users_and_auth_identities.sql
V2__create_topics.sql
V3__create_artworks.sql
```

DBML 파일 하나와 SQL 파일 하나가 대응하지 않는다. ERD는 핵심 기능 완료 시점의 목표 모습이고, 각 SQL은 그 구조까지 순차 확장하는 기능 단위 변경 이력이다. 현재 V1이 적용됐으며 V2와 V3는 각 기능 정책을 확인한 뒤 새 파일로 추가한다.

## SQL 작성 시 필요한 제약

DBML 도구가 모든 PostgreSQL 제약을 표현하지 못하므로 Flyway SQL에서 다음을 보강한다.

| 대상 | 제약 |
| --- | --- |
| 공통 | 상태 문자열 CHECK, UTC `timestamptz`, 변경 가능한 aggregate의 optimistic lock version |
| Topic | `submission_start_at < submission_end_at`, `vote_start_at < vote_end_at`, `submission_end_at <= vote_end_at`, 파일 크기 양수 |
| Artwork upload | 객체 키 unique, 파일 수치는 있으면 양수, `ACTIVE`이면 MIME·크기와 완료 시각 필수, `UPLOAD_PENDING`이면 만료 시각 필수 |
| Metadata | Artwork와 PK 공유 1:1, 일반 조회 DTO와 로그에서 Prompt 제외 |
| Topic 귀속 | 일반/Topic 생성 API가 `topic_id`를 결정하며 생성 이후 변경 금지. Topic 작품은 해당 등록 기간에만 신규 생성 |
| Vote | 서로 다른 A/B, selected는 둘 중 하나이거나 Skip이면 null, Pair token hash unique, Batch 컬럼 세 개는 함께 null 또는 함께 존재 |
| Rating | 현재값과 양쪽 History를 Vote와 한 트랜잭션으로 갱신, `(vote_id, artwork_id)` unique |
| Mission | `(user_id, mission_code, period_date)` unique, 양수 목표·0 이상 진행도, 첫 유효 행동에서만 insert |
| Blockchain | Request 대상은 정확히 하나, CONFIRMED이면 final Attempt 필수, Request별 attempt_no unique |

`selected_artwork_id`가 `artwork_a_id` 또는 `artwork_b_id` 중 하나인지, `SKIPPED`일 때 null인지도 Flyway CHECK로 검증한다. 일반 투표의 두 작품은 모두 `topic_id IS NULL`, Topic 투표는 두 작품과 Vote의 `topic_id`가 같아야 하며 이 교차 행 규칙은 Service 통합 테스트로 보강한다.

Topic과 User 삭제는 기본적으로 `RESTRICT`를 권장한다. Artwork 삭제와 S3 객체 삭제는 한 DB cascade로 묶을 수 없으므로 상태 변경 후 별도 정리 작업으로 처리한다. 계정 탈퇴, 이미지 원본과 Prompt 보존 기간은 정책 확정 후 추가한다.

## Presigned Upload 흐름

일반 등록 요청에서는 `topic_id = null`인 Artwork와 Metadata를 만든다. Topic 화면에서 바로 등록하는 요청은 다음 작업을 수행한다.

```text
Topic 등록 기간·파일 선언 확인
→ 서버가 Artwork 전용 object key 생성
→ 경로의 topic_id가 설정된 새 Artwork를 UPLOAD_PENDING으로 저장
→ ArtworkGenerationMetadata 저장
→ 해당 object key용 Presigned PUT URL 반환
```

브라우저가 S3에 직접 업로드한 뒤 완료 API를 호출한다. 백엔드는 현재 사용자가 Artwork 소유자인지 확인하고 S3 `HEAD` 결과의 객체 키, 크기와 MIME을 검증한 뒤 Artwork를 `ACTIVE`로 바꾼다. 만료 시 `UPLOAD_EXPIRED`로 변경하고 전용 S3 객체를 삭제한다. DB 커밋 이후 AI 분석 작업을 시작하며, AI 장애가 Artwork를 취소하지 않도록 Stage 2에서 영속 Job을 추가한다.

## 이후 확장 원칙

- AI Tagging이 시작될 때 Tag와 분석 Job을 추가한다.
- Vote가 시작될 때 Redis Pair 발급과 완료 Vote 저장을 추가한다. Session·영구 Pair 테이블은 만들지 않는다.
- Rating 알고리즘이 결정된 뒤 현재 점수와 History를 추가한다.
- Ranking 전용 테이블은 성능 필요가 확인될 때까지 만들지 않는다.
- Blockchain 직렬화 계약이 확정된 뒤 Snapshot, Batch, Request와 Attempt를 추가한다.
- Token 정본이 ERC-20인지 DB인지 결정된 뒤 Wallet과 거래 구조를 확정한다.
- 범용 Outbox와 멱등성 테이블은 여러 기능에서 실제로 필요해졌을 때 도입한다.

## 변경 절차

1. 다음 Story의 정책과 외부 계약을 확정한다.
2. 현재 `erd.dbml`에 새 테이블·컬럼·관계를 누적한다.
3. 최신 Flyway 버전 다음 번호로 SQL을 추가한다.
4. 빈 DB와 기존 최신 DB에 migration을 각각 검증한다.
5. JPA Entity의 `ddl-auto=validate`와 PostgreSQL 통합 테스트를 통과한다.
6. 적용된 migration은 수정하지 않고 다음 변경은 새 파일로 처리한다.

자세한 단계별 테이블과 파일명은 [migration-plan.md](migration-plan.md)를 따른다.
