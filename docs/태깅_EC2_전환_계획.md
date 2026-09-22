# 이미지 태깅을 EC2 에서 돌리는 계획

작성 2026-09-21 · 기준 `origin/dev` `f4a176e`
관련 [API_명세서.md](API_명세서.md) §5 · §7.1-9 · [API_연결_계획.md](API_연결_계획.md)

업로드한 이미지의 화풍·주제를 CLIP 으로 분류하는 기능을 **EC2 의 `ml` 컨테이너에서** 돌린다.
GPU 서버를 거치지 않는다.

---

## 1. 왜 EC2 인가

| 근거 | 내용 |
| --- | --- |
| **코드가 이미 CPU 를 지원한다** | `clip.py:32` 가 `cuda if available else cpu`. `requirements-model.txt` 가 **CPU 빌드** torch 를 쓴다 |
| **배선이 이미 있다** | `RestAiAnalysisClient` → `POST {ML_BASE_URL}/analyze`. 큐로 옮기면 발행·결과 소비를 새로 만들어야 한다 |
| **비동기라 지연이 안 보인다** | `AiAnalysisWorker` 가 5초 폴링으로 하나씩 집는다. 사용자는 기다리지 않는다 |
| **GPU 는 한 줄로 선다** | GPU 한 장, 워커 `prefetch=1`. 생성 8.6초짜리 뒤에 태깅을 세울 이유가 없다 |
| **GPU 는 하루마다 죽는다** | JupyterHub idle-culler. 2026-09-19 에 24시간 동안 아무도 몰랐다 |
| 이미지 전달 | EC2 는 `minio:9000` 내부망 직결. GPU 는 터널이라 presigned 주소가 **그쪽에서 안 열린다** |

원래 설계도 이 방향이다. compose 주석이 이렇게 적고 있다.

> hybrid 는 ollama 에 VLM(6GB)이 떠 있어야 하는데 이 컨테이너에는 없다.
> **AI 서버에 VLM 을 올린 뒤 `ML_ENGINE=hybrid` 로 켠다 — 코드는 안 바뀐다.**

즉 **CLIP 축은 EC2, VLM 하위·유해는 GPU** 가 이미 잡혀 있던 그림이다.

---

## 2. 지금 무엇이 막고 있나 — 조사 결과

코드를 따라가며 찾은 것이다. **순서대로 고쳐야 한다** — 앞의 것을 안 고치면 뒤의 것이 드러나지 않는다.

| # | 막는 것 | 근거 | 심각도 |
| --- | --- | --- | --- |
| **1** | **`ml` 이미지가 아예 안 뜬다** | `app.py` 가 `coaching`·`generation` 을 import 하는데 `Dockerfile` 은 `config.py auth.py app.py tagging` 만 COPY 한다. `ModuleNotFoundError` 로 즉사 | **치명** |
| **2** | **모델 캐시 볼륨이 없다** | Dockerfile 이 `HF_HOME=/models` 를 두고 「볼륨에 캐시한다」고 적었는데 **compose 에 그 볼륨이 없다.** 재시작마다 1.7GB 를 다시 받는다 | **높음** |
| **2-1** | **기동 시 워밍업이 없다** | Dockerfile 주석은 「뜰 때 한 번 올려둔다」고 적었지만 **그런 코드가 없다.** `router.py` 가 첫 요청에 지연 적재한다. 20분을 띄워 둬도 `loaded:false`·메모리 42MB·캐시 0B 였다(2026-09-21 실측) | 높음 |
| **3** | 메모리 한도가 모자란다 | dev 1500M · prod 2G. ViT-L/14 는 가중치만 1.7GB | 높음 |
| **4** | 배포 대상이 아니다 | `lib.sh` 의 `CHECK_SERVICES="contracts ml verify"` — 테스트만 돌고 서버에 안 뜬다 | 필수 |
| **5** | 기능 스위치가 꺼져 있다 | `AI_ANALYSIS_ENABLED=false`. `AiAnalysisWorkerConfiguration` 이 조건부라 **워커 빈 자체가 안 생긴다** | 필수 |
| **6** | 목으로 돌고 있다 | `MODEL_BACKEND: ${ML_BACKEND:-mock}` | 필수 |

지금 서버에 **`QUEUED` 잡 3건**이 쌓여 있다(2026-09-21 확인). 5·6 을 켜면 이것들이 처리된다.

---

## 3. 모델을 바꿀 것인가 — **바꾸지 않는다**

처음에는 메모리 때문에 ViT-B/32 로 내리자고 봤다. **`clip.py` 의 실측을 보고 생각을 바꿨다.**

> 실측 (생성 표본 48장, ViT-L/14) — 화풍 **88%** · 주제 75%
> 더 크고 비싼 모델이 오히려 나빴다 — SigLIP so400m 77%, CLIP-L/336 83%.
> 올린 건 모델이 아니라 **분류 문장을 다듬은 것**이었다 (화풍 77 → 88).

이 88% 는 **ViT-L/14 에 맞춰 문장을 다듬어 얻은 값**이다. 모델을 B/32 로 내리면 그 튜닝이
그대로 통하리라는 근거가 없고, **우리에게는 B/32 측정값이 없다.**

