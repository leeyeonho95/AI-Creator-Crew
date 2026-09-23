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
| V10 | `V10__update_style_catalog_to_seven_styles.sql` | 활성 STYLE data 전환 | 기존 ID 보존, 픽셀아트 신규 ID |
| V12 | `V12__align_pixel_art_style_code.sql` | 픽셀 아트 code를 `style-9`로 정정 | FastAPI vocabulary 0.2 |

별도 `styles`, `upload_assets`, `topic_entries` 테이블은 만들지 않는다. Style은 `tags.category = 'STYLE'`, 일반 Hashtag는 `tags.category = 'HASHTAG'`로 관리한다. `artworks`에는 `topic_id`를 두지 않는다.

V10은 확정된 화풍 정책에 맞춰 기존 Style ID를 보존한 채 활성 카탈로그를 7종으로 전환한다. `사이버·SF`, `빈티지·레트로` 행은 과거 참조를 위해 비활성 상태로 유지하고 픽셀 아트를 신규 ID로 추가한다. 이후 전달된 FastAPI 명세에서 정식 code가 `pixel-art`가 아니라 `style-9`로 확정되어, 이미 공유된 V10을 수정하지 않고 V12에서 정정한다.

완료 조건:

- 빈 PostgreSQL에 V1~V5가 순서대로 적용된다.
- 같은 migration을 다시 확인해도 이미 성공한 버전은 건너뛴다.
- JPA `ddl-auto=validate`가 통과한다.
- 사용자·Artwork, Artwork·Metadata, Artwork·Tag 관계가 FK로 보호된다.
- 잘못된 파일 수치, 상태값, Prompt 공개·가격 조합을 CHECK 제약으로 거부한다.
- 작품당 대표 Style은 최대 하나이고 같은 사용자의 같은 이미지 hash 중복을 DB에서 거부한다.
- 공개 Gallery는 `ACTIVE AND hidden = false` 조건과 최신순 cursor에 맞는 부분 인덱스를 사용한다.

## Stage 2 — AI Tagging

AI 담당과 Tag taxonomy 및 요청 계약이 정해진 뒤 추가한다.

| Flyway 파일 | 생성 대상 |
| --- | --- |
| `V11__create_ai_analysis_jobs.sql` | Artwork 분석 상태·선언 Style, Tag taxonomy 확장, ai_analysis_jobs 및 분석 revision의 Tag 근거 |
| `V13__create_studio_models.sql` | 스튜디오 생성 모델 카탈로그. 처음 V11 로 올렸다가 번호 충돌로 밀었다 |
| `V14__create_studio_generate_jobs.sql` | 스튜디오 생성 잡. V12 → V14 (studio_models FK 순서 유지) |

AI 분석 실패가 Artwork 등록을 취소하지 않도록 Job을 별도 관리한다. 처음부터 범용 `outbox_jobs`를 추가하지 않고 `ai_analysis_jobs`가 재시도 큐 역할을 맡는다. 외부 작업 종류가 늘어나면 공통 Outbox 전환을 다시 검토한다.

## Stage 3 — 투표 세션과 Vote (Evaluation 커밋 4~6, V6·V7 적용 완료)

설계는 [Evaluation 설계](../features/evaluation/README.md) 5절, 구현 계획은 [artwork 연동 계획](../features/evaluation/artwork-integration.md)을 따른다. Rating 계산기·추첨기·Redis 저장소는 이미 구현됐다.

| Flyway 파일 | 생성 대상 |
| --- | --- |
| `V6__create_play_sessions_and_votes.sql` | `reward_claim_id_seq`, `vote_processing_seq`, play_sessions, votes |
| `V7__create_artwork_ratings_and_history.sql` | artwork_ratings(1/1000 정수), rating_history |

미완료 Pair와 세션 진행 상태는 Redis TTL이고 `play_sessions`는 첫 pick에서만 생성한다. `pair_token_hash` unique로 재전송 중복을 막되 원문 token(pairId)은 DB에 저장하지 않는다. Batch 컬럼(`vote_batch_id`, `leaf_index`, `leaf_hash`)은 Stage 6에서 nullable ALTER로 추가한다. 일일 미션 테이블(`user_mission_progress`)은 기능목록 TKN-02/03이 대체해 만들지 않는다.

