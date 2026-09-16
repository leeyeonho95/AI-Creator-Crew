# Redis Play Session·Pair 저장소 구현 계획

> 상태: 3-1(추첨기), 3-2(Redis 저장소), 3-3(검증 페이지) 구현 완료. gallery 머지 후 커밋 5-1로 후보 조회를 실제 DB(`JdbcPairCandidateSource`)로 바꿨고 가짜 후보는 제거했다. 계획과 달라진 점은 11절에 있다.

[Evaluation 설계](README.md) 9절의 커밋 계획 3번이다. 투표 세션과 미발급·미소비 Pair를 Redis에 두는 저장소, 후보에서 Pair를 뽑는 추첨기, 그리고 둘을 눈으로 확인하는 local 전용 페이지를 만든다. Rating 계산기(커밋 2번)와 같은 방식으로 순수 로직 → 저장소 → 검증 도구 순서로 쌓고, 각 단계에 테스트를 둔다.

이 단계는 `artworks` 테이블 없이 진행한다. 실제 후보 조회는 포트 뒤에 두고, 검증 페이지는 가짜 후보를 쓴다. DB 트랜잭션(`pick`의 Vote 저장)은 커밋 5번이다.

## 1. 범위

### 1.1 만드는 것

| 기능목록 ID | 요구 | 이 단계의 구현 |
| --- | --- | --- |
| VOT-04, RTG-09 | 경기 수 반비례 가중 추첨 | `PairDrawer`의 `1 / (matchCount + 10)` 가중 |
| VOT-05, QLT-03 | 150 이내 우선, 400+ 쌍 10쌍당 1회 | 10쌍 블록당 7 / 2 / 1 격차 템플릿, 골드 스탠다드 위치 3~9 |
| VOT-06 | 좌우 무작위 | 발급 시 `a`, `b` 무작위 배치 |
| VOT-07 | 본인 작품 제외 | 후보 필터 |
| VOT-08 | 세션 내 중복 방지 | `shown` Set. 한 작품은 세션에 한 번만 |
| VOT-11 | 진행 복원 | `queue`의 미소비 Pair를 `next`가 그대로 반환 |
| VOT-02 | 추천·최신·상위 | `PlayMode` 필터 |

### 1.2 만들지 않는 것

- 실제 후보 쿼리(`JdbcPairCandidateSource`). 커밋 5번에서 `artworks`, `artwork_tags`, `artwork_ratings`를 join한다.
- `votes` 저장과 Rating 갱신. 커밋 5번.
- `/api/play/**` 업무 컨트롤러. 커밋 6번. 이 단계의 HTTP는 local 전용 검증 API만이다.
- 골드 스탠다드 실패 판정(QLT-05). 여기서는 Pair에 `gold` 플래그만 붙인다.
- Redis Sorted Set 랭킹 캐시, 일일 보상 카운터. 설계 결정대로 필요가 확인될 때 넣는다.

## 2. Redis 데이터 모델

키 접두어는 `aicc:play:`다. 현재 Redis에는 identity의 `aicc:auth:refresh:` 접두어만 있어 충돌하지 않는다. 값은 Lua가 읽어야 하므로 JSON이 아닌 Hash 필드와 평문 문자열을 쓴다. identity의 `RedisRefreshSessionStore`가 `userId:tokenId` 평문을 쓰는 것과 같은 원칙이다.

| 키 | 타입 | 내용 |
| --- | --- | --- |
| `aicc:play:session:{sid}` | Hash | 아래 필드 표 |
| `aicc:play:session:{sid}:queue` | List | 발급됐지만 미소비인 `pairId`. 발급 순서 |
| `aicc:play:session:{sid}:shown` | Set | 이 세션에 노출된 `artworkId` |
| `aicc:play:pair:{pairId}` | Hash | `sid`, `a`, `b`, `position`, `gold`(0/1), `band`, `issuedAt` |

세션 Hash 필드:

| 필드 | 값 | 비고 |
| --- | --- | --- |
| `userId` | long | 소유자 검증 |
| `styleTagId` | long | 후보 범위 |
| `mode` | `RECOMMENDED` / `RECENT` / `TOP` | |
| `targetPairs` | int 또는 빈 문자열 | 빈 문자열이 "계속" |
| `donePairs` | int | 소비된 Pair 수. `pick` 성공마다 +1 |
| `issuedPairs` | int | 발급 누계. 다음 Pair의 `position`이 된다 |
| `status` | `ACTIVE` / `COMPLETED` | |
| `startedAt` | epoch millis | |

