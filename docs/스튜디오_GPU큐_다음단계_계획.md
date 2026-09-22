# 스튜디오 ↔ GPU 서버 — 다음 단계 계획

작성 2026-09-22 · 근거는 **서버 실측**(`j15a302.p.ssafy.io`)과 코드다. 추정은 그렇다고 적었다.

정본은 두 개다. 어긋나면 이 문서가 틀린 것이다.

- 설계 `02_Backend/docs/features/studio-image-generation.md`
- 큐 계약 `05_ML/worker/README.md`

---

## 1. 먼저 — **큐 연동은 이미 끝났다**

「GPU 서버에 큐로 작업을 실어 보내고 받는 것」은 **만들 것이 아니라 이미 도는 것**이다.
서버에서 직접 확인했다.

### 1-1. 터널과 큐

```
$ docker exec a302-dev-rabbitmq-1 rabbitmqctl list_queues name messages consumers
gpu_queue          0    1        ← GPU 워커가 붙어 있다
gpu_result_queue   0    1        ← Spring 이 붙어 있다

$ rabbitmqctl list_connections user peer_host state
gpuworker   172.18.0.1   running      ← 터널을 타고 들어온다
a302        172.18.0.6   running      ← backend 컨테이너
```

권한도 README §8 그대로다.

```
gpuworker   configure ^gpu_   write ^(gpu_.*|amq[.]default)$   read ^gpu_
```

터널은 **전용 유닉스 계정 `tunnel`** 의 sshd 세션으로 유지된다(9월 20일부터 살아 있음).
GPU 서버가 EC2 로 역방향 터널을 열어 `127.0.0.1:5672` 에 닿고, 거기서
도커 브리지(`172.18.0.1 → 172.18.0.9:5672`)로 RabbitMQ 컨테이너에 들어간다.

```
GPU 서버(교육망)  --SSH 역터널-->  EC2 127.0.0.1:5672  -->  a302-dev-rabbitmq-1
```

> EC2 → GPU 방향은 막혀 있다. 그래서 **GPU 가 꺼내 가는** 방향으로 붙었다.
> 이 구조는 바꿀 것이 없다.

### 1-2. 실제로 그림이 나오고 있다

```
$ SELECT status, count(*) FROM studio_generate_jobs GROUP BY status;
 SUCCEEDED | 9        ← 실패 0

 id | status    | model_id         | 만듦        | 끝남        | 왕복
  9 | SUCCEEDED | sdxl-lightning-4 | 13:48:32   | 13:48:34   |  2초
  8 | SUCCEEDED | sdxl-base        | 13:36:17   | 13:36:26   |  9초
```

설계 문서 §6 의 실측(1024²/20step 8.6초)과 맞는다.

### 1-3. 만들 순서 §9 의 진행

| # | | 상태 |
|---|---|---|
| 1~2 | V10 · `GET /models` | ✅ |
| 3 | AMQP 발행·소비 배선 | ✅ |
| 4 | `POST /generate` (홀드 → 발행) | ✅ `202` × 9 |
| 5 | 결과 소비 → `artworks` → `SUCCEEDED` | ✅ |
| 6 | `GET /jobs/{id}` + 합성 진행률 | ✅ `200` × 34 |
| 7 | 리퍼 | ✅ `StudioJobReaper` |
| **8** | **`POST .../settle`** | ❌ **없다** |
| 9 | 생성 후 분석 | ✅ **이미 있다** (아래 정정) |

**남은 것은 8 하나다.**

> **정정 (2026-09-22).** 처음 이 문서를 쓸 때 9단계를 「없다」고 적었다. 만들 순서 표만
> 보고 코드를 확인하지 않은 탓이다. `StudioGeneratedArtworkAdapter:117` 이 작품을 만든
> 직후 `AiAnalysisJob.queue(...)` 를 넣고 있고, 서버에서 실제로 끝까지 돈다 —
> 생성 잡 9건 모두 작품이 `ACTIVE` 이고 분석도 `SUCCEEDED` 에 태그까지 붙어 있다.

---

## 2. 지금 무엇이 깨져 있나

nginx 접근 로그(2일치)가 그대로 보여준다.

```
 70  GET  /dev/api/studio/models          200
 34  GET  /dev/api/studio/jobs/{id}       200
  9  POST /dev/api/studio/generate        202
 11  POST /dev/api/studio/jobs/{id}/settle  404   ← 화면이 부르는데 서버에 없다
```

### 2-1. 정산이 없어 **토큰이 영원히 잡힌다**

`POST /generate` 가 홀드를 잡고, 그 홀드는 `settle` 이 와야 풀린다. 없으니
`HOLD_TTL = 30분` 이 지나 리퍼가 강제로 푸는 것이 유일한 길이다.

```java
// StudioGenerateTransaction
static final Duration HOLD_TTL = Duration.ofMinutes(30);
//   "이게 없으면 생성에 성공할 때마다 가용 잔액이 영구히 줄어 사용자가 곧 잠긴다"
```

즉 **지금은 토큰을 실제로 소비하지 않는다.** 30분 뒤 홀드만 풀리고 잔액은 그대로다.
생성이 공짜다.

