# Evaluation 설계 — 투표, Rating, Ranking, Snapshot, 안목 게임

이 문서는 `modules/evaluation`에 구현할 평가 기능의 설계 정본이다. 요구사항은 [기능목록](../../docs/기능목록.md)의 VOT·RTG·GAM·QLT 항목을, 수치 규약은 [블록체인 기술 스펙](../../03_Chain/docs/블록체인_기술_스펙.md) 3-4·4-1·4-2절을, API 형식은 [전체 API 명세](api-specification.md)를 따른다. 문서 간 충돌 시 API 경로는 API 명세, 수치 규약은 체인 스펙, 나머지는 이 문서를 우선한다.

인증 기능(S15P21A302-175)과 같은 방식으로 진행한다. 작은 커밋 단위로 도메인 → 서비스 → 어댑터 순서로 쌓고, 각 단계에 테스트를 함께 두고, 완료 시 [검증 기록](verification/README.md)을 남긴다.

## 1. 범위

### 1.1 이 Epic에서 만드는 것

| 기능목록 ID | 기능 | 단계 | 비고 |
| --- | --- | --- | --- |
| VOT-01~03 | 스타일·방식·횟수 선택 | 2 | `availability`, `start` |
| VOT-04, RTG-09 | 경기 수 반비례 가중 추첨 | 2 | `1 / (match_count + 10)` |
| VOT-05, QLT-03 | 레이팅 차 150 이내 우선, 400+ 쌍 10쌍당 1회 | 2 | 격차 분포 7 / 2 / 1 |
| VOT-06 | 좌우 무작위 | 2 | 저장은 노출 순서 그대로 |
| VOT-07 | 본인 작품 제외 | 2 | 후보 쿼리에서 제외 |
| VOT-08, VOT-11 | 세션 내 중복 방지, 진행 복원 | 1 | Redis 세션 |
| VOT-09 | 블라인드 | 2 | Pair DTO는 `workId`, `mediumUrl`, `width`, `height`만 |
| VOT-12 | 결과 | 2 | `finish`에서 창작자 공개 |
| RTG-01 | Elo 계산 | 1 | 정수 규약, 골든 테스트 |
| RTG-02, RTG-04 | 10회 미만 측정 중, 20회 미만 랭킹 제외 | 3 | 조회 규칙 |
| RTG-03, RTG-05, RTG-06, RTG-08 | 작품·창작자 랭킹, 티어, 내 위치 | 3 | `artwork_ratings` 조회 모델 |
| RTG-10 | 시즌 스냅샷 | 4 | 스타일별 기간 마감 |
| QLT-04 | 소요 시간 기록 | 2 | `response_time_ms` 저장만. 판정은 후속 |
| GAM-01~04, GAM-06 | 레이팅 예측·프롬프트 매칭 게임 | 5 | 확정 Snapshot에서만 출제 |

### 1.2 이 Epic에서 만들지 않는 것

- **토큰 지급**(TKN-02, TKN-03, GAM-06의 실제 mint). 아키텍처상 Token은 Node 서비스다. Evaluation은 `RewardPort`로 보상 요청 의도만 넘기고 지급·한도·잔액은 Token 담당이 소유한다.
- **분석**(ANL-01~07). `rating_history`가 ANL-01 추이 그래프의 원천이 되도록 인덱스만 준비한다.
- **봉인**(VRF, Stage 6). `votes`의 Batch 컬럼과 export는 blockchain 모듈에서 nullable ALTER로 추가한다. 이 문서는 export가 요구하는 정규화 규칙만 기록한다.
- **골드 스탠다드 실패 판정과 보상 차감**(QLT-05, QLT-06). 이 Epic은 `votes.gold_standard` 플래그와 응답 시간을 저장하는 데서 멈춘다.
- **Topic**. 기획이 바뀌어 후순위로 밀렸다. 테이블 정의는 ERD에 남기되 FK·API는 만들지 않는다. `/api/topics/{id}/rankings`도 보류한다.
- **`user_mission_progress`**. 일일 퀘스트 개념은 기능목록에서 TKN-02(세션 완주 보상)와 TKN-03(일일 한도)으로 대체됐다. 이 Epic에서 생성하지 않는다.

## 2. 아키텍처 위치

[시스템 아키텍처](<../../docs/img/system_architecture (2).png>)는 Identity, Artworks, Evaluation, Mentoring을 별도 Spring 서비스와 DB로, Ranking과 Reflection을 Kafka 뒤의 별도 소비자로 그린다. 현재 저장소는 단일 Spring Boot 애플리케이션 안의 Gradle 모듈 구조이고 PostgreSQL 하나를 쓴다. 이 Epic은 다음 원칙으로 그림과 코드를 맞춘다.

- **모듈 경계는 그림의 서비스 경계와 같게 유지한다.** `modules/evaluation`은 `modules/identity`, `modules/artwork`에 Gradle 의존성을 갖지 않는다. 다른 모듈의 데이터가 필요하면 evaluation 안에 포트 인터페이스를 두고 `app`에서 어댑터로 구현한다. 그림의 서비스 분리가 실제로 필요해지면 어댑터만 HTTP 클라이언트로 바꾼다.
- **Ranking은 evaluation 모듈 안의 조회 모델이다.** 별도 랭킹 테이블이나 Kafka 소비자를 두지 않고 `artwork_ratings` 정렬로 계산한다. Redis Sorted Set 캐시는 조회 성능 문제가 실측될 때 넣는다.
- **Kafka는 이 Epic에 들어오지 않는다.** [decisions.md](decisions.md)의 "별도 메시지 브로커는 실제 필요가 확인될 때 추가" 결정을 유지한다. 투표 저장과 Rating 갱신은 같은 DB 트랜잭션이라 이벤트가 필요하지 않다.
- **DB에 쓰는 주체는 Spring 하나다.** 보상은 Spring이 Node의 `/ops/reward/*`를 호출하는 방향이고 Node는 evaluation 테이블에 닿지 않는다.