TTL은 네 키를 항상 함께 갱신한다. 활동(`next`, `pick`)마다 세션 TTL(기본 6시간)로 연장하고, `finish` 후에는 10분으로 줄인다. 완료 세션을 바로 지우지 않는 이유는 `finish` 재요청과 결과 화면 재진입이 짧은 시간 안에 오기 때문이다.

식별자:

- `sessionId`: UUID v4. 응답의 `sessionId`이자 `play_sessions.session_key`.
- `pairId`: `SecureRandom` 32바이트를 base64url(패딩 없음, 43자)로 인코딩. 이것이 1회용 token이며, DB에는 SHA-256 hex만 `pair_token_hash`로 저장한다(커밋 5번). Redis에는 원문 `pairId`가 키에 그대로 들어가지만 TTL이 있고 소비 시 삭제되므로 유출 창이 짧다.

## 3. 연산과 원자성

`PlaySessionStore` 포트가 다음 연산을 제공한다. TTL 연장은 별도 연산 없이 `issue`·`consume` 스크립트가 함께 처리한다. 여러 키를 함께 바꾸는 연산은 Lua 스크립트 하나로 묶어 부분 실패를 없앤다. identity의 회전 스크립트와 같은 `DefaultRedisScript` 방식이다.

| 연산 | 구현 | 반환 |
| --- | --- | --- |
| `create(session)` | `HSET` + `EXPIRE` (MULTI) | 없음 |
| `find(sid)` | `HGETALL` | `Optional<PlaySessionState>` |
| `issue(sid, pairs)` | Lua `issue.lua`: 세션 존재·`ACTIVE` 확인, `targetPairs`가 있으면 `issuedPairs + n ≤ targetPairs` 확인, Pair Hash 생성, `RPUSH queue`, `SADD shown`, `HINCRBY issuedPairs`, 네 키 `EXPIRE` | 발급 수. 세션 없음 −2, 완료 −3, 목표 초과 −4 |
| `peek(sid, count)` | `LRANGE queue 0 count−1` 후 Pair Hash들을 pipeline으로 `HGETALL`. Hash가 사라진 `pairId`는 `LREM`으로 정리 | `List<IssuedPair>` |
| `consume(sid, pairId)` | Lua `consume.lua`: Pair 존재, `pair.sid == sid`, 세션 `ACTIVE` 확인 → `DEL pair`, `LREM queue`, `HINCRBY donePairs 1`, `EXPIRE` 연장 | 1 성공. 0 Pair 없음, −1 세션 불일치, −2 세션 없음, −3 완료 |
| `complete(sid)` | Lua `complete.lua`: `queue`의 모든 Pair Hash `DEL`, `queue` `DEL`, `status = COMPLETED`, 세션·`shown` TTL 10분 | 이전 상태(`ACTIVE`면 1, 이미 `COMPLETED`면 0, 없음 −2) |

`consume`이 정수 코드를 돌려주는 이유는 서비스가 코드별로 다른 오류(`PAIR_EXPIRED`, `INVALID_PAIR_SELECTION`, `VOTE_SESSION_EXPIRED`, `VOTE_SESSION_COMPLETED`)로 바꾸기 위해서다. 저장소는 예외를 던지지 않고 서비스가 해석한다.

동시 요청 처리:

- 같은 세션에 `next`가 동시에 두 번 오면(탭 두 개) `issue.lua`의 목표 수 확인이 초과 발급을 막는다. 계속 모드는 상한이 없으므로 `queue` 길이가 `maxPrefetch`(3)를 넘지 않게 스크립트 안에서 함께 확인한다.
- 같은 `pairId`로 `pick`이 동시에 두 번 오면 `consume.lua`가 한 번만 1을 돌려준다. DB 저장이 Redis 소비보다 먼저이므로(설계 3.3) 두 요청 모두 DB에 도달할 수 있지만 `pair_token_hash` unique가 하나만 통과시킨다. 이 단계에서는 Redis 쪽 "정확히 한 번"만 테스트한다.

## 4. Pair 추첨기

