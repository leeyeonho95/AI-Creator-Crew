# 프론트–백엔드 연결 계획

작성 2026-09-21 · 기준 `origin/dev` `124d6af` · 근거 [API_명세서.md](API_명세서.md) §7.3

프론트가 부르는데 백엔드에 없는 **25종**(관리자 8종 제외)을 어떻게 닫을지 정한다.
목록의 정본은 `06_Infra/api-contract-baseline.txt` 이고 `check-contracts.sh` ⑥ 이 매 빌드마다 센다.

---

## 1. 조사 방법

추측하지 않았다. 세 가지를 코드에서 직접 뽑아 대조했다.

| 대상 | 방법 |
| --- | --- |
| 프론트가 부르는 경로 | `shared/api/client.ts` 의 `request()` 호출 전수. 목·테스트 파일 제외 |
| 백엔드가 가진 경로 | `@RestController` 의 `@RequestMapping` + 메서드 매핑 전수. `@Profile("local")` 제외 |
| 화면이 필요한 데이터 | `shared/api/schema.ts` 의 zod 스키마 ↔ 백엔드 응답 record ↔ 마이그레이션 컬럼 |

**경로 이름만 맞추면 되는 것은 하나도 없었다.** 전부 데이터가 있느냐 없느냐의 문제다.

---

## 2. 25종 분류

### 2.1 이미 다른 사람이 만들고 있다 — 손대지 않는다

| 경로 | 브랜치 | 상태 |
| --- | --- | --- |
| `GET /api/rankings/monthly/creators` | `feat/BE/Monthly_Creators` (chaminji05) | **완성. 머지만 하면 닫힌다** |

`MonthlyCreatorScorer` · `ArtworkCreatorLookup` · `MonthlyRankedCreatorResponse` 까지 들어가 있고
테스트도 있다. 같은 것을 또 만들면 `RankingController` 에서 충돌한다.

### 2.2 지금 만들 수 있다 — 새 테이블도 새 컬럼도 필요 없다

| 경로 | 필요한 것 | 어디에 있나 |
| --- | --- | --- |
| `GET /api/studio/creations` | 내 생성 목록 | `studio_generate_jobs` + `artworks.hidden` + `studio_models.display_name` |

**이번에 이것을 만든다.** 설계는 §3.

### 2.3 결정이 먼저다 — 코드보다 합의가 부족하다

| 경로 | 무엇이 막는가 |
| --- | --- |
| `/api/me/profile` · `/me/settings` · `/me/profile-image` | `users` 에 `handle`·`profile_image` 컬럼이 없다. 그리고 `handle` 은 명세상 **자체 가입의 로그인 아이디**(`POST /api/auth/signup` 본문)이고 그 가입 흐름 자체가 미확정이라 **채울 값이 없다** |
| `/api/users/{handle}` | 〃 |
| `/api/me/wallet` (토큰 내역) | 원장 테이블이 없다. `wallet-address-design.md` 는 「오프체인 잔액 표를 두지 않는다, 온체인 `balanceOf` 가 정본」으로 못박았는데 화면은 `balance`·`earned`·`spent`·`items[]` 를 기대한다. **정면 충돌이다** |
| `/api/studio/jobs/{id}/settle` | 소각 서명 흐름이 미정. 지금은 홀드가 30분 뒤 만료되는 것으로 버티고 있다 |
| `/api/auth/login` · `/signup` · `/auth/check-id` | ID/PW 인증 도입 여부 자체가 미확정. 배포 스택은 OAuth 만 쓴다 |

> **`/api/users/me` 에 `tokenBalance` 를 얹는 안은 쓰지 않는다.**
> `MeSchema` 가 이미 optional 로 받고 있어 손쉬워 보이지만, `ChainTokenBalanceAdapter` 는
> RPC 장애를 **503 으로 올린다**(「모른다」로 뭉개면 장애 동안 유료 게이트가 사라지므로 옳다).
> `/api/users/me` 는 모든 화면이 세션 판정에 쓰는 경로다. 여기에 체인을 물리면
> **RPC 가 흔들릴 때 전원이 로그아웃된다.** 잔액은 별도 경로로 빼야 한다.

