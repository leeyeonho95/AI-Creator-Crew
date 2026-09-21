# AI 서버 — 태깅. CPU 전용.
#
# compose 가 이 컨테이너에 **메모리 2GB** 를 준다. GPU 는 없다.
# 그래서 torch 도 CPU 빌드를 받는다 — GPU 빌드는 그 자체로 2GB 를 넘는다.
FROM python:3.11-slim

WORKDIR /app

# 모델 가중치를 이미지 안에 굽지 않는다. 볼륨에 캐시해 재빌드를 가볍게 유지한다
ENV HF_HOME=/models \
    PYTHONUNBUFFERED=1 \
    TOKENIZERS_PARALLELISM=false \
    OMP_NUM_THREADS=2

COPY requirements.txt requirements-model.txt ./
RUN pip install --no-cache-dir -r requirements.txt && \
    pip install --no-cache-dir -r requirements-model.txt \
      --extra-index-url https://download.pytorch.org/whl/cpu

# app.py 가 세 패키지를 전부 import 한다. 하나라도 빠지면 ModuleNotFoundError 로 즉사한다 —
# 이미지는 빌드에 성공하고 기동에서만 죽으므로, 만든 사람은 알아채기 어렵다.
# generation 라우터는 ENABLE_GENERATION 으로 꺼져 있어도 **import 자체는 일어난다.**
COPY config.py auth.py app.py storage.py ./
COPY tagging ./tagging
COPY coaching ./coaching
COPY generation ./generation

# 컨테이너 네트워크 안에서만 부른다. 호스트 포트는 compose 가 열지 않는다
EXPOSE 8000

# 첫 요청이 모델 로딩을 기다리지 않도록 뜰 때 한 번 올려둔다.
# 실패해도 서버는 뜬다 — /health 로 loaded 를 확인할 수 있다.
HEALTHCHECK --interval=30s --timeout=5s --start-period=120s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8000/health',timeout=3).status==200 else 1)"

CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8000", "--workers", "1"]