`PairDrawer`는 Redis를 모르는 순수 클래스다. 입력은 후보 목록, 세션 문맥, 뽑을 수, `Random`이고 출력은 `IssuedPair` 목록이다. `Random`을 주입받으므로 테스트는 시드를 고정한다.

### 4.1 입력

```java
record PairCandidate(long artworkId, long creatorId, long ratingMilli, long matchCount, Instant createdAt)
record DrawContext(long voterId, long styleTagId, PlayMode mode, Set<Long> shownArtworkIds,
                   int nextPosition, String sessionId)
```

`PairCandidateSource.candidates(styleTagId)`가 스타일의 `ACTIVE`·`hidden = false` 작품 전체를 돌려준다. 후보 수는 스타일당 수백 개 수준이라 메모리에서 처리한다. 만 단위가 되면 조회 시점에 샘플링하도록 포트 뒤에서 바꾼다.

### 4.2 절차 (Pair 하나당)

1. **필터.** `creatorId ≠ voterId`, `shownArtworkIds`에 없음, 모드 필터. `RECENT`는 `createdAt`이 30일 이내, `TOP`은 Rating 상위 30%(정렬 후 상위 `ceil(n × 0.3)`, 최소 8개). 남은 후보가 2개 미만이면 빈 결과다.
2. **격차 구간 결정.** `position`(0부터)을 10으로 나눈 블록과 블록 내 위치로 템플릿을 찾는다. 템플릿은 `[NEAR×7, MID×2, FAR×1]`을 셔플한 길이 10 배열이고, 셔플 시드는 `hash(sessionId, blockIndex)`다. 같은 세션의 같은 위치는 새로고침 후에도 같은 구간이 나오고, 세션마다 배열이 달라 위치가 학습되지 않는다. `FAR` 슬롯은 블록 내 3~9번째 중 하나로 고정해 골드 스탠다드 위치 규칙을 만족시킨다.
3. **첫 작품.** 가중 `1 / (matchCount + 10)`으로 하나 뽑는다. 가중 추첨은 누적합에 `Random.nextDouble()`을 곱하는 방식이다. 추첨은 봉인 검증 대상이 아니므로(기술 스펙 3-4) 부동소수점을 써도 된다.
4. **상대.** 첫 작품과의 점수차가 구간에 맞는 후보 중 같은 가중으로 뽑는다. `NEAR` 150 미만, `MID` 150 이상 400 미만, `FAR` 400 이상. 구간이 비면 인접 구간으로 넓히고, 그래도 없으면 전체에서 뽑는다.
5. **골드 스탠다드.** `FAR` 슬롯이면 양쪽 `matchCount ≥ 20`이고 격차 ≥ 400인 조합을 우선 찾는다. 만족하면 `gold = true`, 아니면 일반 `FAR`(또는 넓힌 구간)로 뽑고 `gold = false`.
6. **좌우.** `Random.nextBoolean()`으로 `a`, `b`를 정한다.
7. 뽑힌 두 작품을 `shownArtworkIds`에 더하고 다음 Pair로 넘어간다.

### 4.3 수치 (D15 임시값)

| 설정 키 (`aicc.evaluation.play.*`, 추첨 수치는 `draw.*` 하위) | 기본값 | 의미 |
| --- | --- | --- |
| `session-ttl` | `PT6H` | 활동 시 연장되는 세션 TTL |
| `completed-ttl` | `PT10M` | 완료 후 남기는 시간 |
| `max-prefetch` | `3` | `next` 요청당 최대 발급·큐 상한 |
| `draw.min-candidates` | `8` | 시작 가능 최소 후보 수 |
| `draw.weight-offset` | `10` | `1 / (matchCount + offset)` |
| `draw.recent-window` | `P30D` | `RECENT` 모드 범위 |
| `draw.top-fraction` | `0.3` | `TOP` 모드 상위 비율 |
| `draw.near-gap-points` | `150` | `NEAR` 상한 |
| `draw.far-gap-points` | `400` | `FAR` 하한 |
| `draw.gold-min-matches` | `20` | 골드 스탠다드 양측 최소 경기 |

`PlaySessionProperties` record가 바인딩하고 추첨 수치는 중첩된 `PairDrawPolicy`가 그대로 받는다. 기본값은 `app`의 `application.yml`에 있다. 확정되면 값만 바꾼다.