정확도를 근거 없이 떨어뜨리는 대신 **메모리를 준다.** 대신 §4 에서 실제 사용량을 먼저 잰다 —
1.7GB 는 가중치 크기이지 RSS 가 아니다.

> `CLIP_MODEL` 은 환경변수로 이미 빠져 있다(`router.py:29`). 나중에 바꿔야 하면 **코드 수정 없이** 된다.

---

## 4. 작업 순서

앞 단계가 끝나야 다음 단계의 결과를 믿을 수 있다.

### 1단계 — 이미지를 뜨게 만든다 (§2-1)

`05_ML/Dockerfile` 이 `coaching`·`generation`·`storage.py` 를 COPY 하게 고친다.

**검증:** `docker build` 후 `MODEL_BACKEND=mock` 으로 띄워 `/health` 200.
여기서 안 되면 아래가 전부 무의미하다.

### 2단계 — 모델 캐시 볼륨과 워밍업 (§2-2, 2-1)

`modelcache` 볼륨을 만들어 `/models` 에 붙인다. Dockerfile 의 `HF_HOME` 의도를 완성한다.

**왜 먼저인가:** 없으면 3단계의 메모리 측정이 «다운로드 중» 상태를 같이 재게 되고,
컨테이너를 재시작할 때마다 1.7GB 를 다시 받아 Verify 가 타임아웃으로 실패한다.

**워밍업도 같이 넣는다.** 지금은 첫 `/analyze` 가 다운로드까지 떠안는다. 그 요청은
`AiAnalysisWorker` 가 2분 리스로 집은 잡이라, 다운로드가 리스를 넘기면 **잡이 다른 워커에게
다시 잡혀 같은 다운로드를 또 한다.** 기동 시 한 번 올려두면 이 경주가 사라진다.

### 3단계 — 실제 메모리를 잰다 (§2-3)

한도를 **먼저 넉넉히**(4G) 두고 `ML_BACKEND=clip` 으로 띄워 `docker stats` 로 RSS 를 본다.
잰 값 + 여유 512MB 를 한도로 확정한다. **추측한 숫자를 넣지 않는다.**

> 서버는 15GB 이고 dev·prod 두 스택이 있다. prod `ml` 은 당분간 `mock` 으로 두어
> 메모리를 한 벌만 쓴다 — 데모는 dev 에서 한다.

### 4단계 — 배포 대상에 넣는다 (§2-4)

`lib.sh` 에서 `ml` 을 `CHECK_SERVICES` → `APP_SERVICES` 로 옮긴다.
`health-check.sh` 는 포트를 안 여는 서비스를 「상태만 확인」으로 처리하므로 그대로 둔다.

### 5단계 — 스위치를 켠다 (§2-5,6)

서버 `.env` 에 `AI_ANALYSIS_ENABLED=true`, `ML_BACKEND=clip`.

### 6단계 — 검증 (§5)

---

## 5. 검증 계획

| # | 확인 | 통과 기준 |
| --- | --- | --- |
| 1 | 이미지 빌드·기동 | `mock` 으로 `/health` 200 |
| 2 | 모델 적재 | `clip` 으로 `/health` 의 `loaded: true` |
| 3 | **분류 정확도** | 알려진 그림 한 장을 `/analyze` 에 넣어 화풍 태그가 **사람이 보기에 맞는지** |
| 4 | 메모리 | `docker stats` 가 한도 안에서 안정 |
| 5 | **쌓인 잡 3건** | `ai_analysis_jobs` 가 `QUEUED` → `SUCCEEDED` 로 바뀐다 |
| 6 | 태그 반영 | `ai_analysis_job_tags` 에 행이 생기고 `GET /api/works/{id}/analysis` 가 태그를 준다 |
| 7 | 회귀 | `check-contracts.sh` · 백엔드 전체 테스트 |

**3번이 핵심이다.** 나머지는 「돌아간다」를 보는 것이고, 3번만이 「제대로 분류한다」를 본다.

---

## 6. 하지 않는 것

- **분석을 큐로 옮기지 않는다.** `API_명세서.md` §7.1-9 로 올려둔 항목인데, EC2 에서 돌리기로
  했으므로 그 불일치가 **사라진다.** 문서에서 닫는다
- **`CLIP_MODEL` 을 바꾸지 않는다** (§3)
- **유해 판정을 게이트로 쓰지 않는다.** 아직 미구현이라 `moderation.status` 가 늘 `failed`,
  `decision` 이 `review` 다. 그대로 쓰면 **모든 작품이 공개 보류**가 된다
- prod 는 `mock` 유지

---

## 7. 검증 결과 (2026-09-21)

로컬 도커에서 실제 이미지를 띄워 측정했다. **추측한 숫자는 하나도 없다.**

