# Evaluation API 명세

투표 세션, Rating·랭킹, 시즌, 안목 게임 API의 상세 계약이다. 경로 목록과 상태 표기는 [전체 API 명세](../../api-specification.md) 4.5·4.6절이 정본이고, 이 문서는 각 endpoint의 요청·처리·응답·오류를 구현 수준으로 적는다. 정책과 데이터 모델의 근거는 [Evaluation 설계](README.md)다.

2~5절의 업무 endpoint는 **구현 예정**이다. 구현되면 전체 API 명세의 상태 표기를 `구현`으로 바꾸고 이 문서의 예시를 실제 응답으로 교체한다. 11절의 local 전용 Rating 검증 API는 **구현 완료**이며 예시는 실제 응답이다.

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
 "creatorHandle": "nightsea", "creatorNickname": "밤바다", "creatorIsMentor": false, "rating": 1284}
```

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
  {"styleId": "1", "workCount": 31, "maxPairs": 15, "playable": true, "reason": null},
  {"styleId": "8", "workCount": 3, "maxPairs": 1, "playable": false, "reason": "작품 5장이 더 필요합니다"}
]}
```

DB 쓰기 없음. Redis 접근 없음.

### 2.2 `GET /api/play/today` — USER

오늘의 투표 현황이다. 날짜 경계는 KST 자정이다(체인 스펙 6-4와 동일).

처리: `play_sessions`에서 요청자의 오늘 `completed_pairs` 합을 계산한다. 토큰 관련 값은 Token 연동 전까지 고정값이다.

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
| `targetPairs` | int \| null | `10`, `20`, `null`(계속). 다른 값은 `VALIDATION_FAILED` |

```json
{"styleId": "3", "mode": "RECOMMENDED", "targetPairs": 10}
```

처리:

1. 스타일 존재와 후보 수를 확인한다. `workCount < 8`이거나 `targetPairs > maxPairs`면 `NOT_ENOUGH_ARTWORKS`.
2. `sessionId`를 UUID로 만들고 `aicc:play:session:{sid}` Hash를 TTL 6시간으로 저장한다. `userId`, `styleTagId`, `mode`, `targetPairs`, `donePairs = 0`, `status = ACTIVE`, `startedAt`.
3. Pair는 여기서 뽑지 않는다. `next`가 뽑는다.

응답 `200`:

```json
{"data": {"sessionId": "b3f1c9e2-…", "styleId": "3", "mode": "RECOMMENDED", "targetPairs": 10, "donePairs": 0}}
```

오류:

| 코드 | HTTP | 조건 | `details` |
| --- | --- | --- | --- |
| `STYLE_NOT_FOUND` | 404 | 없는 스타일 | — |
| `NOT_ENOUGH_ARTWORKS` | 409 | 후보 부족 | `{"styleTagId": "3", "currentCount": 5, "requiredCount": 8}` |

같은 사용자가 세션을 여러 개 열 수 있다. 세션끼리는 독립이다.

### 2.4 `GET /api/play/{sessionId}/next?count=3` — USER

미완료 Pair를 돌려주거나 새 Pair를 발급한다. 새로고침 복원(VOT-11)은 이 endpoint가 같은 Pair를 다시 주는 것으로 구현한다.

요청: `count`는 1~3, 기본 3.

처리:

1. 세션 Hash를 읽는다. 없으면 `VOTE_SESSION_EXPIRED`. `userId`가 다르면 `FORBIDDEN`. `status = COMPLETED`면 `VOTE_SESSION_COMPLETED`.
2. `queue`에 남은 `pairId`들을 앞에서부터 `count`개까지 읽어 응답에 넣는다.
3. 부족한 수만큼 새 Pair를 뽑는다. `targetPairs`가 있으면 `donePairs + queue 길이`가 `targetPairs`를 넘지 않게 제한한다.
4. 새 Pair마다 `PairCandidateSource`로 후보를 받아 `PairDrawer`가 가중 추첨·격차 구간·골드 스탠다드 위치를 적용한다. 이 세션의 `shown` Set에 있는 작품은 후보에서 뺀다.
5. `pairId`는 32바이트 난수의 base64url이다. `aicc:play:pair:{pairId}` Hash와 `queue`, `shown`을 기록하고 세션 TTL을 연장한다.
6. 좌우를 무작위로 정해 `a`, `b`에 배치한다.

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
| `INVALID_PAIR_SELECTION` | 400 | 다른 세션의 Pair, 선택 작품이 Pair에 없음, `demo-` Pair |
| `PAIR_ALREADY_ANSWERED` | 409 | 같은 Pair에 다른 선택 |