## 5. 모듈 구조

```text
modules/evaluation/src/main/java/com/ssafy/aicc/evaluation/
  pairing/
    PairCandidate.java          후보 record
    PairCandidateSource.java    포트. app이 구현
    PlayMode.java               RECOMMENDED, RECENT, TOP
    GapBand.java                NEAR, MID, FAR와 경계 판정
    DrawContext.java            추첨 문맥 record
    DrawnPair.java              추첨 결과 (a, b, gold, band, position)
    PairDrawer.java             순수 추첨기
    BlockTemplate.java          블록별 구간 템플릿 (세션·블록 시드)
  session/
    PlaySessionStore.java       포트
    PlaySessionState.java       세션 Hash의 record 표현
    IssuedPair.java             발급 Pair record (pairId, a, b, gold, band, position, issuedAt)
    PairIdGenerator.java        정적 메서드. SecureRandom base64url 43자
    RedisPlaySessionStore.java  구현. StringRedisTemplate + DefaultRedisScript
    PlaySessionProperties.java  TTL·prefetch 설정 + 중첩 PairDrawPolicy
  resources/redis/play/
    issue.lua, consume.lua, complete.lua

app/src/main/java/com/ssafy/aicc/evaluation/
  config/EvaluationConfiguration.java   PlaySessionProperties 바인딩, Random·PairDrawer 빈
  dev/LocalPlaySessionTestController.java   local 전용 검증 API (7절)
  adapter/JdbcPairCandidateSource.java      실제 후보 조회 (커밋 5-1에서 가짜 후보를 대체)
  adapter/JdbcArtworkSummaryLookup.java     공개 작품 요약·이미지 URL
app/src/main/resources/play-test/index.html
```

`Clock`은 identity가 등록한 `Clock` 빈(UTC)을 타입으로 주입받아 재사용한다. 두 번째 `Clock` 빈을 두면 `AuthCookieService` 등 기존 타입 주입이 깨지므로 evaluation 전용 Clock은 두지 않는다(구현 중 확인). 테스트는 고정 `Clock`을 직접 생성해 넘긴다.

## 6. 테스트 계획

### 6.1 단위 (modules/evaluation)

| 테스트 | 확인 |
| --- | --- |
| `PairDrawerTest` | 본인 작품 제외, `shown` 제외, 같은 작품이 한 세션에 두 번 나오지 않음, 후보 2개 미만이면 빈 결과 |
| | 시드 고정 시 결과 재현. 좌우 배치가 두 값 모두 나옴 |
| | 후보 1,000개·3,000쌍 추첨에서 `NEAR:MID:FAR` 비율이 7:2:1 ± 10%p |
| | `FAR` 슬롯이 블록 내 3~9번째에만 놓임 |
| | 골드 조건(양측 20회 이상, 400 이상) 만족 시 `gold = true`, 후보 부족 시 `false`로 일반 발급 |
| | 구간이 비면 인접 구간으로 넓힘 |
| | `RECENT`·`TOP` 필터 경계 |
| `BlockTemplateTest` | 같은 세션·블록은 같은 템플릿, 다른 세션은 다른 템플릿, 구성은 항상 7/2/1 |
| `GapBandTest` | 149/150/399/400 경계 |
| `PairIdGeneratorTest` | 길이 43, URL-safe 문자만, 반복 생성 시 중복 없음 |

### 6.2 통합 (app, Testcontainers Redis)

identity의 Redis 테스트가 `app`에 있는 것과 같은 이유로 여기 둔다. evaluation 모듈에는 Testcontainers 의존성이 없다.

| 테스트 | 확인 |
| --- | --- |
| `RedisPlaySessionStoreIntegrationTests` | `create` 후 `find`가 같은 상태, TTL이 설정값 근처 |
| | `issue` 후 `peek`가 같은 Pair를 같은 순서로 반환(새로고침 복원) |
| | `consume` 첫 호출 1, 두 번째 0, 다른 세션 ID로 −1, 없는 세션 −2 |
| | `complete` 후 `issue`·`consume`이 −3, `queue` 비고 Pair Hash 삭제, TTL 10분 |
| | 목표 10에서 발급 누계가 10을 넘지 않음(−4), 계속 모드는 큐 3개 상한 |
| | 스레드 2개가 같은 `pairId`를 동시에 `consume`하면 정확히 하나만 1 |
| `LocalPlaySessionTestIntegrationTests` | 검증 API가 시드한 실제 작품으로 start → next → consume → finish를 통과 |
| `LocalPlaySessionTestProfileTests` | prod 프로필에 검증 컨트롤러 빈이 없음 |