포트 목록은 다음과 같다.

| 포트 (evaluation) | 어댑터 (app) | 용도 |
| --- | --- | --- |
| `PairCandidateSource` | artwork·evaluation 테이블 native query | 스타일별 후보 작품과 현재 경기 수·Rating 조회 |
| `ArtworkSummaryLookup` | artwork 모듈 Repository | 랭킹·결과 화면의 썸네일, 크기, 창작자 표시 정보 |
| `PromptLookup` | artwork 모듈 Repository | 프롬프트 게임 출제. `PUBLIC`만 |
| `RewardPort` | Token 연동 전까지 no-op 구현 | 세션·게임 보상 요청 |

## 3. 도메인 정책

### 3.1 평가 범위와 후보

- 평가 범위는 **대표 STYLE 태그**다. `artwork_tags.primary_style = true`인 태그 하나가 작품의 스타일이고, Rating·랭킹·티어·시즌은 모두 스타일 단위로 쌓인다.
- 후보 조건: `artworks.status = 'ACTIVE'`, `hidden = false`, 대표 스타일 일치, `creator_id ≠ 투표자`, 이 세션에서 아직 노출되지 않은 작품. 한 작품은 한 세션에 한 번만 나온다.
- 후보가 8장 미만인 스타일은 `playable = false`다. `maxPairs = floor(후보 수 / 2)`. 두 값은 프론트 mock의 기준값이며 D15에서 확정한다.
- 대표 스타일은 첫 경기 이후 바꿀 수 없다. `artworks.primary_style_override_count`가 1회 변경을 허용하므로 artwork 모듈에 "경기 수 0일 때만 허용" 규칙을 요청한다. 이 규칙이 없으면 스타일별 Rating의 근거가 흔들린다.

### 3.2 Pair 추첨

10쌍 단위로 다음 분포를 맞춘다. 세션이 10쌍 미만이거나 "계속" 모드면 비율로 적용한다.

| 레이팅 차 | 10쌍당 | 성격 |
| --- | --- | --- |
| 150 미만 | 7 | 정보량이 가장 큰 구간 |
| 150 이상 400 미만 | 2 | 완충 |
| 400 이상 | 1 | 골드 스탠다드가 이 안에 섞인다 |

- 첫 작품은 `1 / (match_count + 10)` 가중 추첨으로 뽑고, 상대는 목표 격차 구간에서 같은 가중으로 뽑는다. 구간에 후보가 없으면 인접 구간으로 넓힌다.
- 골드 스탠다드 쌍은 양쪽 경기 20회 이상, 격차 400 이상, 세션 내 3~9번째 중 무작위 위치에 넣는다. Rating에 정상 반영하고 `votes.gold_standard = true`로 표시만 한다.
- 좌우 배치는 무작위다. DB에는 화면에 보인 순서(`artwork_a_id`가 왼쪽)로 저장한다.
- 방식 필터: `RECOMMENDED`는 전체 풀, `RECENT`는 `created_at` 30일 이내, `TOP`은 Rating 상위 구간이다. `TOP`의 구간 값은 D15다.

### 3.3 투표 제출

- 제출 요청은 `pairId`, `winnerId`, `elapsedMs`다. `pairId`가 곧 1회용 token이다. 32바이트 난수를 base64url로 발급하고 DB에는 SHA-256 hex만 `pair_token_hash`로 저장한다. 계약서의 "별도 token"은 두지 않는다.
- 처리 순서: (1) Redis에서 Pair를 읽어 세션·소유자·후보 포함 여부·만료를 검증, (2) DB 트랜잭션에서 Vote 저장과 Rating 갱신, (3) 커밋 후 Redis Pair를 원자적으로 소비하고 세션 진행 수를 증가. DB가 먼저인 이유는 Redis 소비 후 DB 실패가 나면 사용자가 재시도할 수 없기 때문이다. DB 저장 후 Redis 소비가 실패하면 재시도 요청이 `pair_token_hash` unique에 걸려 기존 결과를 돌려준다.
- 같은 `pairId`의 재전송은 기존 Vote를 조회해 같은 응답을 준다. 같은 `pairId`에 다른 `winnerId`는 `PAIR_ALREADY_ANSWERED`(409)다.
- Skip은 이 Epic의 API에 없다. `votes.result`는 `SELECTED`, `SKIPPED`를 허용하되 API는 `winnerId`를 필수로 받는다. 기능목록에 Skip 기능이 없고 프론트 스키마에도 없다.
- 첫 pick에서 `play_sessions` 행을 만든다. 화면 진입·새로고침만으로는 DB 행이 생기지 않는다는 2026-09-08 결정과 충돌하지 않는다. 실제 표가 하나 이상 있는 세션만 영속된다.

### 3.4 Rating 갱신

한 DB 트랜잭션에서 다음을 처리한다.

1. `artwork_ratings` 두 행을 `artwork_id` 오름차순으로 `SELECT ... FOR UPDATE`. 행이 없으면 초기값 `1000000`으로 `INSERT ... ON CONFLICT DO NOTHING` 후 다시 잠근다.
2. `processing_sequence`를 시퀀스에서 발급한다. 잠금 안에서 발급하므로 같은 작품 쌍에 대한 적용 순서와 일치한다.
3. `RatingCalculator`로 양쪽 새 값을 계산한다. K는 "이 경기 이전까지의 해당 작품 경기 수"로 각자 결정한다.
4. `votes` 1행, `rating_history` 2행, `artwork_ratings` 2행 갱신, `play_sessions.completed_pairs` 증가.

낙관적 잠금(`@Version`)은 `artwork_ratings`에 두지 않는다. 비관적 잠금 하나로 통일한다.

### 3.5 조회 규칙

