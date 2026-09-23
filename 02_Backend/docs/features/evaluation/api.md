# Evaluation API 명세

투표 세션, Rating·랭킹, 시즌, 안목 게임 API의 상세 계약이다. 경로 목록과 상태 표기는 [전체 API 명세](../../api-specification.md) 4.5·4.6절이 정본이고, 이 문서는 각 endpoint의 요청·처리·응답·오류를 구현 수준으로 적는다. 정책과 데이터 모델의 근거는 [Evaluation 설계](README.md)다.

2절(투표 세션)은 커밋 6으로 **구현 완료**다. 3절(Rating·랭킹)은 커밋 7-1~7-4, gallery 상세·정렬 연동은 7-5로 **구현 완료**다. 4·5절(시즌, 안목 게임)은 **구현 예정**이며 커밋 8~9다. 11절(Rating)과 12절(Play Session)의 local 전용 검증 API도 구현 완료다.

## 1. 공통 규칙

- 성공은 `{"data": ...}`, 오류는 `{"code","message","traceId","fields","details"}`다. 형식은 전체 API 명세 1.2·1.3절과 같다.
- 인증은 `AICC_ACCESS_TOKEN` HttpOnly Cookie다. `USER`로 표시한 endpoint는 로그인 필수, `공개`는 비로그인 허용, `ADMIN`은 `ROLE_ADMIN` 필수다. 상태 변경 요청(`POST`)은 `X-XSRF-TOKEN` header가 필요하다.
- ID는 모두 문자열이다. 시각은 ISO-8601 UTC다.
- `rating`은 1/1000 정수(`rating_milli`)를 1000으로 0 방향 절단한 정수 점수다. 경기 10회 미만이면 `null`이다. 정밀값은 검증용 export에서만 제공한다.
- **블라인드 작품 객체**는 투표·게임 진행 중에 내려가는 작품 표현이다. 필드는 네 개뿐이고 다른 필드를 추가하지 않는다.

```json
{"workId": "57", "mediumUrl": "https://…", "width": 1024, "height": 1536}
```

- **공개 작품 요약**은 결과·랭킹 화면에서 쓰며 창작자 정보를 포함한다.

```json
{"workId": "57", "thumbUrl": "https://…", "width": 1024, "height": 1536,
 "creator": {"userId": "7", "nickname": "밤바다", "isMentor": false}, "rating": 1284}
```

창작자는 gallery의 `WorkDetailResponse.creator`와 같은 객체다. `handle` 컬럼이 없어 `creatorHandle`은 쓰지 않는다. gallery는 여기에 `profileImage`도 담지만 결과·랭킹 화면이 쓰지 않아 뺐다(필요해지면 `ArtworkSummary`에 추가한다).

- `styleId`는 `tags.category = 'STYLE'`인 태그의 ID다. 없거나 비활성이면 `STYLE_NOT_FOUND`(404)다.
- 각 endpoint의 "처리" 항목은 서버가 밟는 순서다. Redis 키는 설계 문서 4절, 테이블은 5절을 따른다.

## 2. 투표 세션

### 2.1 `GET /api/play/availability` — USER

스타일별로 지금 투표를 시작할 수 있는지 알려준다. 스타일 선택 화면(SC-06)이 한 번 호출한다.

처리:

1. 활성 STYLE 태그를 `sort_order` 순으로 조회한다.
2. 스타일마다 후보 수를 센다. 조건은 `ACTIVE`, `hidden = false`, 대표 스타일 일치, `creator_id ≠ 요청자`.
3. `maxPairs = floor(workCount / 2)`, `playable = workCount ≥ 8`.

응답 `200`:

```json
{"data": [
  {"styleId": "1", "displayName": "수채화", "workCount": 31, "maxPairs": 15, "playable": true, "reason": null},
  {"styleId": "8", "displayName": "픽셀아트", "workCount": 3, "maxPairs": 1, "playable": false,
   "reason": "작품 5장이 더 필요합니다"}
]}
```

DB 쓰기 없음. Redis 접근 없음. 후보 수는 집계 쿼리 한 번으로 구한다(`PairCandidateSource.candidateCounts`).

여기서 센 수에는 모드 필터가 없다. 화면이 아직 모드를 고르기 전이기 때문이다. `RECENT`나 `TOP`으로 실제 시작하면 2.3이 더 적은 수를 볼 수 있고, 그때는 `NOT_ENOUGH_ARTWORKS`가 난다.

### 2.2 `GET /api/play/today` — USER

오늘의 투표 현황이다. 날짜 경계는 KST 자정이다(체인 스펙 6-4와 동일).

처리: `votes`에서 요청자의 `voted_at`이 오늘(KST) 범위 `[자정, 다음 자정)`에 든 건수를 센다. 토큰 관련 값은 Token 연동 전까지 고정값이다.

세션이 아니라 투표 시각을 쓴다. `play_sessions.completed_pairs`를 세션 시작일로 묶으면 자정을 넘겨 이어 한 세션의 투표가 전날로 몰린다. 보상 상한의 기준도 투표 건이므로 `votes`가 정본이다.

응답 `200`:

```json
{"data": {"pairsDone": 30, "tokensEarned": 0, "dailyRewardCap": 0, "limitReached": false}}
```

### 2.3 `POST /api/play/start` — USER + CSRF

Redis TTL 세션을 만든다. DB에는 아무것도 쓰지 않는다.

요청:

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `styleId` | string | 필수. 활성 STYLE 태그 |
| `mode` | string | 필수. `RECOMMENDED`, `RECENT`, `TOP` |
| `targetPairs` | int \| null | `1`~`20`, `null`(계속). 범위를 벗어나면 `VALIDATION_FAILED` |

```json
{"styleId": "3", "mode": "RECOMMENDED", "targetPairs": 10}
```

처리:

