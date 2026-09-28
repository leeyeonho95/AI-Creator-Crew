# 스튜디오 API 연동 계획 — 토큰 잔액 · AI 가이드 프록시

작성 2026-09-21 · 기준 `dev` `03edbcd`
관련 [API_명세서.md](API_명세서.md) · [coaching-api.md](coaching-api.md) · [studio-generate-api.md](studio-generate-api.md)

스튜디오 화면에서 **두 군데가 끊겨 있다.** 코인(토큰 잔액)과 AI 가이드(질의응답)다.
둘 다 화면은 완성돼 있고 서버 쪽 경로만 없다. 이 문서는 무엇을 만들고
무엇을 만들지 않는지, 그리고 왜 그렇게 정했는지를 적는다.

> **작업 레인.** 같은 저장소에서 다른 세션이 `05_ML`·`06_Infra`(CLIP 메모리 측정·배포)를
> 잡고 있다. 이 작업은 **`01_Frontend` · `02_Backend` · `docs` 만** 건드린다.
> compose·스크립트·ML 코드는 **한 줄도 고치지 않는다** — §6 참조.

---

## 1. 조사 결과 — 무엇이 끊겨 있나

코드에서 직접 확인했다. 추측한 줄은 없다.

### 1.1 스튜디오가 부르는 API

| 경로 | BE | 비고 |
| --- | :---: | --- |
| `GET /api/studio/models` | ✅ | `StudioController` |
| `POST /api/studio/generate` | ✅ | 202 + `holdAmount`·`balanceAfterHold` |
| `GET /api/studio/jobs/{id}` | ✅ | 폴링 |
| `GET /api/studio/creations` | ✅ | 2026-09-21 구현 |
| `POST /api/studio/jobs/{id}/settle` | ❌ | 소각 서명 흐름 미정 — **이번 범위 밖** |
| `POST /api/studio/upload` · `/classify` · `/works/{id}/classification` · `/works/{id}/submit` | ❌ | 등록 흐름. **이번 범위 밖** |
| **토큰 잔액** | ❌ | **경로 자체가 없다** — §1.2 |
| **`/api/coach/*` 5종** | ❌ | **경로 자체가 없다** — §1.3 |

### 1.2 코인 — 서버가 잔액을 줄 경로가 없다

화면은 `me.tokenBalance` 를 본다.

```
pages/StudioCreatePage.tsx:112   const balance = me?.tokenBalance ?? 0
features/studio/ui/StudioGate.tsx:61   const balance = me?.tokenBalance
```

그런데 `GET /api/users/me` 의 응답(`CurrentUserResponse`)은
`id·nickname·role·status·walletAddress` **다섯뿐이다.** `tokenBalance` 를 보내지 않는다.

**결과가 조용하다.** `MeSchema` 가 `tokenBalance` 를 optional 로 받으므로 오류가 나지 않고,
`?? 0` 이 먹어서 **잔액이 항상 0 으로 보인다.** 그래서 만들기 버튼이
「토큰 N 개 부족」으로 잠긴 채 열리지 않는다. 화면도 로그도 아무 말을 하지 않는다.

읽을 수단은 이미 서버에 다 있다.

| 것 | 위치 | 실패했을 때 |
| --- | --- | --- |
| `ChainTokenBalanceAdapter` | 온체인 `balanceOf` → `TokenBalancePort` | **503.** 유료 게이트라 「모른다」로 뭉개지 않는다 |
| `TokenBalanceReader` | 같은 조회, 프로필·지갑 표시용 | **0.** 체인이 흔들려도 내 프로필은 떠야 한다 |
| `sumActiveHolds` | `StudioGenerateJobRepository` | 생성 중 잡아둔 금액 |

### 1.3 AI 가이드 — 프록시가 없고, 있어도 지금 구조로는 403 이다

프론트는 `/api/coach/*` 5개를 부를 준비가 끝나 있다(`features/coach/api/client.ts`).
[coaching-api.md](coaching-api.md) 가 그 계약을 이미 적어 뒀다. **백엔드에 그 경로가 없다.**

여기에 문서가 놓친 것이 하나 더 있다.

> **코치 클라이언트는 `shared/api/client.ts` 의 `request()` 를 쓰지 않는다.**
> 맨 `fetch` 라 **CSRF 헤더(`X-XSRF-TOKEN`)를 싣지 않는다.** 5개 중 4개가 POST 이고
> `SecurityConfig` 가 쿠키 기반 CSRF 를 켜 두었으므로, 프록시를 만들어도
> **그대로는 403 이다.** 401 재발급·오류 코드 변환도 못 탄다.

