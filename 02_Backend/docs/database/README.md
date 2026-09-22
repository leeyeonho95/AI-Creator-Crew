# 데이터베이스 설계

[erd.dbml](erd.dbml)은 **핵심 기능 완료 시점의 목표 누적 스키마**다. 실제 DB는 [단계별 DB 확장 및 Flyway 계획](migration-plan.md)에 따라 기능 개발 순서로 확장한다. ERD에 보인다는 이유만으로 모든 테이블을 첫 migration에서 한꺼번에 생성하지 않는다.

DBML은 핵심 기능 완료 시점의 검토용 설계이며 실행 스키마가 아니다. 저장소의 Flyway V1~V20은 인증, 일반 작품, 생성 Metadata, Tag 관계, Style catalog, Mentor 표시 여부, 평가 세션·투표·Rating, 블록체인 요청 상태, 사용자 지갑 주소, AI 분석 Job, 스튜디오 생성, 작품 provenance, 사용자 설정, 자체 가입(아이디·비밀번호), 안목 게임 세션, 관리자 검수 결정, 이미지 파생본을 순서대로 구성한다. Topic은 후순위 확장으로 `topics` 정의만 보존하며 migration·FK·API는 없다. 평가 기능의 후속 테이블 V9~V10 설계는 [Evaluation 설계](../features/evaluation/README.md) 5절과 [artwork 연동 계획](../features/evaluation/artwork-integration.md)을 따른다. `erd.png`는 변경 전 공모전 ERD이므로 현재 설계 기준으로 사용하지 않는다.

## 핵심 테이블과 책임

| 테이블 | 책임 |
| --- | --- |
| `users` | 서비스 사용자, 역할, 계정 상태. 로그인 아이디 겸 공개 프로필 주소인 `handle`(`lower(handle)` unique), 내 정보 설정(공개 범위·알림 4종·멘토 단가·프로필 사진) |
| `auth_identities` | 외부 로그인 제공자의 사용자 식별자. 자체 가입의 `password_hash`도 여기 둔다 — 표를 나누면 `auth_identities` 없는 사용자가 생겨 `@OneToOne(optional=false)` 전제가 깨진다 |
| `studio_models` | 스튜디오 생성 모델 카탈로그. 단가·허용 비율·해상도. 허용 값은 프론트 zod 계약이 받는 것만 CHECK로 좁혔다 |
| `studio_generate_jobs` | 스튜디오 생성 잡. 요청 시점 단가를 박아 둔 홀드, GPU 워커 왕복 결과와 실패 사유 |
| `game_sessions` | 끝난 안목 게임 한 판과 지급 예정액. 진행 중인 판은 Redis TTL로만 산다. 보상 멱등키는 `play_sessions`와 같은 `reward_claim_id_seq`를 나눠 쓴다 |
| `artworks` | Topic 없는 일반 작품, 공개 상태, 숨김 여부, 이미지 규격과 내부 Storage 식별 정보. 원본 외에 화면용 파생본 두 개(thumb 512·medium 1024)의 objectKey |
| `artwork_generation_metadata` | Prompt 원문, Model, Seed, Prompt 공개·판매 정책 |
| `tags`, `artwork_tags` | STYLE·HASHTAG 정본과 작품의 N:M 관계; 태그 필터와 대표 Style 조회 지원 |
| `ai_analysis_jobs` | 외부 AI 분석 요청, revision, 재시도와 실패 상태. AI를 끈 환경에서는 `tagger_model`·`moderator_model`이 `disabled`인 행으로 즉시 닫힌다 |
| `artwork_review_decisions` | `REVIEW_NEEDED` 작품에 대한 관리자 승인·반려와 사유·메모. 작품당 한 행 |
| `play_sessions` | 첫 pick에서 생성되는 투표 세션. 보상 멱등키(`reward_claim_id`)와 완료 수 |
| `votes` | 실제 제출된 불변 투표 원본. 노출 순서 그대로 저장, 응답 시간·골드 스탠다드 표시, Stage 6에서 Batch 회원 컬럼 추가 |
| `artwork_ratings` | 작품별 현재 Rating(1/1000 정수)·승패·비교 수. 첫 경기에서 지연 생성 |
| `rating_history` | Vote별 두 작품의 Rating 전후 값, 적용 K, 처리 순서 |
| `ranking_snapshots`, `ranking_snapshot_entries` | STYLE별 시즌 마감 시 고정한 순위와 작품별 결과. 봉인 payload 해시 |
| `game_sets`, `game_questions` | 확정 Snapshot에서 출제한 안목 게임 세트와 문항·답변 |
| `vote_batches` | 블록체인에 봉인할 Vote 집합의 순서·Merkle Root |
| `blockchain_requests` | 범용 Chain 업무 요청, 멱등성 key, 불변 payload와 최종 Attempt 포인터 |
| `blockchain_transaction_attempts` | 재시도/replacement를 포함한 실제 tx 전송 이력 |

