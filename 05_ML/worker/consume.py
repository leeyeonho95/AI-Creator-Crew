# -*- coding: utf-8 -*-
"""큐 컨슈머 — EC2 의 RabbitMQ 에서 작업을 꺼내 로컬 FastAPI 로 넘긴다.

    EC2 Spring --(gpu_queue)--> RabbitMQ --[터널]--> 이 워커
                                                      |  http://127.0.0.1:8000
                                                      v
                                                   FastAPI (태깅·코칭·생성)
                                                      |  큰 것은 MinIO 로
    EC2 Spring <--(gpu_result_queue)-- RabbitMQ <-----+

**왜 큐인가.** 교육망 GPU 서버는 EC2 에서 들어오는 길이 막혀 있다(실측).
HTTP 로 부르려면 리버스 터널이 필요한데, 그러면 터널이 끊긴 동안 요청이 그냥 사라진다.
큐는 끊긴 동안 쌓여 있다가 붙으면 이어서 처리한다.

실행
    python -m worker.consume

⚠️ 긴 작업과 heartbeat
    1024px 생성은 실측 8.6초다. 이걸 콜백 안에서 그냥 기다리면 pika 가 heartbeat 를
    못 보낸다. 브로커는 죽은 줄 알고 연결을 끊고, 작업은 끝났는데 ack 를 못 해서
    **다시 배달된다.** 그래서 일은 딴 스레드에서 하고, ack·회신만
    add_callback_threadsafe 로 IO 스레드에 되돌린다.
"""
import json
import logging
import signal
import threading
import time
import traceback
from datetime import datetime, timezone

import httpx
import pika

import config
from .routes import ROUTES

log = logging.getLogger("worker")

STOP = threading.Event()
INFLIGHT = set()            # 진행 중 스레드. 드레인할 때 기다린다
_STATE = {"conn": None, "ch": None}


# ── 오류 어휘 ────────────────────────────────────────────────
# BE 가 분기하는 값이다. 문장이 아니라 **코드**로 준다 —
# 메시지 문구를 고치는 순간 BE 분기가 깨지면 안 된다.
E_UNSUPPORTED = "UNSUPPORTED_TYPE"
E_BAD_REQUEST = "BAD_REQUEST"
E_EXPIRED = "EXPIRED"
E_TIMEOUT = "TIMEOUT"
E_SD_UNAVAILABLE = "SD_UNAVAILABLE"
E_SD_ERROR = "SD_ERROR"
E_STORAGE = "STORAGE_FAILED"
E_INTERNAL = "INTERNAL"


class JobError(RuntimeError):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code
        self.message = message


# ── 로컬 FastAPI 호출 ────────────────────────────────────────
def _headers():
    return {"X-Internal-Key": config.INTERNAL_KEY} if config.INTERNAL_KEY else {}


def _analyze_files(payload: dict):
    """/analyze 는 multipart 로 받는다. 이미지를 어떤 모양으로 줬든 맞춰준다.

    `input_key` 면 우리가 MinIO 에서 내려받아 실어 보낸다 —
    버킷을 공개로 열지 않고도 되고, 주소를 서명할 필요도 없다.
    """
    import storage

    data, files = {}, None
    if payload.get("artwork_id"):
        data["artwork_id"] = str(payload["artwork_id"])

    key = payload.get("input_key")
    if key:
        try:
            blob = storage.get_bytes(key)
        except Exception as e:
            raise JobError(E_STORAGE, "MinIO 에서 못 가져왔습니다 (%s): %s" % (key, e))
        files = {"file": (key.rsplit("/", 1)[-1], blob, "application/octet-stream")}
    elif payload.get("image_url"):
        data["image_url"] = payload["image_url"]
    elif payload.get("image_b64"):
        import base64
        files = {"file": ("upload.png", base64.b64decode(payload["image_b64"]), "image/png")}
    else:
        raise JobError(E_BAD_REQUEST, "input_key · image_url · image_b64 중 하나가 필요합니다")
    return data, files