`donePairs`가 `targetPairs`에 도달해도 서버가 세션을 자동 완료하지 않는다. 프론트가 `finish`를 호출한다.

### 2.6 `POST /api/play/{sessionId}/finish` — USER + CSRF

세션을 완료하고 결과를 돌려준다. 멱등이다.

처리:

1. `play_sessions`를 `session_key`로 조회한다. 없으면 Redis 세션을 본다. Redis에도 없으면 `VOTE_SESSION_EXPIRED`. Redis에만 있고 DB에 없으면 pick이 0건인 세션이므로 Redis만 `COMPLETED`로 바꾸고 빈 결과를 돌려준다.
2. DB 세션의 `userId`가 다르면 `FORBIDDEN`.
3. 이미 `COMPLETED`면 저장된 결과를 다시 만들어 돌려준다(보상 재요청 없음).
4. 트랜잭션: `status = COMPLETED`, `finished_at`, `reward_claim_id`를 `reward_claim_id_seq`에서 발급. 커밋 후 `RewardPort.requestSessionReward(claimId, userId, completedPairs)`를 호출한다. Token 연동 전 어댑터는 no-op이다.
5. Redis 세션 `status = COMPLETED`, `queue` 삭제, TTL 10분으로 단축.
6. 이 세션의 `votes`에서 `selected_artwork_id` 목록을 `voted_at` 순으로 모아 `ArtworkSummaryLookup`으로 공개 작품 요약을 만든다.

응답 `200`:

```json
{"data": {
  "pairsDone": 10, "tokensEarned": 0, "tokenBalance": 0, "withheldReason": "REWARD_NOT_CONNECTED",
  "picked": [
    {"workId": "57", "thumbUrl": "…", "width": 1024, "height": 1536,
     "creatorHandle": "nightsea", "creatorNickname": "밤바다", "creatorIsMentor": false, "rating": 1284}
  ]
}}
```

`picked`는 창작자가 처음 공개되는 지점이다(VOT-12). `rating`은 10회 미만이면 `null`이다. Token 연동 후 `tokensEarned`, `tokenBalance`는 실제 값, `withheldReason`은 지급 보류 시에만 값이 있다.

### 2.7 `GET /api/play/demo` — 공개

로그인 전 체험용이다. 세션도 Vote도 만들지 않는다.

처리: 후보가 가장 많은 스타일에서 `RECOMMENDED` 규칙으로 3쌍을 뽑는다. `pairId`는 `demo-` 접두어를 붙인 난수다. Redis에 저장하지 않는다.

응답 `200`: 2.4와 같은 `{"pairs": [...]}` 형식. `demo-` Pair를 `pick`에 보내면 `INVALID_PAIR_SELECTION`이다.

## 3. Rating·랭킹

### 3.1 `GET /api/artworks/{artworkId}/rating` — 공개

처리: `artwork_ratings`를 조회한다. 행이 없으면 경기 0회로 취급한다. 작품이 없거나 `UPLOAD_PENDING`·`UPLOAD_EXPIRED`면 `RESOURCE_NOT_FOUND`.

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

### 3.2 `GET /api/rankings/artworks?style=3&cursor=&limit=20` — 공개

스타일별 작품 랭킹이다. 경기 20회 이상, `ACTIVE`, `hidden = false`만 포함한다.

요청: `style` 필수. `limit` 1~50, 기본 20. `cursor`는 이전 응답의 `nextCursor`.

처리: `artwork_ratings`를 `rating_milli DESC, artwork_id ASC`로 정렬해 `artwork_tags(primary_style)`, `artworks`와 join한다. `rank`는 정렬 위치다. cursor는 `rating_milli:artwork_id`를 base64url로 인코딩한 값이다.