```mermaid
erDiagram
  USERS ||--|| AUTH_IDENTITIES : authenticates
  USERS ||--o{ ARTWORKS : creates
  USERS ||--o{ ARTWORK_REVIEW_DECISIONS : decides
  ARTWORKS ||--o| ARTWORK_REVIEW_DECISIONS : reviewed_by
  ARTWORKS ||--|| ARTWORK_GENERATION_METADATA : protects
  ARTWORKS ||--o{ ARTWORK_TAGS : classified_as
  TAGS ||--o{ ARTWORK_TAGS : assigned
  USERS ||--o{ STUDIO_GENERATE_JOBS : generates
  STUDIO_MODELS ||--o{ STUDIO_GENERATE_JOBS : renders_with
  STUDIO_GENERATE_JOBS ||--o| ARTWORKS : produces
  USERS ||--o{ GAME_SESSIONS : finishes
  USERS ||--o{ PLAY_SESSIONS : plays
  PLAY_SESSIONS ||--o{ VOTES : records
  ARTWORKS ||--|| ARTWORK_RATINGS : has_current
  VOTES ||--o{ RATING_HISTORY : produces
  TAGS ||--o{ RANKING_SNAPSHOTS : per_style
  RANKING_SNAPSHOTS ||--o{ RANKING_SNAPSHOT_ENTRIES : fixes
  RANKING_SNAPSHOTS ||--o{ GAME_SETS : sources
  GAME_SETS ||--o{ GAME_QUESTIONS : asks
  VOTE_BATCHES ||--o{ VOTES : contains
  BLOCKCHAIN_REQUESTS ||--o{ BLOCKCHAIN_TRANSACTION_ATTEMPTS : tries
```

## 현재 Flyway 적용 순서

```text
V1__create_users_and_auth_identities.sql
V1_1__enforce_unique_user_nickname.sql
V2__create_artworks.sql
V3__create_tags_and_artwork_tags.sql
V4__add_style_catalog_fields.sql
V5__add_user_mentor_flag.sql
V6__create_play_sessions_and_votes.sql
V7__create_artwork_ratings_and_history.sql
V7_1__create_blockchain_requests.sql
V8__add_user_wallet_address.sql
V8_1__use_varchar_for_hash_columns.sql
V9__fix_hash_column_types.sql
V10__update_style_catalog_to_seven_styles.sql
V11__create_ai_analysis_jobs.sql
V12__align_pixel_art_style_code.sql
V13__create_studio_models.sql
V14__create_studio_generate_jobs.sql
V15__add_artwork_provenance.sql
V16__add_user_settings.sql
V17__add_user_handle_and_password.sql
V18__create_game_sessions.sql
V19__create_artwork_review_decisions.sql
V20__add_artwork_image_derivatives.sql
```

**새 migration을 만들기 전에 `origin/dev`의 마지막 번호를 확인한다.** 브랜치를 따로 파면 양쪽
다 "다음은 N"이라고 판단하고, 같은 번호가 둘이면 Flyway가 기동을 거부한다. 계획의 예약 번호가
아니라 저장소의 실제 마지막 번호가 기준이다 — [migration-plan.md](migration-plan.md) 참조.

DBML 파일 하나와 SQL 파일 하나가 대응하지 않는다. ERD는 핵심 기능 완료 시점의 목표 모습이고, 각 SQL은 그 구조까지 순차 확장하는 기능 단위 변경 이력이다. V1은 변경하지 않으며 V2는 작품·생성 Metadata, V3는 STYLE·HASHTAG와 작품 연결을 추가한다.

## SQL 작성 시 필요한 제약

DBML 도구가 모든 PostgreSQL 제약을 표현하지 못하므로 Flyway SQL에서 다음을 보강한다.

| 대상 | 제약 |
| --- | --- |
| 공통 | 상태 문자열 CHECK, UTC `timestamptz`, 변경 가능한 aggregate의 optimistic lock version |
| Artwork upload | 객체 키 unique, 파일 수치는 있으면 양수, 업로드 이후 상태이면 MIME·크기·해상도·hash와 완료 시각 필수 |
| Artwork 공개 | Gallery 대상은 `ACTIVE AND hidden = false`; 숨김 여부는 공개 상태와 분리 |
| Artwork 이미지 | 파생본 objectKey는 각각 부분 unique. 화면 조회는 `COALESCE(파생본, 원본)`으로 읽어 V20 이전 작품도 끊기지 않는다 |
| Metadata | Artwork와 PK 공유 1:1, 일반 조회 DTO와 로그에서 Prompt 제외, FOR_SALE일 때만 양수 가격 허용 |
| Tag | category는 STYLE/HASHTAG, code는 정규화, 작품당 대표 Style은 최대 하나 |
| Play session | `session_key` unique, `target_pairs`는 null 또는 양수, 상태 문자열 CHECK |
| Vote | 서로 다른 A/B, SELECTED면 selected가 둘 중 하나이고 `processing_sequence` 필수, SKIPPED면 둘 다 null, `pair_token_hash` unique·hex 64자, Batch 컬럼 세 개는 함께 null 또는 함께 존재 |
| Rating | `rating_milli >= 0`, `wins + losses = comparison_count`, History는 `after − before = delta`와 `(vote_id, artwork_id)` unique. 현재값과 양쪽 History를 Vote와 한 트랜잭션으로 갱신 |
| Snapshot | `(style_tag_id, snapshot_version)` unique, `period_start_at < period_end_at`, entries는 `eligible = (rank IS NOT NULL)`, rank 부분 unique |
| Game | `correct_count BETWEEN 0 AND question_count`, 정답·답변은 문항의 두 작품 중 하나, `(game_set_id, question_no)` unique |
| Blockchain | Request 대상은 정확히 하나, CONFIRMED이면 final Attempt 필수, Request별 attempt_no unique |

