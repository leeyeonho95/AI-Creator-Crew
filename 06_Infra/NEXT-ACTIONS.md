# 다음 작업 목록

**기준 시각:** 2026-09-20 21:40 KST
**상세 배경:** `gpu-worker-context.md` (인프라 제약 · 아키텍처 · 운영/사고 기록)

---

## 현재 상태 한 눈에

| 구간 | 상태 | 비고 |
|---|---|---|
| SSH 터널 (5672·9010·8081) | ✅ | PID 2282807, 3h54m 연속. 21:18 브로커 재시작에도 **안 끊김** |
| MinIO (9010) | ✅ 200 | |
| Spring (8081) | ✅ 200 | `{"status":"UP"}` |
| AI 서버 (8000) | ✅ 200 | backend=clip, **`loaded: false`** (lazy) |
| 워커 ↔ RabbitMQ | ✅ | `gpu_queue` 소비자 1 |
| **작업 왕복** | ✅ **검증 완료** | `ops.health` 33ms (터널 왕복 포함) |
| **BE ↔ `gpu_result_queue`** | ❌ **소비자 0** | **파이프라인이 여기서 끊김** |
| Ollama (11434) | ❌ 미기동 | `coach.*` 6종 실패 |
| SD 서버 (7860) | ❌ 미기동 | `image.generate` 실패 |

**결론: GPU → EC2 방향은 완전히 뚫렸다. EC2 → 애플리케이션 방향만 남았다.**

---

## P0 — 파이프라인을 닫는 작업

### 1. `gpu_result_queue` 컨슈머 연결  〔담당: BE〕

Spring 에 결과 큐 리스너가 없어 결과가 쌓이기만 한다. **이것 하나로 파이프라인이 닫힌다.**

- 큐 이름 `gpu_result_queue`, vhost `/`
- 현재 **대기 메시지 1건**이 들어 있다 — 오늘 왕복 검증용으로 발행한 것이다.
  `job_id=b488177e-36c2-459a-8b89-aebbe1938971`, `type=ops.health`.
  BE 입장에서 **모르는 job_id** 로 보일 것이니 컨슈머가 이걸 받고 죽지 않는지 함께 확인할 것.
- 결과 스키마: `{job_id, type, status, result, error_code, message, elapsed_ms}`
  (`status` 는 `success` | `error`. 실패도 결과로 돌아온다 — 워커는 재시도하지 않는다)

**완료 판정**
```bash
# GPU 서버에서
cd ~/server && ~/sdenv2/bin/python - <<'PY'
import os, pika
for l in open(".env"):
    l=l.strip()
    if l and not l.startswith("#") and "=" in l:
        k,v=l.split("=",1); os.environ.setdefault(k,v)
c=pika.BlockingConnection(pika.URLParameters(os.environ["BROKER_URL"]))
m=c.channel().queue_declare(queue="gpu_result_queue", passive=True).method
print("대기:", m.message_count, "소비자:", m.consumer_count)
PY
# → 소비자: 1  이어야 정상 (대기는 0 으로 빠져야 함)
```

### 2. `MINIO_PUBLIC_ENDPOINT` 합의  〔담당: BE + GPU〕

GPU 쪽 `.env` 에서 **빈 값**이다. `.env` 주석:
> *"presigned URL 은 BE·FE 가 여는 주소로 서명해야 열린다. 비어 있으면 `object_key` 만 회신한다
> (터널 주소로 서명하면 받는 쪽에서 안 열린다)."*

- BE 가 `object_key` 로 직접 MinIO 를 읽는 설계 → **현재 값(빈 값) 유지**, 조치 없음
- BE·FE 가 presigned URL 을 기대 → 실제로 여는 주소(`j15a302.p.ssafy.io` 계열)를 넣고 **워커 재시작**

**어느 쪽인지 BE 와 먼저 확정할 것.** 지금은 어느 쪽인지 모르는 상태다.

**완료 판정:** `image.analyze` 또는 `image.generate` 결과를 BE 가 받아 이미지를 실제로 열어본다.

---

## P1 — 기능 결손 복구  〔담당: GPU〕

09-19 컬링 때 같이 죽은 뒤 복구되지 않았다. **기동 방법이 문서에 없다 — 알아내서 여기 적을 것.**

### 3. Ollama 기동 (11434)

- 현재 `ollama` 바이너리가 PATH 에 없고 `127.0.0.1:11434` 무응답
- `config.OLLAMA_URL=http://localhost:11434`, 모델 `qwen2.5:7b`
- 영향: `coach.parse` · `coach.classify` · `coach.subject_count` · `coach.assemble` 등 **`coach.*` 6종 전부 실패**
- 기동 시 `OLLAMA_KEEP_ALIVE=-1` 검토 (기본 5분 후 언로드 → 재로딩 지연)

**완료 판정:** `curl -s http://127.0.0.1:11434/api/tags` 가 모델 목록 반환

### 4. SD 서버 기동 (7860)

- `GEN_BACKEND=a1111`, `SD_URL=http://127.0.0.1:7860` 이 이미 떠 있는 서버를 전제로 한다
- 영향: `image.generate` 실패
- V100 제약 반영 확인: `torch.float16` (bf16 불가), `sdxl-vae-fp16-fix`,
  Lightning 사용 시 `timestep_spacing="trailing"` · `guidance_scale=0` · `num_inference_steps=4`