| 규칙 | 값 | 출처 |
| --- | --- | --- |
| 측정 중 | 경기 10회 미만은 `rating = null` | RTG-02 |
| 랭킹 노출 | 경기 20회 이상만 | RTG-04 |
| 티어 | 1000 / 1200 / 1400 / 1600 경계, 5단 | RTG-06, 체인 4-1 |
| 창작자 점수 | 해당 스타일 20회 이상 작품 중 상위 3작 Rating 평균. 3장 미만은 측정 중 | RTG-05 |
| 숨긴 작품 | 랭킹 표시에서 제외, 창작자 점수 계산에는 포함 | 체인 3-3 |
| 응답 `rating` | 1/1000 정수를 0 방향 절단한 점수 정수. 정밀값은 검증 export에서만 | 프론트 `rating.ts` |

### 3.6 시즌 Snapshot

- 스타일별로 기간을 두고 마감 시점의 순위를 `ranking_snapshots`에 고정한다. 기간은 RTG-10의 4주가 초안이고 개폐 주체·주기는 D17이다.
- Snapshot은 `cutoff_sequence` 이하의 `processing_sequence`만 포함한다. 마감 후 들어오는 표는 다음 기간에 속한다.
- `canonical_payload`와 `payload_hash`는 체인 봉인의 입력이다. 직렬화 규칙은 D11에서 Blockchain 담당과 테스트 벡터로 합의한 뒤 확정하고, 그 전까지는 정렬된 JSON을 임시 형식으로 쓴다.
- 확정 후 정정은 새 `snapshot_version`으로만 한다. 기존 행은 수정하지 않는다.

### 3.7 안목 게임

- 문항은 `status = 'ANCHORED'` 또는 `CREATED`인 확정 Snapshot의 entries에서만 만든다. 진행 중 Rating을 맞히는 게임은 다수 추종으로 데이터를 오염시키므로 만들지 않는다. 데모 단계에서 봉인이 없으면 `CREATED` Snapshot을 허용하는지 D17에서 정한다.
- `RATING` 게임: 두 작품 중 Snapshot Rating이 높은 쪽을 고른다. `rating_gap_milli`를 저장해 GAM-02 보상 차등에 쓴다.
- `PROMPT` 게임: 한 작품의 공개 프롬프트를 보여주고 두 작품 중 어느 것이 그 프롬프트로 만들어졌는지 고른다. `prompt_visibility = 'PUBLIC'`인 작품만 출제한다.
- 세트 완료 시 `reward_claim_id`를 발급하고 `RewardPort`에 넘긴다. 게임 보상은 투표와 일일 한도를 합산하므로(GAM-06) 한도 판단은 Token 쪽이다.

## 4. Redis 설계

기존 identity 모듈과 같이 `StringRedisTemplate`을 직접 쓰고 원자 연산은 Lua로 처리한다. 키 접두어는 `aicc:play:`로 통일한다.

| 키 | 타입 | 내용 | TTL |
| --- | --- | --- | --- |
| `aicc:play:session:{sid}` | Hash | `userId`, `styleTagId`, `mode`, `targetPairs`, `donePairs`, `status`, `startedAt`, `dbSessionId` | 활동마다 연장, 기본 6시간 |
| `aicc:play:session:{sid}:queue` | List | 발급됐지만 미소비인 `pairId` 순서 | 세션과 동일 |
| `aicc:play:session:{sid}:shown` | Set | 이 세션에 노출된 `artworkId` | 세션과 동일 |
| `aicc:play:pair:{pairId}` | Hash | `sid`, `a`, `b`, `position`, `gold`, `issuedAt` | 세션과 동일 |

- `next`는 `queue`에 남은 Pair가 있으면 그대로 돌려준다. 새로고침 복원(VOT-11)이 이것이다. 부족한 만큼만 새로 뽑아 뒤에 붙인다. 요청당 최대 3개다.
- `pick`의 소비는 Lua 한 번으로 한다. Pair Hash가 존재하고 `sid`가 일치하면 Pair를 삭제하고 `queue`에서 제거하고 `donePairs`를 증가시킨다. 조건이 맞지 않으면 0을 반환한다.
- `finish`는 세션 `status`를 `COMPLETED`로 바꾸고 `queue`를 비운다. 완료 세션에 `next`·`pick`은 `VOTE_SESSION_COMPLETED`다.
- Redis 유실은 미완료 Pair와 진행 위치만 잃는다. `votes`와 `play_sessions`는 영향이 없고, 사용자는 새 세션을 시작한다.

## 5. 데이터 모델

### 5.1 반영 시점

`erd.dbml`과 `migration-plan.md`는 `feat/BE/artwork-gallery` 브랜치가 크게 고쳐 놓았다. 그 브랜치가 머지되기 전에 이 브랜치에서 같은 파일을 고치면 충돌만 만든다. 그래서 이 절이 임시 정본이고, gallery 머지 직후 아래 DBML을 `erd.dbml`에, 마이그레이션 표를 `migration-plan.md`에 옮긴다. `topics` 정의는 그때 "후순위 확장, FK 없음" 주석과 함께 복원한다.

Flyway 번호는 gallery의 최신 V5 다음이다. gallery가 더 진행되면 번호만 뒤로 민다.

| 파일 | 생성 대상 |
| --- | --- |
| `V6__create_play_sessions_and_votes.sql` | `reward_claim_id_seq`, `vote_processing_seq`, `play_sessions`, `votes` |
| `V7__create_artwork_ratings_and_history.sql` | `artwork_ratings`, `rating_history` |
| `V8__create_ranking_snapshots.sql` | `ranking_snapshots`, `ranking_snapshot_entries` |
| `V9__create_game_sets.sql` | `game_sets`, `game_questions` |

### 5.2 DBML

기존 ERD 대비 바뀐 점은 5.3에 따로 적었다.