### 2.4 도메인이 통째로 없다 — 별개 프로젝트다

| 영역 | 경로 수 | 없는 것 |
| --- | --- | --- |
| 멘토링 | 6 | `mentorings` 계열 테이블 전체 |
| 게임 | 3 | 게임 세션·퀴즈 테이블 전체 |
| 스튜디오 등록 흐름 | 5 | `/upload` · `/classify` · `/works/{id}/classification` · `/works/{id}/submit` |
| 작품 리포트 | 1 | `/users/me/works/{id}/report` — 레이팅 추이·접전 패배·약점 태그 신뢰구간까지 요구한다 |
| 검증 | 1 | `/verify/seasons` |

---

## 3. 이번 작업 — `GET /api/studio/creations`

### 3.1 왜 이것인가

- 프론트가 이미 부른다 (`features/studio/api/mutations.ts:23`)
- 필요한 데이터가 **전부 이미 있다.** 마이그레이션이 필요 없다
- 아무 브랜치도 건드리지 않고 있다
- 스튜디오 생성이 서버에서 동작하는데 **만든 것을 다시 볼 방법이 없다**

### 3.2 화면이 기대하는 모양

`StudioCreationListSchema = z.array(StudioCreationSchema)` — **봉투 안이 배열 하나**다.

| 필드 | 출처 |
| --- | --- |
| `workId` | `studio_generate_jobs.artwork_id` (문자열) |
| `mediumUrl` | `output_key` → `GeneratedImageUrlPort.mediumUrl` (기존 어댑터 그대로) |
| `width` · `height` | 잡의 실제 치수. 워커가 알려준 값 |
| `prompt` | `studio_generate_jobs.prompt` |
| `modelName` | `studio_models.display_name` |
| `createdAt` | `studio_generate_jobs.created_at` |
| `submitted` | **`artworks.hidden = false`** |

`submitted` 의 근거: `StudioGeneratedArtworkAdapter` 가 생성 직후 `artwork.hide(now)` 를 부른다.
주석이 이유를 적어 두었다 — 출품 전에 ACTIVE + hidden=false 로 넣으면
`GET /api/works/{id}/download` 가 permitAll 이라 순차 id 를 찍어 본 제3자가 원본을 가져간다.
따라서 **숨김이 풀린 것이 곧 출품된 것**이다.

### 3.3 설계

```
StudioController
  └ GET /api/studio/creations          (USER)
      └ StudioCreationQueryService     modules/studio/application
          └ StudioCreationQuery (port) modules/studio/application
              └ JdbcStudioCreationQuery  app/studio/adapter   ← artworks 를 읽어야 한다
```

**JDBC 어댑터를 쓴다.** `artworks.hidden` 이 studio 모듈 밖에 있어 JPA 로는 조인할 수 없다.
`JdbcMyArtworkQuery` 가 같은 이유로 같은 모양을 쓰고 있으니 그 관례를 따른다.

```sql
SELECT job.artwork_id, job.output_key, job.width, job.height,
       job.prompt, model.display_name, job.created_at, artwork.hidden
  FROM studio_generate_jobs job
  JOIN studio_models model   ON model.id = job.model_id
  JOIN artworks artwork      ON artwork.id = job.artwork_id
 WHERE job.user_id = :userId
   AND job.created_at >= :from        -- KST 자정. 서비스가 계산한다
   AND job.status  = 'SUCCEEDED'
   AND artwork.status = 'ACTIVE'
 ORDER BY job.created_at DESC
 LIMIT :limit
```

정한 것과 이유:

| 결정 | 왜 |
| --- | --- |
| `status = 'SUCCEEDED'` 만 | 실패·만료 잡에는 보여 줄 그림이 없다 |
| `artwork_id` 를 **INNER JOIN** | FK 가 `ON DELETE SET NULL` 이다. 작품이 지워진 잡은 `artwork_id` 가 null 이고, 그 행을 내보내면 `workId` 가 null 이 되어 **zod 파싱이 통째로 깨진다** (`workId: z.string()`) |
| `artwork.status = 'ACTIVE'` | 철회(`WITHDRAWN`)된 작품은 목록에서 뺀다 |
| **오늘(KST)만** | 화면 주석(`useCreations`)과 `api-specification.md` 둘 다 「오늘 만든 것」이다. 경계는 투표의 「오늘」과 같은 KST 자정을 쓴다 |
| `LIMIT 100` 고정 | 화면 스키마에 페이지네이션 칸이 없다(`z.array` 하나). 무한정 내보내면 presign 을 100건 넘게 만들게 된다 |
| URL 은 `mediumUrl` 하나만 | 원본 키를 목록에 실으면 열람권 없이 프롬프트·원본 경로가 샌다 |

### 3.4 예상되는 예외

| 상황 | 동작 |
| --- | --- |
| 생성한 적이 없다 | 빈 배열 `[]`. 404 가 아니다 — 화면이 「아직 없다」를 그린다 |
| 로그인 안 함 | `/api/**` 규칙대로 401 |
| 작품이 지워짐 | 위 INNER JOIN 이 걸러낸다 |
| presign 실패 | 목록 전체가 500 이 된다. **기존 폴링(`StudioJobQueryService.done`)과 같은 동작**이라 여기서 따로 감싸지 않는다 |

---

## 4. 이번에 하지 않는 것

- **프론트 파일은 건드리지 않는다.** `/me/*` 를 `/users/me/*` 로 옮기는 것은
  `api-specification.md` §5 가 「FE 수정」으로 확정한 사안이고 프론트 팀 소관이다
- §2.3 · §2.4 는 손대지 않는다. 추측으로 만들면 그 팀의 업무 규칙과 어긋난 코드가 나온다
- `monthly/creators` 는 이미 완성된 브랜치가 있으므로 머지만 기다린다

---

## 5. 조사 중 발견한 위험

### 5.1 ⚠️ 스테일 브랜치 두 개가 Flyway 중복을 되살린다

`feat/BE/my-artworks` 와 `feat/BE/ai-analysis-integration` 에는 **옛 번호가 그대로 남아 있다.**

```
V11__create_ai_analysis_jobs.sql     ← dev 에도 있다
V11__create_studio_models.sql        ← dev 에서는 V13 으로 밀었다
V12__align_pixel_art_style_code.sql  ← dev 에도 있다
V12__create_studio_generate_jobs.sql ← dev 에서는 V14 로 밀었다
```

이대로 머지하면 **V11·V12 가 각각 둘**이 되어 Flyway 가 기동을 거부한다.
EntityManagerFactory 가 만들어지기 전이라 **DB 를 쓰는 테스트가 전부 쓸려나간다** —
2026-09-21 에 284개 중 244개가 그렇게 죽었다.

**조치:** 두 브랜치 소유자가 `dev` 를 머지해 번호를 V13/V14 로 맞춘 뒤 MR 을 올린다.
`check-contracts.sh` ⑤ 가 빌드에서 잡지만, 그건 이미 머지한 뒤다. 미리 맞추는 편이 싸다.

### 5.2 `image.analyze` 가 갈 곳이 없다

Spring 은 분석을 `ml` 컨테이너로 HTTP 발송하는데 **배포 스택에 `ml` 이 뜨지 않는다**
(`lib.sh` 의 `CHECK_SERVICES`). `AI_ANALYSIS_ENABLED=false` 면 분석이 시작되지 않고,
`true` 면 붙을 곳이 없다. 실제 추론은 GPU 서버에 있고 그쪽은 **큐로만** 닿는다.
`image.generate` 는 이미 큐를 타므로, 분석도 같은 길로 옮기는 것이 자연스럽다.
API_명세서 §7.1 에 9번으로 올려 두었다.

---

## 6. 검증 계획

작업 뒤 아래를 순서대로 돌린다. 하나라도 어긋나면 되돌린다.