Vote·보상 후속 migration에는 다음 항목을 Evaluation·Blockchain 담당자가 함께 반영한다.

- `votes.season_id`: 시간 범위로 시즌을 추론하지 않고 명시적 FK로 고정한다.
- `votes.response_time_ms`: Pair 발급 시각과 서버 수신 시각으로 Backend가 계산하며 클라이언트 입력을 신뢰하지 않는다.
- `selected_artwork_id`: 정규화 후 Chain 입력의 choice를 유도하는 정본으로 사용한다.
- `SKIPPED`: DB 기록은 유지하지만 Rating, 보상 pairCount, Merkle/CSV에서는 제외한다.
- `reward_claims`: 투표와 게임이 공유하는 영구 Chain reward ID를 발급하고 지급 자격을 기록한다.
- Vote와 Claim 관계는 전역 `processing_sequence`의 시작·끝 범위로 표현하지 않는다. 동시 사용자 Vote가 범위에 섞일 수 있으므로 `votes.reward_claim_id` 또는 별도 연결 테이블을 사용한다.
- `chain_reward_id_seq`는 테스트로 이미 소진된 900,000,001 이상을 사용하지 않도록 운영 범위를 분리한다.

### Blockchain 공통 요청 상태 (V7.1)

| Flyway 파일 | 생성 대상 |
| --- | --- |
| `V7_1__create_blockchain_requests.sql` | blockchain_requests, blockchain_transaction_attempts |

가입 보상, Vote Batch, Ranking Snapshot 등 Chain 업무는 범용 Request에 멱등 key와 불변 payload를 저장하고,
Attempt에 실제 listener 전송과 receipt 결과를 기록한다.

## 사용자 지갑 주소 — V8

로그인 이후 연결한 EVM 주소를 사용자와 1:1로 연결한다. 기존 사용자와 OAuth 완료 직후의 미연결 상태를 허용하기 위해 nullable로 추가하며, 소문자 42자 형식 CHECK와 NULL 제외 unique index를 적용한다.

| Flyway 파일 | 변경 대상 |
| --- | --- |
| `V8__add_user_wallet_address.sql` | `users.wallet_address`와 형식·유일성 제약 |

### 해시 컬럼 타입 정정 (V8_1, 적용 완료)

`votes.pair_token_hash`(V6)와 `blockchain_requests.payload_hash`(V7_1)를 `char(64)`로 만들었는데, char(n)은 blank-padded 타입이라 Hibernate가 String 필드를 varchar로 매핑하는 것과 맞지 않았다. 엔티티마다 `@JdbcTypeCode(SqlTypes.CHAR)`를 붙여야 `ddl-auto=validate`를 통과했고, 빠뜨리면 기동이 실패했다(실제로 V7_1 병합 직후 모든 통합 테스트가 죽었다).

길이와 형식은 이미 CHECK 제약(`^[0-9a-f]{64}$`)이 강제하므로 고정 길이 타입으로 얻는 것이 없다. 두 컬럼을 `varchar(64)`로 바꾸고 애너테이션을 제거했다.

기존 파일을 고치지 않고 새 번호로 추가했다. 당시 V9는 Stage 4용으로 계획되어 V1_1·V7_1과 같은 `_1` 관례를 따랐지만, 실제 저장소에는 이후 별도 정정 migration이 V9를 사용했다.

| Flyway 파일 | 변경 대상 |
| --- | --- |
| `V8_1__use_varchar_for_hash_columns.sql` | `blockchain_requests.payload_hash`, `votes.pair_token_hash` → `varchar(64)` |

### 해시 컬럼 타입 추가 정정 (V9, 적용 완료)

`V9__fix_hash_column_types.sql`이 같은 두 해시 컬럼을 `varchar(64)`로 수렴시킨다. 이미 공유된 migration이므로 번호와 내용을 유지한다. 이로 인해 이전 계획의 V9 이후 예약 번호를 아래처럼 순연했다.

