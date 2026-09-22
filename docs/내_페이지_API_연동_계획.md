# 내 페이지 API 연동 계획

작성 2026-09-21 · 기준 `origin/dev` `5612eb8`
근거 [API_명세서.md](API_명세서.md) §7.3 · [API_연결_계획.md](API_연결_계획.md) §2.3

계정 메뉴 4개 중 **`내 작품`만 동작한다.** 나머지 셋이 전부 `/api/me/*` 이고 백엔드에 없다.
이 문서는 그중 무엇을 지금 닫고 무엇을 미루는지, 그리고 왜 그렇게 나누는지를 정한다.

---

## 1. 현재 막힌 것과 그 이유

| 화면 | 부르는 것 | 막는 것 |
| --- | --- | --- |
| **내 프로필** | `GET /api/me/profile` | 엔드포인트 없음. **데이터는 거의 다 있다** |
| 내 정보 | `GET /api/me/settings` | 엔드포인트 없음 + **설정 컬럼 9개가 없다** |
| 토큰 내역 | `GET /api/me/wallet` | 엔드포인트 없음 + **원장 테이블이 없다** |
| 프로필 사진 | `POST /api/me/profile-image` | 엔드포인트 없음 + **저장 위치·컬럼이 없다** |

셋은 성격이 다르다. 프로필은 **조립만 하면 되고**, 나머지 셋은 **스키마나 설계 결정이 먼저**다.

### 필드별 조달 가능 여부 (`MyProfileSchema`)

| 필드 | 어디서 | 지금 가능 |
| --- | --- | --- |
| `nickname` | `users.nickname` | ✅ |
| `handle` | — | ⚠️ 컬럼 없음. §3.2 참조 |
| `profileImage` | — | ⚠️ 컬럼 없음. `nullable` 이라 `null` 로 나간다 |
| `tokenBalance` | 온체인 `balanceOf` | ✅ `ChainRpcClient` |
| `activity.comparedPairs` | `votes.voter_id` 누적 | ✅ |
| `activity.works` | 내 `ACTIVE` 작품 수 | ✅ |
| `activity.mentorings` | — | ⚠️ 테이블 없음 → **0 고정** |
| `activity.joinedAt` | `users.created_at` | ✅ |
| `recentWorks[]` | `artworks` 최신순 | ✅ |
| `standings[]` | 스타일별 상위 3작 평균 | ✅ `JdbcCreatorRankingSource` 와 같은 규칙 |
| `topTier` | `standings` 중 최고 | ✅ `RatingTier.ofMilli` |

**컬럼이 없는 것은 `handle` 과 `profileImage` 둘뿐**이고, 둘 다 우회할 수 있다.

---

## 2. 이번에 하는 것 / 미루는 것

### 이번에 한다

**`GET /api/users/me/profile`** — 내 프로필 한 건.
전환 기간 동안 **`GET /api/me/profile` 도 같은 응답을 준다**(§3.1).

### 미룬다 — 이유를 남긴다

| 대상 | 왜 미루나 |
| --- | --- |
| `/me/settings` | `publicProfile` · `rankVisible` · `promptDefault` · `mentor{active,price,dailyLimit}` · `notify{4}` — **컬럼 9개**가 없다. 기본값·정책을 정해야 하고 마이그레이션이 따른다 |
| `/me/wallet` | `wallet-address-design.md` 가 「오프체인 잔액 표를 두지 않는다, 온체인 `balanceOf` 가 정본」으로 못박았는데 화면은 `balance`·`earned`·`spent`·`items[]` 를 기대한다. **설계 충돌이라 코드로 못 닫는다** |
| `/me/profile-image` | 프로필 이미지를 MinIO 어디에 둘지, 크기·형식 제한, `users.profile_image` 컬럼이 전부 미정 |

한 번에 넷을 열면 실패했을 때 어디가 원인인지 못 가린다. **프로필 하나를 끝까지 닫고 다음으로 간다.**

---

## 3. 정해야 했던 것과 그 결정

### 3.1 경로 — 정본은 `/api/users/me/**`, 전환 별칭을 둔다

`api-specification.md` §5 가 이미 확정했다.

> 내 정보 | Backend 설계 `/api/users/me` | Frontend 초안 `/api/me` | **권장 기준: 이미 구현된 `/api/users/me`**

그래서 **정본은 `/api/users/me/profile`** 이다. 그런데 프론트를 고치는 것은 프론트 팀 일이고,
그때까지 화면은 계속 막혀 있다. 그래서 **같은 핸들러를 `/api/me/profile` 에도 건다.**

별칭은 **`MyProfileAliasController` 라는 별도 파일**로 뺀다.