또 하나 — `/api/**` 는 `SecurityConfig` 에서 기본이 `authenticated()` 다.
따로 규칙을 더하지 않아도 **로그인한 사람만 부를 수 있다.** 명세가 요구한 그대로다.

---

## 2. 설계 결정

### D1. 잔액은 `/api/users/me` 에 얹지 않는다 — `GET /api/tokens/balance` 를 만든다

[API_연결_계획.md §2.3](API_연결_계획.md) 의 결정을 그대로 따른다.

> `/api/users/me` 는 모든 화면이 세션 판정에 쓰는 경로다. 여기에 체인을 물리면
> **RPC 가 흔들릴 때 전원이 로그아웃된다.** 잔액은 별도 경로로 빼야 한다.

새 경로를 지어내지도 않는다. **이미 명세에 있는 것을 구현한다.**

- `02_Backend/docs/api-specification.md §4.7` — `GET /api/tokens/balance` · USER · 「잔액, provider, 기준 시각」

이것으로 [API_명세서.md §6.2 6번](API_명세서.md)의 「잔액 조회 경로가 둘이다」도 닫힌다.
Chain 문서의 `/api/me/balance` 는 쓰지 않는다 — Backend 명세 쪽을 정본으로 택한다.

**응답**

```jsonc
{
  "balance":   12,        // 온체인 balanceOf. 모르면 null
  "held":      3,         // 생성 중 잡아둔 합계 (30분 TTL)
  "available": 9,         // balance - held. balance 가 null 이면 null
  "provider":  "chain",   // "chain" | "none"
  "asOf":      "2026-09-21T10:40:00Z"   // Instant 직렬화라 UTC 다
}
```

**`0` 과 `null` 을 구분한다.** 0 은 「없다」, null 은 「모른다」(지갑 미연결·주소 미설정)다.
화면이 갈라 그려야 한다 — 지갑을 안 연결한 사람에게 「0 T · 토큰 부족」이라고 하면
투표하러 보내게 되는데, 정작 필요한 것은 지갑 연결이다.

**RPC 장애는 503 으로 올린다.** `TokenBalanceReader`(0 으로 뭉갬)가 아니라
`TokenBalancePort` 를 쓴다는 뜻이다. 이 경로를 보는 화면이 **생성 버튼을 막는 근거**로
쓰기 때문이다. 표시와 게이트의 판정이 갈리면, 화면은 「0 T 부족」이라 하고 서버는
503 을 주는 상태가 된다. 프로필·지갑 화면은 지금처럼 `TokenBalanceReader` 를 계속 쓴다 —
그쪽은 표시 전용이라 판정이 달라도 된다.

### D2. 코치 프록시도 집 규약을 따른다 — `{data}` 봉투 + CSRF

[coaching-api.md](coaching-api.md) 는 「응답을 그대로 돌려준다 · 화면 코드는 한 줄도
안 바뀐다」고 적었다. **그 전제는 CSRF 를 계산에 넣지 않았다**(§1.3).

두 길 중 하나를 골라야 한다.

| 안 | 내용 | 문제 |
| --- | --- | --- |
| A | 프록시가 봉투 없이 ML 응답을 그대로 반환 + FE 가 CSRF 헤더를 직접 단다 | **우리 API 에 방언이 하나 생긴다.** 나머지 전부가 `{data}` 다 |
| **B (채택)** | 프록시도 `ApiResponse.of(...)` 로 감싸고 **FE 를 `request()` 위로 옮긴다** | `coach/api/client.ts` 한 파일을 고친다 |

B 를 고른 이유는 **CSRF 만이 아니다.** `request()` 는 401 한 번 재발급·오류 코드 변환·
`{data}` 벗기기를 한 곳에서 한다. 코치만 그 밖에 두면 같은 일을 또 짜야 한다.
바뀌는 것은 `client.ts` 하나이고 `mock.ts`·`schema.ts`·`useCoach.ts`·화면은 그대로다
(`api/index.ts` 가 모듈을 갈아끼우는 구조라 그렇다).

**응답 몸통은 가공하지 않는다.** ML 이 준 JSON 을 그대로 `data` 에 담는다.
키 이름을 하나라도 바꾸면 화면 타입이 깨진다 — 문서가 경고한 그대로다.

### D3. 타임아웃은 두 단이다

| 묶음 | LLM | 값 |
| --- | :---: | --- |
| `taxonomy` · `assemble` | 안 탄다 | **5초** |
| `parse` · `classify` · `subject-count` | **탄다** | **60초** (설정값) |

