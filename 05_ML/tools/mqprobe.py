# -*- coding: utf-8 -*-
"""큐 왕복 프로브 — EC2 게이트웨이 없이 전 구간을 돈다.

`worker/consume.py` 의 회신은 **`reply_to` 를 결과 큐보다 먼저 본다.** 그래서 프로브가
임시 배타 큐를 주면 **`gpu_result_queue` 를 건드리지 않고** 왕복을 확인할 수 있다.
게이트웨이가 붙은 뒤에도 남의 결과를 훔치지 않는다.

    python tools/mqprobe.py --type ops.health
    python tools/mqprobe.py --type image.generate --prompt "a cat" --seed 42
    python tools/mqprobe.py --type image.analyze --input-key ai/generated/phase0/0.png

`--drain-result` 는 `reply_to` 없이 보내 진짜 결과 큐를 읽는다.
**게이트웨이가 생기기 전에만 쓴다** — Spring 이 붙은 뒤에 돌리면 남의 결과를 가져간다.
"""
import argparse
import json
import os
import sys
import time
import uuid

import pika

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import config  # noqa: E402


def build(args) -> dict:
    payload = {}
    if args.type == "image.generate":
        payload = {"prompt": args.prompt, "negative_prompt": args.negative,
                   "steps": args.steps, "cfg_scale": args.cfg, "seed": args.seed,
                   "width": args.width, "height": args.height}
    elif args.type == "image.analyze":
        payload = {"input_key": args.input_key, "artwork_id": args.artwork_id}
    elif args.type.startswith("coach."):
        payload = json.loads(args.payload) if args.payload else {}
    msg = {"job_id": args.job_id, "type": args.type, "payload": payload}
    if args.output_key:
        msg["output_key"] = args.output_key
    if args.deadline_ms:
        msg["deadline_at"] = int(time.time() * 1000) + args.deadline_ms
    return msg


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--type", required=True)
    ap.add_argument("--job-id", default="")
    ap.add_argument("--prompt", default="a watercolor cat, soft light")
    ap.add_argument("--negative", default="")
    ap.add_argument("--steps", type=int, default=10)
    ap.add_argument("--cfg", type=float, default=7.0)
    ap.add_argument("--seed", type=int, default=-1)
    ap.add_argument("--width", type=int, default=512)
    ap.add_argument("--height", type=int, default=512)
    ap.add_argument("--input-key", default="")
    ap.add_argument("--artwork-id", default="")
    ap.add_argument("--output-key", default="")
    ap.add_argument("--payload", default="")
    ap.add_argument("--deadline-ms", type=int, default=0,
                    help="지금부터 N밀리초 뒤가 데드라인. 음수를 주면 만료 경로를 시험한다")
    ap.add_argument("--timeout", type=float, default=120)
    ap.add_argument("--drain-result", action="store_true")
    args = ap.parse_args()
    args.job_id = args.job_id or uuid.uuid4().hex[:12]

    params = pika.URLParameters(config.BROKER_URL)
    params.socket_timeout = 10
    conn = pika.BlockingConnection(params)
    ch = conn.channel()

    if args.drain_result:
        reply_to = None
        ch.queue_declare(queue=config.RESULT_QUEUE, durable=True)
        watch = config.RESULT_QUEUE
    else:
        # 이름을 브로커에 맡기면 amq.gen-* 이 나오는데, 워커 계정의 configure 는
        # ^gpu_ 로 좁혀져 있어 거부된다. **권한을 넓히지 말고 이름을 맞춘다.**
        # exclusive 라 연결이 끊기면 저절로 사라진다.
        watch = "gpu_probe_" + uuid.uuid4().hex[:8]
        ch.queue_declare(queue=watch, exclusive=True)
        reply_to = watch

    msg = build(args)
    ch.basic_publish(
        exchange="", routing_key=config.JOB_QUEUE,
        properties=pika.BasicProperties(content_type="application/json",
                                        correlation_id=args.job_id,
                                        reply_to=reply_to, delivery_mode=2),
        body=json.dumps(msg, ensure_ascii=False).encode("utf-8"))
    print(f"→ {config.JOB_QUEUE} 로 발행  job_id={args.job_id} type={args.type}")

    t0 = time.time()
    while time.time() - t0 < args.timeout:
        m, props, body = ch.basic_get(queue=watch, auto_ack=False)
        if m is None:
            time.sleep(0.25)
            continue
        try:
            out = json.loads(body)
        except Exception:
            ch.basic_nack(m.delivery_tag, requeue=False)   # 못 읽는 건 버린다
            continue
        if out.get("job_id") != args.job_id:
            # 내 것이 아니면 **되돌려 놓는다.** 게이트웨이가 붙은 뒤에도 남의 결과를 훔치지 않는다
            ch.basic_nack(m.delivery_tag, requeue=True)
            time.sleep(0.25)
            continue
        ch.basic_ack(m.delivery_tag)
        took = time.time() - t0
        print(f"← 회신 {took:.1f}초  size={len(body)}B  corr={props.correlation_id}")
        print(json.dumps(out, ensure_ascii=False, indent=1)[:1400])
        conn.close()
        sys.exit(0 if out.get("status") == "success" else 2)

    print(f"✖ {args.timeout}초 안에 회신이 없습니다. 워커가 떠 있습니까?")
    conn.close()
    sys.exit(1)


if __name__ == "__main__":
    main()
