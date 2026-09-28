# GPU 서버 ↔ EC2 연동 작업 컨텍스트

> 📋 **다음 작업 목록은 [`NEXT-ACTIONS.md`](./NEXT-ACTIONS.md) 에 있다.**
> 이 문서는 배경(인프라 제약 · 아키텍처 · 사고 기록), 저 문서는 할 일이다.

> 📘 **BE 연동 계약은 [`BE-QUEUE-CONTRACT.md`](./BE-QUEUE-CONTRACT.md) 에 있다.**

## 목표

EC2(퍼블릭)와 GPU 서버(인바운드 불가) 간 AI 작업 파이프라인 구축.
GPU 서버가 EC2의 MessageQueue를 pull 방식으로 소비하는 구조.

---

## 인프라 현황 (완료됨)

### 네트워크 제약

- **GPU 서버**: 주피터랩 환경, `jupyter03`, 공인 IP `175.209.203.185`
  - 인바운드 규칙 설정 **불가**
  - **sudo 권한 없음** (conda / pip --user 만 가능)
  - systemd 없음 (`Failed to connect to bus`)
  - ⚠️ **"장기 연속 가동 전제"는 틀렸다 (2026-09-19 실증).** 호스트는 29주째 무중단이지만,
    `jupyterhub_idle_culler` 가 24시간 유휴 시 `jupyter-j15a302.service` 를 정지시키고
    `KillMode=control-group` 이라 터널·워커·AI 서버가 **전부 같이 죽는다.**
    → 문서 하단 「운영 — 프로세스 생존」 참조