운영 DB에는 같은 ALTER를 손으로 먼저 적용했다. 같은 타입으로 다시 바꾸는 것은 무해하므로 이 마이그레이션은 어느 환경에서 돌아도 같은 상태로 수렴한다. unique 인덱스와 CHECK 제약은 타입 변경 시 유지된다.

> **예약 번호는 계획일 뿐이다.** 실제로 머지되는 파일이 번호를 가져가고 계획은 밀린다.
> 2026-09-21 에 studio 가 V13·V14, WorkRegistry provenance가 V15를 사용하면서 아래를 V16~V18로 순연했고,
> 같은 날 사용자 설정이 **V16** 을 가져갔다. 관리자 검수 결정과 이미지 파생본도 처음에는
> V17·V18 을 썼지만, 그 사이 `dev` 가 **V17**(아이디·비밀번호)과 **V18**(게임 세션)을 먼저
> 가져가는 바람에 2026-09-22 에 **V19·V20** 으로 다시 밀었다. 아래 예약도 V21~V23 으로 순연했다.
> 예약해 둔 번호가 네 번 연속 다른 기능에 먹혔다 — 이 표의 번호를 믿고 파일을 만들지 말 것.
>
> 브랜치를 따로 파면 양쪽 다 "다음은 11"이라고 판단한다. 실제로 V11·V12 가
> 각각 두 개씩 생겨 **Flyway 가 기동을 거부했고 테스트 244건이 한 번에 죽었다.**
> 새 마이그레이션을 만들기 전에 `origin/dev` 의 마지막 번호를 확인할 것:
>
> ```bash
> git fetch origin && git ls-tree --name-only origin/dev >   -- 02_Backend/app/src/main/resources/db/migration/ | sort -V | tail -3
> ```
>
> `06_Infra/scripts/check-contracts.sh` 가 같은 번호 두 개를 배포 전에 잡는다.

## 작품 WorkRegistry provenance — V15

작품 생성 출처와 온체인 등록 결과를 보존한다. 일반 업로드는 `UPLOADED`, Studio 생성 경로는 `GENERATED`를 애플리케이션이 지정한다. 기존 데이터는 `studio_generate_jobs.artwork_id` 참조가 있으면 `GENERATED`, 나머지는 `UPLOADED`로 backfill한다.

| Flyway 파일 | 변경 대상 |
| --- | --- |
| `V15__add_artwork_provenance.sql` | `artworks.origin`, `image_keccak256_hash`, `onchain_work_id`, `onchain_confirmed_at` 및 제약·인덱스 |

txHash와 제출 상태는 기존 `blockchain_requests`, `blockchain_transaction_attempts`가 정본이므로 `artworks`에 중복 저장하지 않는다.

## 내 정보 설정 — V16 (적용 완료)

내 정보 화면(SC-27)이 요구하는 공개 범위·알림·멘토 단가를 `users`에 컬럼으로 추가한다. 별도 표를 만들지 않은 것은 전부 사용자당 한 값이고 조인이 늘 따라붙기 때문이다.

| Flyway 파일 | 변경 대상 |
| --- | --- |
| `V16__add_user_settings.sql` | `users`의 `public_profile`, `rank_visible`, `prompt_default`, `notify_*` 4종, `mentor_price`, `mentor_daily_limit`, `profile_image` |

`profile_image` 는 업로드 경로(`POST /api/me/profile-image`)가 아직 없는데도 미리 만들었다. 없으면 `PATCH {profileImage: null}`(사진 지우기)를 받을 자리가 없다.

## 자체 가입 — V17 (적용 완료)

아이디·비밀번호 가입을 받는다. 소셜 로그인 흐름은 건드리지 않는다.

| Flyway 파일 | 변경 대상 |
| --- | --- |
| `V17__add_user_handle_and_password.sql` | `users.handle`, `lower(handle)` unique index, `auth_identities.password_hash` |

`handle` 은 로그인 아이디이면서 공개 프로필 주소(`/u/:handle`)다. 컬럼이 없던 동안
`MyProfileService.handleOf()` 가 `"u" + userId` 로 지어내고 있었고, 백필에 같은 규칙을 써서
이미 나간 프로필 주소가 그대로 유지된다. 그래서 `^u[0-9]+$` 는 예약어다 — 누가 `u1` 로
가입하면 id 가 1인 사용자와 부딪힌다.