1. 스타일 존재와 후보 수를 확인한다. 횟수를 지정한 세션은 `targetPairs × 2`개보다 후보가 적으면, 계속 모드는 설정된 최소 후보 수(기본 8개)보다 적으면 `NOT_ENOUGH_ARTWORKS`.
2. `sessionId`를 UUID로 만들고 `aicc:play:session:{sid}` Hash를 TTL 6시간으로 저장한다. `userId`, `styleTagId`, `mode`, `targetPairs`, `donePairs = 0`, `status = ACTIVE`, `startedAt`.
3. Pair는 여기서 뽑지 않는다. `next`가 뽑는다.

응답 `200`:

```json
{"data": {"sessionId": "b3f1c9e2-…", "styleId": "3", "mode": "RECOMMENDED", "targetPairs": 10, "donePairs": 0}}
```

오류:

| 코드 | HTTP | 조건 | `details` |
| --- | --- | --- | --- |
| `STYLE_NOT_FOUND` | 404 | 없거나 비활성인 스타일 | — |
| `NOT_ENOUGH_ARTWORKS` | 409 | 후보 부족 | `{"styleTagId": "3", "currentCount": 5, "requiredCount": 8}` |
| `VALIDATION_FAILED` | 400 | `targetPairs`가 1~20·null 범위를 벗어남 | 필드 목록 |
| `INVALID_REQUEST` | 400 | `mode`가 enum 값이 아님 | — |

횟수를 지정한 세션의 `requiredCount`는 `targetPairs × 2`다. 한 세션은 같은 작품을 다시 보여주지 않으므로 2쌍에는 서로 다른 작품 4개가 필요하다. `targetPairs = null`인 계속 모드는 설정된 최소 후보 수(기본 8개)를 적용한다. 후보 수는 모드 필터를 적용한 뒤 센다(2.1과 다른 점).

같은 사용자가 세션을 여러 개 열 수 있다. 세션끼리는 독립이다.

### 2.4 `GET /api/play/{sessionId}/next?count=3` — USER

미완료 Pair를 돌려주거나 새 Pair를 발급한다. 새로고침 복원(VOT-11)은 이 endpoint가 같은 Pair를 다시 주는 것으로 구현한다.

요청: `count`는 1~3, 기본 3. 범위를 벗어나면 거절하지 않고 자른다. 상한은 `aicc.evaluation.play.max-prefetch`가 정본이라 응답 개수는 설정을 따른다.

처리:

1. 세션 Hash를 읽는다. 없으면 `VOTE_SESSION_EXPIRED`. `userId`가 다르면 `FORBIDDEN`. `status = COMPLETED`면 `VOTE_SESSION_COMPLETED`.
2. `queue`에 남은 `pairId`들을 앞에서부터 `count`개까지 읽어 응답에 넣는다.
3. 부족한 수만큼 새 Pair를 뽑는다. `targetPairs`가 있으면 `donePairs + 큐 길이`가 `targetPairs`를 넘지 않게 제한한다. 아래 7번으로 버린 Pair는 큐에서 빠지므로 목표 몫이 자동으로 회수된다 — 목표 10쌍 세션은 Pair가 버려져도 10쌍을 채운다. 투표로 소비한 Pair는 `donePairs`가 늘어 회수되지 않는다. `issuedPairs`는 추첨 위치(블록 템플릿) 계산에만 쓰고 제한에는 쓰지 않는다(커밋 7 정리에서 수정).
4. 새 Pair마다 `PairCandidateSource`로 후보를 받아 `PairDrawer`가 가중 추첨·격차 구간·골드 스탠다드 위치를 적용한다. 이 세션의 `shown` Set에 있는 작품은 후보에서 뺀다.
5. `pairId`는 32바이트 난수의 base64url이다. `aicc:play:pair:{pairId}` Hash와 `queue`, `shown`을 기록하고 세션 TTL을 연장한다.
6. 좌우를 무작위로 정해 `a`, `b`에 배치한다.
7. 발급 뒤 작품이 숨겨지거나 내려가 요약을 만들 수 없는 Pair는 큐에서 **버린다**(Pair Hash 삭제 + 큐에서 제거). 그만큼 다시 뽑아 채운다(재시도 1회). 버리지 않고 응답에서 빼기만 하면 큐 앞에 남아 계속 걸러지고, `count=1`이면 세션이 영구히 빈 응답이 된다. 버린 Pair를 제출하면 `PAIR_EXPIRED`(410)다. 투표가 아니므로 `donePairs`는 늘지 않는다.

응답 `200`:

```json
{"data": {"pairs": [
  {"pairId": "Q3ZmM…", "a": {"workId": "12", "mediumUrl": "…", "width": 1024, "height": 1024},
                       "b": {"workId": "57", "mediumUrl": "…", "width": 1024, "height": 1536}}
]}}
```

후보가 소진됐거나 목표 수에 도달했으면 `{"pairs": []}`다. 프론트는 빈 배열을 받으면 `finish`를 호출한다.

오류: `VOTE_SESSION_EXPIRED`(410), `VOTE_SESSION_COMPLETED`(409), `FORBIDDEN`(403).

### 2.5 `POST /api/play/{sessionId}/pick` — USER + CSRF

선택을 제출한다. 실제 Vote가 DB에 저장되는 유일한 지점이다.

요청:

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `pairId` | string | 필수 |
| `winnerId` | string | 필수. Pair의 `a` 또는 `b` |
| `elapsedMs` | int | 필수. 0 이상 600000 이하 |

```json
{"pairId": "Q3ZmM…", "winnerId": "57", "elapsedMs": 2140}
```

처리:

