# 단계별 DB 확장 및 Flyway 계획

이 문서는 기능 개발 순서에 맞춰 PostgreSQL 스키마를 확장하는 기준이다. [현재 ERD](erd.dbml)는 핵심 기능 완료 시점의 목표 누적 구조를 표현한다. 실제 DB에는 아래 Stage가 개발될 때 해당 Flyway migration을 순서대로 적용한다.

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

## Stage 1 — 인증, 일반 Artwork와 Gallery 분류 기반

목표는 Topic 없이 등록된 일반 작품을 공개 Gallery에서 탐색할 수 있는 데이터 기반을 만드는 것이다. Topic, Round, Season은 핵심 Gallery 이후의 특수 기능으로 분리한다.

| 순서 | Flyway 파일 제안 | 생성 대상 | 선행 결정 |
| --- | --- | --- | --- |
| V1 | `V1__create_users_and_auth_identities.sql` | users, auth_identities | 로그인 provider와 계정 정책 |
| V1.1 | `V1_1__enforce_unique_user_nickname.sql` | users nickname 길이·대소문자 무시 유일성 | AICC 닉네임 정책 |
| V2 | `V2__create_artworks.sql` | artworks, artwork_generation_metadata | Storage, 파일 제한, 작품 상태와 Prompt 공개 정책 |
| V3 | `V3__create_tags_and_artwork_tags.sql` | tags, artwork_tags | Style 8종 taxonomy와 Hashtag 정규화 정책 |
| V4 | `V4__add_style_catalog_fields.sql` | tags 확장 및 기본 STYLE data | Style 표시 순서, 한국어 Hashtag code, 고정 Style 8종 |
| V5 | `V5__add_user_mentor_flag.sql` | users 확장 | 공개 작품 상세의 Mentor 표시 여부 |
| V6 | `V6__create_blockchain_requests.sql` | blockchain_requests, blockchain_transaction_attempts | listener 요청 멱등성과 거래 시도 이력 |

별도 `styles`, `upload_assets`, `topic_entries` 테이블은 만들지 않는다. Style은 `tags.category = 'STYLE'`, 일반 Hashtag는 `tags.category = 'HASHTAG'`로 관리한다. `artworks`에는 `topic_id`를 두지 않는다.

완료 조건:

- 빈 PostgreSQL에 V1~V6이 순서대로 적용된다.
- 같은 migration을 다시 확인해도 이미 성공한 버전은 건너뛴다.
- JPA `ddl-auto=validate`가 통과한다.
- 사용자·Artwork, Artwork·Metadata, Artwork·Tag 관계가 FK로 보호된다.
- 잘못된 파일 수치, 상태값, Prompt 공개·가격 조합을 CHECK 제약으로 거부한다.
- 작품당 대표 Style은 최대 하나이고 같은 사용자의 같은 이미지 hash 중복을 DB에서 거부한다.
- 공개 Gallery는 `ACTIVE AND hidden = false` 조건과 최신순 cursor에 맞는 부분 인덱스를 사용한다.

## Stage 2 — AI Tagging

AI 담당과 Tag taxonomy 및 요청 계약이 정해진 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V{NEXT}__create_ai_analysis_jobs.sql` | ai_analysis_jobs 및 분석 revision과 Tag 근거 연결 |

AI 분석 실패가 Artwork 등록을 취소하지 않도록 Job을 별도 관리한다. 처음부터 범용 `outbox_jobs`를 추가하지 않고 `ai_analysis_jobs`가 재시도 큐 역할을 맡는다. 외부 작업 종류가 늘어나면 공통 Outbox 전환을 다시 검토한다.

## Stage 3 — 자유 A/B Vote

자기 작품 투표, Pair 재노출 기간과 Redis TTL 정책이 정해진 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V{NEXT}__create_votes.sql` | votes |

`vote_sessions`와 영구 `vote_pairs`는 만들지 않는다. 미완료 Pair는 Redis에 사용자·범위별 TTL로 저장하고 새로고침에는 같은 Pair를 돌려준다. 제출 시 token을 검증·원자적으로 소비하고 실제 결과만 `votes`에 저장한다. `pair_token_hash` unique로 재전송 중복을 막되 원문 token은 DB에 저장하지 않는다.

Vote migration 확정 전 다음 항목을 Evaluation·Blockchain 담당자와 함께 반영한다.

- `votes.season_id`: 시간 범위로 시즌을 추론하지 않고 명시적 FK로 고정한다.
- `votes.response_time_ms`: Pair 발급 시각과 서버 수신 시각으로 Backend가 계산하며 클라이언트 입력을 신뢰하지 않는다.
- `selected_artwork_id`: 정규화 후 Chain 입력의 choice를 유도하는 정본으로 사용한다.
- `SKIPPED`: DB 기록은 유지하지만 Rating, 보상 pairCount, Merkle/CSV에서는 제외한다.
- `reward_claims`: 투표와 게임이 공유하는 영구 Chain reward ID를 발급하고 지급 자격을 기록한다.
- Vote와 Claim 관계는 전역 `processing_sequence`의 시작·끝 범위로 표현하지 않는다. 동시 사용자 Vote가 범위에 섞일 수 있으므로 `votes.reward_claim_id` 또는 별도 연결 테이블을 사용한다.
- `chain_reward_id_seq`는 테스트로 이미 소진된 900,000,001 이상을 사용하지 않도록 운영 범위를 분리한다.