### 2-2. 체인 쪽 선행 조건은 이미 갖춰졌다

8단계가 미뤄진 이유가 「체인 필요」였는데, 그 조건이 충족됐다.

```
BLOCKCHAIN_ENABLED=true
CONTRACT_TOKEN_ADDRESS=0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e
CHAIN_RPC_URL=https://rpc.ssafy-blockchain.com
CHAIN_CONFIRMATIONS=3 · CHAIN_RECEIPT_POLL_ENABLED=true
```

`CrewToken.spend(uint256 amount, bytes32 reason)` 가 배포돼 있고
`event Spent(address indexed from, uint256 amount, bytes32 indexed reason)` 를 낸다.
온체인 `balanceOf` 도 이미 읽고 있다(`MyWalletService`).

---

## 3. 8단계 — `POST /api/studio/jobs/{jobId}/settle`

### 3-1. 왜 서버가 스스로 못 하나

`CrewToken.spend()` 는 **사용자가 직접 서명한다**(규칙 2: 개인키는 서버에 없다).
그리고 `Spent` 이벤트에 요청 식별자가 없다 — `from`·`amount`·`reason` 뿐이다.
**체인만 봐서는 이 소각이 어느 생성 건인지 알 수 없다.** 그래서 화면이 `jobId` 와
`txHash` 를 함께 보고한다.

```
브라우저  MetaMask 로 CrewToken.spend(price, AI_STUDIO_GENERATE) 서명
   │
   ▼
POST /api/studio/jobs/{jobId}/settle   { "txHash": "0x…" }
   │
   ▼
Spring   영수증을 확인하고 홀드를 소비로 확정
```

### 3-2. 화면 계약 — 바꿀 수 없다

```ts
// 01_Frontend/src/shared/api/schema.ts
export const SettleAckSchema = z.object({
  status: z.enum(['CONFIRMED', 'PENDING']),
  balanceAfterSpend: z.number().nullable(),
})
```

**`PENDING` 이 있다는 것이 핵심이다.** 영수증을 기다리는 동안 즉시 `PENDING` 을 주고
화면은 낙관적으로 넘어간다. 3 컨펌(`CHAIN_CONFIRMATIONS=3`)을 요청 안에서 기다리면
사용자가 수십 초를 본다.

### 3-3. 검증할 것

영수증 하나를 믿고 홀드를 푸는 것이라 **네 가지를 다 봐야 한다.**

| | 왜 |
|---|---|
| 영수증이 성공인가 (`status=1`) | 되돌려진 트랜잭션으로 정산되면 안 된다 |
| `to` 가 `CONTRACT_TOKEN_ADDRESS` 인가 | 아무 컨트랙트나 부른 해시를 못 쓰게 |
| `Spent.from` 이 **이 사용자의 지갑**인가 | 남의 소각을 자기 정산에 쓰지 못하게 |
| `Spent.amount` ≥ `hold_amount` 인가 | 1T 태우고 3T 짜리를 정산하지 못하게 |

`reason` 도 `AI_STUDIO_GENERATE` 여야 한다 — 컨트랙트가 다른 값을 거부하지만
우리도 확인한다. 한쪽만 믿으면 컨트랙트가 바뀔 때 조용히 새는 자리가 된다.

### 3-4. 같은 txHash 재사용을 막는다

**이게 제일 중요하다.** 한 번 태운 3T 로 생성 열 건을 정산하면 안 된다.

→ `studio_generate_jobs` 에 `settle_tx_hash varchar(66)` 를 더하고
  **유니크 인덱스**를 건다. 두 번째 시도는 DB 가 막는다.

```sql
-- V__: 다음 번호로 새 파일
ALTER TABLE studio_generate_jobs ADD COLUMN settle_tx_hash varchar(66);
CREATE UNIQUE INDEX uk_studio_generate_jobs_settle_tx
    ON studio_generate_jobs (settle_tx_hash) WHERE settle_tx_hash IS NOT NULL;
```

### 3-5. 멱등

같은 `(jobId, txHash)` 가 두 번 오면 **처음과 같은 답**을 준다. 화면이 재시도해도
안전해야 하고, `PENDING` 을 받은 뒤 다시 물어볼 수도 있다.

### 3-6. 기존 배선을 쓴다

새로 만들지 않는다.

- 영수증 조회 — `ChainRpcClient.getTransactionReceipt` (이미 있다)
- 컨펌 대기 — `CHAIN_RECEIPT_POLL_ENABLED=true` 폴러가 이미 돈다.
  `blockchain_requests` 가 `tx_hash + log_index` 유니크로 **멱등**하다(규칙 3)
- 잔액 — `TokenBalancePort` (이미 있다)

---

## 4. 9단계 — **이미 되어 있다**

처음에 「없다」고 적었는데 틀렸다. 코드와 서버를 확인한 결과다.

```java
// StudioGeneratedArtworkAdapter:117 — 작품을 만든 직후
analysisJobs.save(AiAnalysisJob.queue(artwork.getId(), 1, UUID.randomUUID()));
```

서버에서 끝까지 돈다.