```dbml
Table play_sessions {
  id bigint [pk, increment]
  session_key varchar(64) [not null, unique, note: 'Redis 세션 식별자. start 응답의 sessionId']
  user_id bigint [not null]
  style_tag_id bigint [not null]
  mode varchar(20) [not null, note: 'RECOMMENDED, RECENT, TOP']
  target_pairs int [note: 'null이면 계속 모드']
  completed_pairs int [not null, default: 0]
  status varchar(20) [not null, default: 'IN_PROGRESS', note: 'IN_PROGRESS, COMPLETED']
  reward_claim_id bigint [unique, note: '보상 요청 시 reward_claim_id_seq에서 발급. 온체인 멱등키']
  started_at timestamptz [not null]
  finished_at timestamptz
  created_at timestamptz [not null]
  updated_at timestamptz [not null]
  version bigint [not null, default: 0]
  indexes {
    (user_id, started_at)
    (style_tag_id, finished_at)
  }
  Note: '첫 pick에서 생성한다. 화면 진입만으로는 만들지 않는다. game_sets와 같은 reward_claim_id 공간을 쓴다.'
}

Table votes {
  id bigint [pk, increment]
  play_session_id bigint [not null]
  voter_id bigint [not null]
  style_tag_id bigint [not null, note: '발급 당시 대표 STYLE 범위']
  artwork_a_id bigint [not null, note: '화면 왼쪽']
  artwork_b_id bigint [not null, note: '화면 오른쪽']
  selected_artwork_id bigint
  result varchar(20) [not null, note: 'SELECTED, SKIPPED']
  pair_token_hash char(64) [not null, unique, note: 'SHA-256(pairId). 멱등 재전송 방지']
  processing_sequence bigint [unique, note: 'Rating 적용 순서. vote_processing_seq. SKIPPED는 null']
  response_time_ms int
  gold_standard boolean [not null, default: false]
  voted_at timestamptz [not null]
  indexes {
    (voter_id, voted_at)
    (style_tag_id, processing_sequence)
    (artwork_a_id, voted_at)
    (artwork_b_id, voted_at)
    (play_session_id, voted_at)
  }
  Note: '불변 이벤트. updated_at 없음. Batch 컬럼(vote_batch_id, leaf_index, leaf_hash)은 Stage 6에서 nullable로 추가한다.'
}

Table artwork_ratings {
  artwork_id bigint [pk]
  rating_milli bigint [not null, default: 1000000, note: '1/1000 단위 정수. 하한 0']
  wins bigint [not null, default: 0]
  losses bigint [not null, default: 0]
  comparison_count bigint [not null, default: 0]
  algorithm_version varchar(50) [not null]
  updated_at timestamptz [not null]
  indexes {
    (rating_milli, artwork_id)
    (comparison_count)
  }
  Note: '첫 경기 트랜잭션에서 지연 생성. 잠금은 SELECT FOR UPDATE, version 컬럼 없음. 스타일은 artwork_tags.primary_style로 join한다.'
}

Table rating_history {
  id bigint [pk, increment]
  vote_id bigint [not null]
  artwork_id bigint [not null]
  rating_before_milli bigint [not null]
  rating_after_milli bigint [not null]
  rating_delta_milli bigint [not null]
  outcome varchar(10) [not null, note: 'WIN, LOSS']
  k_factor_milli int [not null, note: '적용한 K. 32000 또는 16000']
  match_count_before bigint [not null]
  algorithm_version varchar(50) [not null]
  processing_sequence bigint [not null]
  created_at timestamptz [not null]
  indexes {
    (vote_id, artwork_id) [unique, name: 'uk_rating_history_vote_artwork']
    (artwork_id, processing_sequence)
  }
}

Table ranking_snapshots {
  id bigint [pk, increment]
  style_tag_id bigint [not null]
  snapshot_version int [not null]
  status varchar(20) [not null, default: 'CREATED', note: 'CREATED, ANCHOR_PENDING, ANCHORED']
  period_start_at timestamptz [not null]
  period_end_at timestamptz [not null]
  cutoff_sequence bigint [not null]
  algorithm_version varchar(50) [not null]
  ranking_policy_version varchar(50) [not null]
  eligible_count int [not null]
  match_count int [not null]
  work_count int [not null]
  canonical_payload text [not null]
  payload_hash char(64) [not null]
  created_at timestamptz [not null]
  indexes {
    (style_tag_id, snapshot_version) [unique, name: 'uk_snapshot_style_version']
    payload_hash
  }
  Note: 'period_*, match_count, work_count는 SeasonRegistry.sealSeason 인자와 1:1이다. 정정은 새 snapshot_version으로만 한다.'
}

Table ranking_snapshot_entries {
  snapshot_id bigint [not null]
  artwork_id bigint [not null]
  rank int [note: 'eligible=false면 null']
  percentile decimal(7,4)
  rating_milli bigint [not null]
  wins bigint [not null]
  losses bigint [not null]
  comparison_count bigint [not null]
  eligible boolean [not null]
  indexes {
    (snapshot_id, artwork_id) [pk]
    (snapshot_id, rank) [unique, note: 'rank IS NOT NULL 부분 인덱스']
  }
}

Table game_sets {
  id bigint [pk, increment]
  user_id bigint [not null]
  game_type varchar(20) [not null, note: 'RATING, PROMPT']
  source_snapshot_id bigint [not null, note: '문항의 정답 근거. 확정 Snapshot만']
  status varchar(20) [not null, default: 'IN_PROGRESS', note: 'IN_PROGRESS, COMPLETED']
  question_count int [not null]
  correct_count int [not null, default: 0]
  reward_claim_id bigint [unique, note: 'play_sessions와 같은 시퀀스']
  started_at timestamptz [not null]
  completed_at timestamptz
  created_at timestamptz [not null]
  updated_at timestamptz [not null]
  version bigint [not null, default: 0]
  indexes {
    (user_id, started_at)
  }
}

Table game_questions {
  id bigint [pk, increment]
  game_set_id bigint [not null]
  question_no int [not null]
  artwork_a_id bigint [not null]
  artwork_b_id bigint [not null]
  prompt_artwork_id bigint [note: 'PROMPT 게임에서 프롬프트를 보여준 작품. RATING은 null']
  correct_artwork_id bigint [not null]
  rating_gap_milli bigint [not null, note: 'Snapshot 기준 두 작품 Rating 차. 보상 차등']
  user_answer_artwork_id bigint
  is_correct boolean
  answered_at timestamptz
  indexes {
    (game_set_id, question_no) [unique, name: 'uk_game_question_no']
  }
}

Ref: play_sessions.user_id > users.id
Ref: play_sessions.style_tag_id > tags.id
Ref: votes.play_session_id > play_sessions.id
Ref: votes.voter_id > users.id
Ref: votes.style_tag_id > tags.id
Ref: votes.artwork_a_id > artworks.id
Ref: votes.artwork_b_id > artworks.id
Ref: votes.selected_artwork_id > artworks.id
Ref: artwork_ratings.artwork_id - artworks.id
Ref: rating_history.vote_id > votes.id
Ref: rating_history.artwork_id > artworks.id
Ref: ranking_snapshots.style_tag_id > tags.id
Ref: ranking_snapshot_entries.snapshot_id > ranking_snapshots.id
Ref: ranking_snapshot_entries.artwork_id > artworks.id
Ref: game_sets.user_id > users.id
Ref: game_sets.source_snapshot_id > ranking_snapshots.id
Ref: game_questions.game_set_id > game_sets.id
Ref: game_questions.artwork_a_id > artworks.id
Ref: game_questions.artwork_b_id > artworks.id
```