이 CHECK들은 각 평가 기능의 Flyway SQL에 넣는다. 투표 Pair의 두 작품이 발급 당시 같은 대표 STYLE인지 Service 통합 테스트로 보강한다.

User 삭제는 `RESTRICT`로 보호한다. Artwork 삭제와 S3 객체 삭제는 한 DB cascade로 묶을 수 없으므로 상태 변경 후 별도 정리 작업으로 처리한다. 계정 탈퇴, 이미지 원본과 Prompt 보존 기간은 정책 확정 후 추가한다.

## Presigned Upload 흐름

일반 등록 요청은 다음 작업을 수행한다.

```text
파일 선언 확인
→ 서버가 Artwork 전용 object key 생성
→ Topic 없는 Artwork를 UPLOAD_PENDING으로 저장
→ ArtworkGenerationMetadata 저장
→ 해당 object key용 Presigned PUT URL 반환
```

브라우저가 S3에 직접 업로드한 뒤 완료 API를 호출한다. 백엔드는 현재 사용자가 Artwork 소유자인지 확인하고 객체의 키·크기·MIME과 실제 이미지 내용을 검증한 뒤 최초 AI 분석 Job을 같은 트랜잭션에서 만든다. 만료 시 `UPLOAD_EXPIRED`로 변경하고 전용 S3 객체를 삭제한다.

**완료 API가 곧바로 `ACTIVE`로 보내지는 않는다.** V11에서 AI 분석이 들어오면서 한 단계가 늘었고, 끝 상태는 `aicc.ai.enabled`에 따라 갈린다.

| 스위치 | Artwork | AI Job |
| --- | --- | --- |
| `true` | `ANALYSIS_PENDING` | `QUEUED` → Worker가 판정에 따라 `ACTIVE`·`REVIEW_NEEDED`·`REJECTED`로 옮긴다 |
| `false` | `ACTIVE` | `SUCCEEDED` (`tagger_model`·`moderator_model` = `disabled`) |

Job을 넣는 쪽은 스위치와 무관하게 늘 돌고 꺼내는 쪽(`AiAnalysisWorker`)만 조건부 Bean이다. 분기가 없으면 AI를 끈 환경에서 작품이 `ANALYSIS_PENDING`에 영구히 갇힌다. `REVIEW_NEEDED`를 매듭짓는 것은 `artwork_review_decisions`에 남는 관리자 판단이다.

## 이후 확장 원칙

- AI Tagging이 시작될 때 분석 Job과 Tag assignment revision 근거를 추가한다.
- 미완료 Pair와 세션 진행 상태는 Redis TTL이며 `play_sessions`는 첫 pick에서만 생성한다. 영구 Pair 테이블은 만들지 않는다.
- Rating은 기술 스펙 4-2의 정수 Elo(`elo-int-v1`)로 확정됐다. 알고리즘 변경은 새 `algorithm_version`으로만 한다.
- 일일 미션 테이블은 기능목록 TKN-02/03이 대체해 만들지 않는다.
- Ranking 전용 테이블은 성능 필요가 확인될 때까지 만들지 않는다.
- Blockchain 직렬화 계약이 확정된 뒤 Snapshot, Batch, Request와 Attempt를 추가한다.
- Token 정본이 ERC-20인지 DB인지 결정된 뒤 Wallet과 거래 구조를 확정한다.
- Topic은 정의만 보존하며 필요해지면 nullable 컬럼 ALTER로 되살린다.
- 범용 Outbox와 멱등성 테이블은 여러 기능에서 실제로 필요해졌을 때 도입한다.

## 변경 절차

1. 다음 Story의 정책과 외부 계약을 확정한다.
2. 현재 `erd.dbml`에 새 테이블·컬럼·관계를 누적한다.
3. 최신 Flyway 버전 다음 번호로 SQL을 추가한다.
4. 빈 DB와 기존 최신 DB에 migration을 각각 검증한다.
5. JPA Entity의 `ddl-auto=validate`와 PostgreSQL 통합 테스트를 통과한다.
6. 적용된 migration은 수정하지 않고 다음 변경은 새 파일로 처리한다.

자세한 단계별 테이블과 파일명은 [migration-plan.md](migration-plan.md)를 따른다.