ML 쪽 `OLLAMA_TIMEOUT` 이 120초다. 그만큼 스레드를 잡고 있을 수 없어 60초에서 끊는다.
[coaching-api.md §4](coaching-api.md) 가 「실측 후 확정」으로 비워 둔 칸이고,
`aicc.coach.llm-read-timeout` 으로 뺐으니 재보고 값만 바꾸면 된다.

> **지금은 세 개가 실패한다.** `coach/parse|classify|subject-count` 는 Ollama 가 있어야 하는데
> `ml` 컨테이너에는 없다([NEXT-ACTIONS.md](../06_Infra/NEXT-ACTIONS.md) P1-3).
> **그래도 프록시를 지금 만든다** — 경로가 있어야 「Ollama 만 올리면 끝」이 되고,
> `taxonomy`·`assemble` 두 개는 LLM 을 안 타므로 **당장 동작한다.**
> 화면은 실패를 말풍선으로 처리하도록 이미 돼 있다.

### D4. `aicc.coach` 는 `aicc.ai.enabled` 에 묶지 않는다

태깅(`aicc.ai`)은 꺼져 있을 수 있고 코칭은 따로 켤 수 있어야 한다.
주소·키는 `ML_BASE_URL`·`ML_INTERNAL_KEY` 를 **기본값으로 공유**하되 설정 묶음은 분리한다.
compose 가 이미 그 둘을 backend 에 주입하므로 **인프라 변경이 필요 없다** — 레인 분리의 핵심이다.

---

## 3. 만들 것

### 3.1 Backend

| 파일 | 내용 |
| --- | --- |
| `modules/studio/.../application/TokenBalanceView.java` | 잔액·홀드·기준시각 |
| `modules/studio/.../application/TokenBalanceQueryService.java` | `TokenBalancePort` + `sumActiveHolds` |
| `app/.../token/dto/TokenBalanceResponse.java` | D1 의 응답 |
| `app/.../token/controller/TokenController.java` | `GET /api/tokens/balance` |
| `app/.../coach/config/CoachProperties.java` | `aicc.coach.*` |
| `app/.../coach/config/CoachClientConfiguration.java` | RestClient 2개(짧은 것·긴 것) |
| `app/.../coach/client/CoachProxyClient.java` | 통과 호출 + 오류 변환 |
| `app/.../coach/controller/CoachController.java` | `/api/coach/*` 5개 |
| `app/src/main/resources/application.yml` | `aicc.coach` 블록 |

### 3.2 Frontend

| 파일 | 내용 |
| --- | --- |
| `shared/api/schema.ts` | `TokenBalanceSchema` |
| `features/wallet/api/balance.ts` | `useTokenBalance()` · `balanceQueryKey` |
| `features/studio/ui/StudioGate.tsx` | 문에 실제 잔액 |
| `pages/StudioCreatePage.tsx` | 비용 패널·생성 게이트 |
| `features/studio/model/useGenerate.ts` | 홀드 뒤 잔액 캐시 갱신 |
| `features/coach/api/client.ts` | `request()` 기반으로 교체 |
| `mocks/handlers.ts` | `/tokens/balance` 목 |

### 3.3 문서

[API_명세서.md](API_명세서.md) 와 `02_Backend/docs/api-specification.md` 를 **함께** 고친다
(저장소 README 규칙). `06_Infra/api-contract-baseline.txt` 는 손대지 않는다 —
이번에 추가되는 경로는 전부 **BE 에 실재하게** 되므로 기준 목록에 들어갈 것이 없다.

---

## 4. 하지 않는 것

- **`/studio/jobs/{id}/settle`** — 소각 서명 흐름이 미정이다. 홀드가 30분 뒤 만료되는 것으로 버틴다
- **`/studio/upload` · `/classify` · `/works/{id}/submit`** — 등록 흐름 전체. 별건이다
- **헤더의 토큰 표시(`ServiceLayout`·`AccountMenu`)** — 모든 페이지에서 체인을 읽게 된다.
  스튜디오가 먼저다. 값이 맞는 것을 확인한 뒤 옮긴다
- **Ollama 기동 · `ml` 배포 · compose 수정** — 다른 세션의 레인이다
- **`me.tokenBalance` 를 서버가 채우는 일** — D1 에서 배제한 안이다

---

## 5. 검증 계획