CHECK 제약은 SQL에서 다음을 강제한다.

- `votes`: `artwork_a_id <> artwork_b_id`; `result = 'SELECTED'`면 `selected_artwork_id IN (a, b)`이고 `processing_sequence IS NOT NULL`; `result = 'SKIPPED'`면 둘 다 null.
- `artwork_ratings`: `rating_milli >= 0`, `wins + losses = comparison_count`.
- `rating_history`: `rating_after_milli - rating_before_milli = rating_delta_milli`.
- `ranking_snapshots`: `period_start_at < period_end_at`, `payload_hash ~ '^[0-9a-f]{64}$'`.
- `ranking_snapshot_entries`: `eligible = (rank IS NOT NULL)`.
- `game_sets`: `correct_count BETWEEN 0 AND question_count`.
- `game_questions`: `correct_artwork_id IN (a, b)`, `user_answer_artwork_id IS NULL OR user_answer_artwork_id IN (a, b)`, `game_type = 'PROMPT'`일 때만 `prompt_artwork_id`가 있어야 하는 조건은 서비스에서 검증한다(다른 테이블 컬럼 참조).

모든 FK는 `ON DELETE RESTRICT`다. 투표·Rating·Snapshot은 상대 작품의 근거이므로 cascade 삭제 대상이 아니다.

### 5.3 기존 ERD와 다른 점

| 항목 | 기존 ERD | 이 설계 | 이유 |
| --- | --- | --- | --- |
| Rating 타입 | `decimal(12,4)` | `bigint` 1/1000 정수 | 체인 4-2 결정론 규약, 프론트 `fromMilli` |
| 평가 범위 | `topic_id` nullable | `style_tag_id` NOT NULL | Topic 후순위, 스타일 단위 Rating |
| `play_sessions` | 없음 | 첫 pick에서 생성 | 보상 멱등키, 일일 한도의 오프체인 정본(체인 6-4), 세션 결과 화면 |
| `votes.processing_sequence` | NOT NULL | nullable | SKIPPED는 Rating 미적용 |
| `votes` 추가 컬럼 | — | `response_time_ms`, `gold_standard`, `play_session_id` | QLT-04, QLT-03, 세션 연결 |
| `votes` Batch 컬럼 | 포함 | Stage 6에서 nullable ALTER | 봉인 설계(D11) 전 고정 방지 |
| `artwork_ratings.version` | 있음 | 없음 | 비관적 잠금 하나로 통일 |
| `rating_history` 추가 컬럼 | — | `k_factor_milli`, `match_count_before` | 재계산 검증 시 K 선택 근거 |
| `ranking_snapshots` 추가 컬럼 | — | `period_start_at`, `period_end_at`, `match_count`, `work_count` | `sealSeason` 인자 대응 |
| `game_sets`, `game_questions` | 없음 | 신설 | GAM-01~06 |
| `user_mission_progress` | 있음 | 이 Epic에서 생성 안 함 | TKN-02/03으로 대체 |

### 5.4 Export 정규화 규칙 (Stage 6 참고)

`votes`는 노출 순서로 저장한다. 공개 로그와 Merkle leaf로 내보낼 때 다음으로 변환한다. 변환하지 않으면 절반 가까운 경기의 승자가 뒤집힌다.

```
canonical_a = min(artwork_a_id, artwork_b_id)
canonical_b = max(artwork_a_id, artwork_b_id)
canonical_choice = (selected_artwork_id == canonical_a) ? 0 : 1
정렬 = processing_sequence 오름차순
```

## 6. Rating 계산 규약

체인 스펙 4-1·4-2를 그대로 채택한다. `algorithm_version = "elo-int-v1"`.

