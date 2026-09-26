# -*- coding: utf-8 -*-
"""공용 설정 — 환경변수 한 곳.

**배포처가 정해지지 않아도 코드가 안 바뀌게** 하는 것이 목적이다.
GPU 가 있는 별도 서버든, ml 컨테이너(CPU 2GB)든, 여기 값만 달라진다.
"""
import os

SCHEMA_VERSION = "0.2"

# backend 만 부르게 한다. 빈 값이면 인증이 꺼진다 — **운영에서는 반드시 채운다.**
# AI 서버를 별도 호스트에 두면 컨테이너 네트워크가 막아주지 않으므로 더 중요해진다.
INTERNAL_KEY = os.getenv("INTERNAL_KEY", "")

MINIO_ENDPOINT = os.getenv("MINIO_ENDPOINT", "")
DOWNLOAD_TIMEOUT = float(os.getenv("DOWNLOAD_TIMEOUT", "10"))

# mock | clip
#
# ⚠️ compose 의 기본값은 **mock** 이어야 한다. clip 으로 두면 2GB 컨테이너에서
#    ViT-L/14(1.7GB)를 받다 죽고, 배포 Verify 가 실패해 자동 롤백이 돈다.
BACKEND = os.getenv("MODEL_BACKEND", "clip")

# AI 서버에 GPU 가 있으므로 큰 쪽을 기본으로 둔다.
# CPU 로 옮길 일이 생기면 openai/clip-vit-base-patch32 (350MB) 로 내린다 — 코드는 그대로다.
CLIP_MODEL = os.getenv("CLIP_MODEL", "openai/clip-vit-large-patch14")

# 운영에서는 backend 가 컨테이너 네트워크로만 부르므로 CORS 가 필요 없다.
# 프로토타입 페이지를 file:// 로 열면 Origin 이 null 이라 막히므로 개발에서만 연다.
ALLOW_CORS = os.getenv("ALLOW_CORS") == "1"

# ── 코칭 LLM ─────────────────────────────────────────────────
# 판정·번역·되묻기 생성. 로컬 ollama 를 쓴다 — 비용 0 이고 실측으로 3/12 -> 11/12 까지 올렸다.
# 3B 도 9/12 로 쓸 만하고 2배 빠르다. 노트북이 이미지 생성을 안 맡으므로 7B 를 쓴다.
OLLAMA_URL = os.getenv("OLLAMA_URL", "http://localhost:11434")
OLLAMA_MODEL = os.getenv("OLLAMA_MODEL", "qwen2.5:7b")
OLLAMA_TIMEOUT = float(os.getenv("OLLAMA_TIMEOUT", "120"))


# ── VLM 태거 ─────────────────────────────────────────────────
# 주제 하위 태그와 유해 판정. CLIP 을 대체하지 않고 나란히 쓴다.
#
# 이 셋은 95dbf52·6dd8d85 에서 들어왔다가 dev 머지 과정에서 사라졌다.
# tagging/vlm.py 와 router.py 는 계속 참조하고 있어 /analyze 가
# AttributeError 로 죽었다 (tests/test_tagging.py 10건 실패).
VLM_MODEL = os.getenv("VLM_MODEL", "qwen2.5vl:7b")
VLM_TIMEOUT = float(os.getenv("VLM_TIMEOUT", "180"))

# 판정기 없는 엔진(clip)에서 무엇으로 볼지 — review | allow.
#
# 기본은 review 다. 지금까지의 동작 그대로다.
# allow 는 **유해 검사를 건너뛴다는 뜻**이라 dev 에서만 켠다
# (06_Infra/docker-compose.dev.yml). VLM 이 올라가면 이 분기는 타지 않는다.
MOD_FALLBACK = os.getenv("MOD_FALLBACK", "review")

# 엔진 기본값 — clip | hybrid | vlm. 요청이 ?engine= 으로 덮을 수 있다.
#
# ⚠️ **clip 이 기본이다.** hybrid 는 ollama 에 VLM 이 떠 있어야 하는데 ml 컨테이너에는
#    없다. 없는 곳에서 기본으로 켜면 요청마다 연결을 시도하고, 주소가 살아 있되
#    응답이 없으면 VLM_TIMEOUT(180초)까지 붙들린다.
#    AI 서버에 VLM 을 올린 뒤 여기를 hybrid 로 바꾼다 — 코드는 안 바뀐다.
#    06_Infra/docker-compose.yml 이 TAG_ENGINE: ${ML_ENGINE:-clip} 로 주입한다.
#    GPU 서버에서는 워커의 ROUTES 가 /analyze 에 ?engine= 을 붙이지 않는다 —
#    **큐로 들어오는 image.analyze 는 전부 이 값을 탄다.**
TAG_ENGINE = os.getenv("TAG_ENGINE", "clip")


# ── GPU 서버 배포 (이미지 생성 · 큐 연동) ─────────────────────
# 여기부터는 **GPU 서버에서만 쓰는 값**이다. ml 컨테이너(CPU)는 건드리지 않는다.
# 교육망 GPU 서버는 EC2 에서 들어오는 길이 막혀 있다 — 그래서 HTTP 로 부르지 못하고
# 이 서버가 **EC2 의 큐에서 꺼내오는** 방향으로 붙는다. worker/README.md 참고.

# a1111 | mock
#
# a1111 은 이미 떠 있는 SD 서버에 넘긴다. 같은 프로세스에 SDXL 을 또 올리면
# VRAM 에 같은 모델이 두 벌 올라간다.
GEN_BACKEND = os.getenv("GEN_BACKEND", "a1111")
SD_URL = os.getenv("SD_URL", "http://127.0.0.1:7860")