1. 세션 Hash 검증은 2.4와 같다.
2. `aicc:play:pair:{pairId}` Hash를 읽는다. 없으면 `pair_token_hash = SHA-256(pairId)`로 `votes`를 조회한다. 같은 사용자의 Vote가 있고 `selected_artwork_id = winnerId`면 **멱등 응답**(200, 기존 `donePairs`). 다른 선택이면 `PAIR_ALREADY_ANSWERED`. Vote도 없으면 `PAIR_EXPIRED`.
3. Pair의 `sid`가 경로의 `sessionId`와 다르거나 `winnerId`가 `a`, `b`에 없으면 `INVALID_PAIR_SELECTION`.
4. DB 트랜잭션(`VotePickTransaction`):
   1. `play_sessions`를 `session_key = sessionId`로 조회하고 없으면 생성한다(첫 pick).
   2. `artwork_ratings` 두 행을 `artwork_id` 오름차순으로 `FOR UPDATE`. 없으면 초기값으로 생성 후 다시 잠근다.
   3. `vote_processing_seq`에서 `processing_sequence`를 발급한다.
   4. `RatingCalculator`로 양쪽 새 값을 계산한다.
   5. `votes` 1행(`gold_standard`는 Pair Hash의 `gold` 값, `response_time_ms = elapsedMs`), `rating_history` 2행, `artwork_ratings` 2행 갱신, `play_sessions.completed_pairs + 1`.
   6. `pair_token_hash` unique 위반이면 트랜잭션을 버리고 2번의 멱등 분기로 간다.
5. 커밋 후 Lua로 Pair를 소비한다. Pair Hash 삭제, `queue`에서 제거, 세션 `donePairs + 1`. 이 단계가 실패해도 응답은 성공이다. 다음 요청이 2번 분기로 흡수한다.

응답 `200`:

```json
{"data": {"donePairs": 4}}
```

오류:

| 코드 | HTTP | 조건 |
| --- | --- | --- |
| `VOTE_SESSION_EXPIRED` | 410 | 세션 없음 |
| `VOTE_SESSION_COMPLETED` | 409 | 완료된 세션 |
| `PAIR_EXPIRED` | 410 | Pair도 Vote도 없음 |
| `INVALID_PAIR_SELECTION` | 400 | 다른 세션의 Pair, 선택 작품이 Pair에 없음, `demo-` Pair. 이미 소비된 Pair를 다른 세션이 재전송한 경우도 포함한다 |
| `PAIR_ALREADY_ANSWERED` | 409 | 같은 Pair에 다른 선택 |

`donePairs`가 `targetPairs`에 도달해도 서버가 세션을 자동 완료하지 않는다. 프론트가 `finish`를 호출한다.

### 2.6 `POST /api/play/{sessionId}/finish` — USER + CSRF

세션을 완료하고 결과를 돌려준다. 멱등이다.

처리:

1. `play_sessions`를 `session_key`로 조회한다. 없으면 Redis 세션을 본다. Redis에도 없으면 `VOTE_SESSION_EXPIRED`. Redis에만 있고 DB에 없으면 pick이 0건인 세션이므로 Redis만 `COMPLETED`로 바꾸고 빈 결과를 돌려준다.
2. DB 세션의 `userId`가 다르면 `FORBIDDEN`.
3. 이미 `COMPLETED`면 저장된 `reward_claim_id`로 기존 블록체인 보상 상태를 조회하고 결과를 다시 만들어 돌려준다. listener에 중복 제출하지 않는다.
4. 최초 완료 트랜잭션에서 `status = COMPLETED`, `finished_at`, `reward_claim_id`를 `reward_claim_id_seq`에서 발급한다. 커밋 후 `RewardPort.requestSessionReward(claimId, userId, completedPairs)`가 지갑 조회, 멱등 Request 저장, listener 제출을 수행한다. 블록체인 비활성 환경에서는 no-op 어댑터를 사용한다.
5. Redis 세션 `status = COMPLETED`, `queue` 삭제, TTL 10분으로 단축.
6. 이 세션의 `votes`에서 `selected_artwork_id` 목록을 `voted_at` 순으로 모아 `ArtworkSummaryLookup`으로 공개 작품 요약을 만든다.

응답 `200`:

```json
{"data": {
  "pairsDone": 10, "tokensEarned": 0, "tokenBalance": 0, "withheldReason": "REWARD_PENDING",
  "picked": [
    {"workId": "57", "thumbUrl": "…", "width": 1024, "height": 1536,
     "creator": {"userId": "7", "nickname": "밤바다", "isMentor": false}, "rating": 1284}
  ]
}}
```

`picked`는 창작자가 처음 공개되는 지점이다(VOT-12). 창작자는 gallery의 `WorkDetailResponse.creator`와 같은 객체 형태다(artwork-integration.md 1.1). `handle` 컬럼이 없어 `creatorHandle`은 쓰지 않는다. `thumbUrl`은 별도 썸네일 파생본이 없어 원본의 Presigned GET URL과 같다.

`rating`은 10회 미만이면 `null`이다(RTG-02, `RatingDisclosure`). 투표 뒤에 숨겨지거나 내려간 작품은 `picked`에서 빠지므로 `picked.length`가 `pairsDone`보다 작을 수 있다.

`tokensEarned`는 트랜잭션 확정 또는 `ALREADY_REWARDED`가 확인된 경우에만 `pairsDone * 2`다. 제출 직후에는 지급을 확정하지 않고 0과 `REWARD_PENDING`을 반환한다. 현재 `CrewToken.balanceOf`가 Spring RPC Client에 연결되지 않아 `tokenBalance`는 0이다.

`withheldReason` 값:

| 값 | 의미 |
| --- | --- |
| `null` | 보상 확정 또는 보상을 청구하지 않는 빈 세션 |
| `REWARD_NOT_CONNECTED` | 블록체인 연동 비활성 |
| `WALLET_NOT_LINKED` | 사용자 지갑 미연결. Chain Request를 만들지 않음 |
| `REWARD_PENDING` | Request 저장·제출·confirmation 진행 중 |
| `DAILY_REWARD_CAP_EXCEEDED` | 컨트랙트 일일 지급 한도 초과 |
| `REWARD_FAILED` | listener 영구 거절 또는 트랜잭션 실패 |
| `REWARD_STATUS_UNKNOWN` | 제출 여부가 불명확함. ① app 이 Blockchain Service 에 닿지 못함 — 청구가 `reward_dispatched_at` 없이 남고 app 의 재전송 worker 가 같은 `claimId` 로 다시 보낸다(MSA 1단계). ② Blockchain Service 가 listener 제출 결과를 모름 — Blockchain Service 쪽에서 자동 재전송하지 않는다 |

최초 요청과 반복 요청 모두 같은 `reward_claim_id`로 RewardPort를 호출한다. Request/Attempt 상태와 DB 잠금으로 실제 listener 제출은 한 번만 수행하며, 반복 요청은 저장된 보상 상태를 반환한다.

### 2.7 `GET /api/play/demo` — 공개

로그인 전 체험용이다. 세션도 Vote도 만들지 않는다.

처리: 후보가 `draw.min-candidates`(8) 이상인 스타일 중 후보가 가장 많은 곳에서 `RECOMMENDED` 규칙으로 3쌍을 뽑는다. `pairId`는 `demo-` 접두어를 붙인 난수다. Redis에 저장하지 않는다. 조건을 만족하는 스타일이 없으면 빈 배열이다.

`demo-` 판정은 `PairIdGenerator.isDemo`이고 `VotePickService.pick` 진입에서 먼저 걸러진다. 세션 검증보다 앞이라 만료된 세션에 체험 Pair를 보내도 410이 아니라 400이다.

응답 `200`: 2.4와 같은 `{"pairs": [...]}` 형식. `demo-` Pair를 `pick`에 보내면 `INVALID_PAIR_SELECTION`이다.

## 3. Rating·랭킹

### 3.1 `GET /api/works/{workId}/rating` — 공개

구현 완료(커밋 7-1). `RatingQueryService` → `RatingController`.

처리: `artwork_ratings`를 조회한다. 행이 없으면 경기 0회로 취급하며, **조회가 행을 만들지 않는다**(행 생성은 첫 투표 트랜잭션만). 작품이 없거나 `UPLOAD_PENDING`·`UPLOAD_EXPIRED`면 `RESOURCE_NOT_FOUND`.

`WITHDRAWN`과 숨긴 작품은 `200`이다. Rating은 갤러리 노출과 별개로 남는 기록이기 때문이다. 이 판정에는 `ArtworkSummaryLookup`을 쓸 수 없어(그쪽은 `ACTIVE AND hidden = false`만 돌려준다) `ArtworkStatusLookup` 포트를 새로 두었다.

`workId`가 long으로 변환되지 않으면 `INVALID_REQUEST`(400)다. 19자리 이상도 여기서 걸린다.

응답 `200`:

```json
{"data": {"artworkId": "57", "rating": 1284, "matchCount": 42, "wins": 27, "losses": 15, "winRate": 0.6429,
          "measuring": false, "rankEligible": true, "tier": "GOLD", "algorithmVersion": "elo-int-v1"}}
```

| 조건 | `rating` | `winRate` | `tier` | `measuring` | `rankEligible` |
| --- | --- | --- | --- | --- | --- |
| 경기 10회 미만 | null | null | null | true | false |
| 10회 이상 20회 미만 | 값 | 값 | 값 | false | false |
| 20회 이상 | 값 | 값 | 값 | false | true |

`GET /api/works/{workId}`(갤러리 상세)도 같은 기준으로 `rating`·`matchCount`·`winRate`·`styleRank`를 채운다(커밋 7-5). 순위 서브쿼리는 `CASE WHEN comparison_count >= 20`으로 감싸 측정 중 작품에서는 실행하지 않는다.

> 성능: 작품 1만 건·8스타일 분산에서 상세 조회의 순위 서브쿼리가 **3.8ms**(측정). 부분 인덱스를 넣으면 3.2ms(16% 개선)지만, 작품이 한 스타일에 몰린 형태에서는 3.2 → 9.3ms로 **악화**한다. 데이터 형태에 따라 반대로 나오므로 지금은 넣지 않고, 스타일별 작품 수가 크고 고르게 퍼진 것이 실측되면 새 마이그레이션으로 추가한다. `styleRank`는 **대표 스타일 안에서의 순위**이며 3.2와 같은 정렬·자격으로 계산하므로 랭킹 목록의 `rank`와 같은 값이다. 20회 미만이면 null이고, 분모(스타일 내 자격 작품 수)는 내려보내지 않는다 — 필요하면 3.2의 `total`을 쓴다.

기준은 `RatingDisclosure`(커밋 6에서 추가)가 갖는다. `rating`은 `rating_milli`를 1000으로 0 방향 절단한 정수, `winRate`는 `wins / matchCount`를 소수점 넷째 자리로 반올림한 값이다(표시용이며 봉인 대상이 아니다). `tier` 경계는 1000 / 1200 / 1400 / 1600이다(RTG-06). `matchCount`·`wins`·`losses`는 측정 중에도 공개한다 — 남은 경기 수를 화면에 보여 줘야 한다.

### 3.2 `GET /api/rankings/works?style=3&cursor=&limit=20` — 공개

구현 완료(커밋 7-2). `ArtworkRankingSource` 포트 → `RankingQueryService` → `RankingController`.

스타일별 작품 랭킹이다. 경기 20회 이상, `ACTIVE`, `hidden = false`만 포함한다. 없거나 비활성인 스타일은 `STYLE_NOT_FOUND`(404)다.

요청: `style` 필수. `limit` 1~50, 기본 20 — **범위를 벗어나면 `INVALID_REQUEST`(400)로 거절한다**(갤러리 목록과 같은 관례). `cursor`는 이전 응답의 `nextCursor`이며 형식이 깨지면 400이다.