응답 `200` (cursor 목록, `total`은 자격 작품 수):

```json
{"data": {"items": [
  {"rank": 1, "workId": "203", "thumbUrl": "…", "width": 1024, "height": 1536, "rating": 1842,
   "matchCount": 310, "winRate": 0.7129, "creatorHandle": "dawnlight", "creatorNickname": "빛나는새벽", "tier": "DIAMOND"}
], "nextCursor": "MTg0MjM3NToyMDM", "hasNext": true, "total": 96}}
```

### 3.3 `GET /api/rankings/creators?style=3&cursor=&limit=20` — 공개

창작자 랭킹이다. 점수는 해당 스타일에서 경기 20회 이상인 작품 중 상위 3작 Rating의 평균이다. 3장 미만은 목록에서 제외한다. 숨긴 작품도 계산에 포함한다(성적 세탁 방지).

처리: 스타일별 자격 작품을 창작자로 묶어 상위 3작 평균을 구한다. 초기 구현은 요청 시 계산하고, 느려지면 Snapshot 마감 시 집계 테이블로 옮긴다. 정렬은 `score DESC, user_id ASC`.

응답 `200`:

```json
{"data": {"items": [
  {"rank": 1, "handle": "dawnlight", "nickname": "빛나는새벽", "score": 1751, "tier": "DIAMOND",
   "countedWorks": 3, "topWorkId": "203", "topThumbUrl": "…"}
], "nextCursor": null, "hasNext": false, "total": 12}}
```

### 3.4 `GET /api/rankings/me?style=3` — USER

내 위치와 변화량이다(RTG-08).

처리:

1. 내 작품 중 이 스타일에서 20회 이상인 것의 최고 Rating 작품을 찾는다. 없으면 `best = null`.
2. `rank`는 3.2와 같은 정렬에서의 위치, `total`은 자격 작품 수.
3. `delta`는 현재 `rating`에서 직전 Snapshot entries의 같은 작품 `rating`을 뺀 값. Snapshot이 없거나 그 작품이 없으면 `null`.
4. `pending.works`는 20회 미만인 내 `ACTIVE` 작품 수, `matchesNeeded`는 각 작품의 `20 − matchCount` 합.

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
| `GET /api/artworks/*/rating` | 공개 목록에 추가. 기존 `/api/artworks/*` 패턴은 두 segment를 매칭하지 않는다 |
| `GET /api/rankings/**`, `/api/seasons/**`, `/api/play/demo` | 이미 공개 목록에 있음 |
| `/api/games/**`, 나머지 `/api/play/**` | 기본 규칙(인증 필수) |
| `POST /api/admin/seasons/close` | 기존 `/api/admin/**` ADMIN 규칙 |

## 9. 구현 매핑

| Endpoint | Controller (`app`) | Service (`modules/evaluation`) |
| --- | --- | --- |
| `/api/play/availability`, `/today`, `/start`, `/{sid}/next`, `/demo` | `PlayController` | `PlayService` |
| `/api/play/{sid}/pick` | `PlayController` | `VotePickService` → `VotePickTransaction` |
| `/api/play/{sid}/finish` | `PlayController` | `PlayFinishService` |
| `/api/artworks/{id}/rating` | `RatingController` | `RatingQueryService` |
| `/api/rankings/*` | `RankingController` | `RankingQueryService` |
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

## 11. 구현 완료 — local 전용 Rating 검증 API

커밋 계획 2번(Rating 정수 Elo 계산기)과 함께 구현됐다. 실제 `RatingCalculator` 빈을 호출하므로 업무 API가 나중에 같은 빈으로 계산한 값과 항상 같다. `@Profile("local")`이라 prod에는 Controller가 등록되지 않고 경로는 404(`RESOURCE_NOT_FOUND`)다. 인증은 필요 없고 `POST`에는 CSRF header가 필요하다.

구현 위치: `app/.../evaluation/dev/LocalRatingTestController`, 빈 설정 `app/.../evaluation/config/RatingConfiguration`, 계산기 `modules/evaluation/.../rating/*`.