def call_local(job_type: str, payload: dict) -> dict:
    """표에 있는 경로만 부른다. 결과 JSON 을 그대로 돌려준다."""
    if job_type not in ROUTES:
        raise JobError(E_UNSUPPORTED, "모르는 작업 종류입니다: %s (가능: %s)"
                       % (job_type, ", ".join(sorted(ROUTES))))
    method, path, kind = ROUTES[job_type]
    url = config.AI_BASE_URL.rstrip("/") + path

    try:
        with httpx.Client(timeout=config.WORKER_TIMEOUT) as c:
            if kind == "json":
                r = c.request(method, url, json=payload, headers=_headers())
            elif kind == "form":
                data, files = _analyze_files(payload)
                r = c.request(method, url, data=data, files=files, headers=_headers())
            else:
                r = c.request(method, url, params=payload, headers=_headers())
    except httpx.TimeoutException as e:
        raise JobError(E_TIMEOUT, "AI 서버 응답 시간 초과: %s" % e)
    except httpx.HTTPError as e:
        raise JobError(E_INTERNAL, "AI 서버에 못 붙었습니다: %s" % e)

    if r.status_code >= 400:
        detail = r.text[:300]
        try:
            detail = r.json().get("detail", detail)
        except Exception:
            pass
        code = E_SD_UNAVAILABLE if r.status_code == 502 else (
            E_BAD_REQUEST if r.status_code < 500 else E_SD_ERROR)
        raise JobError(code, "AI 서버 %d: %s" % (r.status_code, detail))

    out = r.json()

    # 생성은 200 이어도 업로드가 깨졌을 수 있다. 그림은 디스크에 남아 있으므로
    # **경로를 메시지에 실어** 나중에 손으로 올릴 수 있게 한다.
    if job_type == "image.generate" and not out.get("stored", False):
        paths = [i.get("local_path", "") for i in out.get("images", [])]
        raise JobError(E_STORAGE, "%s (로컬 보관: %s)"
                       % (out.get("warning") or "업로드 실패", ", ".join(p for p in paths if p)))
    return out


# ── 데드라인 ─────────────────────────────────────────────────
def _expired(deadline) -> bool:
    """이미 지난 작업인가.

    터널이 한참 끊겼다 붙으면 밀린 메시지가 쏟아진다. 사용자는 이미 화면을 떠났는데
    GPU 는 그걸 전부 태운다. **시작 직전에 한 번 보는 것이 유일한 방어선이다.**
    """
    if not deadline:
        return False
    try:
        if isinstance(deadline, (int, float)):
            end = float(deadline) / 1000.0
        else:
            end = datetime.fromisoformat(
                str(deadline).replace("Z", "+00:00")).timestamp()
    except Exception:
        return False        # 못 읽는 값 때문에 작업을 버리지는 않는다
    return time.time() > end


# ── 메시지 처리 ──────────────────────────────────────────────
def _publish(ch, props, body: dict):
    """회신. reply_to 가 있으면 거기로, 없으면 결과 큐로."""
    target = (props.reply_to or "").strip()
    exchange, key = ("", target) if target else (config.RESULT_EXCHANGE, config.RESULT_QUEUE)
    ch.basic_publish(
        exchange=exchange, routing_key=key,
        properties=pika.BasicProperties(
            content_type="application/json",
            correlation_id=props.correlation_id,
            delivery_mode=2,          # 브로커가 재시작해도 결과가 남는다
        ),
        body=json.dumps(body, ensure_ascii=False).encode("utf-8"),
    )


def _work(conn, ch, method, props, raw: bytes):
    """딴 스레드. 여기서 기다려야 heartbeat 가 산다."""
    t0 = time.time()
    job_id, job_type = "", ""
    try:
        msg = json.loads(raw.decode("utf-8"))
        job_id = str(msg.get("job_id") or msg.get("jobId") or props.correlation_id or "")
        job_type = str(msg.get("type") or "")
        payload = dict(msg.get("payload") or {})

        if _expired(msg.get("deadline_at")):
            raise JobError(E_EXPIRED, "데드라인이 지난 작업입니다 — GPU 를 쓰지 않고 버립니다")

        if job_type == "image.generate":
            # 저장 위치는 BE 가 정한다. 같은 job_id 가 재배달돼도 같은 키를 덮어써 멱등하다
            if msg.get("output_key") and not payload.get("object_key"):
                payload["object_key"] = msg["output_key"]
            if payload.get("output_key") and not payload.get("object_key"):
                payload["object_key"] = payload.pop("output_key")
            payload.setdefault("job_id", job_id)

        log.info("작업 %s %s 시작", job_type, job_id)
        result = call_local(job_type, payload)
        out = {"job_id": job_id, "type": job_type, "status": "success",
               "result": result, "error_code": None, "message": None,
               "elapsed_ms": int((time.time() - t0) * 1000)}
        log.info("작업 %s %s 완료 %dms", job_type, job_id, out["elapsed_ms"])
    except JobError as e:
        out = {"job_id": job_id, "type": job_type, "status": "error",
               "result": None, "error_code": e.code, "message": e.message[:400],
               "elapsed_ms": int((time.time() - t0) * 1000)}
        log.error("작업 %s %s 실패 [%s] %s", job_type, job_id, e.code, e.message[:200])
    except Exception as e:
        out = {"job_id": job_id, "type": job_type, "status": "error",
               "result": None, "error_code": E_INTERNAL,
               "message": ("%s: %s" % (type(e).__name__, e))[:400],
               "elapsed_ms": int((time.time() - t0) * 1000)}
        log.error("작업 %s %s 실패 [INTERNAL] %s", job_type, job_id, str(e)[:200])
        log.debug(traceback.format_exc())

    def finish():
        # 실패도 ack 한다. requeue 하면 같은 메시지가 영원히 돌며 GPU 를 먹는다 —
        # 실패는 **결과로 알린다.** 다시 돌릴지는 BE 가 정할 일이다.
        try:
            _publish(ch, props, out)
        except Exception:
            log.exception("결과 회신 실패")
        try:
            ch.basic_ack(method.delivery_tag)
        except Exception:
            log.exception("ack 실패")

    try:
        conn.add_callback_threadsafe(finish)
    finally:
        INFLIGHT.discard(threading.current_thread())