| # | 무엇 | 어떻게 | 통과 기준 |
| --- | --- | --- | --- |
| 1 | 이름 계약 | `06_Infra/scripts/check-contracts.sh` | 6항목 통과. 새 경로가 ⑥에 안 걸린다 |
| 2 | 잔액 — 지갑 미연결 | BE 테스트 | `balance: null` · `provider: "none"` · 200 |
| 3 | 잔액 — 체인 조회 | BE 테스트 | `balance`·`held`·`available` 계산이 맞다 |
| 4 | 잔액 — RPC 장애 | BE 테스트 | 503. 0 으로 뭉개지 않는다 |
| 5 | 코치 통과 | BE 테스트 | ML 응답 JSON 이 `{data}` 안에 **그대로** 들어간다 |
| 6 | 코치 인증 | BE 테스트 | 비로그인 401 · CSRF 없는 POST 403 |
| 7 | 화면 | `npm test` | 스튜디오·코치 테스트가 통과한다 |
| 8 | 문서 | 사람이 다시 읽는다 | 명세 두 곳과 코드가 같은 말을 한다 |

---

## 6. 다른 세션과 겹치지 않게

| 폴더 | 이 작업 | 다른 세션 |
| --- | :---: | :---: |
| `01_Frontend` | ✏️ | — |
| `02_Backend` | ✏️ | — |
| `docs` | ✏️ | — |
| `05_ML` | **읽기만** | ✏️ |
| `06_Infra` | **읽기만** | ✏️ |

`06_Infra/api-contract-baseline.txt` 는 양쪽이 다 건드릴 수 있는 자리인데
**이번에는 고칠 이유가 없다**(§3.3). 만약 고쳐야 할 상황이 되면 그때 알린다.

---

## 7. 진행 결과 (2026-09-21 저녁)

계획대로 끝냈다. **계획과 달라진 것 하나**와 **남긴 것 셋**을 적는다.

### 7.1 계획에 없었는데 고친 것

`features/studio/ui/ModelSelect.tsx` — `balance` 를 `number | null` 로 넓혔다.
잔액을 모를 때 0 으로 넘기면 **모든 모델이 「N 개 모자랍니다」가 된다.** 지갑을
연결하지 않은 사람에게 틀린 말이고, 할 일도 잘못 알려준다. §D1 의 「0과 null 을
가른다」가 이 컴포넌트까지 내려온 것이라 같이 고쳤다.

### 7.2 검증 결과

| # | 무엇 | 결과 |
| --- | --- | --- |
| 1 | `check-contracts.sh` | ✅ 6항목 통과. 새 경로 6개가 ⑥에서 BE 와 짝이 맞는다 |
| 2~6 | 백엔드 테스트 | ✅ `TokenBalanceApiTests` 6건 · `CoachProxyApiTests` 8건. **전체 스위트도 통과** |
| 7 | 화면 | ✅ `npm test` 531건 · `tsc -b` · `oxlint` 통과 |
| 8 | 문서 | ✅ §7.3 |

### 7.3 고친 문서

| 문서 | 무엇을 |
| --- | --- |
| `docs/API_명세서.md` | §3.8 신설(잔액·코치). §7.2 6번 「잔액 경로가 둘이다」를 **닫음** |
| `02_Backend/docs/api-specification.md` | §4.7 을 구현됨으로. §4.7-1 코치 프록시 추가 |
| `docs/coaching-api.md` | §7 신설 — CSRF 때문에 봉투·`request()` 로 간 경위 |
| `docs/studio-generate-api.md` | 「생성 엔드포인트가 없다」가 낡았다. 셋 중 둘은 있다 |

### 7.4 남긴 것 — 다음 사람이 이어서 할 수 있게

1. **헤더의 토큰 표시가 아직 `me.tokenBalance` 를 본다**(`ServiceLayout`·`AccountMenu`).
   서버가 그 칸을 채우지 않으므로 배포 빌드에서는 **계속 「—」** 다. 목에서만 숫자가 보인다.
   모든 페이지에서 체인을 읽게 되는 값이라 일부러 미뤘다 — 스튜디오에서 값이 맞는 것을
   확인한 뒤 `useTokenBalance` 로 옮긴다
2. **멘토링 `AskForm` 도 같은 값을 본다.** `(me?.tokenBalance ?? 0) < price` 라 배포에서는
   늘 「부족」이다. 멘토링 API 자체가 미구현이라 지금은 드러나지 않는다
3. **`COACH_LLM_READ_TIMEOUT` 60초는 잠정값이다.** Ollama 가 올라오면 실측해서 조정한다
   (`coaching-api.md` §4 에 재는 명령이 있다)
