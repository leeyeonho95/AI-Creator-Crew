# -*- coding: utf-8 -*-
"""AI 서버 — 진입점.

기능마다 패키지를 하나씩 두고 여기서는 **라우터를 모으기만** 한다.
    tagging/   자동 태깅   (화풍·주제·유해)
    coaching/  AI 코칭     (되묻기 · 한->영 변환 · 프롬프트 조립)

DB 에 직접 붙지 않는다 (compose 가 접속정보를 주지 않는다).

실행
    uvicorn app:app --host 0.0.0.0 --port 8000
    MODEL_BACKEND=mock 이면 모델 없이 뜬다 — BE 가 연동만 먼저 할 때 쓴다.
"""
from fastapi import FastAPI

import config
from coaching import router as coaching_router
from generation import router as generation_router
from tagging import router as tagging_router

app = FastAPI(title="aI love it — AI 서버", version=config.SCHEMA_VERSION)

if config.ALLOW_CORS:
    from fastapi.middleware.cors import CORSMiddleware
    app.add_middleware(CORSMiddleware, allow_origins=["*"],
                       allow_methods=["GET", "POST", "OPTIONS"],
                       allow_headers=["Content-Type", "X-Internal-Key"], max_age=600)

app.include_router(tagging_router.router)
app.include_router(coaching_router.router)

# 이미지 생성은 GPU 서버에서만 켠다. ml 컨테이너(CPU 2GB)에는 그릴 것이 없다.
if config.ENABLE_GENERATION:
    app.include_router(generation_router.router)


@app.get("/health")
def health():
    return {"ok": True, "schema_version": config.SCHEMA_VERSION,
            "backend": config.BACKEND, "loaded": tagging_router.loaded(),
            "llm": {"url": config.OLLAMA_URL, "model": config.OLLAMA_MODEL}}