| # | 확인 | 결과 |
| --- | --- | --- |
| 1 | 이미지 빌드·기동 (`mock`) | ✅ 5초 만에 `/health` 200 |
| 2 | 모델 적재 (`clip`) | ✅ `loaded: true` |
| 3 | **분류 정확도** | ✅ 단색 배경 + 도형 이미지 → **`style-6` 미니멀·그래픽 (0.9992)** |
| 4 | 메모리 | ✅ **318~412MB** (1G 한도의 31~41%) |
| 5 | 추론 속도 | ✅ **0.8초/장** (CPU) |
| 6 | 캐시 볼륨 | ✅ 1.6GB 가 볼륨에 남고 재시작 시 재다운로드 없음 |
| 7 | 워밍업 | ✅ **요청 없이 10초 만에** 적재 완료 |
| 8 | 05_ML 회귀 | ✅ **102건 통과** |
| 9 | 계약 검사 | ✅ `check-contracts.sh` 전부 통과 |

3번이 핵심이었다. 분류 문장이 「solid colors, geometric shapes on a plain background」인데
그대로 생긴 이미지를 0.9992 로 골랐다 — **모델이 실제로 분류하고 있다.**

### 7.1 측정이 계획을 바꾼 지점

**① 메모리 걱정은 과했다**

「CLIP ViT-L/14 1.7GB」는 **디스크 크기**였다. 실제 RSS 는 **412MB** 다 —
safetensors 를 mmap 으로 읽어 가중치가 페이지 캐시에 남기 때문이다.

그래서 §3 의 「모델을 안 바꾼다」가 더 분명해졌다. 정확도 88% 를 지키면서
dev 한도를 1500M **에서 1G 로 오히려 내렸다.**

**② 기동 시 워밍업이 없었다**

Dockerfile 주석은 「뜰 때 한 번 올려둔다」고 적었지만 그런 코드가 없었다.
20분을 띄워 둬도 `loaded:false`·메모리 42MB·캐시 0B 였다.

지연 적재에는 이유가 있다(`tagger()` 주석 — 「뜰 때 올리면 모델이 없을 때 서버가 아예 못 뜬다」).
그 성질을 지키려고 **별도 스레드**에서 올린다. 실패하면 삼키고 원래대로 첫 요청이 올린다.

없으면 첫 `/analyze` 가 다운로드까지 떠안는데, 그 요청은 BE 가 **2분 리스**로 집은 잡이다.
다운로드가 리스를 넘기면 **잡이 다시 잡혀 같은 다운로드를 또 한다.** 실측 첫 적재가
152초였으니 실제로 일어난다.

**③ 캐시 볼륨이 선언만 있고 없었다**

`HF_HOME=/models` 는 있는데 compose 에 볼륨이 없었다. 붙이고 나니 재시작 적재가
**152초 → 10초**가 됐다.

### 7.2 바뀐 파일

| 파일 | 내용 |
| --- | --- |
| `05_ML/Dockerfile` | `coaching`·`generation`·`storage.py` COPY 추가 — **이게 없어 이미지가 안 떴다** |
| `05_ML/app.py` | 백그라운드 워밍업(`lifespan`) |
| `06_Infra/docker-compose.yml` | `modelcache` 볼륨, `MODEL_BACKEND` 기본값 `clip` |
| `06_Infra/docker-compose.dev.yml` | 메모리 1500M → **1G** (실측 근거) |
| `06_Infra/scripts/lib.sh` | `ml` 을 `CHECK_SERVICES` → `APP_SERVICES` |
| `06_Infra/.env.example` | `AI_ANALYSIS_ENABLED=true`, `ML_BACKEND` 안내를 실측으로 |

### 7.3 서버에서 남은 일

배포 전에 **서버 `.env` 를 고쳐야 한다.** `.env.example` 은 새로 세울 때의 본일 뿐이다.

```bash
cd /srv/a302/dev
grep -n 'AI_ANALYSIS_ENABLED\|ML_BACKEND' .env     # 현재 값 확인
# AI_ANALYSIS_ENABLED=true 로 바꾼다. ML_BACKEND 는 없으면 기본값 clip 이 쓰인다
```

그다음 배포하면 `ml` 이 처음으로 서버에 뜬다. **첫 기동은 1.6GB 다운로드로 몇 분 걸린다** —
health-check 는 `ml` 을 「포트 미노출 — 상태만 확인」으로 다루므로 컨테이너가 살아 있기만
하면 통과한다. 모델 적재는 그 뒤 백그라운드로 끝난다.

### 7.4 남은 한계

| 항목 | 현재 |
| --- | --- |
| 유해 판정 | `engine=clip` 에는 판정기가 없다. `moderation.status` 가 늘 `failed`·`review` 다. **게이트로 쓰면 모든 작품이 공개 보류가 된다** |
| 하위 태그 | `free_tags` 가 빈 배열이다. VLM 이 하는 일이라 `engine=hybrid` + GPU 가 필요하다 |
| 프론트 표시 | `GET /api/works/{id}/analysis` 는 있는데 **프론트가 안 부른다.** 태그가 화면에 안 나온다 |
| prod | `MODEL_BACKEND` 기본값이 `clip` 이라 prod 도 켜진다. 메모리를 한 벌만 쓰려면 prod `.env` 에 `ML_BACKEND=mock` 을 둔다 |