| 항목 | 값 |
| --- | --- |
| 표현 | 1/1000 단위 `long`. 부동소수점 사용 금지 |
| 초기값 | `1000000` |
| K | 경기 20회 미만 `32000`, 20회 이상 `16000`. 각 작품의 "이 경기 이전 경기 수"로 각자 결정 |
| 기대승률 | 점수차 `d = trunc((R_b − R_a) / 1000)`를 `[−800, 800]`으로 clamp한 뒤 1601개 룩업테이블 `TABLE[d + 800]`(백만분율) |
| 갱신 | `delta_winner = K_w × (1000000 − E_w) / 1000000`, `delta_loser = K_l × (0 − E_l) / 1000000`. 나눗셈은 정수 절단 |
| 하한 | 갱신 후 0으로 clamp |
| 절단 방향 | 0 방향. Java `long` 나눗셈이 그 자체로 만족하며, `d` 계산은 `Math.abs` 후 부호 재적용으로 명시 |
| 처리 순서 | `processing_sequence` 오름차순. 재계산도 이 순서 |
| 무승부 | 없음 |

- 룩업테이블은 `modules/evaluation/src/main/resources/rating/elo-expected-ppm-v1.csv`로 커밋하고 SHA-256을 `EloParameters`에 상수로 둔다. 런타임에 `Math.pow`로 생성하지 않는다.
- 골든 테스트: 고정 입력(경기 1,000건 픽스처)에 대한 최종 Rating 전체를 기대값 파일로 커밋하고 매 빌드에서 대조한다. 기대값의 정본은 Blockchain 담당의 JS 참조 구현이다. 참조 구현을 받기 전까지는 Java 결과로 기대값을 만들고, 받은 뒤 교차 검증해 불일치가 있으면 Java를 고친다.
- `RatingCalculator`는 인터페이스다. 다른 알고리즘을 쓰려면 새 `algorithm_version`으로 구현체를 추가하고, 이미 저장된 History는 그대로 둔다.

## 7. API 계약

경로는 [API 명세 4.5·4.6](api-specification.md)을 따른다. 공통 envelope, 오류 형식, 쿠키·CSRF는 명세 1절과 같다. ID는 문자열이다.

### 7.1 투표

`GET /api/play/availability` — USER

```json
{"data": [{"styleId": "3", "workCount": 31, "maxPairs": 15, "playable": true, "reason": null}]}
```

`POST /api/play/start` — USER + CSRF

```json
// 요청
{"styleId": "3", "mode": "RECOMMENDED", "targetPairs": 10}
// 200
{"data": {"sessionId": "b3f1…", "styleId": "3", "mode": "RECOMMENDED", "targetPairs": 10, "donePairs": 0}}
```

`targetPairs`는 `10`, `20`, `null`(계속)만 허용한다. `maxPairs`를 넘으면 `NOT_ENOUGH_ARTWORKS`(409)이고 `details`는 `{styleTagId, currentCount, requiredCount}`다.

`GET /api/play/{sessionId}/next?count=3` — USER

```json
{"data": {"pairs": [{"pairId": "…", "a": {"workId": "12", "mediumUrl": "…", "width": 1024, "height": 1024}, "b": {"workId": "57", "mediumUrl": "…", "width": 1024, "height": 1536}}]}}
```

작품 필드는 네 개뿐이다. 세션이 없거나 만료면 `VOTE_SESSION_EXPIRED`(410), 완료면 `VOTE_SESSION_COMPLETED`(409), 후보 소진이면 빈 배열이다.

`POST /api/play/{sessionId}/pick` — USER + CSRF

```json
// 요청
{"pairId": "…", "winnerId": "57", "elapsedMs": 2140}
// 200
{"data": {"donePairs": 4}}
```

오류: Pair 없음·만료 `PAIR_EXPIRED`(410), 다른 세션의 Pair `INVALID_PAIR_SELECTION`(400), `winnerId`가 a/b 아님 `INVALID_PAIR_SELECTION`(400), 같은 Pair 다른 선택 `PAIR_ALREADY_ANSWERED`(409). 같은 선택 재전송은 200과 기존 `donePairs`다.

`POST /api/play/{sessionId}/finish` — USER + CSRF

```json
{"data": {"pairsDone": 10, "tokensEarned": 0, "tokenBalance": 0, "withheldReason": "REWARD_NOT_CONNECTED",
  "picked": [{"workId": "57", "thumbUrl": "…", "width": 1024, "height": 1536, "creatorHandle": "…", "creatorNickname": "…", "creatorIsMentor": false, "rating": 1284}]}}
```

Token 연동 전까지 `tokensEarned`, `tokenBalance`는 0, `withheldReason`은 `REWARD_NOT_CONNECTED`다. 재요청은 같은 결과를 반환한다. `picked`의 `rating`은 10회 미만이면 null이다.

`GET /api/play/demo` — 공개. 로그인 없이 볼 수 있는 블라인드 Pair 몇 개다. 세션도 Vote도 만들지 않는다.

`GET /api/play/today` — USER. `pairsDone`은 `play_sessions`에서 계산한다. `tokensEarned`, `dailyRewardCap`, `limitReached`는 Token 연동 전까지 0과 false다.

### 7.2 Rating·랭킹

`GET /api/artworks/{artworkId}/rating` — 공개

```json
{"data": {"artworkId": "57", "rating": 1284, "matchCount": 42, "wins": 27, "losses": 15, "winRate": 0.6429, "measuring": false, "rankEligible": true, "tier": "GOLD", "algorithmVersion": "elo-int-v1"}}
```

10회 미만이면 `rating`, `winRate`, `tier`가 null이고 `measuring = true`다.

`GET /api/rankings/artworks?style=3&cursor=&limit=20` — 공개. cursor 목록이다. 행은 프론트 `RankRow`와 같다: `rank`, `workId`, `thumbUrl`, `width`, `height`, `rating`, `matchCount`, `winRate`, `creatorHandle`, `creatorNickname`, `tier`. 20회 이상만 포함한다. cursor는 `(rating_milli desc, artwork_id asc)` 위치를 인코딩한다.

`GET /api/rankings/creators?style=3&cursor=&limit=20` — 공개. 행은 `rank`, `handle`, `nickname`, `score`, `tier`, `countedWorks`, `topWorkId`, `topThumbUrl`. `score`는 상위 3작 평균이고 3장 미만은 목록에서 제외한다.