처리: `artwork_ratings`를 `rating_milli DESC, artwork_id ASC`로 정렬해 `artwork_tags(primary_style)`, `artworks`와 join한다. `idx_artwork_ratings_rating`이 이 정렬을 그대로 받는다. cursor는 `rating_milli:artwork_id`를 패딩 없는 base64url로 인코딩한 값이다. 점수가 같으면 `artwork_id` 오름차순이라 cursor가 위치를 유일하게 정한다.

**`rank`는 cursor에 실지 않고 페이지마다 집계로 구한다.** `total`과 "cursor까지의 개수"를 `COUNT(*) FILTER`로 한 쿼리에서 뽑고, 첫 항목의 `rank`는 후자 + 1이다. 순위를 cursor에 담아 두면 페이지 사이에 Rating이 바뀌었을 때 표시된 순위가 실제 정렬과 어긋난다. 요청당 쿼리는 목록 1 + 집계 1 + 작품 요약 1이다. 데이터가 커져 느려지면 설계 문서 3절이 예고한 Redis Sorted Set 캐시로 옮긴다.

목록 조회와 요약 조회 사이에 작품이 숨겨지면 그 항목만 빠지고 나머지 순위는 흔들리지 않는다(`rank`가 위치에서 나오므로 번호가 빈다).

응답 `200` (cursor 목록, `total`은 자격 작품 수):

```json
{"data": {"items": [
  {"rank": 1, "workId": "203", "thumbUrl": "…", "width": 1024, "height": 1536, "rating": 1842,
   "matchCount": 435, "winRate": 0.7126, "creator": {"userId": "11", "nickname": "빛나는새벽", "isMentor": true},
   "tier": "DIAMOND"}
], "nextCursor": "MTg0MjM3NToyMDM", "hasNext": true, "total": 96}}
```

### 3.3 `GET /api/rankings/creators?style=3&cursor=&limit=20` — 공개

구현 완료(커밋 7-3). `CreatorRankingSource` 포트 → `RankingQueryService.creators` → `RankingController`.

창작자 랭킹이다. 점수는 해당 스타일에서 경기 20회 이상인 작품 중 상위 3작 Rating의 평균이다. 3장 미만은 목록에서 제외한다(RTG-05).

요청 규칙과 오류는 3.2와 같다. cursor는 `score_milli:user_id`를 base64url로 인코딩한 값이다. 점수는 표시용 정수가 아니라 1/1000 단위 원값을 쓴다 — 절단한 값으로는 같은 점수 구간에서 위치가 갈리지 않는다.

**자격 조건이 3.2와 다르다.**

| | 작품 랭킹(3.2) | 창작자 랭킹(3.3) |
| --- | --- | --- |
| `hidden = true` | 제외 | **점수에 포함** |
| `status = 'WITHDRAWN'` | 제외 | 제외 |
| 경기 수 | 20회 이상 | 20회 이상 |
| 최소 작품 수 | — | 3작 |

숨긴 작품 포함은 README 3.5 정책표(체인 3-3)가 정본이다.

내려간 작품은 처음에 같은 이유로 넣었다가 검수에서 근거가 반대임을 지적받아 되돌렸다. 점수가 **상위 3작 평균**이라 작품을 더 넣으면 점수는 오르기만 한다 — 숨기거나 내려서 점수를 올릴 수는 없으므로 "세탁 방지"는 이 지표에 성립하지 않는다. 내린 작품을 포함하면 오히려 그 성적이 공개 점수에 영구히 남아 뺄 방법이 없다(저작권 신고로 내린 경우 등). 정본에 없는 확장이므로 `ACTIVE`만 둔다.

> 기획 확인 필요: "숨긴 작품을 점수에 포함한다"(체인 3-3)는 규칙도 상위 3작 평균에서는 세탁을 막는 효과가 없다. 오히려 숨긴 작품 덕에 3작 최소 조건을 채우거나 점수가 오를 수 있다. 전 작품 평균을 전제로 쓴 규칙으로 보이며, 지표가 바뀐 만큼 재확인이 필요하다.

**대표 작품(`topWorkId`)은 공개 작품에서만 고른다.** 자격 작품 중 `ACTIVE AND hidden = false`인 최고 점수 작품이며, 전부 비공개면 `topWorkId`·`topThumbUrl`이 null이다. 숨긴 작품의 썸네일을 내보내면 창작자가 숨긴 의도를 깨기 때문이다. 그래서 점수 1위 작품과 대표 작품이 다를 수 있다.

처리: 창작자별 자격 작품에 `ROW_NUMBER()`로 순번을 매기고 상위 3작만 남겨 평균을 낸다. 3작 미만은 `HAVING`에서 걸러진다. 정렬은 `score_milli DESC, user_id ASC`. `rank`는 3.2와 같이 페이지마다 집계로 구한다.

평균은 `CAST(SUM(rating_milli) AS bigint) / CAST(3 AS bigint)`로 낸다. **두 캐스트가 꼭 필요하다** — PostgreSQL의 `sum(bigint)`는 bigint가 아니라 `numeric`을 반환하므로 캐스트 없이 나누면 소수가 남고, Java가 절단한 정수로 만든 cursor와 DB 안의 소수 값이 어긋나 같은 점수대의 창작자가 페이지에서 **영구히 누락**되고 `rank`가 부풀려진다(커밋 7-3 검수에서 발견). `(SUM(...) / 3)::bigint`로는 고칠 수 없다 — numeric을 bigint로 캐스트하면 절단이 아니라 반올림이다.

`rank`와 `total`은 `scored`에 `ROW_NUMBER() OVER (...)`와 `COUNT(*) OVER ()`를 붙여 **목록과 한 쿼리에서** 얻는다. 예전에는 집계 쿼리와 목록 쿼리가 CTE를 각각 실행해 요청당 비용이 두 배였다. 페이지가 비면 어떤 행도 `total`을 실어 올 수 없으므로 그때만 보조 집계를 한 번 더 한다(위조된 cursor로 범위를 벗어나도 `total`이 0으로 보이지 않게 한다).

