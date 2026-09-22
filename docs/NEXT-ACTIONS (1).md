# 다음 작업 목록

**기준 시각:** 2026-09-22 09:00 KST · **국면: 연동 완료 → 본격 운영 준비**
**함께 볼 것:** [`BE-QUEUE-CONTRACT.md`](./BE-QUEUE-CONTRACT.md) (BE 연동 규격) ·
[`gpu-worker-context.md`](./gpu-worker-context.md) (인프라·복구) ·
[`PERF-QUEUE-BOTTLENECK.md`](./PERF-QUEUE-BOTTLENECK.md) (성능 분석)

---

## 지금 어디까지 왔나

**전 구간이 뚫렸다.** FE 프롬프트 → BE → 큐 → GPU 생성 → MinIO → 결과 큐 → BE 수신까지
실제 트래픽으로 확인됐다 (2026-09-21 20:15 첫 성공, 09-22 08:39 재확인).

| 구간 | 상태 |
|---|---|
| SSH 터널 (5672·9010·8081) | ✅ 39시간 연속 |
| 워커 ↔ `gpu_queue` | ✅ 소비자 1, `PREFETCH=3` |
| BE ↔ `gpu_result_queue` | ✅ 소비자 1, 결과 수신 확인 |
| AI 서버 (8000) | ✅ `backend=mock` (CLIP 은 EC2 이관) |
| SD base (7860, GPU 0) | ✅ 1024px **9.4초** |
| SD Lightning (7861, GPU 4) | ✅ 1024px **2.0초** |
| Ollama (11434, GPU 6) | ✅ 코칭용 `qwen2.5:7b` 상주 |

**GPU 서버 역할: 이미지 생성 + 코칭.** CLIP 태깅은 EC2 로 이관했다.

---

## 🔴 P0 — 본격 운영 전에 반드시

### ~~1. `MINIO_PUBLIC_ENDPOINT` 결정~~ ✅ 2026-09-22 — **이미 결정돼 있었다**

팀이 코드로 이미 정해 둔 사항이었다 (커밋 `b07fbc4 🐛 Fix: AI Image Generator API Fix`).

**GPU 는 URL 을 만들지 않는다. `object_key` 만 준다.** `MINIO_PUBLIC_ENDPOINT` 는 비워 둔다.

- `generation/router.py` 에서 `presigned_url` 호출이 제거돼 있다. 프로덕션 경로에 호출처가 없다
- **URL 은 Spring 이 만든다** — `StudioPresignedImageUrlAdapter`. 화면 수명을 아는 쪽이 만드는 게 맞다
- BE 는 `object_key` 만 읽는다 — `GpuJobResult` 주석에 *"워커는 URL을 주지 않는다"* 로 명시
- nginx 는 `/aicc-artworks-dev/` → dev MinIO(9010) 를 **이미 열어 뒀다**

> **왜 GPU 가 만들면 안 되나:** presigned URL 은 **접근 권한 그 자체**다.
> 결과 메시지는 큐에 남고 로그에도 찍힌다 — 거기 실을 값이 아니다.
> 게다가 서명에 host 가 들어가는데 GPU 는 MinIO 를 터널로 보므로 열리지 않는 주소가 나온다.

### 2. 컬링 대응  〔담당: 팀〕 ★ 최대 운영 리스크

`jupyterhub_idle_culler --timeout=86400`. **마지막 활동 이후 24시간**이면
`jupyter-j15a302.service` 가 정지되고 `KillMode=control-group` 이라
**터널·워커·AI·Ollama·SD 2대가 전부 같이 죽는다.** 2026-09-19 에 실제로 24시간 중단됐다.

본격 운영이면 "매일 사람이 탭을 연다"로 버틸 수 없다. 관리자에게 아래 중 하나를 요청할 것:

1. `sudo loginctl enable-linger j-j15a302` — 가장 선호
2. idle-culler 예외 또는 `--timeout` 상향
3. `NoNewPrivileges=yes` 해제 → cron 자체 복구 구성 가능

2026-09-20 에 "불가" 통보를 받았으나, **서비스가 실제 트래픽을 받기 시작한 지금은 근거가 달라졌다.**
재요청 문안은 `gpu-worker-context.md` 「근본 해결」 참조.