def on_message(conn):
    def _cb(ch, method, props, raw):
        t = threading.Thread(target=_work, args=(conn, ch, method, props, raw), daemon=True)
        INFLIGHT.add(t)
        t.start()
    return _cb


# ── 종료 ─────────────────────────────────────────────────────
def _drain(signum, _frame):
    """SIGTERM — 받던 것만 끝내고 내려간다.

    진행 중인 생성을 그냥 죽이면 **ack 를 못 한 채로 끊겨 같은 잡을 GPU 가 두 번 태운다.**
    새 메시지만 막고, 하던 것은 끝까지 간다.
    """
    if STOP.is_set():
        return
    STOP.set()
    log.info("신호 %s — 새 작업을 받지 않고 진행 중 %d건을 마칩니다", signum, len(INFLIGHT))
    conn, ch = _STATE.get("conn"), _STATE.get("ch")
    if conn is not None and ch is not None:
        try:
            conn.add_callback_threadsafe(ch.stop_consuming)
        except Exception:
            pass


# ── 연결 · 재접속 ────────────────────────────────────────────
def run_once():
    params = pika.URLParameters(config.BROKER_URL)
    params.heartbeat = 60
    params.blocked_connection_timeout = 120
    params.socket_timeout = 10

    conn = pika.BlockingConnection(params)
    ch = conn.channel()
    _STATE["conn"], _STATE["ch"] = conn, ch

    # 큐는 **우리가 만들지 않는다.** 이미 있는 큐를 인자가 다른 채로 재선언하면
    # 406 PRECONDITION_FAILED 가 나고 재접속 루프가 영원히 돈다. 소유자는 EC2 다.
    if config.DECLARE_QUEUES:
        ch.queue_declare(queue=config.JOB_QUEUE, durable=True)
        if not config.RESULT_EXCHANGE:
            ch.queue_declare(queue=config.RESULT_QUEUE, durable=True)
    else:
        ch.queue_declare(queue=config.JOB_QUEUE, passive=True)

    ch.basic_qos(prefetch_count=config.PREFETCH)
    ch.basic_consume(queue=config.JOB_QUEUE, on_message_callback=on_message(conn))

    log.info("연결됨 — %s 에서 작업을 기다립니다 (prefetch=%d, 결과 -> %s)",
             config.JOB_QUEUE, config.PREFETCH, config.RESULT_QUEUE)
    try:
        ch.start_consuming()
    finally:
        deadline = time.time() + config.WORKER_TIMEOUT
        while INFLIGHT and time.time() < deadline:
            conn.process_data_events(time_limit=0.5)
        try:
            conn.close()
        except Exception:
            pass
        _STATE["conn"] = _STATE["ch"] = None


def main():
    logging.basicConfig(level=logging.INFO,
                        format="%(asctime)s %(levelname)s %(name)s | %(message)s")
    # pika 는 소켓 상태를 INFO 로 다 찍는다. 재접속 한 번에 일곱 줄이 나와
    # 정작 우리 로그가 묻힌다. 경고부터만 본다.
    logging.getLogger("pika").setLevel(logging.WARNING)

    if not config.BROKER_URL:
        raise SystemExit("BROKER_URL 이 비어 있습니다. ~/server/.env 를 읽고 실행하세요")

    signal.signal(signal.SIGTERM, _drain)
    signal.signal(signal.SIGINT, _drain)

    # 터널이 끊겼다 붙는 일이 잦다. 죽지 않고 계속 다시 붙는다 —
    # tunnel-loop.sh 가 SSH 에 하는 것과 같다.
    delay = 2
    while not STOP.is_set():
        try:
            run_once()
            if STOP.is_set():
                break
            delay = 2
        except Exception as e:
            if STOP.is_set():
                break
            log.error("연결 끊김 (%s: %s) — %d초 뒤 재시도",
                      type(e).__name__, str(e)[:200], delay)
            time.sleep(delay)
            delay = min(delay * 2, 60)
    log.info("종료합니다")


if __name__ == "__main__":
    main()