# sd-server 는 체크포인트를 **하나만** 들고 뜨고 바꾸지 못한다. 그래서 모델을 늘리려면
# 서버를 늘린다. 쉼표로 여러 대를 적으면 backends 가 /health 를 물어
# 「어느 서버가 어느 repo 를 들고 있는지」 표를 만들고, checkpoint 로 골라 보낸다.
#   예) SD_URLS=http://127.0.0.1:7860,http://127.0.0.1:7861
SD_URLS = [u.strip() for u in os.getenv("SD_URLS", "").split(",") if u.strip()] or [SD_URL]
SD_FLEET_TTL = float(os.getenv("SD_FLEET_TTL", "30"))   # 표를 다시 묻는 주기(초)
SD_TOKEN = os.getenv("SD_TOKEN", "")
GEN_TIMEOUT = float(os.getenv("GEN_TIMEOUT", "90"))    # FE 폴링 상한 120초보다 안쪽이어야 한다

# ── GMS (OpenAI 호환 게이트웨이) ──────────────────────────────
#
# 우리 GPU 와 **나란히** 쓴다. SDXL 은 CLIP 을 텍스트 인코더로 써서 지시가 열 개쯤
# 되면 작은 것부터 밀린다 — 화풍·동작·주변 사람이 사라진다 (2026-09-26 실측).
# 이쪽은 LLM 기반 인코더라 긴 문장을 따라간다.
#
# ⚠️ **시드·네거티브·스텝·cfg 가 없다.** 레지스트리가 `fixed`/`ignored` 로 막고,
#    화면은 그 값을 보고 슬라이더를 잠근다.
#
# 키는 레포 루트 `.env` 에 있다(gitignore 됨). 컨테이너에는 주입해야 한다.
GMS_BASE = os.getenv("GMS_BASE", "").rstrip("/")
GMS_KEY = os.getenv("GMS_KEY", "")
GMS_MODEL = os.getenv("GMS_MODEL", "gpt-image-1-mini")
# ⚠️ **`low` 로 두면 화풍이 안 나온다.** 같은 긴 프롬프트에서 `low` 는 유화처럼
#    뭉개졌고 `medium` 은 픽셀 격자가 또렷했다 (2026-09-26 실측). 11.9s -> 15.2s.
#    비용이 오르므로 바꾸려면 환경변수로 내린다.
GMS_QUALITY = os.getenv("GMS_QUALITY", "medium")
GMS_TIMEOUT = float(os.getenv("GMS_TIMEOUT", "120"))
GEN_LOCAL_DIR = os.getenv("GEN_LOCAL_DIR", "~/server/generated")

# MinIO — 이미지는 큐가 아니라 여기로 다닌다.
# 팀 compose 는 MINIO_USER / MINIO_PASSWORD 라는 이름을 쓴다 (06_Infra/.env.example).
# 둘 다 받아준다 — 이름이 하나 달라서 "키가 틀렸다"를 디버깅하는 일이 실제로 있었다.
MINIO_ACCESS_KEY = os.getenv("MINIO_ACCESS_KEY") or os.getenv("MINIO_USER", "")
MINIO_SECRET_KEY = os.getenv("MINIO_SECRET_KEY") or os.getenv("MINIO_PASSWORD", "")
MINIO_BUCKET = os.getenv("MINIO_BUCKET", "")
MINIO_REGION = os.getenv("MINIO_REGION", "us-east-1")
MINIO_PREFIX = os.getenv("MINIO_PREFIX", "ai/generated")
PRESIGN_EXPIRE = int(os.getenv("PRESIGN_EXPIRE", "3600"))

# ⚠️ 우리가 붙는 주소(MINIO_ENDPOINT)는 터널이라 127.0.0.1 이다.
#    presigned URL 은 서명에 host 가 들어가므로 그 주소로 서명하면 **받는 쪽에서 안 열린다.**
#    BE·FE 가 실제로 여는 주소를 여기 넣어야 URL 이 나간다. 비면 object_key 만 준다.
MINIO_PUBLIC_ENDPOINT = os.getenv("MINIO_PUBLIC_ENDPOINT", "")

# 큐 — EC2 의 RabbitMQ 를 터널로 본다.
BROKER_URL = os.getenv("BROKER_URL", "")
JOB_QUEUE = os.getenv("JOB_QUEUE", "gpu_queue")
RESULT_QUEUE = os.getenv("RESULT_QUEUE", "gpu_result_queue")
RESULT_EXCHANGE = os.getenv("RESULT_EXCHANGE", "")
PREFETCH = int(os.getenv("PREFETCH", "1"))             # GPU 는 하나다. 한 건씩 받는다
AI_BASE_URL = os.getenv("AI_BASE_URL", "http://127.0.0.1:8000")
WORKER_TIMEOUT = float(os.getenv("WORKER_TIMEOUT", "95"))

# 이미지 생성 라우터를 켤지. GPU 서버에서만 1 로 둔다.
ENABLE_GENERATION = os.getenv("ENABLE_GENERATION", "0") == "1"


# 큐를 워커가 선언할지. **기본은 선언하지 않는다(passive).**
#
# 이미 만들어진 큐를 인자가 다른 채로 재선언하면 406 PRECONDITION_FAILED 가 나고,
# 재접속 루프가 영원히 돈다. 큐의 소유자는 EC2(인프라) 쪽이다.
DECLARE_QUEUES = os.getenv("DECLARE_QUEUES", "0") == "1"