**완료 판정:** 24시간 이상 아무도 안 만져도 서비스가 살아 있다.

### ~~3. 실패·지연 가시성~~ ✅ 2026-09-22 완료

실패가 워커 로그에만 남아 **아무도 모르는 채 지나가던** 문제를 두 갈래로 막았다.

#### `~/bin/job-stats.py` — 집계 (「어제 실패 몇 건이었나」)

```bash
job-stats.py                  # 오늘
job-stats.py --since 24h      # 최근 24시간
job-stats.py --since 7d
job-stats.py --since 2026-09-21 --fails 20
```

보관 로그(`worker.log.*`)까지 읽고 (시각·job_id·사건)으로 중복을 지운다.
출력: 총 건수·성공·실패율(5% 넘으면 ⚠️) · **타입별 p50/p95/최대** · error_code 집계 ·
최근 실패 목록 · 브로커 연결/끊김 횟수.

실제 출력 예(최근 3일):
```
작업 50건 · 성공 48 · 실패 2 (4.0%)
image.generate    33    2   9110ms  11191ms  21817ms
실패 원인:  BAD_REQUEST  2건
브로커: 연결 4회 · 끊김 20회
  끊김  15회  ProbableAuthenticationError     ← 09-21 자격증명 회전 사고
```

#### `~/bin/job-watch.py` — 상시 감시 (tmux `watch`)

`worker.log` 를 따라가며 **눈에 띄어야 할 것만** `~/logs/alerts.log` 에 한 줄씩 남긴다.
worker.log 는 httpx 줄까지 섞여 장애 때 원인 찾기가 느리다. 여기는 신호만 남는다.

| 표시 | 조건 |
|---|---|
| `FAIL` | 작업 실패 — 타입·error_code·job_id·메시지 |
| `★BURST` | **10분 내 실패 3건** — 몰림 |
| `SLOW` | 생성 35초 초과 / 그 외 5초 초과 |
| `DROP` · `UP` | 브로커 끊김·연결 |

로그 교체·truncate 를 감지해 따라간다.

**검증(2026-09-22):** 실패 3건을 일부러 발생시켜 `FAIL` 3줄과 `★BURST` 가 뜨는 것을 확인했다.

> **일일 점검에 넣을 것:** `job-stats.py` 한 번 + `tail ~/logs/alerts.log`.
> 감시도 cgroup 안에 있어 **컬링되면 같이 죽는다**(P0-2). 복구 절차에 `watch` 세션이 포함돼 있다.

## 🟡 P1 — 부하를 받기 시작하면 바로

### ~~4. 동시 부하 검증~~ ✅ 2026-09-22 완료

실패 0/24건, **VRAM 전 구간 불변**. 상세는 [`PERF-QUEUE-BOTTLENECK.md`](./PERF-QUEUE-BOTTLENECK.md) §9.

| 동시 N | Lightning 마지막 | base 마지막 |
|---|---|---|
| 1 | 2.2초 | 9.5초 |
| 3 | 5.8초 | 27.7초 |
| 5 | 9.5초 | **46.3초** |
| 10 | **19.1초** | 약 93초 |

- 건당 **Lightning 1.9초 · base 9.3초**, 완벽히 선형 — SD `LOCK` 이 직렬화한다
- **혼합 부하는 두 SD 서버가 실제로 병렬로 돈다.** `base3+Light3` = 27.7초 = base 3건과 동일
- **VRAM 은 동시성과 무관** (GPU0 12.7GB · GPU4 16.0GB 고정) → OOM 날 구조가 아니다
- **`PREFETCH` 를 올릴 필요 없다.** 생성 처리량은 SD 파이프라인이 정한다.
  올리면 `elapsed_ms` 상한만 커져 BE 타임아웃 부담이 는다. 처리량을 늘리려면 **SD 서버를 늘린다**(유휴 GPU 7장)

> ★ **이전 「타임아웃 33초」 안내를 정정했다.** 그건 `elapsed_ms` 상한이고,
> **사용자 화면 기준은 동시 인원에 비례하는 체감 대기**다. 계약서 §5 에 반영했다.

### 5. `deadline_at` / 백프레셔 정책  〔담당: BE + GPU〕