| # | 확인 | 통과 기준 |
| --- | --- | --- |
| 1 | `./gradlew :app:compileJava` | 컴파일 |
| 2 | 새 통합 테스트 | 빈 목록 · 출품 여부 · 남의 것이 안 섞임 · 작품 삭제 건 제외 |
| 3 | `./gradlew :app:test` | 기존 284건이 그대로 통과 + 새 테스트. 하나도 깨지지 않아야 한다 |
| 4 | `check-contracts.sh` | ⑥ 이 「백엔드가 새로 만든 것」으로 `/api/studio/creations` 를 알려줘야 한다 |
| 5 | 기준 목록에서 그 줄 삭제 후 재실행 | 25 → 24 종 |
| 6 | 문서 반영 | API_명세서 §3.5 의 `creations` 를 예정 → 구현으로 |

---

## 7. 검증 결과 (2026-09-21)

| # | 확인 | 결과 |
| --- | --- | --- |
| 1 | `:app:compileJava` | 통과 |
| 2 | `StudioCreationsApiTests` | **9건 통과** |
| 3 | `:app:test` 전체 | §7.2 참조 |
| 4 | `check-contracts.sh` ⑥ | `/api/studio/creations` 를 「백엔드가 새로 만든 것」으로 탐지 |
| 5 | 기준 목록 갱신 후 | **25 → 24종** |
| 6 | 문서 반영 | API_명세서 §3.5 · api-specification.md |

### 7.1 작업 중 잡은 문제 두 건

**① 계약을 잘못 읽었다 — 「오늘」을 빠뜨렸다**

처음에는 전체 목록(최근 100건)으로 만들었다. 검증 단계에서 `api-specification.md` 530행이
「오늘 생성·업로드한 작품 초안」이고 프론트 주석(`useCreations`)도 「오늘 만든 것」인 것을
발견해 **KST 자정 경계**로 고쳤다. 경계는 투표의 「오늘」(`PlayService.REWARD_ZONE`)과 같은
값을 쓴다 — 한 화면에서 기준일이 둘이면 설명할 방법이 없다.

UTC 로 재면 **한국 시각 오전 9시 이전에 만든 것이 전부 「어제」가 되어 오전에만 목록이 비는**
고장이 된다. `leavesOutWhatWasMadeYesterday` 가 이것을 막는다.

**② 테스트 픽스처가 제약을 어겼다**

`ck_artworks_hidden_at` 이 `hidden` 과 `hidden_at` 의 짝을 강제한다(숨겼으면 시각이 있어야
하고 안 숨겼으면 없어야 한다). 처음 픽스처는 `hidden` 만 넣어 INSERT 가 튕겼다. 제품 코드가
아니라 테스트의 문제였지만, 같은 실수를 애플리케이션이 하면 생성 결과 저장이 통째로 실패한다.

### 7.2 남아 있는 예외·한계

| 항목 | 현재 동작 | 판단 |
| --- | --- | --- |
| presign 100건 | `S3Presigner` 는 **로컬 서명**이라 네트워크 호출이 없다. 갤러리 목록과 같은 비용 | 문제없음 |
| 파일 업로드분 | `/api/studio/upload` 가 없어 **생성물만** 나온다. 명세의 「생성·업로드」 중 절반 | `upload` 구현 시 같은 질의에 합친다 |
| 커서 페이지네이션 없음 | 화면 스키마가 배열 하나라 실을 자리가 없다. 하루 100건을 넘기면 잘린다 | 하루 상한이 사실상 토큰이라 당장은 닿지 않는다 |
| 자정 직전 요청 | 응답을 받는 사이 날짜가 바뀌면 다음 새로고침에 목록이 빈다 | 「오늘」 계약의 성질이다. 투표 화면도 같다 |
| 치수가 없는 옛 잡 | `width`/`height` 를 0 으로 보낸다 | 화면은 비율 계산에만 쓴다. null 을 보내면 zod 가 거른다 |

### 7.3 작업하지 않은 24종

§2.3 · §2.4 그대로다. `feat/BE/Monthly_Creators` 가 머지되면 23종이 된다.
목록은 `check-contracts.sh` ⑥ 이 매 빌드마다 다시 센다.