## Stage 4 — Rating과 Ranking

알고리즘, 초기값, 최소 비교 수, 동률과 상위 퍼센트 정책이 확정된 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V{NEXT}__create_artwork_ratings.sql` | artwork_ratings |
| `V{NEXT}__create_rating_history.sql` | rating_history |

모든 일반 작품은 대표 STYLE 범위에서 같은 초기 Rating으로 시작한다. 현재값은 고빈도 갱신 대상인 `artwork_ratings`, Vote별 적용 결과는 `rating_history`에 분리한다. 실시간 Ranking 테이블은 만들지 않고 현재 Rating 정렬로 조회한다.

## Stage 5 — 일일 투표 Mission

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V{NEXT}__create_user_mission_progress.sql` | user_mission_progress |

행은 매일 전체 사용자에게 생성하지 않는다. 사용자의 해당 날짜 첫 유효 투표에서 지연 생성하고 `(user_id, mission_code, period_date)`로 중복을 방지한다. 목표 달성 후에도 자유 투표는 계속 허용하며 보상은 한 번만 지급한다.

## Stage 6 — 주기별 Ranking과 Blockchain 봉인

Snapshot 직렬화, Hash, Merkle Leaf, Batch, Chain과 컨펌 정책을 Blockchain 담당과 테스트 벡터로 합의한 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V{NEXT}__create_ranking_snapshots.sql` | ranking_snapshots, ranking_snapshot_entries |
| `V{NEXT}__create_vote_batches.sql` | vote_batches 및 votes의 Batch 회원 컬럼·FK |
| 기존 V6 구조 사용 | blockchain_requests, blockchain_transaction_attempts |

한 Vote는 최대 한 Batch에만 속하므로 `vote_batch_items` 없이 `votes.vote_batch_id`, `leaf_index`, `leaf_hash`를 사용한다. V6의 범용 Blockchain Request에 `VOTE_BATCH` 또는 `RANKING_SNAPSHOT` 참조를 저장하고, Attempt에는 실제 전송 이력을 남긴다. 성공한 Request는 `final_attempt_id`로 최종 Attempt를 가리킨다.

범용 참조는 다형 관계라 DB FK 대신 `(request_type, reference_type, reference_id)` unique와 Service 검증을 사용한다. `CONFIRMED`이면 `final_attempt_id`가 필수이며, 순환 참조를 피하기 위해 Attempt 테이블 생성 후 Request의 final FK를 추가한다.

## Stage 7 — Token과 Prompt 열람

ERC-20/DB Token, 잔액 정본, 거래 단위와 구매·환불 정책이 확정된 뒤 추가한다.

| Provider 선택 | Flyway 파일 제안 | 생성 대상 |
| --- | --- | --- |
| 공통 | `V{NEXT}__create_token_transactions.sql` | token_transactions |
| DB Token일 때만 | `V{NEXT}__create_token_wallets.sql` | token_wallets |
| 공통 | `V{NEXT}__create_prompt_purchases.sql` | prompt_purchases, prompt_access |

ERC-20을 잔액 정본으로 선택하면 `token_wallets`는 생성하지 않는다. Purchase가 먼저 생성되고 Token transaction이 Purchase를 참조하는 단방향 관계를 권장한다. 두 테이블이 서로 FK를 가지는 순환 참조는 피한다. 확정된 거래만 PromptAccess를 생성한다.

## Stage 7 이후

Topic, Round, Season, Mentoring, Creator Portfolio, 안목 Game, AI Mentoring, AI Studio는 해당 Story가 Sprint에 들어갈 때 별도 ERD 검토와 migration 번호를 배정한다. 테이블 이름만 미리 예약하지 않는다.

## Migration 작성 규칙

- 버전 번호는 저장소의 최신 migration 다음 번호를 사용한다. V1~V6은 현재 적용 순서이며 이후 번호는 후속 기능 착수 시 최신 상태를 다시 확인한다.
- 이미 공유 DB에 적용한 파일의 이름, 내용, 체크섬을 변경하지 않는다.
- 테이블 생성 SQL에는 PK, FK, Unique, CHECK와 필수 인덱스를 함께 넣는다.
- 데이터가 있는 테이블에 NOT NULL 컬럼을 추가할 때는 nullable 추가 → backfill → 검증 → NOT NULL 순서로 나눈다.
- 컬럼·테이블 삭제와 타입 축소는 데이터 보존 및 배포 호환성을 따로 리뷰한다.
- 새 DB는 V1부터 최신 버전까지 실행해 같은 결과를 재현한다.
- 운영 변경 실패는 적용 파일 삭제보다 새 forward-fix migration으로 복구한다.
- ERD, Entity, migration, 통합 테스트를 같은 변경 묶음으로 리뷰한다.

## 단계 착수 체크리스트

Blockchain 관련 Vote·Reward·Season 단계는 [블록체인 연동 후속 확인 사항](../features/blockchain-open-items.md)을 먼저 확인한다.

1. 해당 단계의 미정 정책이 결정됐는가?
2. 현재 DB의 최신 Flyway 버전을 확인했는가?
3. `erd.dbml`에 변경 후 누적 구조를 반영했는가?
4. 새 SQL이 빈 DB와 기존 최신 DB 모두에서 적용되는가?
5. Entity 검증과 FK·Unique·CHECK 실패 테스트가 통과하는가?
6. 이전 애플리케이션과 새 스키마의 배포 순서가 호환되는가?