```
UserController            @RequestMapping("/api/users")  →  /api/users/me/profile   정본
MyProfileAliasController  @RequestMapping("/api/me")     →  /api/me/profile         임시
```

한 컨트롤러에 경로 두 개를 배열로 거는 방법은 쓸 수 없다. `UserController` 가 `/api/users` 에
묶여 있어 거기서는 `/api/me` 를 표현할 방법이 없다(`@GetMapping` 은 클래스 경로에 이어 붙는다).

파일을 나눈 덕에 **지울 때 파일 하나만 지우면 된다.** 다른 코드에 흔적이 남지 않는다.

- 별칭은 **임시**다. 지우는 조건을 그 파일의 클래스 주석에 적어 두었다
- 별칭이 없으면 이번 작업이 화면에 아무 변화를 못 만든다. 그건 작업을 안 한 것과 같다

### 3.2 `handle` — 컬럼을 만들지 않고 `u{userId}` 로 파생한다

명세에서 `handle` 이 나오는 곳은 `POST /api/auth/signup` 본문(`{handle, password, nickname}`) 하나뿐이다.
**자체 가입의 로그인 아이디**이고, 그 가입 흐름 자체가 「도입 여부 결정 필요」로 열려 있다.

그런데 화면은 `@{handle}` 표시와 `/u/:handle` 공개 프로필 주소에 쓴다. 성격이 다르다.

**결정: 마이그레이션 없이 `"u" + userId` 로 만든다.**

| 대안 | 왜 안 골랐나 |
| --- | --- |
| `users.handle` 컬럼 추가 | 유니크 제약·백필·사용자가 고르는 규칙까지 정해야 한다. 자체 가입 도입 여부가 먼저다 |
| `nickname` 재사용 | 한글·공백이 들어가 `/u/:handle` 주소가 지저분해진다. 닉네임을 바꾸면 링크가 깨진다 |
| **`u{userId}`** ✔ | URL 안전, 유일, 불변. **마이그레이션이 필요 없다** |

대가는 **사용자가 handle 을 고를 수 없다**는 것이다. 나중에 컬럼을 더하면 응답 모양을 그대로 두고
값만 바뀐다 — 프론트 계약이 안 깨진다.

### 3.3 `tokenBalance` — 체인이 흔들려도 프로필은 떠야 한다

`ChainTokenBalanceAdapter` 는 RPC 장애를 **503 으로 올린다.** 유료 게이트를 지키려면 맞는 판단이다.
하지만 프로필은 **표시용**이다. 체인이 흔들릴 때 화면 전체가 오류로 바뀌면 안 된다.

**결정: 잔액 조회 실패는 삼키고 `0` 으로 내보낸다.** 로그에는 남긴다.

> ⚠️ **`GET /api/users/me` 에는 얹지 않는다.** 그 경로는 모든 화면이 세션 판정에 쓴다.
> 거기에 체인을 물리면 RPC 장애 때 **전원이 로그아웃된다.**

### 3.4 `standings` — 자격이 있는 스타일만 넣는다

창작자 점수 규칙은 「그 스타일에서 20경기 이상인 작품 중 **상위 3작** Rating 평균, 3작 미만이면 목록에 없음」이다(RTG-05).
숨긴 작품과 내려간 작품도 점수에 넣는다(성적 세탁 방지, 체인 3-3).

자격이 없는 스타일은 `score`·`rank` 를 만들 수 없으므로 **배열에서 뺀다.** 하나도 없으면 빈 배열이다.
`delta` 는 Snapshot 기능 전까지 항상 `null` 이다 — `MyRanking` 도 같다.

---

## 4. 설계

```
StudioController 와 같은 자리가 아니다. 여러 모듈을 조립하므로 app 에 둔다
 (WalletLinkOrchestrationService 가 같은 이유로 app/identity/service 에 있다)

UserController
  └ GET /api/users/me/profile  ·  GET /api/me/profile      (USER)
      └ MyProfileService                 app/identity/service
          ├ CurrentUserQueryService      modules/identity  — 닉네임·상태
          ├ MyProfileQuery (port)        app/identity/service
          │   └ JdbcMyProfileQuery       app/identity/adapter
          │        · 가입일 · 누적 비교 쌍 · 작품 수 · 최근 작품 · 스타일별 성적
          └ ChainRpcClient               modules/blockchain — 잔액 (실패 시 0)
```

**JDBC 를 쓴다.** `users` · `votes` · `artworks` · `artwork_ratings` · `artwork_tags` 를 함께 읽어야 하고,
JPA 로 모으면 화면 한 번에 질의가 여러 번 나간다.