워커는 `deadline_at` 이 지난 작업을 **GPU 를 쓰지 않고 버린다**(`EXPIRED`).
지금 BE 는 이걸 안 보내고 있다. 큐가 밀렸을 때 **오래된 요청으로 GPU 를 태우는 걸 막는** 장치다.

- BE 가 발행 시 `deadline_at` 을 넣는다 (예: 발행 + 60초)
- 사용자가 화면을 떠난 요청을 굳이 그리지 않게 된다

**완료 판정:** 큐가 밀린 상태에서 오래된 작업이 `EXPIRED` 로 빠진다.

### 6. 로그 관리  〔담당: GPU〕

`logrotate` 불가(권한), `cron` 불가(`NoNewPrivileges`). 장애 시 급증한다 —
2026-09-20 인증 실패 때 **15분 만에 58KB** 가 쌓였다.

- 보관 로그(`logs/*.log.*`) 분석 끝난 것 삭제
- 일일 점검 때 크기 확인 → 임계 넘으면 수동 truncate

### 7. 장시간 안정성  〔담당: GPU〕

며칠 연속 생성을 돌린 적이 없다. 확인할 것: VRAM 누적, 프로세스 메모리, SD 서버 응답 저하.
`nvidia-smi` 와 `ps` 를 일일 점검에 포함시키면 추세가 보인다.

---

## 🟢 P2 — 기능 확장

### 8. 코칭(`coach.*`) 연동  〔담당: BE〕

스튜디오의 **되묻기 흐름**이다. GPU 쪽은 준비돼 있고 전 체인을 실제로 돌려봤다
(한국어 한 줄 → 영어 프롬프트 → 이미지, **총 4.0초**).

호출 순서·페이로드·`askback` 형태는 [`BE-QUEUE-CONTRACT.md`](./BE-QUEUE-CONTRACT.md) §3 에 실물 JSON 으로 있다.

> ⚠️ `coach.assemble` 의 `axes` 는 **축마다 읽는 키가 다르다** —
> `subject` 는 `value_en`, 나머지는 `entry`. 여기서 틀리면 `<소녀>` 같은 꺾쇠가 프롬프트에 남는다.

### 9. 모델 선택 UX 결정  〔담당: 팀〕

`sdxl-base`(9.4초) vs `sdxl-lightning-4`(2.0초). **4.7배 차이지만 그림이 다르다.**
base 는 수채화 질감(번짐·여백), Lightning 은 디지털 일러스트에 가깝다.
`price_token` 이 3 vs 1 로 갈린 것도 같은 맥락. 어느 쪽을 기본으로 낼지 정할 것.

### 10. prod 연동  〔담당: 인프라 → GPU〕

EC2 prod 배포 후. **순서가 중요하다 — EC2 가 먼저다.** 상세는 아래 부록.

---

## 운영 규칙 — 외우지 말고 여기를 볼 것

### `.env` 를 고치면 그 값을 쓰는 프로세스를 반드시 재시작한다

프로세스는 `.env` 를 **기동 시점에 한 번만** 읽는다.
2026-09-21 에 `BROKER_URL` 회전 후 워커를 안 올려 **15분 중단**됐다.

403 이 뜨면 즉시 대조:
```bash
diff <(tr '\0' '\n' < /proc/$(pgrep -f worker.consume)/environ | grep '^BROKER_URL=') \
     <(grep '^BROKER_URL=' ~/server/.env) >/dev/null && echo 일치 || echo "★ 다름 — 워커 재시작 필요"
```

### 일일 점검 — 매일 1회

JupyterLab 탭을 여는 것만으로 컬링 타이머가 리셋된다. **점검 행위 자체가 연장이다.**
구체적 명령은 `gpu-worker-context.md` 「일일 점검」.

### 전부 죽었을 때 복구 순서 — 터널이 먼저다

