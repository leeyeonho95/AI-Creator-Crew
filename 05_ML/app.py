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
import threading
from contextlib import asynccontextmanager

from fastapi import FastAPI

import config
from coaching import router as coaching_router
from generation import router as generation_router
from tagging import router as tagging_router

def _warm_up() -> None:
    """모델을 미리 올린다. **기동을 막지 않는다.**

    지연 적재(`tagging/router.py` 의 `tagger()`)에는 이유가 있다 — 뜰 때 올리면 모델을
    못 받는 환경에서 서버가 아예 못 뜬다. 그 성질을 지키면서 첫 요청의 부담만 덜려고
    **별도 스레드**에서 올린다. 실패해도 삼킨다. 그러면 원래대로 첫 요청이 올린다.

    이게 없으면 첫 `/analyze` 가 1.7GB 다운로드까지 떠안는다. 그 요청은 BE 의
    `AiAnalysisWorker` 가 **2분 리스**로 집은 잡이라, 다운로드가 리스를 넘기면 잡이 다시
    잡혀 같은 다운로드를 또 한다. 실측으로 첫 적재가 수 분이라 실제로 일어난다.

    `MODEL_BACKEND=mock` 이면 올릴 것이 없어 즉시 끝난다.
    """
    try:
        tagging_router.tagger()
    except Exception as exc:                      # noqa: BLE001 - 기동을 막지 않는 것이 요점
        print(f"[warmup] 모델 미리 올리기 실패 — 첫 요청 때 다시 시도한다: {exc}", flush=True)


@asynccontextmanager
async def lifespan(_: FastAPI):
    threading.Thread(target=_warm_up, name="tagger-warmup", daemon=True).start()
    yield


app = FastAPI(title="aI love it — AI 서버", version=config.SCHEMA_VERSION, lifespan=lifespan)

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