### 질의 넷

| # | 내용 | 비고 |
| --- | --- | --- |
| 1 | 가입일 · 누적 비교 쌍 · 내 `ACTIVE` 작품 수 | `users` + `votes` + `artworks` 집계 한 번 |
| 2 | 최근 작품 6점 | `ACTIVE` 이고 숨기지 않은 것만. 썸네일은 presign |
| 3 | 스타일별 성적 | `JdbcCreatorRankingSource` 와 **같은 규칙**. 스타일마다 rank·total 을 윈도우 함수로 함께 |
| 4 | 잔액 | 체인. 실패 시 0 |

### 예상되는 예외

| 상황 | 동작 |
| --- | --- |
| 작품이 하나도 없다 | `recentWorks: []`, `standings: []`, `topTier: null` |
| 자격 작품이 3작 미만 | 그 스타일은 `standings` 에서 빠진다 |
| 지갑 미연결 | `tokenBalance: 0` |
| 체인 RPC 장애 | `tokenBalance: 0` + 경고 로그. **화면은 뜬다** |
| 비로그인 | `/api/**` 규칙대로 401 |
| 탈퇴·정지 계정 | `CurrentUserQueryService` 가 403 |

---

## 5. 검증 계획

| # | 확인 | 통과 기준 |
| --- | --- | --- |
| 1 | `:app:compileJava` | 컴파일 |
| 2 | 새 통합 테스트 | 빈 프로필 · 성적 집계 · 자격 미달 스타일 제외 · 남의 것 안 섞임 · 401 · **두 경로가 같은 응답** |
| 3 | `:app:test` 전체 | 기존 300건이 그대로 통과 |
| 4 | `check-contracts.sh` ⑥ | `/api/me/profile` 을 「백엔드가 새로 만든 것」으로 탐지 |
| 5 | 기준 목록 갱신 | 23 → 22종 |
| 6 | 문서 | API_명세서 §3.2 · §7.4 · api-specification.md |

---

## 6. 프론트 팀에 전달할 것

이번 작업으로 **내 프로필 화면이 열린다.** 프론트는 고치지 않아도 된다.

