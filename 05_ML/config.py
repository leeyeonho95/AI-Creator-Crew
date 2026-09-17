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

# ── VLM 태거 (실험) ──────────────────────────────────────────
# 주제 하위 태그를 손으로 짜내는 게 끝이 없어서 시험해 본다.
# CLIP 을 대체하는 게 아니라 **나란히 놓고 비교**하는 중이다.
VLM_MODEL = os.getenv("VLM_MODEL", "qwen2.5vl:7b")
VLM_TIMEOUT = float(os.getenv("VLM_TIMEOUT", "180"))

# 엔진 기본값 — clip | hybrid | vlm. 요청이 ?engine= 으로 덮을 수 있다.
#
# ⚠️ **clip 이 기본이다.** hybrid 는 ollama 에 VLM 이 떠 있어야 하는데 ml 컨테이너에는
#    없다. 없는 곳에서 기본으로 켜면 요청마다 연결을 시도하고, 주소가 살아 있되
#    응답이 없으면 VLM_TIMEOUT(180초)까지 붙들린다.
#    AI 서버에 VLM 을 올린 뒤 여기를 hybrid 로 바꾼다 — 코드는 안 바뀐다.
TAG_ENGINE = os.getenv("TAG_ENGINE", "clip")
