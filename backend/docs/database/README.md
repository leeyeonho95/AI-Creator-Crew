# 데이터베이스 설계

[erd.dbml](erd.dbml)은 **현재 개발 단계에서 구현할 누적 스키마**다. 현재는 Stage 1인 인증·Topic·Artwork의 5개 테이블만 포함한다. 이후 기능은 [단계별 DB 확장 및 Flyway 계획](migration-plan.md)에 따라 해당 Sprint에서 ERD와 새 migration을 함께 추가한다.

아직 Flyway SQL, JPA Entity, Spring Boot 실행 코드는 없다. DBML은 검토용 설계이며 실행 스키마가 아니다. `erd.png`는 변경 전 공모전 ERD이므로 현재 설계 기준으로 사용하지 않는다.

## 현재 범위 — Stage 1

| 테이블 | 책임 |
| --- | --- |
| `users` | 서비스 사용자, 역할, 계정 상태 |
| `auth_identities` | 외부 로그인 제공자의 사용자 식별자 |
| `topics` | 평가 주제, 등록·투표 기간, 평가와 업로드 규칙 |
| `artworks` | 작품 정보, 선택적 Topic 참가, Presigned Upload 상태와 이미지 객체 메타데이터 |
| `artwork_generation_metadata` | 비공개 Prompt, Model, Seed |

```mermaid
erDiagram
  USERS ||--|| AUTH_IDENTITIES : authenticates
  USERS ||--o{ TOPICS : creates
  USERS ||--o{ ARTWORKS : creates
  TOPICS o|--o{ ARTWORKS : includes
  ARTWORKS ||--|| ARTWORK_GENERATION_METADATA : protects
```

## Stage 1 Flyway 분리안

```text
V1__create_users_and_auth_identities.sql
V2__create_topics.sql
V3__create_artworks.sql
```

DBML 파일 하나와 SQL 파일 하나가 대응하지 않는다. ERD는 V1~V3까지 적용한 전체 모습이고, 각 SQL은 기능 단위 변경 이력이다. 실제 파일은 Java/Spring Boot/PostgreSQL 버전과 미정 정책을 정하고 프로젝트 기반을 생성할 때 작성한다.

## SQL 작성 시 필요한 제약

DBML 도구가 모든 PostgreSQL 제약을 표현하지 못하므로 Flyway SQL에서 다음을 보강한다.

| 대상 | 제약 |
| --- | --- |
| 공통 | 상태 문자열 CHECK, UTC `timestamptz`, 변경 가능한 aggregate의 optimistic lock version |
| Topic | `submission_start_at < submission_end_at`, `vote_start_at < vote_end_at`, `submission_end_at <= vote_end_at`, 파일 크기 양수 |
| Artwork upload | 객체 키 unique, 파일 수치는 있으면 양수, `ACTIVE`이면 MIME·크기와 완료 시각 필수, `UPLOAD_PENDING`이면 만료 시각 필수 |
| Metadata | Artwork와 PK 공유 1:1, 일반 조회 DTO와 로그에서 Prompt 제외 |
| Topic 참가 | `topic_id IS NULL`이면 `topic_entered_at IS NULL`; Topic이 있으면 참가 시각 필수. Topic 이동 금지는 Service에서 검증 |

Topic과 User 삭제는 기본적으로 `RESTRICT`를 권장한다. Artwork 삭제와 S3 객체 삭제는 한 DB cascade로 묶을 수 없으므로 상태 변경 후 별도 정리 작업으로 처리한다. 계정 탈퇴, 이미지 원본과 Prompt 보존 기간은 정책 확정 후 추가한다.

## Presigned Upload 흐름

일반 등록 요청에서는 `topic_id = null`인 Artwork와 Metadata를 만든다. Topic 화면에서 바로 등록하는 요청은 다음 작업을 수행한다.

```text
Topic 등록 기간·파일 선언 확인
→ 서버가 Artwork 전용 object key 생성
→ topic_id와 topic_entered_at이 설정된 Artwork를 UPLOAD_PENDING으로 저장
→ ArtworkGenerationMetadata 저장
→ 해당 object key용 Presigned PUT URL 반환
```

브라우저가 S3에 직접 업로드한 뒤 완료 API를 호출한다. 백엔드는 현재 사용자가 Artwork 소유자인지 확인하고 S3 `HEAD` 결과의 객체 키, 크기와 MIME을 검증한 뒤 Artwork를 `ACTIVE`로 바꾼다. 만료 시 `UPLOAD_EXPIRED`로 변경하고 전용 S3 객체를 삭제한다. DB 커밋 이후 AI 분석 작업을 시작하며, AI 장애가 Artwork를 취소하지 않도록 Stage 2에서 영속 Job을 추가한다.

## 이후 확장 원칙

- AI Tagging이 시작될 때 Tag와 분석 Job을 추가한다.
- Vote가 시작될 때 Session, Pair, Vote를 추가한다.
- Rating 알고리즘이 결정된 뒤 현재 점수와 History를 추가한다.
- Ranking 전용 테이블은 성능 필요가 확인될 때까지 만들지 않는다.
- Blockchain 직렬화 계약이 확정된 뒤 Snapshot, Batch, 전송 시도를 추가한다.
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