> 성능: window function 뒤에 `LIMIT`이 오므로 인덱스로 줄일 수 없다. 창작자 2000명·자격 작품 1만 건에서 단일 쿼리 **10.9ms**(측정). 합치기 전에는 같은 쿼리를 두 번 돌려 약 22ms였다. 검수가 제안한 `artwork_tags (tag_id, artwork_id) WHERE primary_style = true` 부분 인덱스는 **측정 결과 도움이 되지 않아 넣지 않았다** — 이 쿼리는 스타일의 자격 작품 전체를 읽어야 하므로 10.9 → 11.7ms로 오히려 느려졌다. 더 줄여야 할 부하가 실측되면 명세가 예고한 Snapshot 집계 테이블로 옮긴다.

요청 시 계산한다. 느려지면 Snapshot 마감 시 집계 테이블로 옮긴다.

응답 `200`:

```json
{"data": {"items": [
  {"rank": 1, "creator": {"userId": "11", "nickname": "빛나는새벽", "isMentor": true},
   "score": 1751, "tier": "DIAMOND", "countedWorks": 3, "topWorkId": "203", "topThumbUrl": "…"}
], "nextCursor": null, "hasNext": false, "total": 12}}
```

`countedWorks`는 평균에 들어간 작품 수다. 현재 규칙(상위 3작, 3작 미만 제외)에서는 항상 3이다.

초안은 `handle`과 `nickname`을 평면 필드로 두었으나 `users`에 `handle` 컬럼이 없다. artwork-integration.md 1.1의 조정에 따라 1절 정의·2.6·3.2와 같은 `creator` 객체로 맞췄다(커밋 7-3).

### 3.4 `GET /api/rankings/me?style=3` — USER

구현 완료(커밋 7-4). 내 위치와 변화량이다(RTG-08).

**Security 주의**: GET 공개 목록의 `/api/rankings/**`가 이 경로도 덮어 비로그인 호출이 통과했고, 인증 주체가 null이 되어 500이 나갔다. 공개 목록보다 **앞에** `GET /api/rankings/me`를 `authenticated()`로 잡아 401이 되게 고쳤다(커밋 7-4). 매처는 순서대로 평가되므로 순서가 규칙의 일부다.

처리:

1. 내 작품 중 이 스타일에서 20회 이상이고 **공개 상태(`ACTIVE`, 비숨김)** 인 것의 최고 Rating 작품을 찾는다. 없으면 `best = null`. 3.2의 자격 조건과 같아야 `rank`를 매길 수 있다.
2. `rank`는 3.2와 같은 정렬에서의 위치, `total`은 자격 작품 수. 내 최고 작품을 cursor 위치로 넘겨 3.2의 집계 쿼리를 재사용한다 — `beforeCursor`가 자기 자신을 포함하므로 그 값이 곧 순위다.
3. `delta`는 현재 `rating`에서 직전 Snapshot entries의 같은 작품 `rating`을 뺀 값. **`ranking_snapshots`가 커밋 8이라 현재는 항상 `null`이다.** 명세도 "Snapshot이 없으면 null"이라 계약은 지켜진다.
4. `pending.works`는 20회 미만인 내 **공개** 작품 수, `matchesNeeded`는 각 작품의 `20 − matchCount` 합이다. `artwork_ratings` 행이 없는 작품은 0회로 세어 20이 필요하다. 숨긴 작품은 애초에 랭킹에 오르지 못하므로 양쪽 모두에서 빼 — "몇 경기 더 필요한가"가 오해를 주지 않게 한다.

자격을 채운 작품은 `pending`에 없고, 못 채운 작품은 `best`가 될 수 없다. 두 값이 같은 작품을 두 번 세지 않는다.

응답 `200`:

```json
{"data": {"best": {"workId": "57", "thumbUrl": "…", "rank": 14, "total": 96, "rating": 1284, "delta": 38},
          "pending": {"works": 2, "matchesNeeded": 23}}}
```

## 4. 시즌

시즌은 스타일별 `ranking_snapshots` 행이다. `seasonId`는 Snapshot ID다.

### 4.1 `GET /api/seasons?style=3` — 공개

응답 `200`:

```json
{"data": {"current": {"styleId": "3", "periodStartAt": "2026-09-01T00:00:00Z", "periodEndAt": "2026-09-29T00:00:00Z"},
          "seasons": [
  {"seasonId": "7", "styleId": "3", "version": 2, "periodStartAt": "2026-08-04T00:00:00Z", "periodEndAt": "2026-09-01T00:00:00Z",
   "status": "ANCHORED", "matchCount": 4820, "workCount": 96}
]}}
```

`current`는 아직 마감되지 않은 진행 기간이다. `style`을 생략하면 전 스타일의 최신 Snapshot만 돌려준다.

### 4.2 `GET /api/seasons/{seasonId}` — 공개

4.1의 행에 `cutoffSequence`, `algorithmVersion`, `rankingPolicyVersion`, `eligibleCount`, `payloadHash`, 봉인 정보(`anchor`: `txHash`, `sealedAt`, 없으면 `null`)를 더한다. 봉인 정보는 Stage 6에서 `blockchain_requests`를 join해 채운다.

### 4.3 `GET /api/seasons/{seasonId}/rankings?cursor=&limit=20` — 공개

`ranking_snapshot_entries`를 `rank ASC`로 돌려준다. `eligible = false`인 행은 `rank = null`로 목록 끝에 온다. 행 형식은 3.2와 같고 값은 Snapshot 시점의 고정값이다.

### 4.4 `POST /api/admin/seasons/close` — ADMIN + CSRF

