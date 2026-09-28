# 스튜디오 생성 — FE 가 기다리는 계약

작성 기준일: 2026-09-21 · **갱신 2026-09-21 저녁**

처음 쓸 때는 「`02_Backend` 에도 `05_ML` 에도 생성 엔드포인트가 없다」였다.
**지금은 셋 중 둘이 있다.**

| 경로 | BE |
| --- | :---: |
| `POST /api/studio/generate` | ✅ `StudioController` |
| `GET /api/studio/jobs/{id}` | ✅ |
| `POST /api/studio/jobs/{id}/settle` | ❌ 소각 서명 흐름 미정. 홀드가 30분 뒤 만료되는 것으로 버틴다 |

목록(`GET /api/studio/creations`)도 2026-09-21 에 들어왔다.

**잔액은 이 문서에 없다.** 화면이 보는 잔액은 `GET /api/tokens/balance` 에서 온다 —
`docs/API_명세서.md` §3.8 과 [스튜디오_API_연동_계획.md](스튜디오_API_연동_계획.md) 참조.
여기 나오는 `balanceAfterHold`·`balanceAfterSpend` 는 그 값을 **서버가 즉시 정정해 주는**
것이고, 화면은 그것으로 캐시를 고쳐 쓴다.

정본은 `01_Frontend/src/shared/api/schema.ts` 와 `src/mocks/handlers.ts` 다.

---

## 1. 세 개면 된다

```
POST /api/studio/generate        토큰 홀드 + 작업 시작   → 202 { jobId, ... }
GET  /api/studio/jobs/{id}       진행 상황 폴링          → running | done | failed
POST /api/studio/jobs/{id}/settle 소각 확정              → { status, balanceAfterSpend }
```

화면은 **2초 간격, 120초 상한**으로 폴링한다.

### 왜 비동기인가

장당 15~25초다(V100 · SDXL 30스텝 기준). 동기로 두면 게이트웨이 타임아웃에 걸리고,
사용자는 진행 상황을 못 본다.

---

## 2. `POST /api/studio/generate`

```jsonc
// 요청
{ "modelId": "sdxl-turbo",
  "prompt": "A photograph of a woman walking in a narrow alley.",
  "negative": "",
  "aspect": "1:1",            // 1:1 | 4:5 | 3:2 | 16:9 | 9:16
  "resolution": 1024,          // 1024 | 1536 | 2048
  "seed": 12345 }              // 선택 — 없으면 서버가 정한다

// 응답 202
{ "jobId": "j1727...", "holdAmount": 10, "balanceAfterHold": 1230 }
```

- **금액은 서버가 정한다.** 화면이 빼서 계산하지 않는다 — 다른 탭에서 동시에 쓰면 어긋난다
- 잔액이 모자라면 `409 INSUFFICIENT_TOKEN`, 본문에 `detail: { required, balance }`

---

## 3. `GET /api/studio/jobs/{id}`

세 모양 중 하나다. `status` 로 갈린다.

```jsonc
{ "status": "running", "progress": 42, "etaSec": 12 }

{ "status": "done", "workId": "1127", "mediumUrl": "https://.../x.webp",
  "width": 1024, "height": 1024,
  "seed": 12345 }                       // ★ 아래 참고

{ "status": "failed", "code": "MODEL_ERROR", "refunded": true }
```

`refunded` 가 중요하다 — 실패했을 때 사용자가 제일 먼저 묻는 게 「토큰은 돌려받나」다.

### ★ `seed` 를 반드시 실어 보낼 것

**모델은 시드 고정이 된다.** SDXL 에서 같은 시드로 두 번 뽑아 파일 해시가 같은 것까지
확인했다. 지금 못 하는 건 **파이프라인이 시드를 주고받지 않아서**다.

시드가 오면 두 가지가 열린다.

1. **AI 가이드가 한 장만 뽑아도 된다.** 지금은 「한 곳만 바꿨을 때」 나머지가 고정이
   안 돼서 여러 장을 뽑아 편차를 상쇄한다. 시드가 오면 토큰이 절반이 되고 비교가 정확해진다
2. **「토큰으로 상위 프롬프트 열람」이 성립한다.** 지금은 남의 프롬프트를 사도
   같은 그림이 안 나온다 — 기획의 핵심 루프다

ML 쪽은 새로 계산할 게 없다. `diffusers` 는 어차피 시드를 정해야 돈다.

```python
seed = body.seed if body.seed is not None else random.randrange(2**32)
g = torch.Generator("cuda").manual_seed(seed)
img = pipe(prompt, generator=g, ...).images[0]
return {..., "seed": seed}      # 이 한 줄
```

> ⚠️ 시드가 같아도 **`steps`·`cfg`·해상도·모델이 하나라도 다르면 다른 그림**이다.
> 재현을 약속하려면 그 값들도 결과에 같이 실어두는 쪽이 안전하다.

프론트는 이미 자리를 열어뒀다(`optional`). 안 보내도 안 깨지고, 보내면 바로 쓴다.
**단 zod 가 모르는 키를 버리므로** 필드 이름이 `seed` 여야 한다.

---

## 4. `POST /api/studio/jobs/{id}/settle`

```jsonc
{ "txHash": "0x..." }   →   { "status": "CONFIRMED", "balanceAfterSpend": 1230 }
```

`status` 는 `CONFIRMED` 또는 `PENDING`, `balanceAfterSpend` 는 `null` 일 수 있다.

**`jobId` 를 함께 보내는 이유** — `CrewToken` 의 `Spent` 이벤트에는 요청 식별자가 없다
(`from`·`amount`·`reason` 뿐). 체인만 봐서는 이 소각이 어느 생성 건인지 특정할 수 없다.

---

## 5. 화면이 타는 전체 순서

```
지갑 연결 → 싸피 체인 전환 → POST generate(홀드) → 폴링 → 소각 트랜잭션 → settle
```

그래서 생성 엔드포인트 **「만」으로는 안 된다.** 같이 살아 있어야 하는 것들이다.

| | 상태 |
|---|---|
| `VITE_CONTRACT_TOKEN_ADDRESS` | ✅ `06_Infra/docker-compose.yml:253` 에서 빌드 인자로 주입 |
| `VITE_CHAIN_ID` (31221) | ✅ 기본값 있음 |
| 배포 `.env` 의 `CONTRACT_TOKEN_ADDRESS` | **확인 필요** — 비어 있으면 결제 단계에서 멈춘다 |
| 생성 엔드포인트 3개 | ❌ 이 문서가 그것 |

---

## 6. 오류 경로를 미리 시험하려면

MSW 목이 붙어 있는 동안에도 **실패 경로**를 볼 수 있다. 목이 `409` 와
`status: failed` 를 내게 돼 있다. 실서버를 만들 때도 같은 모양을 지키면
화면 쪽 분기를 따로 손볼 일이 없다.

- 잔액 부족 → `409 INSUFFICIENT_TOKEN`
- 생성 실패 → `{ "status": "failed", "refunded": true }`
- 120초 초과 → 화면이 스스로 끊고 「시간이 너무 오래 걸립니다」

---

## 7. 지금 화면을 보려면 (개발용)

생성 서비스가 없는 동안 AI 가이드의 **만든 뒤 고쳐가기**를 걸어보려면
`01_Frontend/.env.local` 에 한 줄을 넣는다.

```
VITE_FAKE_GEN=1
```

지갑·토큰·폴링을 다 건너뛰고 번호가 찍힌 가짜 그림을 돌려준다.
`import.meta.env.DEV` 로 막혀 있어 **프로덕션 번들에는 안 들어간다.**
생성 서비스가 붙으면 이 우회는 지운다.
