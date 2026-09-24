# 서버 측 조립 API — 토큰 내역과 관리자 조회 (결정 #37)

> 사용자 확정(2026-09-24): "새 Admin 서비스는 만들지 않는다. 여러 도메인의 관리자 조회와 토큰 내역은 서버 측 조립 API 로 제공한다."
> 이 문서는 구현 전에 정한 계약이다. 화면이 받는 응답(`/api/users/me/wallet`, `/api/admin/users`, `/api/admin/dashboard`,
> `/api/admin/styles`)의 모양은 그대로 두고, 필드 하나(`unavailable`)만 더한다.

## 1. 누가 조립하나

조립은 **app** 이 한다. app 은 사용자 읽기 모델(`user_profiles`)·멘토링·작품 리포트를 가진 채 남아 있고, 화면 하나에 여러 도메인이
섞이는 조회를 모은다(설계 §3.2 와 같은 판단). app 은 다른 서비스의 표를 SQL 로 읽지 않는다 — **각 조각의 주인 서비스가 내부 API 로
자기 몫을 준다.**

| 스위치 | 기본 | 뜻 |
| --- | --- | --- |
| `aicc.composition.remote.enabled` (`COMPOSITION_REMOTE_ENABLED`) | 끔 | 켜면(MSA 스택의 app) 조각을 주인 서비스 내부 API 로 받는다. 끄면(app 단독) 같은 모듈의 조회를 같은 프로세스에서 부른다 |
| `aicc.composition.internal.enabled` (`COMPOSITION_INTERNAL_ENABLED`) | app 끔, artwork·evaluation·studio-service 켬 | 켜면 새 조각 API(Artwork 열람권 내역, 관리자 조회 조각 전부)를 연다. 키는 `X-Internal-Api-Key`(`AICC_SERVICE_INTERNAL_KEY`) |
| `aicc.evaluation.wallet-entries.internal.enabled`, `aicc.studio.wallet-entries.internal.enabled` | app 끔, 각 서비스 켬 | 먼저 있던 두 토큰 내역 조각(Evaluation·Studio)의 스위치. 이름을 바꾸지 않았다 |
| `aicc.identity.internal-api.enabled` | app 끔, identity-service 켬 | Identity 의 관리자 회원 조각은 다른 Identity 내부 API 와 같은 스위치·키(`aicc.identity.internal-api.key`)를 쓴다 |

같은 프로세스 구현과 원격 구현은 **같은 조회 클래스**(각 모듈의 `…Query`)를 쓴다. 내부 API 컨트롤러도 그 클래스를 부른다 — 숫자를
세는 SQL 은 한 곳에만 있다.

## 2. 토큰 내역 (`GET /api/users/me/wallet`)

### 2.1 조각과 주인

| 사유(`reason`) | 주인 | 조각 |
| --- | --- | --- |
| `SIGNUP` | Blockchain | `GET /internal/v1/requests/reward:accrued:<지갑>`(있던 것). 확정된 것만 |
| `VOTE_SESSION`·`GAME` | Evaluation | `GET /internal/v1/users/{id}/evaluation-wallet-entries` |
| `STUDIO_GENERATE` | Studio | `GET /internal/v1/users/{id}/studio-wallet-entries` |
| `PROMPT_BUY`·`PROMPT_SELL` | Artwork | `GET /internal/v1/users/{id}/artwork-wallet-entries` (새로) |
| `MENTORING_PAY`·`MENTORING_EARN` | app(멘토링) | 같은 프로세스 조회 |

투표·게임 거래 해시는 지금처럼 Blockchain Service 확인 해시 배치 조회(`reward:session|game:<claimId>`)로 채운다.

### 2.2 조각 계약 (세 서비스 공통)

```
GET /internal/v1/users/{userId}/<service>-wallet-entries?reason=<선택>&limit=<1~1000>
X-Internal-Api-Key: …

200 { "data": {
  "entries": [ { "id": "vote-12", "reason": "VOTE_SESSION", "amount": 8, "at": "…Z", "txHash": null, "requestId": "reward:session:7" } ],
  "earned": 120,   // 필터와 무관한 이 조각의 받은 합(양수 금액 합)
  "spent": 0,      // 필터와 무관한 이 조각의 쓴 합(음수 금액 합의 절댓값)
  "total": 15,     // 필터에 맞는 행 수
  "limit": 20
} }
```