스타일 시즌을 수동으로 마감한다. 스케줄러가 같은 서비스를 호출한다(D17).

요청:

```json
{"styleId": "3", "periodStartAt": "2026-09-01T00:00:00Z", "periodEndAt": "2026-09-29T00:00:00Z"}
```

처리(`SeasonCloseService`, 한 트랜잭션):

1. `cutoff_sequence = vote_processing_seq`의 현재 값.
2. 스타일의 `ACTIVE` 작품 전체에 대해 `cutoff` 이하 History 기준 Rating·승패·경기 수를 확정한다. 진행 중인 pick 트랜잭션과의 경계는 `artwork_ratings` 전체 행 잠금으로 고정한다.
3. 20회 이상을 `eligible = true`로 순위를 매기고, 나머지는 `rank = null`.
4. `canonical_payload`(정렬 JSON, D11 확정 전 임시), `payload_hash = SHA-256(payload)`.
5. `snapshot_version = 해당 스타일 최대 version + 1`.

응답 `201`: 4.2 형식. 같은 기간을 다시 마감하면 새 version이 생기므로 관리자 화면은 확인을 거친다.

## 5. 안목 게임

문항은 확정 Snapshot의 entries에서만 만든다. 게임 세트는 5문항 고정이다.

### 5.1 `POST /api/games/sets` — USER + CSRF

요청:

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `gameType` | string | `RATING`, `PROMPT` |
| `styleId` | string | 필수 |

처리(`GameSetTransaction`):

1. 스타일의 최신 Snapshot을 고른다. 허용 상태는 D17 임시값으로 `CREATED` 이상 전부다. 없으면 `GAME_SOURCE_UNAVAILABLE`.
2. entries 중 `eligible = true`이고 요청자의 작품이 아닌 것을 후보로 한다. `PROMPT`면 `prompt_visibility = 'PUBLIC'`인 작품만 프롬프트 출제 대상이다.
3. 문항 5개를 만든다. `RATING`은 두 작품을 뽑아 Rating이 높은 쪽이 정답, `rating_gap_milli`를 기록한다. `PROMPT`는 프롬프트 작품 하나와 같은 스타일의 다른 작품 하나를 뽑고, 프롬프트 작품이 정답이다. 후보가 10장 미만이면 `GAME_SOURCE_UNAVAILABLE`.
4. `game_sets` 1행, `game_questions` 5행 저장.

응답 `201`:

```json
{"data": {"setId": "88", "gameType": "RATING", "styleId": "3", "questionCount": 5, "correctCount": 0, "status": "IN_PROGRESS",
  "questions": [
    {"questionNo": 1, "a": {"workId": "12", "mediumUrl": "…", "width": 1024, "height": 1024},
                      "b": {"workId": "57", "mediumUrl": "…", "width": 1024, "height": 1536},
     "prompt": null, "answered": false}
  ]}}
```

`PROMPT`면 `prompt`에 공개 프롬프트 원문이 들어간다. 정답과 Rating은 답하기 전에는 내려가지 않는다.

### 5.2 `GET /api/games/sets/{setId}` — USER

세트 상태다. 답한 문항은 5.3의 결과 필드를 포함한다. 다른 사용자의 세트는 `FORBIDDEN`.

### 5.3 `POST /api/games/sets/{setId}/answers` — USER + CSRF

요청:

```json
{"questionNo": 1, "answerWorkId": "57"}
```

처리: 세트 소유·상태 확인 → 문항 조회 → 이미 답했으면 `GAME_QUESTION_ALREADY_ANSWERED` → `answerWorkId`가 `a`, `b`에 없으면 `VALIDATION_FAILED` → `is_correct`, `user_answer_artwork_id`, `answered_at` 저장, 정답이면 `correct_count + 1`.

응답 `200`:

```json
{"data": {"questionNo": 1, "correct": true, "correctWorkId": "57", "ratingA": 1102, "ratingB": 1284, "gap": 182}}
```

`ratingA`, `ratingB`는 Snapshot 시점 값이다(GAM-03). 오답 시 단서 표시(GAM-05)는 AI 연동 후 별도 필드로 추가한다.

### 5.4 `POST /api/games/sets/{setId}/finish` — USER + CSRF

처리: 모든 문항이 답변됐는지 확인(미답 문항이 있으면 `GAME_SET_INCOMPLETE`) → `status = COMPLETED`, `completed_at`, `reward_claim_id` 발급 → 커밋 후 `RewardPort.requestGameReward(claimId, userId, setId, correctCount, gapSummary)`. 멱등이다.

응답 `200`:

```json
{"data": {"setId": "88", "questionCount": 5, "correctCount": 4, "tokensEarned": 0, "withheldReason": "REWARD_NOT_CONNECTED"}}
```

## 6. 오류 코드

`EvaluationErrorCode`에 정의한다. 공통 코드(`UNAUTHENTICATED`, `FORBIDDEN`, `VALIDATION_FAILED`, `RESOURCE_NOT_FOUND`)는 `CommonErrorCode`를 쓴다.

| 코드 | HTTP | 메시지 | `details` |
| --- | --- | --- | --- |
| `STYLE_NOT_FOUND` | 404 | 스타일을 찾을 수 없습니다. | — |
| `NOT_ENOUGH_ARTWORKS` | 409 | 평가할 작품이 부족합니다. | `{styleTagId, currentCount, requiredCount}` |
| `VOTE_SESSION_EXPIRED` | 410 | 투표 세션이 만료되었습니다. | — |
| `VOTE_SESSION_COMPLETED` | 409 | 이미 완료된 투표 세션입니다. | — |
| `PAIR_EXPIRED` | 410 | 만료된 비교 쌍입니다. | — |
| `INVALID_PAIR_SELECTION` | 400 | 선택한 작품이 비교 쌍에 없습니다. | — |
| `PAIR_ALREADY_ANSWERED` | 409 | 이미 선택을 제출한 비교 쌍입니다. | — |
| `GAME_SOURCE_UNAVAILABLE` | 409 | 출제할 수 있는 확정 기록이 없습니다. | — |
| `GAME_QUESTION_ALREADY_ANSWERED` | 409 | 이미 답한 문항입니다. | — |
| `GAME_SET_COMPLETED` | 409 | 이미 완료된 게임입니다. | — |
| `GAME_SET_INCOMPLETE` | 409 | 아직 답하지 않은 문항이 있습니다. | — |

