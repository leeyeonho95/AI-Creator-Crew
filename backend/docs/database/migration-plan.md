# 단계별 DB 확장 및 Flyway 계획

이 문서는 기능 개발 순서에 맞춰 PostgreSQL 스키마를 확장하는 기준이다. [현재 ERD](erd.dbml)는 현재 단계에서 구현할 누적 구조만 표현한다. 실제 적용 여부는 Flyway 이력으로 확인하며, 미래 기능의 테이블을 미리 생성하지 않는다.

## 운영 방식

```text
기획 결정 완료
→ 현재 erd.dbml에 필요한 구조 추가
→ 새 Flyway SQL 작성
→ PostgreSQL에 마이그레이션 실행
→ JPA Entity와 ddl-auto=validate 확인
→ Repository 통합 테스트
→ 다음 단계 착수
```

DBML과 SQL은 1:1 관계가 아니다. `erd.dbml`은 그 시점의 전체 구조이고, Flyway SQL은 이전 구조를 현재 구조로 바꾸는 변경 이력이다. 팀 또는 배포 DB에 한 번 적용한 migration은 수정하지 않는다.

## Stage 1 — 인증, Topic, Artwork

목표는 로그인한 사용자가 Topic을 조회하고 이미지를 등록·조회하는 첫 Sprint 데모다.

| 순서 | Flyway 파일 제안 | 생성 대상 | 선행 결정 |
| --- | --- | --- | --- |
| V1 | `V1__create_users_and_auth_identities.sql` | users, auth_identities | 로그인 provider와 계정 정책 |
| V2 | `V2__create_topics.sql` | topics | Topic 생성 주체와 기간 정책 |
| V3 | `V3__create_artworks.sql` | artworks, artwork_generation_metadata | Storage, 파일 제한, 작품 수정과 Prompt 공개 정책 |

현재 `erd.dbml`의 범위다. 첫 Sprint 범위가 바뀌면 V1~V3 번호와 묶음도 SQL 생성 전에 다시 조정할 수 있다. 별도 `upload_assets`와 `topic_entries`는 만들지 않는다. 일반 작품은 `topic_id = null`, Topic 참가 작품은 해당 ID와 `topic_entered_at`을 가진다.

완료 조건:

- 빈 PostgreSQL에 V1~V3가 순서대로 적용된다.
- 같은 migration을 다시 확인해도 이미 성공한 버전은 건너뛴다.
- JPA `ddl-auto=validate`가 통과한다.
- 인증 사용자·Artwork와 선택적 Topic·Artwork 관계가 FK로 보호된다.
- 잘못된 기간, 파일 수치, 상태값을 CHECK 제약으로 거부한다.

## Stage 2 — AI Tagging

AI 담당과 Tag taxonomy 및 요청 계약이 정해진 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V4__create_artwork_tags.sql` | tags, artwork_tags |
| `V5__create_ai_analysis_jobs.sql` | ai_analysis_jobs |

AI 분석 실패가 Artwork 등록을 취소하지 않도록 Job을 별도 관리한다. 처음부터 범용 `outbox_jobs`를 추가하지 않고 `ai_analysis_jobs`가 재시도 큐 역할을 맡는다. 외부 작업 종류가 늘어나면 공통 Outbox 전환을 다시 검토한다.

## Stage 3 — A/B Vote

Pair 재노출, 자기 작품 투표, Session 목표 횟수와 만료 정책이 정해진 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V6__create_vote_sessions.sql` | vote_sessions |
| `V7__create_vote_pairs.sql` | vote_pairs |
| `V8__create_votes.sql` | votes |

`vote_pairs`에는 `topic_id`가 같은 두 Artwork ID를 정규화해 저장하고 실제 좌우 배치를 따로 둔다. `votes.pair_id`는 unique로 두어 Pair당 한 번만 답하게 한다. 범용 `idempotency_requests`는 만들지 않고 Pair·Session의 업무 Unique 제약과 Service 멱등 처리부터 사용한다.

## Stage 4 — Rating과 Ranking