다만 별칭은 임시이므로, 정리할 때 [queries.ts:18](../01_Frontend/src/features/account/api/queries.ts#L18) 한 줄을 옮겨야 한다.

```diff
- request('/me/profile', MyProfileSchema)
+ request('/users/me/profile', MyProfileSchema)
```

그 뒤에 백엔드에서 별칭을 지운다. **순서가 바뀌면 화면이 다시 막힌다.**

---

## 7. 검증 결과 (2026-09-21)

| # | 확인 | 결과 |
| --- | --- | --- |
| 1 | `:app:compileJava` | 통과 |
| 2 | `MyProfileApiTests` | **8건 통과** |
| 3 | `:app:test` 전체 | **308건 · 실패 0** |
| 4 | `check-contracts.sh` ⑥ | `/api/me/profile` 을 「새로 만든 것」으로 탐지 |
| 5 | 기준 목록 | **23 → 22종** |
| 6 | 문서 | API_명세서 §3.2 · §7.4 · api-specification.md |

### 7.1 작업 중 잡은 문제

**① 체인 빈이 조건부인 것을 놓쳤다 — 전체에서 9건이 죽었다**

단독 실행은 8건 다 통과했는데 전체에서 `PlayFinishApiTests` 9건이 컨텍스트 적재 실패로 죽었다.
그 클래스는 `@SpringBootTest(properties = "aicc.blockchain.enabled=false")` 로 돈다.

`BlockchainClientConfiguration` 이 `@ConditionalOnProperty(aicc.blockchain.enabled=true)` 라
**체인을 끄면 `BlockchainProperties` 조차 없다.** 필수 주입으로 받았더니 그 환경의 컨텍스트가
통째로 못 떴다. `ObjectProvider` 로 바꿔 없으면 잔액 0 으로 간다.

> 교훈: `modules/blockchain` 의 빈은 **항상 조건부로 다룬다.** 단독 테스트만으로는 안 드러난다.

**② SQL 컬럼명을 틀렸다**

`artwork_ratings.match_count` 로 썼는데 실제 컬럼은 `comparison_count` 다.
같이 고치면서 자격 기준 20을 숫자로 적지 않고 `RatingDisclosure.RANK_ELIGIBLE_FROM` 을
쓰게 했다 — 랭킹 화면과 한쪽만 바뀌면 순위가 소리 없이 갈린다.

**③ 테스트 픽스처가 제약 네 개를 어겼다**

`artwork_tags.source` NOT NULL · `votes.voted_at` NOT NULL ·
`ck_votes_selection`(SELECTED 면 `processing_sequence` 도 필요) · `play_sessions` FK 정리 누락.
전부 픽스처 문제였지만, 같은 실수를 제품 코드가 하면 투표 저장이 실패한다.

### 7.2 남은 한계

| 항목 | 현재 | 판단 |
| --- | --- | --- |
| `handle` | `u{userId}` | 사용자가 고를 수 없다. 컬럼이 생기면 값만 바뀐다 |
| `profileImage` | 항상 `null` | 컬럼·저장 위치 미정 |
| `activity.mentorings` | 항상 `0` | 테이블 없음 |
| `standings[].delta` | 항상 `null` | Snapshot 기능 전까지. `MyRanking` 도 같다 |
| `tokenBalance` | 실패 시 `0` | 표시용이라 화면을 막지 않는다 |
| 별칭 `/api/me/profile` | 임시 | 프론트가 옮기면 `MyProfileAliasController` 삭제 |

### 7.3 다음

`/me/settings`(컬럼 9개) · `/me/wallet`(원장 설계) · `/me/profile-image`(저장 위치)
— §2 그대로 남아 있다. 미구현 22종은 `check-contracts.sh` ⑥ 이 계속 센다.

---

## 8. 2차 — 내 정보 · 토큰 내역 (2026-09-21)

내 프로필이 열렸으므로 남은 둘을 닫는다. §2 에서 「미룬다」로 둔 것들이고, 그때 막던 것이
무엇이었는지와 이번에 어떻게 푸는지를 적는다.

### 8.1 내 정보 — 컬럼 9개를 만든다

`SettingsSchema` 가 요구하는 칸 중 `users` 에 있는 것은 `nickname` 과 `is_mentor` 뿐이다.
나머지는 **마이그레이션 `V16` 으로 추가한다.** 기본값은 「가입 직후 화면이 자연스러운 값」으로 정했다.

| 칸 | 컬럼 | 기본값 | 왜 그 값인가 |
| --- | --- | --- | --- |
| `publicProfile` | `public_profile` | `true` | 공개 프로필 링크를 걸 수 있어야 한다. 끄는 것은 선택이다 |
| `rankVisible` | `rank_visible` | `true` | **꺼도 레이팅은 쌓인다.** 이름만 순위표에서 빠진다(화면 주석) |
| `promptDefault` | `prompt_default` | `PRIVATE` | `artwork_generation_metadata.prompt_visibility` 와 **같은 기본값**이다. 다르면 업로드 화면과 설정 화면이 서로 다른 말을 한다 |
| `notify.*` 4개 | `notify_*` | `true` | 알림을 기본으로 끄면 멘토링 요청을 놓친다. 72시간 만료가 있다 |
| `mentor.price` | `mentor_price` | `null` | 멘토가 된 뒤 정한다 |
| `mentor.dailyLimit` | `mentor_daily_limit` | `null` | 〃 |
| `profileImage` | `profile_image` | `null` | 업로드 경로는 아직 없지만 **컬럼은 지금 만든다** — 없으면 `PATCH {profileImage: null}` 을 받을 자리가 없다 |

`promptDefault` 는 DB 에 `PUBLIC|FOR_SALE|PRIVATE` 로 두고 화면에는 소문자로 내보낸다.
화면 스키마가 `z.enum(['public','for_sale','private'])` 이고, DB 는 기존 테이블과 같은 표기를 쓴다.

`mentor` 는 `is_mentor` 가 거짓이면 **객체째 `null`** 이다 — 화면이 「없으면 이 칸이 아예 안 나온다」로 쓴다.

### 8.2 토큰 내역 — 새 표를 만들지 않고 **조립한다**

`wallet-address-design.md` 는 「오프체인 잔액 표를 두지 않는다, 온체인 `balanceOf` 가 정본」으로
못박았다. 그 결정을 지킨다 — **잔액은 계속 체인에서 읽는다.**

원장 표를 새로 만드는 대신 **이미 기록하고 있는 것에서 조립한다.** 금액이 전부 결정적이라 가능하다.

| 종류 | 출처 | 금액 | 부호 |
| --- | --- | --- | --- |
| `SIGNUP` | `blockchain_requests` `ACCRUED_REWARD` + `reference_id` = 내 지갑 | **40** (`AccruedRewardPayload.SIGNUP_REWARD_AMOUNT`) | + |
| `VOTE_SESSION` | `play_sessions.reward_claim_id` 가 있는 완료 세션 | `completed_pairs × 2` (`RewardOutcome.confirmed`) | + |
| `GAME` | `game_sessions.reward_claim_id` 가 있는 판 | `earned_tokens` **그대로** (난이도별 2·5·9 T 합산이 이미 들어 있다) | + |
| `STUDIO_GENERATE` | `studio_generate_jobs` `SUCCEEDED` | `hold_amount` | − |

`txHash` 는 `blockchain_transaction_attempts` 에서 가져온다. 없으면 `null` 이고, 화면은
그것을 「오프체인 적립」으로 읽는다.

> ⚠️ **`balanceAfter` 는 우리가 기록한 것의 누계다.** 사용자가 지갑에서 직접 전송하면
> 체인의 실제 잔액과 어긋난다. 그래서 **맨 위 `balance` 는 누계가 아니라 온체인 값**을 쓴다.
> 둘이 다를 수 있다는 것이 이 설계의 정직한 한계이고, 표를 새로 만들지 않기로 한 대가다.

`MENTORING_*` · `PROMPT_*` 는 그 기능 자체가 없어 **행이 생기지 않는다.**
`reason` 필터로 고르면 빈 목록이 온다 — 오류가 아니다.

> `GAME` 은 2026-09-22 에 더했다. 이 문서를 쓸 때는 게임 보상이 없어 제외돼 있었는데,
> `game_sessions`(V18)가 들어온 뒤에도 가지가 추가되지 않아 **게임만 내역에서 빠져 있었다.**

### 8.3 하지 않는 것

`POST /api/me/profile-image` 는 이번에도 안 한다. MinIO 어디에 둘지·크기·형식 제한이 미정이고,
그건 작품 업로드와 같은 3단계 흐름을 한 벌 더 만드는 일이다.
다만 `PATCH /me/settings` 가 `{profileImage: null}` 은 받는다 — 화면의 「사진 지우기」가 동작한다.

### 8.4 검증 계획

| # | 확인 | 통과 기준 |
| --- | --- | --- |
| 1 | `V16` 적용 | 기존 사용자에게 기본값이 채워지고 `NOT NULL` 이 선다 |
| 2 | 설정 테스트 | 기본값 · 부분 수정 · 멘토 아님이면 `mentor: null` · 잘못된 enum 거절 |
| 3 | 지갑 테스트 | 빈 원장 · 세 종류 합산 · 페이지 · `reason` 필터 · 남의 것 안 섞임 |
| 4 | `:app:test` 전체 | 기존 308건 그대로 통과 |
| 5 | `check-contracts.sh` ⑥ | 22 → **20종** |

### 8.5 검증 결과 (2026-09-21)

| # | 확인 | 결과 |
| --- | --- | --- |
| 1 | `V16` 적용 | 기존 사용자에게 기본값이 채워짐 |
| 2 | `MySettingsApiTests` | **9건 통과** |
| 3 | `MyWalletApiTests` | **8건 통과** |
| 4 | `:app:test` 전체 | **325건 · 실패 0** |
| 5 | `check-contracts.sh` ⑥ | 22 → **20종** |

**작업 중 잡은 문제**

**① 레코드 컴포넌트 이름이 `notify` 라 컴파일이 깨졌다**

`Object.notify()` 가 final 이라 레코드 접근자가 그것을 덮지 못한다. `notifications` 로 바꾸고
`@JsonProperty("notify")` 로 JSON 키만 계약대로 맞췄다.

**② Postgres 가 파라미터 타입을 못 정해 빈 원장에서 500 이 났다**

`:walletAddress IS NOT NULL` 처럼 <b>비교 양쪽이 다 파라미터</b>인 자리는 추론할 근거가 없어
`could not determine data type of parameter` 로 질의가 통째로 실패한다. `CAST(... AS varchar)` 를 붙였다.
**빈 계정이 제일 먼저 밟는 길이라 테스트가 없었으면 데모 첫 화면에서 터졌을 것이다.**

**③ 잔액 읽기가 두 곳에 생길 뻔했다**

프로필과 지갑이 같은 값을 보여야 하는데 각자 체인을 읽으면 한쪽만 고쳤을 때 숫자가 갈린다.
`TokenBalanceReader` 로 빼고 `MyProfileService` 도 그걸 쓰게 했다.

**남은 한계**

| 항목 | 현재 |
| --- | --- |
| `profileImage` | 컬럼은 생겼지만 업로드 경로가 없어 늘 `null` |
| `balanceAfter` | 필터·2쪽부터는 0. 전체·1쪽에서만 누계를 낸다 |
| `GAME`·`MENTORING_*`·`PROMPT_*` | 기능이 없어 행이 안 생긴다. 필터하면 빈 목록 |
| `mentor.price` | 멘토인데 단가 미정이면 0 (스키마가 null 을 못 받는다) |