## 7. 처리 흐름

```text
[start]  POST /api/play/start
           └ Redis: session Hash 생성                         DB: 없음

[next]   GET  /api/play/{sid}/next
           ├ Redis: queue 읽기 → 부족분 발급(pair Hash, queue, shown)
           └ DB: 후보 조회(읽기 전용)

[pick]   POST /api/play/{sid}/pick
           ├ Redis: pair Hash 읽기(검증)
           ├ DB 트랜잭션: play_sessions(첫 pick 생성) → artwork_ratings 잠금
           │            → processing_sequence → votes, rating_history, artwork_ratings
           └ Redis: Lua 소비(pair 삭제, queue 제거, donePairs+1)   ← 실패해도 응답 성공

[finish] POST /api/play/{sid}/finish
           ├ DB 트랜잭션: play_sessions COMPLETED, reward_claim_id
           ├ RewardPort 호출(no-op)
           └ Redis: session COMPLETED, queue 삭제
```

## 8. Security 설정 변경

| 경로 | 변경 |
| --- | --- |
| `GET /api/works/*/rating` | 공개 목록에 추가(커밋 6에서 반영). 기존 `/api/works/*` 패턴은 두 segment를 매칭하지 않는다 |
| `GET /api/rankings/me` | 공개 목록 **앞에** `authenticated()` 추가(커밋 7-4). `/api/rankings/**`가 이 경로까지 열어 두면 인증 주체가 null이 되어 500이 샌다 |
| `GET /api/rankings/**`, `/api/seasons/**`, `/api/play/demo` | 이미 공개 목록에 있음 |
| `/api/games/**`, 나머지 `/api/play/**` | 기본 규칙(인증 필수) |
| `POST /api/admin/seasons/close` | 기존 `/api/admin/**` ADMIN 규칙 |

## 9. 구현 매핑

| Endpoint | Controller (`app`) | Service (`modules/evaluation`) |
| --- | --- | --- |
| `/api/play/availability`, `/today`, `/start`, `/{sid}/next`, `/demo` | `PlayController` (구현) | `PlayService` |
| `/api/play/{sid}/pick` | `PlayController` (구현) | `VotePickService` → `VotePickTransaction` |
| `/api/play/{sid}/finish` | `PlayController` (구현) | `PlayFinishService` → `PlayFinishTransaction` |
| `/api/works/{id}/rating` | `RatingController` (구현) | `RatingQueryService` |
| `/api/rankings/works`, `/creators`, `/me` | `RankingController` (구현) | `RankingQueryService` |
| `/api/seasons/*`, `/api/admin/seasons/close` | `SeasonController`, `AdminSeasonController` | `SeasonQueryService`, `SeasonCloseService` |
| `/api/games/*` | `GameController` | `GameService` → `GameSetTransaction` |

## 10. Frontend 계약 차이

프론트 mock과 다른 점이다. 구현 전에 한쪽으로 맞춘다.

| 항목 | 프론트 mock | 이 명세 | 조정 |
| --- | --- | --- | --- |
| `mode` 값 | `recommended` 소문자 | `RECOMMENDED` 대문자 | 백엔드 enum 표기 관례(`role: USER`)에 맞춰 프론트가 대문자로 보낸다 |
| `GET /api/play/today` 토큰 값 | 실제 값 | Token 연동 전 0 | 연동 후 자동 해소 |
| `finish`의 `tokenBalance` | 숫자 | Token 연동 전 0 | 같음 |
| `rating` 단위 | 점수 정수 | 점수 정수 | 일치. `fromMilli`는 검증 화면 전용 |
| `/api/rankings/*` 응답 | `pageOf` 번호 페이지 | cursor 목록 | 프론트 `RankPageSchema`를 cursor envelope로 바꾼다 |
| 세션 자동 완료 | mock은 target 도달 시 자동 | 프론트가 `finish` 호출 | 프론트 `playStore`가 빈 `pairs`나 target 도달 시 `finish` |

## 11. local 전용 수동 검증 화면

로컬 검증 화면의 URL만 `/dev/**`를 사용하며 업무 요청은 구현된 실제 `/api/**`를 호출한다. 운영 프로필에는 화면 Controller가 등록되지 않는다.

| 화면 | 호출하는 실제 API | 확인 범위 |
| --- | --- | --- |
| `GET /dev/auth-test` | `/api/auth/**`, `/api/users/me`, `/api/styles`, `/api/works/**` | 로그인, 사용자 조회·수정, 작품 업로드·조회 |
| `GET /dev/blockchain-test` | `/api/users/me`, `PATCH /api/users/me/wallet` | MetaMask 주소 확인, 지갑 저장과 가입 보상 요청 |
| `GET /dev/play-test` | `/api/play/availability`, `today`, `start`, `{sid}/next`, `{sid}/pick`, `{sid}/finish` | 실제 투표, Rating 갱신, 세션 완료와 블록체인 보상 |

Rating과 Ranking은 `GET /api/works/{workId}/rating`, `GET /api/rankings/works`, `GET /api/rankings/creators`, `GET /api/rankings/me`로 확인한다. Redis 키·Pair 내부값·추첨 분포를 직접 노출하던 `/dev/play/**`와 임의 Elo 값을 계산하던 `/dev/rating/**`는 운영 흐름을 우회하므로 제공하지 않는다.