### 11.1 `GET /dev/rating-test` — 공개

검증 페이지 HTML을 반환한다. `Content-Type: text/html; charset=UTF-8`, `Cache-Control: no-store`. 페이지는 아래 네 API를 호출하며 스펙 실측 예시 프리셋, 기대승률 조회, 연속 경기 재계산과 동일성 확인 버튼을 제공한다.

### 11.2 `GET /dev/rating/parameters` — 공개

현재 봉인 대상 파라미터와 룩업테이블 정보다. 값은 `EloParameters.V1`과 로드된 `ExpectedScoreTable`에서 그대로 읽는다.

응답 `200`:

```json
{"data": {
  "algorithmVersion": "elo-int-v1",
  "initialRatingMilli": 1000000,
  "newKFactorMilli": 32000,
  "establishedKFactorMilli": 16000,
  "establishedMatchCount": 20,
  "maxDiffPoints": 800,
  "floorMilli": 0,
  "expectedScoreTableSha256": "9cc5b65185f553fdff323841fa4555f8719e5299807a34df1391dd90d56d6cf5",
  "expectedScoreTableSize": 1601
}}
```

| 필드 | 의미 |
| --- | --- |
| `newKFactorMilli` | 경기 `establishedMatchCount` 미만 작품의 K (1/1000 단위) |
| `establishedKFactorMilli` | 그 이상 작품의 K |
| `maxDiffPoints` | 점수차 포화 범위. 이 밖은 양 끝 값 |
| `expectedScoreTableSha256` | 파싱된 테이블 값의 정규 직렬화(`"d,ppm\n"` 반복) SHA-256. Blockchain 담당의 참조 테이블과 대조할 때 쓴다 |

### 11.3 `GET /dev/rating/expected?diffPoints={정수}` — 공개

점수차 하나에 대한 기대승률을 돌려준다. `diffPoints`는 "상대 Rating − 자신 Rating"을 점수 단위로 절단한 값이다. 필수 파라미터이고 없거나 정수가 아니면 `400 INVALID_REQUEST`다.

```text
GET /dev/rating/expected?diffPoints=600
```

응답 `200`:

```json
{"data": {"diffPoints": 600, "clampedDiffPoints": 600, "expectedPpm": 30653, "expectedPercent": 3.0653}}
```

포화 예:

```text
GET /dev/rating/expected?diffPoints=5000
→ {"data": {"diffPoints": 5000, "clampedDiffPoints": 800, "expectedPpm": 9901, "expectedPercent": 0.9901}}
```

`expectedPercent`는 표시 편의용 부동소수점이며 계산에는 `expectedPpm`만 쓴다.

### 11.4 `POST /dev/rating/simulate` — CSRF

한 경기를 계산한다. 무승부는 없으므로 승자·패자를 명시한다.

요청:

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `winnerRatingMilli` | long | 0 이상 |
| `winnerMatchCount` | long | 0 이상 1000000 이하. "이 경기 이전" 경기 수 |
| `loserRatingMilli` | long | 0 이상 |
| `loserMatchCount` | long | 0 이상 1000000 이하 |

```json
{"winnerRatingMilli": 1000000, "winnerMatchCount": 0, "loserRatingMilli": 1600000, "loserMatchCount": 200}
```

응답 `200` (위 요청은 기술 스펙 4-2의 실측 예시이며 결과가 +31019 / −15509여야 한다):

```json
{"data": {
  "winner": {
    "ratingBeforeMilli": 1000000, "ratingAfterMilli": 1031019, "ratingDeltaMilli": 31019,
    "pointsBefore": 1000, "pointsAfter": 1031, "tierBefore": "SILVER", "tierAfter": "SILVER",
    "kFactorMilli": 32000, "matchCountBefore": 0, "matchCountAfter": 1,
    "diffPoints": 600, "expectedPpm": 30653
  },
  "loser": {
    "ratingBeforeMilli": 1600000, "ratingAfterMilli": 1584491, "ratingDeltaMilli": -15509,
    "pointsBefore": 1600, "pointsAfter": 1584, "tierBefore": "DIAMOND", "tierAfter": "PLATINUM",
    "kFactorMilli": 16000, "matchCountBefore": 200, "matchCountAfter": 201,
    "diffPoints": -600, "expectedPpm": 969347
  },
  "algorithmVersion": "elo-int-v1"
}}
```