`GET /api/rankings/me?style=3` — USER. `best`(내 최고 작품의 `rank`, `total`, `rating`, `delta`)와 `pending`(`works`, `matchesNeeded`). `delta`는 직전 Snapshot 대비이고 Snapshot이 없으면 null이다.

### 7.3 시즌

`GET /api/seasons?style=3` — 공개. 스타일별 Snapshot 목록(`seasonId`, `styleId`, `version`, `periodStartAt`, `periodEndAt`, `status`, `matchCount`, `workCount`)과 현재 진행 중 기간.

`GET /api/seasons/{seasonId}` — 공개. 위 필드에 `payloadHash`, `algorithmVersion`, 봉인 정보(있으면)를 더한다.

`GET /api/seasons/{seasonId}/rankings?cursor=&limit=` — 공개. entries의 확정 순위.

### 7.4 안목 게임

`POST /api/games/sets` — USER + CSRF

```json
// 요청
{"gameType": "RATING", "styleId": "3"}
// 201
{"data": {"setId": "88", "gameType": "RATING", "questionCount": 5,
  "questions": [{"questionNo": 1, "a": {"workId": "12", "mediumUrl": "…", "width": 1024, "height": 1024}, "b": {…}, "prompt": null}]}}
```

`PROMPT` 게임은 `prompt`에 공개 프롬프트 원문이 들어간다. 출제 가능한 Snapshot이 없으면 `GAME_SOURCE_UNAVAILABLE`(409)다.

`POST /api/games/sets/{setId}/answers` — USER + CSRF

```json
// 요청
{"questionNo": 1, "answerWorkId": "57"}
// 200
{"data": {"correct": true, "correctWorkId": "57", "ratingA": 1102, "ratingB": 1284, "gap": 182}}
```

이미 답한 문항은 `GAME_QUESTION_ALREADY_ANSWERED`(409)다.

`POST /api/games/sets/{setId}/finish` — USER + CSRF. `{questionCount, correctCount, tokensEarned, withheldReason}`. 멱등이다.

### 7.5 오류 코드

`EvaluationErrorCode`에 다음을 둔다. 기존 계약 문서에 예약된 이름을 그대로 쓴다.

| 코드 | HTTP | 상황 |
| --- | --- | --- |
| `NOT_ENOUGH_ARTWORKS` | 409 | 후보 작품 부족. `details {styleTagId, currentCount, requiredCount}` |
| `VOTE_SESSION_EXPIRED` | 410 | Redis 세션 없음 |
| `VOTE_SESSION_COMPLETED` | 409 | 완료 세션에 next·pick |
| `PAIR_EXPIRED` | 410 | Pair 없음·만료 |
| `INVALID_PAIR_SELECTION` | 400 | 세션 불일치, 선택 작품이 Pair에 없음 |
| `PAIR_ALREADY_ANSWERED` | 409 | 같은 Pair에 다른 선택 |
| `STYLE_NOT_FOUND` | 404 | 없는 스타일 |
| `GAME_SOURCE_UNAVAILABLE` | 409 | 출제 가능한 Snapshot 없음 |
| `GAME_QUESTION_ALREADY_ANSWERED` | 409 | 중복 답변 |
| `GAME_SET_COMPLETED` | 409 | 완료 세트에 답변 |

### 7.6 Security 허용 목록 정리

`SecurityConfig`의 공개 GET 목록에 `/api/rankings/**`, `/api/play/demo`, `/api/seasons/**`가 이미 있다. `/api/artworks/*/rating`은 `/api/artworks/*` 패턴에 걸리지 않으므로 추가한다. `/api/games/**`는 인증 필수다.

## 8. 모듈 구조

```text
modules/evaluation/src/main/java/com/ssafy/aicc/evaluation/
  domain/        PlaySession, Vote, VoteResult, ArtworkRating, RatingHistory,
                 RankingSnapshot, RankingSnapshotEntry, GameSet, GameQuestion, GameType
  rating/        RatingCalculator, IntegerEloCalculator, EloParameters,
                 ExpectedScoreTable, RatingTier, RatingUpdate
  pairing/       PairCandidate, PairCandidateSource(port), PairDrawer, GapBand, PlayMode
  session/       PlaySessionStore(port), RedisPlaySessionStore, IssuedPair, SessionSnapshot
  application/   PlayService, VotePickService, VotePickTransaction, PlayFinishService,
                 RatingQueryService, RankingQueryService, SeasonCloseService,
                 GameService, GameSetTransaction, RewardPort, ArtworkSummaryLookup, PromptLookup
  repository/    JPA Repository 인터페이스
  error/         EvaluationErrorCode

app/src/main/java/com/ssafy/aicc/evaluation/
  controller/    PlayController, RatingController, RankingController, SeasonController, GameController
  dto/           요청·응답 record
  adapter/       JdbcPairCandidateSource, ArtworkSummaryAdapter, PromptLookupAdapter, NoopRewardAdapter
  config/        EvaluationProperties(TTL, 최소 작품 수, 격차 분포), 스케줄러 설정
```

identity 모듈과 같은 규칙을 적용한다. Entity는 Lombok 없이 정적 팩토리와 `Instant now` 인자, 검증 실패는 `IllegalArgumentException`. Service는 `DataIntegrityViolationException`을 잡아 `BusinessException`으로 바꾸고, 실제 DB 작업은 패키지 비공개 `*Transaction`이 `@Transactional`로 수행한다. 시간은 `Clock` 빈을 주입받는다. 컨트롤러는 `@AuthenticationPrincipal TokenSubject`로 사용자를 받는다.

## 9. 구현 순서

인증과 같은 방식으로 커밋 하나가 독립적으로 컴파일·테스트되는 단위다. Jira 번호는 배정 후 채운다.