알고리즘, 초기값, 최소 비교 수, 동률과 상위 퍼센트 정책이 확정된 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V9__create_artwork_ratings.sql` | artwork_ratings |
| `V10__create_rating_history.sql` | rating_history |

한 Artwork는 최대 한 Topic에만 참가하므로 Rating은 Artwork에 귀속한다. 초기 Ranking은 `artwork_ratings`와 `artworks.topic_id`로 계산한다. 성능 측정 전에는 `topic_rankings`를 만들지 않는다. 조회 비용이나 대량 재계산 문제가 확인되면 별도 migration으로 캐시 테이블 또는 materialized view를 추가한다.

## Stage 5 — 최종 Ranking과 Blockchain 봉인

Snapshot 직렬화, Hash, Merkle Leaf, Batch, Chain과 컨펌 정책을 Blockchain 담당과 테스트 벡터로 합의한 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V11__create_ranking_snapshots.sql` | ranking_snapshots, ranking_snapshot_entries |
| `V12__create_vote_batches.sql` | vote_batches, vote_batch_items |
| `V13__create_blockchain_requests.sql` | blockchain_requests, blockchain_transaction_attempts |

Snapshot payload와 Entry를 함께 저장하면 생성 시 일치 검증과 불변 정책을 둔다. Blockchain 요청은 가능한 경우 `ranking_snapshot_id`, `vote_batch_id`처럼 실제 FK로 표현한다. 범용 `reference_type/reference_id`는 사용하지 않는 안을 권장한다.

## Stage 6 — Token과 Prompt 열람

ERC-20/DB Token, 잔액 정본, 거래 단위와 구매·환불 정책이 확정된 뒤 추가한다.

| Provider 선택 | Flyway 파일 제안 | 생성 대상 |
| --- | --- | --- |
| 공통 | `V14__create_token_transactions.sql` | token_transactions |
| DB Token일 때만 | `V15__create_token_wallets.sql` | token_wallets |
| 공통 | `V16__create_prompt_purchases.sql` | prompt_purchases, prompt_access |

ERC-20을 잔액 정본으로 선택하면 `token_wallets`는 생성하지 않는다. Purchase가 먼저 생성되고 Token transaction이 Purchase를 참조하는 단방향 관계를 권장한다. 두 테이블이 서로 FK를 가지는 순환 참조는 피한다. 확정된 거래만 PromptAccess를 생성한다.

## Stage 7 이후

Mentoring, Creator Portfolio, 안목 Game, AI Mentoring, AI Studio는 해당 Story가 Sprint에 들어갈 때 별도 ERD 검토와 migration 번호를 배정한다. 테이블 이름만 미리 예약하지 않는다.

## Migration 작성 규칙

- 버전 번호는 저장소의 최신 migration 다음 번호를 사용한다. 위 V1~V16은 현재 migration이 없다는 전제의 제안이다.
- 이미 공유 DB에 적용한 파일의 이름, 내용, 체크섬을 변경하지 않는다.
- 테이블 생성 SQL에는 PK, FK, Unique, CHECK와 필수 인덱스를 함께 넣는다.
- 데이터가 있는 테이블에 NOT NULL 컬럼을 추가할 때는 nullable 추가 → backfill → 검증 → NOT NULL 순서로 나눈다.
- 컬럼·테이블 삭제와 타입 축소는 데이터 보존 및 배포 호환성을 따로 리뷰한다.
- 새 DB는 V1부터 최신 버전까지 실행해 같은 결과를 재현한다.
- 운영 변경 실패는 적용 파일 삭제보다 새 forward-fix migration으로 복구한다.
- ERD, Entity, migration, 통합 테스트를 같은 변경 묶음으로 리뷰한다.

## 단계 착수 체크리스트

1. 해당 단계의 미정 정책이 결정됐는가?
2. 현재 DB의 최신 Flyway 버전을 확인했는가?
3. `erd.dbml`에 변경 후 누적 구조를 반영했는가?
4. 새 SQL이 빈 DB와 기존 최신 DB 모두에서 적용되는가?
5. Entity 검증과 FK·Unique·CHECK 실패 테스트가 통과하는가?
6. 이전 애플리케이션과 새 스키마의 배포 순서가 호환되는가?