**완료 판정:** `curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:7860/` 가 200

### 5. CLIP 최초 로드 확인

`/health` 의 `loaded` 가 아직 **false** 다 (lazy 로드). **첫 `image.analyze` 요청은 모델 로드 때문에 느리다.**
BE 통합 테스트 전에 한 번 워밍업해서 첫 요청이 타임아웃에 걸리지 않게 할 것.

**완료 판정:** `curl -s http://127.0.0.1:8000/health` 의 `loaded` 가 `true`

---

## P2 — 운영 안정화  〔담당: GPU〕

### 6. 자격증명 회전 절차 확립 ★ 오늘 실제로 터진 건

21:16:40 에 `.env` 의 `BROKER_URL` 이 바뀌었는데 워커는 18:04 기동 시점의 값을 메모리에 들고 있어
**21:19~21:33 약 15분간 403 ACCESS_REFUSED 로 죽어 있었다.**

> **규칙: `.env` 를 고치면 그 값을 쓰는 프로세스를 반드시 재시작한다.**
> 프로세스는 `.env` 를 기동 시점에 **한 번만** 읽는다.

403 이 뜨면 즉시 대조할 것:
```bash
# 실행 중 프로세스의 값 vs 현재 .env — 해시가 다르면 재시작 필요
diff <(tr '\0' '\n' < /proc/$(pgrep -f worker.consume)/environ | grep '^BROKER_URL=') \
     <(grep '^BROKER_URL=' ~/server/.env) >/dev/null && echo 일치 || echo "★ 다름 — 워커 재시작 필요"
```

이번엔 `gpu_queue` 가 비어 있어 **유실이 없었다.** 작업이 흐르는 중이었다면 15분치가 쌓였을 것이다.

### 7. 일일 점검 (컬링 회피) — 매일 필수

`jupyterhub_idle_culler --timeout=86400`. **마지막 활동 이후 24시간**이면 유닛이 정지되고
`KillMode=control-group` 이라 터널·워커·AI 가 전부 같이 죽는다. (09-19 에 실제로 발생)

- JupyterLab 탭을 여는 것만으로 타이머가 리셋된다 — **점검 행위 자체가 연장이다**
- 구체적 명령은 `gpu-worker-context.md` 「일일 점검」 참조
- 현 jupyter 유닛 기동: 2026-09-20 17:35:53

### 8. 로그 관리

`logrotate` 를 못 쓴다(권한). 장애 시 로그가 급증한다 — 오늘 **15분 만에 58KB** 가 쌓였다.

- `logs/worker.log.20260920-2119-authfail` (58KB) 는 분석 끝나면 삭제
- 주기적 truncate 수단 필요. **단 cron 은 불가** (`NoNewPrivileges=yes`) → 일일 점검 때 수동 확인

---

## P3 — 정리 과제

### 9. MinIO 권한 분리  〔담당: BE/인프라〕

현재 **root 자격증명**을 워커가 쓰고 있다. MinIO 콘솔 포트(9001)가 매핑 안 돼 전용 계정을 못 만든다.
배포 전 정리 필요. 콘솔 포트를 열어주거나 `mc` 대신 관리 API 로 계정 생성.

### 10. 관리자 예외 요청 재시도  〔담당: 팀〕

2026-09-20 현재 **불가 통보를 받은 상태**라 일일 점검으로 버티고 있다.
장기 운영이 확정되면 아래 중 하나를 다시 요청할 것.

1. `sudo loginctl enable-linger j-j15a302` (가장 선호)
2. idle-culler 예외 처리 또는 `--timeout` 상향
3. `NoNewPrivileges=yes` 해제 → cron 자체 복구 구성 가능

### 11. 문서 보강

- `gpu-worker-context.md` 「운영」에 **오늘의 자격증명 회전 사례**(P2-6) 추가
- Ollama · SD 서버 **기동 절차**를 알아내는 즉시 기록 (현재 문서에 없음 — 이게 복구를 막는다)

---

## 오늘 닫힌 항목 (다시 파지 말 것)

| 항목 | 결론 |
|---|---|
| 터널이 왜 죽었나 | idle-culler → cgroup SIGTERM. 네트워크·ssh 문제 아님 |
| cron 으로 자동 복구 | **불가.** `NoNewPrivileges=yes` 가 setgid `crontab` 을 막음 |
| 워커가 큐를 돌게 해서 버티기 | **효과 없음.** culler 는 프로세스가 아니라 `last_activity` 만 본다 |
| 디스크 용량 | **여유 충분.** 12T 중 523G 사용(5%), HF 캐시 29G |
| 컨테이너 재배포 시 터널 | **안 죽는다.** 21:18 브로커 재시작 때 channel refused 만 나고 터널은 유지됨 |
| 전용 회신 큐로 격리 테스트 | **불가.** `gpuworker` 에 configure 권한 없음(최소권한, 정상) |

---

## 담당별 요약

| 담당 | 할 일 |
|---|---|
| **BE** | P0-1 결과 큐 컨슈머 ★최우선 · P0-2 MinIO 주소 합의 · P3-9 MinIO 권한 분리 |
| **GPU** | P1-3 Ollama · P1-4 SD 서버 · P1-5 CLIP 워밍업 · P2 운영 전반 |
| **팀/인프라** | P3-10 관리자 예외 요청 |