유일성은 `lower(handle)` 기준이다. 구분하게 두면 `Admin` 과 `admin` 이 따로 만들어지는데
중복 확인은 한쪽만 막아서, 화면은 「쓸 수 있다」고 하고 가입에서 unique 위반이 난다.
NULL 은 서로 중복으로 보지 않으므로 OAuth 만 쓰는 계정은 비워 둬도 된다.

`password_hash` 를 별도 표로 빼지 않고 `auth_identities` 에 둔 것은, 표를 나누면
`auth_identities` 가 없는 사용자가 생기는데 기존 코드가 `AuthIdentity` 를
`@OneToOne(optional = false)` 로 전제하고 있어 그 순간 깨지기 때문이다. OAuth 행은 null 이다.

## 안목 게임 세션 — V18 (적용 완료)

끝난 게임 한 판을 기록하고 보상 청구의 멱등키를 잡는다.

| Flyway 파일 | 생성 대상 |
| --- | --- |
| `V18__create_game_sessions.sql` | game_sessions |

**진행 중인 판은 여기 없다.** Redis TTL 로만 산다 — 끝나지 않은 판은 남겨 둘 값이 없고
보상이 걸리는 것은 판이 끝나는 순간이다. `play_sessions` 를 첫 pick 에서만 만드는 것과 같다.

`reward_claim_id` 는 `play_sessions` 와 **같은 `reward_claim_id_seq`** 를 쓴다(D16).
`CrewToken.claimGameReward` 의 `setId` 가 `claimSessionReward` 의 `sessionId` 와 같은 키
공간이라, 두 표가 번호를 나눠 써야 겹치지 않는다.

`earned_tokens` 는 규칙대로 계산한 **지급 예정액**이다. 난이도별로 2·5·9 T 이고 컨트랙트가
난이도를 모르므로 금액은 오프체인이 정해 넘긴다. 실제로 체인에 나갔는지는 `reward_claim_id`
로 좇는다. 지금 `GameRewardPort` 에 붙어 있는 것은 no-op 이고, 금액을 받는 창구
(`GameRewardService`)는 열려 있으나 어댑터가 아직 없다.

아래 Stage 5 의 `game_sets`·`game_questions` 는 **이것과 다른 표**다. 이쪽은 끝난 판의
결과이고, 그쪽은 확정 Snapshot 에서 출제한 문항이다. 현재 출제는 Redis 와 후보 조회로
돌고 있어 그 표는 아직 없다.

## 관리자 작품 검수 — V19 (적용 완료)

`REVIEW_NEEDED` 작품을 사람이 매듭짓는다(SC-30). **업로드 흐름의 마지막 관문이다** — 배포 기본값인 `TAG_ENGINE=clip`에는 유해 판정기가 없어 ML이 `decision=review`를 돌려주고, 승인하지 않으면 갤러리에 아무것도 올라가지 않는다.

| Flyway 파일 | 생성 대상 |
| --- | --- |
| `V19__create_artwork_review_decisions.sql` | artwork_review_decisions |

`artworks.status`만으로는 **왜** 반려됐는지가 남지 않는다. 창작자에게 사유가 가야 하고, 이의신청 때 판단 근거가 있어야 하며, 창작자별 반려 수가 반복 위반을 가려낸다. 승인도 함께 적는다 — 검사를 통과한 `ACTIVE`와 AI를 끈 채 올라온 `ACTIVE`를 구별할 수 없기 때문이다.

작품당 결정은 하나이고 `artwork_id`가 PK다. 쌓으면 화면이 어느 것을 최종으로 볼지 매번 정해야 한다. 반려에는 `reason`이 필수, 승인에는 없어야 한다는 것을 CHECK로 막는다.

이의신청 표는 만들지 않았다. `tab=appeal`은 늘 빈 목록이고 `appeal` 필드는 늘 `null`이다.

## 이미지 파생본 — V20 (적용 완료)

모든 화면이 원본 objectKey 하나를 Presigned GET 으로 내보내고 있었다. 업로드 상한이 10MB 이고 갤러리 한 쪽이 20장이라 **최악의 경우 한 쪽에서 200MB 를 받는다.** 투표는 한 세션이 20쌍, 곧 40장이라 더 나쁘다.