| 순서 | 커밋 | 산출물 | 테스트 | 선행 조건 |
| --- | --- | --- | --- | --- |
| 1 | 📝 Evaluation 설계 문서 | 이 문서, decisions, api-specification, sprint-plan | 링크 검사 | — |
| 2 | ✨ Rating 정수 Elo 계산기 | `rating/*`, 룩업테이블 CSV, `EvaluationErrorCode` | 단위: 체인 스펙 실측 예시(신규 1000 vs 강자 1600 → +31019 / −15509), 절단 방향, clamp, 티어 경계. 골든 픽스처 1,000건 | — |
| 3 | ✨ Redis Play Session·Pair 저장소 | `session/*`, Lua 소비 스크립트, `PairCandidateSource` 포트, `PairDrawer` | 통합(Testcontainers Redis): 재발급 시 같은 Pair, 소비 1회, 세션 불일치 거부, TTL. 단위: 가중 추첨 분포, 격차 분포, 본인·중복 제외 | — |
| 4 | ✨ 평가 DB 기반 | V6·V7 SQL, Entity, Repository, ERD·migration-plan 반영 | `DatabaseMigrationTests` 확장: FK·CHECK·unique 위반 거부, 빈 DB에서 V1→V7 적용 | gallery 머지 |
| 5 | ✨ 투표 제출과 Rating 갱신 | `VotePickService`, `VotePickTransaction`, `JdbcPairCandidateSource` | 통합: 같은 pairId 재전송 멱등, 다른 선택 409, 두 스레드 동시 pick에 누락 없음, History 2행, 초기 행 지연 생성 | 4 |
| 6 | ✨ 투표 세션 API | `PlayController`, `availability`·`start`·`next`·`pick`·`finish`·`demo`·`today`, Security 목록 | MockMvc: 쿠키 인증·CSRF, 블라인드 DTO에 창작자 필드 부재, 완료 세션 409, 후보 부족 409 details | 5 |
| 7 | ✨ Rating·랭킹 조회 API | `RatingQueryService`, `RankingQueryService`, 컨트롤러 3종 | 통합: 10회 미만 null, 20회 미만 제외, 상위 3작 평균, 숨긴 작품 처리, cursor 안정성 | 5 |
| 8 | ✨ 시즌 Snapshot | V8 SQL, `SeasonCloseService`, 스케줄러 또는 관리자 트리거, `SeasonController` | 통합: cutoff 이후 표 제외, 자격 미달 `rank null`, 재실행 시 새 version, payload hash 재현 | 7 |
| 9 | ✨ 안목 게임 | V9 SQL, `GameService`, `GameController` | 통합: 확정 Snapshot 없으면 409, 정답 판정, 중복 답변 409, finish 멱등, PROMPT는 PUBLIC만 | 8 |
| 10 | 📝 검증 기록 | `verification/S15P21A302-<번호>.md` | 전체 `gradlew test`, 로컬 bootRun 왕복 | 9 |

2·3은 artwork 테이블이 없어도 진행할 수 있으므로 gallery 머지를 기다리지 않는다. 4부터는 `artworks`, `tags`, `artwork_tags`가 필요하다.

## 10. 검증 계획

검증 기록에는 다음을 완료 조건으로 적는다.

- 미투표 상태에서 DB 행이 생기지 않는다. `start`·`next`·새로고침만으로 `play_sessions`, `votes`가 비어 있다.
- 같은 `pairId` 재전송은 같은 응답, 다른 선택은 409, 위조 `pairId`는 410이다.
- 두 사용자가 같은 두 작품에 동시에 투표해도 `comparison_count`와 History 행 수가 정확하다.
- 골든 픽스처 재계산 결과가 기대값 파일과 바이트 단위로 같다.
- 블라인드 응답 JSON에 `creator`, `rating`, `tag`, `prompt` 계열 필드가 없다.
- 10회 미만 작품은 `rating null`, 20회 미만 작품은 랭킹 목록에 없다.
- Snapshot 마감 후 들어온 표는 해당 Snapshot에 없고 다음 기간에 있다.
- 게임 문항은 전부 `source_snapshot_id`의 entries에서 나왔고, PROMPT 문항의 작품은 모두 `PUBLIC`이다.

## 11. 결정이 필요한 항목

[decisions.md](decisions.md)의 결정 목록에 등록한다.

| ID | 내용 | 이 문서의 임시값 |
| --- | --- | --- |
| D15 | Pair 정책 수치: 최소 작품 수, 세션 TTL, `TOP` 모드 구간, `RECENT` 기간, 가중 상수 | 8장, 6시간, 상위 30%, 30일, +10 |
| D16 | 보상 경계: `RewardPort` 계약, `reward_claim_id` 공용 시퀀스, `finish` 임시 응답값 | no-op 어댑터, 시퀀스 공유, 0과 `REWARD_NOT_CONNECTED` |
| D17 | 시즌 개폐 주체·주기, 게임 출제에 `CREATED` Snapshot 허용 여부 | 스타일별 4주 스케줄러 + 관리자 수동 마감, 데모 기간 허용 |
| D18 | `play_sessions` 영속(첫 pick 시점) 승인 | 승인 요청 |
| D19 | 대표 스타일 변경을 첫 경기 후 금지하는 규칙을 artwork 모듈에 반영 | 요청 |
| D11 | Snapshot `canonical_payload` 직렬화와 Merkle leaf 규칙 | Blockchain 담당과 테스트 벡터 합의 후 |

## 12. 이 문서가 미루는 것

- `erd.dbml`, `database/README.md`, `database/migration-plan.md` 반영은 gallery 머지 직후(4번 커밋)에 한다.
- `domain-policy.md`와 `state-machine.md`의 Topic 절은 "후순위" 표기만 하고 내용은 유지한다. 평가 정책은 이 문서가 정본이다.
- `frontend-api-contract.md`의 투표 절 갱신은 gallery가 같은 파일을 고쳤으므로 머지 후에 한다.