- **EC2**: 실제로는 **AWS Lightsail** 인스턴스, `3.36.85.211`, Ubuntu 24.04(noble)
  - 도메인: `j15a302.p.ssafy.io` (Let's Encrypt 인증서 보유)
  - Lightsail 방화벽 수정 권한 **없음** (인스턴스 역할에 `lightsail:*` 권한 없음)
  - ufw는 수정 가능

### 포트 조사 결과

| 포트 | GPU→EC2 도달 | 비고 |
|---|---|---|
| 22 | ✅ 성공 | SSH |
| 443 | ✅ 성공 | nginx 점유 중 |
| 5671 | ❌ timeout | Lightsail 방화벽 차단 추정 |
| 5672 | ❌ timeout | 동일 |

→ **SSH 터널(22번) 방식으로 확정**

### 구축된 SSH 터널

GPU 서버에서 EC2로 상시 터널 유지. `~/bin/tunnel-loop.sh`를 tmux 세션 `tunnel`에서 실행.

```bash
ssh -N \
  -o "ServerAliveInterval 30" \
  -o "ServerAliveCountMax 3" \
  -o "ExitOnForwardFailure yes" \
  -i "$HOME/.ssh/ec2_tunnel" \
  -L 5672:127.0.0.1:5672 \
  -L 9010:127.0.0.1:9010 \
  -L 8081:127.0.0.1:8081 \
  tunnel@3.36.85.211
```

- EC2에 `tunnel` 계정 생성 (shell=nologin)
- `authorized_keys`에 `restrict,port-forwarding,permitopen=...` 로 3개 포트만 허용
- autossh 없음 (conda-forge에 패키지 없음) → bash while 루프로 재연결 구현

**GPU 서버에서 접근 가능한 것 (전부 127.0.0.1 경유):**

| 로컬 포트 | 대상 | 확인 |
|---|---|---|
| 5672 | EC2 RabbitMQ | ✅ 인증 성공, `gpu_queue` 생성됨 |
| 9010 | EC2 MinIO (dev) | ✅ health 200 |
| 8081 | EC2 Spring backend | ✅ actuator/health 200 |

### EC2 서비스 구성 (Docker Compose)

```
a302-dev-backend-1     Spring Boot    127.0.0.1:8081->8080
a302-dev-frontend-1    nginx          127.0.0.1:3010->80
a302-dev-test-1        nginx          127.0.0.1:3020->80
a302-dev-postgres-1    postgres:17    127.0.0.1:5432
a302-dev-redis-1       redis:8        (내부)
a302-dev-minio-1       MinIO          127.0.0.1:9010->9000
a302-dev-chain-listener-1
a302-prod-*            (prod 세트 별도)
a302-jenkins           127.0.0.1:9090->8080
```

- RabbitMQ 3.12.1은 **호스트에 직접 설치** (Docker 아님), `127.0.0.1:5672` 바인딩
- MinIO 버킷: `aicc-artworks-dev`
- MinIO 콘솔 포트는 매핑 안 됨 (API 9000만 노출) → 워커 전용 계정 생성 불가, 현재 root 자격증명 사용
- `mc` CLI는 MinIO가 아카이브되어 다운로드 불가 (410 Gone) → boto3로 대체

---

## 아키텍처 (확정)

```
[EC2]                                      [GPU 서버]
Spring (메인 백엔드)
  │ HTTP
  ▼
FastAPI (AI 게이트웨이)                      worker.py (MQ 소비자)
  ├─ MinIO 이미지 저장                          │
  ├─ gpu_queue 발행 ────(SSH 터널)───────────→  ├─ MinIO GET
  │                                             ├─ 로컬 FastAPI-AI 호출
  └← gpu_result_queue 수신 ←───────────────────┤   (모델 추론)
  ├─ Redis에 결과 저장                          └─ 결과 반환
  └─ Spring에 응답 (job_id 폴링)
```

- **안정성 우선**: MQ가 버퍼 역할 (터널 끊겨도 작업 보존, 동시요청 시 순차 처리로 OOM 방지)
- 결과 반환: 결과 큐 + Redis 저장 → job_id 조회 방식

---

## GPU 하드웨어

Tesla **V100S**-PCIE-32GB × 10장 (공용 서버, GPU 1·2는 타 팀 사용 중)
CUDA 12.8 / Driver 570.211.01

### ⚠️ V100 제약 (Volta, compute capability 7.0)

- **bfloat16 미지원** → 반드시 `torch.float16` 사용
- FlashAttention-2 불가 → `attn_implementation="sdpa"` 또는 `"eager"`
- bitsandbytes 4bit(NF4) 불안정, 8bit는 대체로 동작
- **SD 3.5 / Flux는 bf16 전제 아키텍처라 사실상 사용 불가**

---

## 사용 모델

### 이미지 생성 (SDXL 계열)

| # | 모델 | repo | 디스크 | VRAM |
|---|---|---|---|---|
| 1 | SDXL 1.0 base | `stabilityai/stable-diffusion-xl-base-1.0` | ~7GB | ~8GB |
| 2 | SDXL Lightning (LoRA) | `ByteDance/SDXL-Lightning` | ~1.7GB | base와 동일 |
| 3 | Juggernaut XL | `RunDiffusion/Juggernaut-XL-v9` | ~7GB | ~8GB |
| 4 | DreamShaper XL | `Lykon/dreamshaper-xl-1-0` | ~7GB | ~8GB |
| 5 | SD 3.5 Medium | `stabilityai/stable-diffusion-3.5-medium` | ~15GB | ~10-12GB |

※ 5번은 V100에서 비권장

**필수 설정 (Lightning 사용 시):**
```python
vae = AutoencoderKL.from_pretrained("madebyollin/sdxl-vae-fp16-fix", torch_dtype=torch.float16)
pipe.scheduler = EulerDiscreteScheduler.from_config(pipe.scheduler.config, timestep_spacing="trailing")
# 추론 시 guidance_scale=0, num_inference_steps=4
```

### 텍스트/비전 모델 (GGUF Q4_K_M — Ollama 추정)

| 모델 | 크기 | 장당 시간 | 용도 |
|---|---|---|---|
| `qwen2.5:7b` | 4.68GB | 1~3초 | 코칭 판정·되묻기·태그 한국어 번역 |
| `qwen2.5vl:7b` | 5.97GB | 3+4초 | 자유 태그(영어)·유해 판정 |
| `clip-vit-large-patch14` | 1.6GB | 0.14초 | 화풍·주제·분위기 3축 분류 |

기존에 쓰던 `gpt-image-1-mini`(외부 API, 11~35초)는 로컬 SDXL로 대체 예정

---

## 메시지 포맷 (제안 — 미확정)

Celery 프로토콜 대신 **커스텀 JSON** 채택 (Spring에서 Celery 헤더를 수작업으로 맞추는 부담 회피).

**요청** → `gpu_queue`
```json
{
  "job_id": "uuid",
  "type": "vlm_tag | llm_coach | clip_classify | text_to_image",
  "payload": {
    "input_key": "ai/input/uuid.png",
    "prompt": "...",
    "output_key": "ai/output/uuid.png",
    "options": {}
  }
}
```

**응답** → `gpu_result_queue`
```json
{
  "job_id": "uuid",
  "type": "vlm_tag",
  "status": "success | error",
  "result": {},
  "error_code": "...",
  "message": "...",
  "elapsed_ms": 7100
}
```

이미지 실물은 MQ에 담지 않고 MinIO 경유 (브로커 메모리 보호).

---

## 팀원 AI 코드 구조 (조사 완료)

> 🔄 **2026-09-20 기준 이 섹션은 옛 조사 결과다.** 아래 "라우트가 /health 하나뿐" "워커가 모듈을
> 직접 import 하는 구조가 적절" 는 **더 이상 사실이 아니다.** 현재 `05_ML` 은 라우터가 모두 붙은
> 완성된 FastAPI 서버이고(`tagging` · `coaching` · `generation`), 워커는 **HTTP 로 호출**한다
> (`worker/routes.py` 의 `ROUTES` 화이트리스트 → `call_local()` → `127.0.0.1:8000`).
> 직접 import 대신 HTTP 를 택한 덕에 AI 서버와 워커를 따로 재시작할 수 있고, GPU 분리
> (`AI_GPU=7`)도 프로세스 경계로 깔끔하게 떨어진다. 아래는 초기 판단 기록으로만 남긴다.

GPU 서버 `~/server/S15P21A302/05_ML/` 에 git으로 공유받은 코드가 배치되어 있음.

```
05_ML/
├── app.py                  # FastAPI — 엔드포인트가 /health 하나뿐 (사실상 스텁)
├── config.py               # torch/transformers 참조
├── coaching/
│   └── llm.py              # LLM 코칭 로직
├── tagging/
│   └── clip.py             # CLIP 분류 로직
└── eval/
    └── clip_confusion.py   # 평가 스크립트
```

**중요:** `app.py`에 정의된 라우트는 `@app.get("/health")` 단 하나.
즉 팀원 결과물은 **완성된 API 서버가 아니라 AI 로직 Python 모듈 + FastAPI 껍데기**.

→ **워커가 HTTP로 호출할 대상이 없음.** 따라서 GPU 서버에 FastAPI-AI를 따로 띄우지 말고,
**워커가 이 모듈들을 직접 import 해서 호출**하는 구조가 적절함.

```python
# worker.py 에서
from coaching.llm import ...
from tagging.clip import ...
```

HTTP 왕복·직렬화·별도 프로세스 관리가 모두 제거되어 레이어가 하나 줄어듦.
(단, 각 모듈의 실제 함수 시그니처와 모델 로딩 방식은 코드를 직접 읽고 확인 필요)

**확인 필요 항목:**
- 각 모듈의 공개 함수 시그니처 (입력/출력 타입)
- 모델 로딩 시점 — import 시 로드인지, 함수 호출 시 lazy 로드인지
  (매 호출 로드면 워커에서 전역 캐싱으로 감싸야 함)
- `config.py`가 요구하는 환경변수 / 경로
- 이미지 생성(SDXL) 코드는 아직 없는 것으로 보임 → 신규 작성 필요
- `requirements.txt` 또는 의존성 목록 존재 여부

---

## 미해결 이슈 / 확인 필요

1. **Ollama — 2026-09-20 확인: 미실행.** `ollama` 바이너리가 PATH 에 없고 `127.0.0.1:11434` 무응답.
   `config.OLLAMA_URL` 이 이 주소를 보고 있어 **`coach.*` 6종이 전부 실패한다.** 기동 방법 확인 필요.
   - Q4_K_M 포맷으로 보아 Ollama 또는 llama.cpp 추정
   - Ollama라면 `OLLAMA_KEEP_ALIVE=-1` 설정 필요 (기본 5분 후 언로드 → 재로딩 지연)

2. **Qwen 추론 속도가 기대보다 느림**
   - 7B Q4가 1~3초는 V100 치고 느린 편
   - GPU 사용률 확인 필요 (`nvidia-smi dmon -s u`, `ollama ps`에서 100% GPU 여부)
   - 개선안: `num_predict` 제한, `format: json` 강제, vLLM 전환, VLM 작업 중 분류성 작업을 CLIP으로 이관, VLM+CLIP 병렬화

3. **GPU 할당 미정**
   - GPU 1·2는 타 팀 사용 중, 0·3~9 유휴
   - 워커별 `CUDA_VISIBLE_DEVICES` 고정 필요 (모델 상주 배치)

4. **워커 프로세스 관리**
   - systemd 불가, **cron 도 불가** (2026-09-20 확인). 유닛에 `NoNewPrivileges=yes` 가 걸려 있어
     setgid 바이너리인 `/usr/bin/crontab` 이 권한을 못 얻는다 → `mkstemp: Permission denied`.
     현재는 tmux + bash 루프 + **사람의 일일 점검** 조합. → 「운영 — 프로세스 생존」 참조
   - 장기 가동 대비 메모리/VRAM 누수 관리 (주기적 프로세스 교체)
   - 로그 무한 증가 방지 (logrotate 불가 → cron truncate)

5. **MinIO 권한 분리 미완**
   - 현재 root 자격증명 사용 중, 콘솔 포트 미노출로 전용 계정 생성 불가
   - 배포 전 정리 필요

6. **디스크 용량**
   - 모델 합계 ~40GB, 주피터 홈 할당량 확인 필요
   - `HF_HOME` 이전 검토

---

## 요청 사항

위 컨텍스트를 바탕으로 다음을 작성/검토해 주세요.

**먼저 `~/server/S15P21A302/05_ML/` 의 기존 코드를 읽고** 함수 시그니처·모델 로딩 방식을
파악한 뒤 아래를 작성해 주세요.

1. `worker.py` — pika 기반 MQ 소비자 (GPU 서버)
   - `basic_qos(prefetch_count=1)`, 에러 시에도 ack (무한 재시도 방지)
   - 터널 끊김 대비 재연결 루프
   - MinIO(boto3) 입출력
   - 기존 `05_ML` 모듈을 직접 import 해서 호출 (HTTP 경유 안 함)
   - 모델은 전역 1회 로드 후 재사용
2. SDXL 이미지 생성 모듈 신규 작성 — V100 제약 반영
   (fp16, `sdxl-vae-fp16-fix`, Lightning LoRA, `timestep_spacing="trailing"`, `guidance_scale=0`)
3. EC2 FastAPI 게이트웨이 — MQ 발행 + 결과 큐 컨슈머 + Redis 저장 + job 조회 엔드포인트
4. 프로세스 관리 스크립트 (sudo/systemd 없는 환경 전제 — tmux + bash 루프 + cron 감시)

### 환경변수 (GPU 서버 `~/server/.env`, chmod 600)

```
BROKER_URL=amqp://gpuworker:<PASSWORD>@127.0.0.1:5672/%2F
MINIO_ENDPOINT=http://127.0.0.1:9010
MINIO_ACCESS_KEY=<KEY>
MINIO_SECRET_KEY=<SECRET>
MINIO_BUCKET=aicc-artworks-dev
SPRING_BASE_URL=http://127.0.0.1:8081
AI_BASE_URL=http://127.0.0.1:8000
```

---

# 운영 — 프로세스 생존 (2026-09-20 추가)

> **한 줄 요약:** 이 서버에서 우리가 띄우는 모든 프로세스는 JupyterLab 세션의 cgroup 안에 있다.
> JupyterHub 가 24시간 유휴로 판단하면 그 cgroup을 통째로 죽인다. **워커가 아무리 바빠도 소용없다** —
> culler 는 프로세스가 아니라 jupyter 서버의 `last_activity` 만 본다.

## 사고 기록 — 2026-09-19 17:45:34

| 시각 | 사건 |
|---|---|
| 09-18 09:10:45 | 터널 루프 시작, 정상 가동 |
| **09-19 17:45:34** | **`jupyter-j15a302.service` 가 SIGTERM 수신 → cgroup 전멸** (터널·워커·AI·Ollama·SD 동시 사망) |
| 09-19 ~ 09-20 17:35 | **약 24시간 파이프라인 중단.** 아무도 몰랐음 |
| 09-20 17:35:55 | 사용자 접속으로 jupyter 서버만 재기동. **나머지는 자동 복구되지 않음** |

`~/logs/tunnel.log` 에 `disconnected` 가 안 남은 것이 단서였다. 루프 스크립트 자신도 같은 SIGTERM 에
죽어서 로그를 쓸 틈이 없었다는 뜻이다. ssh 만 끊긴 거라면 루프가 재연결했을 것이다.

## 원인 — 3단 구조

```
jupyterhub_idle_culler --timeout=86400 --cull-every=60
        │ 24시간 유휴 판정
        ▼
systemd: jupyter-j15a302.service 정지
        │ KillMode=control-group, KillSignal=15
        ▼
cgroup 안의 모든 프로세스에 SIGTERM
   → tmux 서버 · tunnel-loop.sh · ssh · uvicorn · worker 전부
```

`Delegate=no` 이므로 **tmux 가 daemonize 해도 cgroup을 벗어나지 못한다.** nohup/setsid 도 마찬가지다.

## culler 가 보는 것 / 안 보는 것

판정 기준은 `serverapp.py:542 last_activity()` 이고, 독스트링이 집계 대상을 명시한다 —
*"API activity, kernel activity, kernel shutdown, and terminal activity"*.

| 카운트됨 ✅ | 카운트 안 됨 ❌ |
|---|---|
| JupyterLab 탭 열어두기 (브라우저가 API를 수초마다 폴링) | ssh 터널 트래픽 |
| 노트북 셀 실행 (커널 활동) | 워커의 RabbitMQ 큐 소비 |
| JupyterLab 터미널 사용 | GPU 점유 · CPU 사용률 |
| 인증된 API 요청 | 디스크 파일 쓰기 |

**핵심: "작업량"이 아니라 "jupyter 서버를 통과했는가".** GPU 8장을 100%로 굴려도 유휴로 잡힌다.

실측 (요청시각 대비 `last_activity` 변화):

| 요청 | 델타 | 판정 |
|---|---|---|
| `GET /api/status` | −0.047s | 갱신 안 됨 (`_track_activity = False`, `services/api/handlers.py:51`) |
| `GET /api/kernels` | +0.002s | **갱신됨** |
| `GET /api/contents/` | +0.044s | **갱신됨** |

→ `/api/status` 는 **상태 조회 전용 프로브**로 쓸 수 있다 (읽어도 타이머가 안 밀린다).

## 막힌 길 — 재시도하지 말 것

| 시도 | 결과 |
|---|---|
| `crontab` 등록 | **불가.** 유닛에 `NoNewPrivileges=yes` → setgid 바이너리 `/usr/bin/crontab` 이 `crontab` 그룹 권한을 못 얻음. `mkstemp: Permission denied` |
| `at` / `atd` | 미설치 |
| `loginctl enable-linger` | root 권한 필요 |
| 워커가 큐를 계속 돌게 해서 버티기 | **효과 없음.** 09-18~09-19 동안 실제로 터널이 돌고 있었는데도 컬링당함 |
| keepalive 스크립트 (자기 jupyter API 주기 호출) | 기술적으론 동작하나 관리자 정책 우회. 미채택 |

## 일일 점검 (24시간 이내 1회)

**점검하는 행위 자체가 타이머를 리셋한다.** JupyterLab 탭을 열면 브라우저가 API를 폴링하고
그게 곧 활동 갱신이다. 하루 한 번 탭 열고 아래를 돌리면 점검과 연장이 동시에 된다.

```bash
# ① 컬링까지 남은 시간
RT=$(ls -t ~/.local/share/jupyter/runtime/jpserver-*.json | head -1)
python3 -c "
import json,datetime,urllib.request
c=json.load(open('$RT'))
r=json.load(urllib.request.urlopen(urllib.request.Request(
  f\"http://127.0.0.1:{c['port']}/user/j15a302/api/status?no_track_activity=1\",
  headers={'Authorization':f\"token {c['token']}\"})))
la=datetime.datetime.fromisoformat(r['last_activity'].replace('Z','+00:00'))
print(f'컬링까지 약 {(86400-(datetime.datetime.now(datetime.timezone.utc)-la).total_seconds())/3600:.1f}시간')"

# ② 실패 집계 · 경보 — 조용한 실패를 놓치지 않는다
~/bin/job-stats.py                 # 오늘 성패·지연·error_code
tail -20 ~/logs/alerts.log         # FAIL · ★BURST · SLOW · DROP 만 모인 파일

# ③ 세션 · 포트 · 서비스
tmux ls
ss -tlnp | grep -E '5672|9010|8081|8000'
curl -s http://127.0.0.1:8000/health; echo
tail -3 ~/logs/tunnel.log ~/server/logs/worker.log
```

사고 원인 재확인용 (죽어 있을 때):

```bash
cat /proc/self/cgroup                                    # jupyter-j15a302.service 확인
systemctl show jupyter-j15a302.service -p KillMode -p NoNewPrivileges -p ActiveEnterTimestamp
journalctl -u jupyter-j15a302.service --since "-7 days" -o short-iso | \
  grep -E "received signal|Jupyter Server .* is running"  # 종료·기동 시각
uptime -s                                                 # 호스트 재부팅 여부 (보통 아님)
```

## 복구 절차 — 순서가 중요하다

**터널이 반드시 먼저.** 워커는 브로커에 못 붙으면 즉시 죽는다.

```bash
tmux new -d -s tunnel '/usr/bin/flock -n ~/logs/tunnel.lock ~/bin/tunnel-loop.sh'
# 5672/9010/8081 LISTEN 확인 후
cd ~/server && tmux new -d -s ai     './run-ai.sh > logs/ai.log 2>&1'
cd ~/server && tmux new -d -s worker './run-worker.sh > logs/worker.log 2>&1'
# 모델 서버 두 개 (AI 서버와 독립. 큐 처리와 무관하게 언제 올려도 된다)
tmux new -d -s ollama       '~/bin/run-ollama.sh       > ~/logs/ollama.log       2>&1'
tmux new -d -s sd           '~/bin/run-sd.sh           > ~/logs/sd.log           2>&1'
tmux new -d -s sd-lightning '~/bin/run-sd-lightning.sh > ~/logs/sd-lightning.log 2>&1'
```

### 모델 서버 — 기동 스크립트와 GPU 배치

| 서비스 | 스크립트 | GPU | 포트 | 기동 시간 |
|---|---|---|---|---|
| AI (FastAPI·CLIP) | `~/server/run-ai.sh` | **7** (`AI_GPU`) | 8000 | 즉시 (CLIP 은 lazy) |
| Ollama | `~/bin/run-ollama.sh` | **6** | 11434 | 즉시 (모델은 첫 요청 때) |
| SD (이미지 생성) | `~/bin/run-sd.sh` | **0** (`SD_GPU`) | 7860 | **~9초** (SDXL 14G 로드) |

- **SD 서버는 A1111 본체가 아니다.** `~/aicoach/sd-server.py` 라는 자체 Flask 서버가
  `/sdapi/v1/txt2img` 를 A1111 호환으로 내주는 것이다. 그래서 `GEN_BACKEND=a1111` 이 맞다.
- `run-sd.sh` 는 `SD_TOKEN` 을 `~/server/.env` 에서 읽는다. **하드코딩하지 말 것** —
  회전하면 또 어긋난다(2026-09-20 `BROKER_URL` 사고와 같은 종류).
- Ollama 는 `OLLAMA_KEEP_ALIVE=-1` 로 모델을 영구 상주시킨다. 코칭이 대화형이라 콜드로드가 체감된다.
- GPU 는 6·7·0 으로 갈라 둔다. 같은 카드에 몰면 태깅(45ms)이 생성 뒤에 줄을 선다.

**검증 (2026-09-20 실측)**
```bash
curl -s http://127.0.0.1:11434/api/tags          # qwen2.5:7b
curl -s http://127.0.0.1:8000/generate/health    # backend=a1111, storage.ok=true
# 코칭: 「수채화」 -> watercolor painting, 0.93초 (meter.model=qwen2.5:7b)
# 생성: 512px/6steps 1.68초, PNG 257KB
```

`flock -n` 은 중복 실행 방지용이다. 2026-09-17 에 루프를 두 번 띄워
`bind [127.0.0.1]:5672: Address already in use` 로 터널이 계속 플랩한 적이 있다.

검증:

```bash
curl -s http://127.0.0.1:8000/health          # {"ok":true,"backend":"clip",...}
grep 연결됨 ~/server/logs/worker.log           # gpu_queue 에서 작업을 기다립니다
```

브로커 쪽에서 본 등록 상태 (읽기 전용, 아무것도 발행/소비하지 않음):

```python
# pika passive declare — message_count / consumer_count 만 조회
ch.queue_declare(queue="gpu_queue", passive=True).method
```

`gpu_queue` 의 **소비자=1** 이 "터널·인증·큐 바인딩이 전부 살아 있다"는 가장 확실한 증거다.

> ⚠️ 왕복 테스트로 전용 회신 큐(`reply_to`)를 만들려 하면 실패한다 —
> `ACCESS_REFUSED ... refused for user 'gpuworker'`. 최소권한 설정이라 정상이다.
> `gpu_result_queue` 로 회신받는 방법은 **쓰지 말 것** — BE 가 읽는 공용 큐라 실제 결과를 가로챈다.

## 현재 구성 스냅샷 (2026-09-20 18:05)

| tmux 세션 | 프로세스 | 상태 |
|---|---|---|
| `tunnel` | `ssh -N` (5672 / 9010 / 8081) | 정상 — MinIO·Spring 200, AMQP 응답 |
| `ai` | uvicorn `127.0.0.1:8000`, GPU 7 | 정상 — `/health` ok, backend=clip |
| `worker` | `worker.consume` | 정상 — `gpu_queue` 소비자 1 |

**아직 안 올라온 의존성** (09-19 컬링 때 같이 죽은 뒤 미복구):

| 대상 | 영향 |
|---|---|
| Ollama `11434` | `coach.*` 6종 전부 실패. 바이너리가 PATH 에 없음 — 기동 방법 확인 필요 |
| SD 서버 `7860` | `image.generate` 실패 (`GEN_BACKEND=a1111` 이 의존) |
| BE 결과 소비자 | `gpu_result_queue` 소비자 0. 결과가 쌓이기만 함 (durable 이라 유실은 없음) |

→ 현재 정상 동작: **`image.analyze`(CLIP 태깅) · `meta.*` · `ops.health`**

## 근본 해결 — 관리자 요청

현재는 사람의 일일 점검에 의존한다. 주말·연휴에 깨진다(09-19가 그랬다).
아래 중 하나를 인프라 담당자에게 요청해야 구조적으로 해결된다.

1. `sudo loginctl enable-linger j-j15a302` — 유닛 종료와 무관하게 사용자 프로세스 유지 (가장 선호)
2. 해당 계정 idle-culler 예외 처리 또는 `--timeout` 상향
3. `jupyter-j15a302.service` 의 `NoNewPrivileges=yes` 해제 — 그러면 cron 자체 복구 구성 가능

**2026-09-20 현재 예외 처리 불가 통보를 받은 상태.** 일일 점검으로 운용한다.