```bash
tmux new -d -s tunnel       '/usr/bin/flock -n ~/logs/tunnel.lock ~/bin/tunnel-loop.sh'
cd ~/server && tmux new -d -s ai     './run-ai.sh     > logs/ai.log 2>&1'
cd ~/server && tmux new -d -s worker './run-worker.sh > logs/worker.log 2>&1'
tmux new -d -s ollama       '~/bin/run-ollama.sh       > ~/logs/ollama.log       2>&1'
tmux new -d -s sd           '~/bin/run-sd.sh           > ~/logs/sd.log           2>&1'
tmux new -d -s sd-lightning '~/bin/run-sd-lightning.sh > ~/logs/sd-lightning.log 2>&1'
tmux new -d -s watch        '~/bin/job-watch.py         > ~/logs/watch.log         2>&1'
```

---

## 부록 A — prod 연동 상세

> 2026-09-21 기준 GPU 는 **dev 로만** 물려 있다. 터널 `-L` 3개도 전부 dev 대상이다.

**EC2 선행 〔인프라/BE〕**
1. `tunnel` 계정 `authorized_keys` 의 `permitopen=` 에 **prod 포트 추가** ★
   없으면 `-L` 을 추가해도 `administratively prohibited` 로 막혀 나머지가 무의미하다
2. prod RabbitMQ 큐. 별도 vhost 면 `gpuworker` 에 권한 부여
3. prod MinIO 버킷·자격증명

**GPU 작업 〔GPU〕— 위 완료 후**
4. `~/bin/tunnel-loop.sh` 에 prod `-L` 추가 → 터널 재시작
5. prod `.env` 작성 (버킷·Spring·큐 이름·vhost)

**먼저 정할 것 — dev·prod 동시 운영 여부 ★**

| 방식 | 구성 | 주의 |
|---|---|---|
| 동시 운영 | 워커 2개(각 `.env`), AI 서버 1개 공유 | `PREFETCH` 는 **워커당** 적용 → GPU 에 물리는 동시 건수가 2배 |
| 전환 | `.env` 를 prod 로 바꾸고 워커 재시작 | dev 중단 |

**검증 순서:** 터널 포트 LISTEN → prod 큐 소비자 1 → `ops.health` 왕복 → MinIO 쓰기

---

## 부록 B — 끝난 일 (다시 파지 말 것)

| 항목 | 결론 |
|---|---|
| 터널이 왜 죽었나 | idle-culler → cgroup SIGTERM. 네트워크·ssh 문제 아님 |
| cron 으로 자동 복구 | **불가.** `NoNewPrivileges=yes` 가 setgid `crontab` 을 막음 |
| 워커가 큐를 돌게 해서 버티기 | **효과 없음.** culler 는 프로세스가 아니라 `last_activity` 만 본다 |
| 디스크 용량 | **여유 충분.** 12T 중 523G(5%), HF 캐시 29G |
| 컨테이너 재배포 시 터널 | **안 죽는다.** 브로커 재시작 때 channel refused 만 나고 터널은 유지 |
| 전용 회신 큐로 격리 테스트 | **불가.** `gpuworker` 에 configure 권한 없음(최소권한, 정상) |
| Ollama · SD 서버 기동 | ✅ `~/bin/run-ollama.sh` · `run-sd.sh` · `run-sd-lightning.sh` |
| `/analyze` 500 (`TAG_ENGINE` 없음) | ✅ 수정. 이후 팀이 dev 에서 같은 수정을 가져와 중복분 정리 |
| 큐 병목 (87ms 태깅이 23초 대기) | ✅ `PREFETCH=3` 으로 해소. 33배 개선 |
| SD preview 낭비 | ✅ `--preview-every 0` — 품질 변화 없이 17% 절감 |
| Lightning 통합 | ✅ SD 서버 2대 + 함대 라우팅. 생성 3.7배 |
| `resolution` 이 무시되던 문제 | ✅ `_upscale()` 구현. 16:9/1536 → 2016×1152 |
| CLIP | EC2 이관. GPU 7 비어 있음 (`MODEL_BACKEND=mock`) |

---

## 담당별 요약

| 담당 | 지금 할 일 |
|---|---|
| **BE** | **P0-1 MinIO 주소 결정** ★ · P1-5 `deadline_at` · P2-8 코칭 연동 |
| **팀/인프라** | **P0-2 컬링 대응** ★ · P2-9 모델 선택 · P2-10 prod |
| **GPU** | P0-3 실패 가시성 · P1-4 동시 부하 · P1-6 로그 · P1-7 장시간 안정성 |