### 6.3 로컬 Redis 확인

컨테이너가 이미 떠 있으므로 키를 직접 볼 수 있다.

```powershell
docker exec aicc-local-redis-1 redis-cli -a aicc-local-password --no-auth-warning --scan --pattern "aicc:play:*"
docker exec aicc-local-redis-1 redis-cli -a aicc-local-password --no-auth-warning HGETALL "aicc:play:session:<sid>"
docker exec aicc-local-redis-1 redis-cli -a aicc-local-password --no-auth-warning TTL "aicc:play:session:<sid>"
```

## 7. local 전용 검증 페이지

`/dev/rating-test`와 같은 목적이다. 실제 `RedisPlaySessionStore`와 `PairDrawer`를 쓰고, 후보는 커밋 5-1부터 PostgreSQL의 공개 작품을 `JdbcPairCandidateSource`로 읽는다(처음 계획은 가짜 후보 40개였다). 요청자 ID는 임의 값이며 인증을 요구하지 않는다.

| Method | Path | 설명 |
| --- | --- | --- |
| GET | `/dev/play-test` | 페이지 |
| POST | `/dev/play/sessions` | `{userId, styleTagId, mode, targetPairs}` → 세션 생성 |
| GET | `/dev/play/sessions/{sid}` | 세션 상태와 큐, `shown` 크기, TTL |
| GET | `/dev/play/sessions/{sid}/next?count=3` | 미소비 Pair 재사용 + 부족분 발급. 응답에 `gold`, `band`, 양쪽 Rating을 그대로 노출(개발 도구이므로 블라인드 아님) |
| POST | `/dev/play/sessions/{sid}/consume` | `{pairId}` → `consume` 결과 코드와 갱신된 `donePairs` |
| POST | `/dev/play/sessions/{sid}/complete` | 완료 |
| GET | `/dev/play/sessions/{sid}/keys` | 네 키의 존재·TTL·크기 덤프 |

페이지 버튼: 세션 시작, 다음 3쌍, 같은 요청 다시(같은 Pair가 오는지 표시), 첫 Pair 소비, 같은 Pair 다시 소비(0이 오는지 표시), 완료, 키 덤프. 30쌍을 연속으로 발급해 구간 비율과 골드 위치를 표로 보여주는 "분포 확인" 버튼을 둔다.

## 8. 커밋 단위

인증·Rating과 같이 각 커밋이 독립적으로 컴파일·테스트된다.

| 순서 | 커밋 | 내용 | 테스트 |
| --- | --- | --- | --- |
| 3-1 | ✨ Pair 추첨기와 격차 템플릿 | `pairing/*`, `EvaluationProperties`, 설정 기본값 | 6.1 전부 |
| 3-2 | ✨ Redis Play Session 저장소 | `session/*`, Lua 3개, `EvaluationConfiguration` | `RedisPlaySessionStoreIntegrationTests` |
| 3-3 | ✨ Play Session 로컬 검증 페이지 | `dev/*`, `play-test/index.html`, Security 허용 목록, API 명세 2.1·2.8과 `api.md` 갱신 | 검증·프로필 테스트 |

3-1은 Redis 없이 끝나고, 3-2부터 Testcontainers Redis가 필요하다.

## 9. 실패 모드와 처리

| 상황 | 동작 |
| --- | --- |
| Redis 연결 불가 | `RedisConnectionFailureException`을 `EXTERNAL_SERVICE_UNAVAILABLE`(503)로 매핑한다. 매핑은 커밋 6번의 업무 컨트롤러에서 `GlobalExceptionHandler` 확장으로 처리하고, 이 단계에서는 예외를 그대로 둔다 |
| 세션 TTL 만료 | `find` 빈 결과 → 서비스가 `VOTE_SESSION_EXPIRED`. 이미 저장된 Vote는 영향 없음 |
| Pair Hash만 만료(비정상) | `peek`가 `queue`에서 제거. `consume`은 0 → 커밋 5번에서 DB 조회로 멱등 분기 |
| Redis 전체 유실 | 진행 중 세션만 사라진다. 사용자는 새 세션을 시작한다. 권위 있는 값은 Redis에 두지 않는다 |
| 후보 부족 | `PairDrawer`가 빈 결과 → `next`가 `{"pairs": []}` |