```
 생성잡 | artwork_id | 작품상태 | 분석잡    | tagging | elapsed_ms
      9 |        368 | ACTIVE   | SUCCEEDED | ok      |       2705
      8 |        367 | ACTIVE   | SUCCEEDED | ok      |       1151

 368  STYLE 일러스트 · SUBJECT 인물·프로필 · 제품·커머스 · MOOD 긴장·불안 · 몽환·신비
```

**큐를 타지 않는다.** README §3 이 `image.analyze` 를 큐 타입으로 정의했지만,
EC2 의 `ml` 컨테이너가 이미 CLIP 을 들고 있어(장당 1.1~1.5초) 터널로 보낼 이유가 없다.
업로드 경로와 **같은 잡 표를 쓴다** — 그래서 새로 만들 것이 없었다.

---

## 5. 같이 고쳐야 하는 것

### 5-1. ⚠️ prod 로 가면 생성이 멈춘다

```
docker-compose.dev.yml    GPU_JOB_QUEUE=gpu_queue        GPU_RESULT_QUEUE=gpu_result_queue
docker-compose.prod.yml   GPU_JOB_QUEUE=gpu_queue_prod   GPU_RESULT_QUEUE=gpu_result_queue_prod
```

그런데 **GPU 워커는 큐를 하나만 소비한다**(`config.JOB_QUEUE`).
지금 `gpu_queue` 를 보고 있으므로, prod 를 띄우면 **prod 요청은 아무도 안 집어간다.**

고르는 것은 셋이다. 결정이 필요하다.

| 안 | 내용 | 비용 |
|---|---|---|
| A | GPU 서버에 워커를 **두 벌** 띄운다 (`JOB_QUEUE` 만 다르게) | 프로세스 하나 추가. GPU 는 한 장이라 순번은 어차피 서로 기다린다 |
| B | prod 도 `gpu_queue` 를 쓴다 | 간단하지만 **dev 요청과 prod 결과가 섞인다** — compose 주석이 경계한 바로 그것 |
| C | prod 만 쓰고 dev 는 mock | 개발이 막힌다 |

**A 를 권한다.** 워커는 상태가 없고 `PREFETCH=1` 이라 두 벌이어도 GPU 를 동시에 물지 않는다.

### 5-2. 프론트의 `seed` 가 버려진다

```ts
export interface GenerateInput { …, seed?: number }   // FE 는 보낸다
```
```java
public record StudioGenerateRequest(modelId, prompt, negative, aspect, resolution)  // 칸이 없다
```

Spring 이 모르는 필드를 조용히 무시한다. `studio_generate_jobs.seed` 열도
`StudioGenerateService.RANDOM_SEED = -1` 도 이미 있어 **DTO 에 칸 하나만 더하면 된다.**
「같은 시드로 다시 뽑기」가 그때 산다.

### 5-3. `POST /generate` 가 400 을 14번 냈다

로그에 남지 않는다 — `@Valid` 가 서비스 앞에서 막은 것으로 **추정**한다.
`modelId`·`prompt`·`aspect` 가 `@NotBlank` 이고 `resolution` 이 `@Positive` 다.
화면이 빈 프롬프트로 눌렀을 가능성이 높다. **확인 전에는 고치지 않는다.**

---

## 6. 작업 순서

| # | | 큐 없이 검증되나 |
|---|---|---|
| 1 | `seed` DTO 칸 (5-2) — 가장 작고 독립적이다 | ✅ |
| 2 | 마이그레이션 `settle_tx_hash` + 유니크 인덱스 | ✅ |
| 3 | `POST /jobs/{id}/settle` — 검증 4종 · 멱등 · `PENDING` | ✅ 영수증을 목으로 |
| 4 | 생성 후 `ai_analysis_jobs` 넣기 (9단계) | ✅ 잡 행만 확인 |
| 5 | prod 큐 결정과 워커 배치 (5-1) | 서버 작업 |
| 6 | `POST /generate` 400 원인 확인 | 로그 보강이 먼저 |

1~4 는 **GPU 서버 없이** 전부 시험할 수 있다. 5 만 서버 작업이다.

---

## 7. 검증 절차

```
02_Backend  ./gradlew test                     새 시험 포함 전부
06_Infra    check-contracts.sh                 settle 이 미구현 목록에서 빠지는지
서버        POST /dev/api/studio/jobs/{id}/settle → 404 가 아닌지
서버        SELECT status, settle_tx_hash, settled_at FROM studio_generate_jobs
서버        같은 txHash 로 두 번 → 두 번째가 409
```

정산이 붙으면 **홀드가 30분을 기다리지 않고 바로 확정**되는지가 진짜 확인이다.

---

## 8. 손대지 않는 것

- **터널·큐·권한** — 돌고 있다. 바꿀 이유가 없다.
- **`image.analyze` 를 큐로 보내기** — EC2 의 ml 이 이미 한다(§4-1).
- **오프체인 토큰 원장** — 4~7 계획서가 「진실이 둘이 되면 맞추는 일이 새로 생긴다」로
  기각했다. 잔액은 온체인 `balanceOf` 가 정본이다.