| Flyway 파일 | 변경 대상 |
| --- | --- |
| `V20__add_artwork_image_derivatives.sql` | `artworks.image_thumb_object_key`, `image_medium_object_key` 및 부분 unique 인덱스 |

값은 **objectKey** 이지 URL 이 아니다 — Presigned URL 은 수명이 짧아 저장하면 안 된다. 둘 다 nullable 인 이유는 (1) 이 migration 이전 작품에는 파생본이 없고 (2) 파생 생성 실패가 업로드를 막지 않기 때문이다. 읽는 쪽은 `COALESCE(파생본, 원본)` 으로 떨어진다.

형식은 **JPEG** 다. 설계 논의에서는 WebP 가 나왔지만 JDK `ImageIO` 에 WebP writer 가 없어 네이티브 라이브러리를 Docker 이미지에 넣어야 한다. 줄어드는 양의 대부분은 크기를 줄이는 데서 오지 형식에서 오지 않는다. 저장하는 것이 objectKey 라 나중에 바꿔도 컬럼은 그대로다.

## Stage 4 — 시즌 Snapshot (Evaluation 커밋 8)

| Flyway 파일 | 생성 대상 |
| --- | --- |
| `V21__create_ranking_snapshots.sql` | ranking_snapshots, ranking_snapshot_entries |

스타일별 기간 마감 시 cutoff 이하의 `processing_sequence`로 순위를 고정한다. `period_*`, `match_count`, `work_count`는 `SeasonRegistry.sealSeason` 인자와 대응한다.

## Stage 5 — 안목 게임 (Evaluation 커밋 9)

| Flyway 파일 | 생성 대상 |
| --- | --- |
| `V22__create_game_sets.sql` | game_sets, game_questions |

문항은 확정 Snapshot entries에서만 만들고 PROMPT 게임은 `prompt_visibility = PUBLIC` 작품만 쓴다.

## Stage 6 — Blockchain 봉인

Snapshot 직렬화, Hash, Merkle Leaf, Batch, Chain과 컨펌 정책을 Blockchain 담당과 테스트 벡터로 합의한 뒤 추가한다.

| Flyway 파일 제안 | 생성 대상 |
| --- | --- |
| `V23__create_vote_batches.sql` | vote_batches 및 votes의 Batch 회원 컬럼·FK |
| 기존 V7.1 구조 사용 | blockchain_requests, blockchain_transaction_attempts |

한 Vote는 최대 한 Batch에만 속하므로 `vote_batch_items` 없이 `votes.vote_batch_id`, `leaf_index`, `leaf_hash`를 사용한다. V7.1의 범용 Blockchain Request에 `VOTE_BATCH` 또는 `RANKING_SNAPSHOT` 참조를 저장하고, Attempt에는 실제 전송 이력을 남긴다. 성공한 Request는 `final_attempt_id`로 최종 Attempt를 가리킨다.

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

Topic, Mentoring, Creator Portfolio, AI Mentoring, AI Studio는 해당 Story가 Sprint에 들어갈 때 별도 ERD 검토와 migration 번호를 배정한다. 테이블 이름만 미리 예약하지 않는다.

## Migration 작성 규칙

- 버전 번호는 저장소의 최신 migration 다음 번호를 사용한다. 2026-09-22 기준 마지막은 **V20**(이미지 파생본)이고 다음은 V21다. 이 문서의 Stage 4~6 번호는 **예약이지 확정이 아니다** — 구현 브랜치는 착수와 병합 직전에 `dev`의 migration 목록을 다시 확인한다.
- 여러 브랜치가 동시에 DB를 수정할 때 문서의 제안 번호만 믿고 같은 버전을 만들지 않는다. 먼저 병합되는 migration이 번호를 차지하며, 아직 공유 DB에 적용되지 않은 후속 브랜치는 rebase 후 파일 번호를 다음 버전으로 재배정한다.
- 더 낮은 미적용 번호를 남겨둔 채 높은 버전을 먼저 배포하지 않는다. Flyway `outOfOrder`에 기대지 않고 병합 순서대로 단조 증가시킨다.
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