## 10. 결정과 가정

- 한 사용자가 세션을 여러 개 동시에 열 수 있다. 세션끼리 `shown`을 공유하지 않는다. 세션 간 재노출 제한(D06의 "재노출 기간")은 이 단계에 없다.
- 격차 템플릿을 세션·블록 시드로 결정론적으로 만든다. 저장하지 않아도 새로고침 후 같은 구간이 나온다.
- Redis 영속화(AOF)는 켜져 있지만 의존하지 않는다. 캐시로만 취급한다.
- `pairId`를 Redis 키에 원문으로 쓴다. 대안인 해시 키는 Lua에서 해시 계산이 필요해 복잡도가 오르고, TTL과 소비 삭제로 노출 창이 짧아 채택하지 않았다.
- D15 수치는 4.3의 기본값으로 진행한다. 확정되면 `application.yml`만 바꾼다.

## 11. 구현 결과와 계획 차이

구현은 이 문서대로 진행됐고 다음이 달라졌다.

| 항목 | 계획 | 실제 | 이유 |
| --- | --- | --- | --- |
| `Clock` 빈 | evaluation 전용 | identity의 `Clock` 빈 재사용 | 두 개를 두면 `AuthCookieService` 타입 주입이 깨진다 |
| `PlaySessionStore` 연산 | 7개 | `shownArtworkIds(sid)` 추가로 8개 | 추첨 문맥을 만들 때 노출 집합이 필요하다 |
| 발급 시각 | `Clock.instant()` | 밀리초로 절단 | Redis에 epoch millis로 저장하므로 `peek` 결과와 `equals`가 맞아야 한다 |
| 검증 API | 6개 | `candidates`, `distribution` 추가로 8개 | 후보를 눈으로 보고 분포를 집계하는 데 필요했다 |
| `complete.lua` | 큐의 Pair 키 삭제 | 접두어로 조합해 삭제 | 단일 노드 전제. 클러스터로 가면 Java 쪽으로 옮긴다 |
| 설정 record | `PlaySessionProperties`와 `PairDrawPolicy`에 같은 필드 7개 | `PairDrawPolicy`를 `draw.*`로 중첩 바인딩 | 중복 검토(2026-09-15)에서 제거. 필드·검증 중복 해소 |
| `touch(sid)` | 포트 연산 | 제거 | 사용처 없음. `issue`·`consume` Lua가 TTL을 연장한다 |
| `PairIdGenerator` | 주입 가능한 인스턴스 | 정적 메서드 | 주입하는 테스트가 없어 저장소 생성자도 하나로 줄였다 |
| `dbSessionId` 필드 | 세션 Hash에 미리 포함 | 제거. 커밋 5-2도 추가하지 않았다 | `session_key`로 조회하면 충분하고 Redis와 DB가 어긋날 여지가 없다 |
| `BlockTemplate` 시드 | SHA-256 | `hashCode() * 31 + blockIndex` | 보안 목적이 아닌 셔플 시드 |

검증 결과:

| 테스트 | 개수 | 결과 |
| --- | --- | --- |
| `PairDrawerTest`, `BlockTemplateTest`, `GapBandTest` | 30 | 통과. 3,000쌍 분포 NEAR 60~80%, MID 10~30%, FAR 5~15% |
| `PlaySessionStateTest` | 5 | 통과 |
| `RedisPlaySessionStoreIntegrationTests` (Testcontainers Redis) | 8 | 통과. 동시 소비는 정확히 하나만 성공 |
| `LocalPlaySessionTestIntegrationTests`, `LocalPlaySessionTestProfileTests` | 7 | 통과 |
| `EvaluationConfigurationTests` | 2 | 통과. D15 기본값 바인딩 |

로컬 확인은 `docker compose up -d` 후 `gradlew :app:bootRun`을 띄우고 `http://localhost:8080/dev/play-test`를 연다. 로컬 Docker Redis의 키는 6.3절 명령으로 본다.