| 필드 | 의미 |
| --- | --- |
| `ratingDeltaMilli` | 하한 clamp 이후의 실제 변화량. 항상 `after − before` |
| `pointsBefore`, `pointsAfter` | milli를 1000으로 0 방향 절단한 표시용 점수 |
| `tierBefore`, `tierAfter` | 1000/1200/1400/1600 경계의 5단 티어 |
| `kFactorMilli` | 이 쪽에 적용한 K. 양쪽이 다를 수 있어 합이 0이 아닐 수 있다 |
| `diffPoints` | 이 쪽 기준 (상대 − 자신) 점수차, 절단 완료 |
| `expectedPpm` | 이 쪽의 기대승률 ppm |

오류:

| 코드 | HTTP | 조건 |
| --- | --- | --- |
| `VALIDATION_FAILED` | 400 | 음수 Rating, 범위 밖 경기 수. `fields`에 필드명과 사유 |
| `INVALID_REQUEST` | 400 | JSON 형식 오류 |
| `FORBIDDEN` | 403 | CSRF header 없음 |

### 11.5 `POST /dev/rating/replay` — CSRF

경기 목록을 순서대로 적용해 작품별 최종 상태를 돌려준다. 모든 작품은 `initialRatingMilli`에서 시작한다. 같은 입력을 다시 보내면 결과가 바이트 단위로 같아야 하며, 페이지의 "두 번 실행" 버튼이 이를 확인한다.

요청:

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `matches` | array | 1개 이상 5000개 이하 |
| `matches[].winnerId` | string | 공백 불가. 임의의 식별자 |
| `matches[].loserId` | string | 공백 불가. `winnerId`와 달라야 함 |

```json
{"matches": [{"winnerId": "A", "loserId": "B"}, {"winnerId": "A", "loserId": "B"}]}
```

응답 `200` (`works`는 Rating 내림차순, 같으면 ID 오름차순):

```json
{"data": {
  "matchCount": 2,
  "works": [
    {"workId": "A", "ratingMilli": 1030530, "points": 1030, "tier": "SILVER", "matchCount": 2, "wins": 2, "losses": 0},
    {"workId": "B", "ratingMilli": 969470, "points": 969, "tier": "BRONZE", "matchCount": 2, "wins": 0, "losses": 2}
  ],
  "algorithmVersion": "elo-int-v1"
}}
```

오류: `VALIDATION_FAILED`(400) 빈 목록·공백 ID, `INTERNAL_SERVER_ERROR`(500) `winnerId = loserId`인 행이 있을 때. 후자는 개발 도구라 별도 코드를 두지 않았다.

### 11.6 검증에 쓰는 기준값

페이지와 테스트가 대조하는 값이다. 하나라도 어긋나면 테이블이나 계산기가 바뀐 것이다.

| 입력 | 기대값 | 출처 |
| --- | --- | --- |
| 1000/0경기 승, 1600/200경기 패 | +31019 / −15509 | 기술 스펙 4-2 실측 |
| 동급 첫 경기 | +16000 / −16000 | K 32000 × 50% |
| 19경기 vs 20경기 동급 | 승자 +16000 vs +8000 | K 경계 |
| `diffPoints = 600` | 30653 ppm | 3.07% |
| `diffPoints = 400` | 90909 ppm | 91:9 (기술 스펙 3-7) |
| `diffPoints = 5000` | 9901 ppm, `clampedDiffPoints = 800` | 포화 |
| 0점 승자에게 5점 패자가 패배 | 패자 after 0, delta −5000 | 하한 |
| 1000.007 vs 1000.000 | 양쪽 `diffPoints = 0` | 0 방향 절단 |
| 테이블 해시 | `9cc5b651…6cf5` | `EloParameters.V1` |