- `entries` 는 필터에 맞는 행 가운데 **정렬 순서로 앞에서 `limit` 개**다. 정렬은 `at DESC, id DESC` 이고 id 는 바이트 순서
  (`COLLATE "C"`)로 비교한다 — app 이 Java 문자열 비교로 다시 정렬해도 같은 순서가 나와야 페이지 경계에서 줄이 겹치거나 빠지지 않는다.
- 자기 사유가 아닌 `reason` 은 400 `VALIDATION_FAILED`. app 은 필터가 걸리면 그 사유의 주인에게만 묻는다.
- 옛 `page`·`size` 인자는 없앤다(이 API 를 부르는 곳이 아직 없었다).

### 2.3 병합과 페이지

`page`·`size`(최대 50)를 받으면 app 은 `window = page × size` 로 각 조각에서 앞 `window` 개를 받아 합치고, 같은 정렬로 다시
세운 뒤 `[(page-1)×size, page×size)` 를 자른다. 전체 앞 `window` 개는 반드시 각 조각의 앞 `window` 개 안에 있으므로 빠짐없이
정확하다. `window` 는 1000 까지다 — 넘는 쪽은 400 `INVALID_REQUEST`(한 쪽 10줄이면 100쪽, 50줄이면 20쪽까지).

합계: `earned`·`spent` 는 조각 합의 합, `total` 은 조각 `total` 의 합이다. 누계(`balanceAfter`)는 지금처럼 필터 없는 첫 쪽에서만
계산하고, 아래처럼 조각이 빠졌을 때는 계산하지 않는다(0). 해시 조회만 실패했을 때(`CHAIN_HASH`)는 금액이 다 모였으므로 계산한다.

### 2.4 한 조각이 죽었을 때

- 필터가 걸린 사유의 주인이 응답하지 않으면 **503**(보여 줄 것이 없다).
- 필터가 없을 때 조각 하나가 응답하지 않으면 **200 으로 나머지를 보여 주고** `unavailable` 에 빠진 사유를 적는다
  (`["STUDIO_GENERATE"]`). 합계·행 수도 받은 조각만의 값이다 — 화면이 "일부 내역을 불러오지 못했다"를 띄울 수 있다.
- 조각 오류(연결 실패·시간 초과·5xx·키 어긋남·경로 없음)는 모두 "응답하지 않음"이다. 조각 호출은 짧은 시간 제한(연결 1초·읽기 3초)을 쓴다.
- 해시 배치 조회가 실패하면 해시만 비우고(`txHash: null`) `unavailable` 에 `CHAIN_HASH` 를 적는다.

## 3. 관리자 조회

### 3.1 회원 목록 (`GET /api/admin/users`, 대시보드의 제재 목록, 제재 응답)

바탕 목록은 **Identity** 가 준다(계정·제재 단계가 Identity 소유 — 결정 #35). 통계는 페이지에 오른 사람만 모아 한 번에 묻는다.

```
GET /internal/v1/admin/users?keyword=&status=NORMAL|REVIEW|REWARD_BLOCKED|SUSPENDED(생략하면 전부)&limit=1~100 (Identity)
GET /internal/v1/admin/users?sanctioned=true&limit=                                               (Identity, 최근 판정 순)
GET /internal/v1/admin/users/{userId}                                                               (Identity, 없으면 404 USER_NOT_FOUND)
  → { items: [ { userId, handle, nickname, joinedAt, status, note } ], total }
     status 는 화면 상태다: 계정 정지면 SUSPENDED, 아니면 제재 단계, 기록이 없으면 NORMAL

POST /internal/v1/admin/creator-stats   { userIds: [≤100] } → { items: [ { userId, works } ] }                    (Artwork)
POST /internal/v1/admin/voter-stats     { userIds: [≤100] } → { items: [ { userId, votes, goldTotal, goldPassed, avgResponseMs } ] } (Evaluation)
```

handle → userId 찾기는 app 의 사용자 읽기 모델(`user_profiles`)로 한다(app 소유).

- Identity 가 응답하지 않으면 **503**(바탕 목록이 없다).
- Artwork·Evaluation 이 응답하지 않으면 **200**, 그 칸은 0(작품·투표 수) 또는 null(통과율·쌍당 초)이고 목록 응답의
  `unavailable` 에 `ARTWORK`·`EVALUATION` 을 적는다. 한 명만 돌려주는 제재 응답에는 `unavailable` 칸이 없다.
- 골드 통과율의 근사(현재 레이팅으로 비교)는 옛 SQL 과 같다 — `votes`·`artwork_ratings` 모두 Evaluation 소유라 Evaluation 이 센다.

### 3.2 대시보드 (`GET /api/admin/dashboard`)

| 칸 | 주인 | 조각 |
| --- | --- | --- |
| 검수 대기·이의(`queue`), 오늘 업로드 | Artwork | `GET /internal/v1/admin/artwork-overview?since=<Instant>` → `{ uploads, reviewPending, reviewAppeal }` |
| 오늘 투표 세션 | Evaluation | `GET /internal/v1/admin/evaluation-overview?since=` → `{ sessions }` |
| 오늘 생성 | Studio | `GET /internal/v1/admin/studio-overview?since=` → `{ generates }` |
| 오늘 가입 | app | `user_profiles` (app 소유 읽기 모델) |
| 화풍 지표 | Artwork+Evaluation | 3.3 |
| 제재 목록 | Identity+… | 3.1 |

대시보드는 **503 을 내지 않는다.** 조각마다 따로 받고, 응답하지 않은 조각의 칸은 0(목록은 빈 배열)으로 두고 `unavailable` 에
서비스 이름(`IDENTITY`·`ARTWORK`·`EVALUATION`·`STUDIO`)을 적는다. 경로에 서비스 이름을 넣은 것은 app 단독 모드에서 여러 모듈의
조각 API 가 한 프로세스에 함께 열리기 때문이다(같은 경로면 기동이 실패한다).

### 3.3 화풍 지표 (`GET /api/admin/styles`, 켜고 끈 뒤의 한 줄)

```
GET /internal/v1/admin/artwork-style-stats[?styleId=]      (Artwork)
  → { items: [ { styleId, displayName, active, works, aiTotal, aiHit } ] }   (sortOrder 순)
GET /internal/v1/admin/evaluation-style-stats[?styleId=]   (Evaluation)
  → { items: [ { styleId, matches, avgRatingMilli } ] }
POST /internal/v1/admin/styles/{styleId}/active { active }  (Artwork, 화풍 켜고 끄기 — Artwork 소유 쓰기. 화풍이 아니면 404 RESOURCE_NOT_FOUND)
```

- 화풍 목록·작품 수·AI 정확도는 Artwork, 매치 수(`votes.style_tag_id`)와 평균 레이팅은 Evaluation 이 센다. 평균 레이팅은 Evaluation 의
  후보 작품 읽기 모델(`candidate_artworks.primary_style_id`, 순위가 쓰는 화풍)로 묶는다. 옛 SQL 은 "확정 화풍"(주 화풍 태그, 없으면
  선언 화풍)으로 묶었으므로, **주 화풍 태그가 아직 없는 작품은 평균에서 빠지는 차이가 있다.**
- Artwork 가 응답하지 않으면 **503**(바탕 목록이 없다). Evaluation 이 응답하지 않으면 매치·평균 레이팅을 0 으로 두고 `unavailable: ["EVALUATION"]`.

## 4. 공통

- 조각 호출은 DB 트랜잭션 밖에서 한다. 조립 서비스의 `@Transactional` 을 뗀다.
- 4xx 를 그대로 넘기는 것은 둘뿐이다 — 한 명 조회의 404 `USER_NOT_FOUND`(빈 값), 화풍 켜고 끄기의 404 `RESOURCE_NOT_FOUND`.
  상태 코드와 오류 본문의 코드가 둘 다 맞아야 한다. 나머지는 "응답하지 않음"(503).
- 조각 API 는 읽기 전용이다. 쓰기는 화풍 켜고 끄기 하나이고 "이 값으로 정한다"라 다시 보내도 결과가 같다.
- 남은 일: 조각 호출을 병렬로 보내기(지금은 차례로 부른다 — 조각 수가 적고 시간 제한이 짧다), 깊은 페이지(1000 줄 넘게)를 커서로 보기.

## 5. 내 프로필·공개 프로필 (`GET /api/users/me/profile`, `GET /api/users/{id}`)

```
GET /internal/v1/users/{id}/profile-card                         (Identity, 활동 중이 아니거나 없으면 404 USER_NOT_FOUND)
  → { handle, nickname, profileImage, publicProfile, mentor, joinedAt }
GET /internal/v1/users/{id}/evaluation-profile?best=0~24         (Evaluation)
  → { comparedPairs, totalMatches, standings: [ { styleId, scoreMilli, rank, total, works } ],
      best: [ { artworkId, ratingMilli } ], qualifiedByRecord }
GET /internal/v1/users/{id}/artwork-profile?recent=0~24&ids=…    (Artwork)
  → { works, recent: [Work], picked: [Work], styles: [ { styleId, displayName } ] }   Work = { artworkId, title, objectKey, styleId }
```

- **성적(`standings`)은 Evaluation 이 창작자 랭킹과 같은 읽기 모델·규칙으로 센다**(20경기 이상, 상위 3작 평균, 숨긴 작품 포함·
  내린 작품 제외, 작품의 상태·화풍은 `candidate_artworks`). 옛 SQL 은 Artwork 표를 읽어 랭킹 화면과 잠깐 어긋날 수 있었는데, 이제
  프로필 순위와 랭킹 화면이 같은 데이터를 본다.
- **대표작:** Evaluation 이 레이팅 순 번호를 두 배수로 주고(`best`), Artwork 가 그중 지금 공개(ACTIVE·숨김 아님·대표 화풍 있음)인
  것만 요청 순서대로 준다(`picked`) — 숨김·제목 변경은 Artwork 표 기준이라 곧바로 반영된다. 방금 숨김을 푼 작품은 읽기 모델이 따라올
  때까지(수 초) 후보에 없을 수 있다.
- 최근 작품·작품 수·화풍 이름은 Artwork, 멘토링 요청·답변 수와 멘토 단가는 app(멘토링 소유), 가입일은 Identity 다.
- **조각 하나라도 응답하지 않으면 503 이다.** 한 줄 요약이 성적·경기 수·작품 수를 한 문장에 쓰므로 일부만 보여 주면 틀린 문장이
  된다. 없는 사람·비공개는 404 다.
- 내 설정(`/api/users/me/settings`)의 멘토 자격(한 화풍에 20경기 이상 작품 3개)은 가벼운 판정 조각 `GET /internal/v1/users/{id}/mentor-qualification`(자기 작품만 보는 EXISTS)을 쓴다. **Evaluation 이 응답하지 않으면 자격 없음으로 본다** — 계정 칸까지 503 이 되지 않게. 그동안 수동 멘토가 아닌 사람에게는 멘토 칸이 잠깐 보이지 않는다.
- 공개 프로필은 카드를 받은 직후 비공개면 끊는다 — 다른 조각이 죽어 있어도 404 다.
- 호출은 셋(Identity → Evaluation → Artwork)이다 — 한 화면에 필요한 것을 `MyProfileQuery.load` 한 번으로 모은다.

## 6. 작품 성적 리포트 (`GET /api/users/me/works/{id}/report`)

```
POST /internal/v1/artworks/report-works:batch-get { artworkIds: [≤100] }        (Artwork)
  → { items: [ { artworkId, creatorId, status, hidden, objectKey, styleId, hashtags } ] }
GET  /internal/v1/evaluation/artworks/{id}/report                               (Evaluation)
  → { ratingMilli, wins, losses, matchCount, matches: [ { voteId, at, won, myRatingBefore, myRatingAfter, oppArtworkId, oppRatingBefore } ] }
```

- 리포트 대상 작품과 상대 작품들의 주인·상태·숨김·썸네일·대표 화풍·해시태그는 Artwork 가 같은 API 로 준다(상대가 많으면 100개씩 나눠 묻는다).
  내 작품이 아니거나 활동 중이 아니거나 대표 화풍이 없으면 404 다(남의 작품은 없는 것처럼 답한다).
- 레이팅과 경기 기록은 Evaluation 이 준다 — 그때의 레이팅(`rating_history`)이고 순서는 레이팅이 적용된 순서다.
- 상대 창작자의 handle·닉네임은 app 의 사용자 읽기 모델(`user_profiles`, app 소유)에서 붙인다. 상대 작품이나 창작자를 찾지 못한 경기는
  뺀다(옛 SQL 의 안쪽 조인과 같다).
- 조각 하나라도 응답하지 않으면 503 이다.
