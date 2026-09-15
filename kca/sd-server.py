"""AI 코칭 워크벤치용 로컬 이미지 생성 서버.

A1111(Stable Diffusion WebUI)의 API 일부를 흉내낸다. 그래서 프로토타입의
`a1111` 어댑터가 코드 수정 없이 그대로 붙는다.

모델은 이미 HuggingFace 캐시에 있는 CompVis/stable-diffusion-v1-4 를 쓴다.
`local_files_only=True` 라서 네트워크로 다시 받지 않는다.

실행:
    kca/.venv/Scripts/python.exe kca/sd-server.py
옵션:
    --model <repo|경로>   기본 CompVis/stable-diffusion-v1-4
                          SDXL 도 된다: --model stabilityai/stable-diffusion-xl-base-1.0 --download
    --offload             여유 VRAM 이 적을 때. SDXL 약 10GB -> 4GB
    --port <포트>         기본 7860
    --device cuda|cpu     기본 cuda 가능하면 cuda
    --allow <origin>      CORS 허용 origin. 기본 *

프로토타입 좌측 설정:
    스택 = A1111 / Forge,  주소 = http://127.0.0.1:7860

구현한 엔드포인트
    POST /gms/images          GMS(또는 OpenAI 호환) API 프록시.
                              키는 kca/.env 에만 두고 브라우저로 내보내지 않는다.
    GET  /gms/config          프록시가 설정됐는지 (키는 마스킹해서만 보여준다)
    POST /sdapi/v1/txt2img    로컬 SD 생성. { images:[base64], info:"{...}" }
    (원격 GPU 서버에서 쓸 때는 --host 0.0.0.0 --token <문자열>. 주피터는 gpu-server.ipynb 참고)
    GET  /sdapi/v1/progress   진행률 + 중간 이미지 (프로토타입이 이걸로 미리보기를 띄운다)
    POST /sdapi/v1/interrupt  중단
    GET  /sdapi/v1/sd-models  모델 목록
    GET  /health              살아 있는지
"""

import argparse
import base64
import io
import json
import os
import pathlib
import threading
import time

import requests

import torch
from diffusers import DiffusionPipeline
from flask import Flask, jsonify, request
from flask_cors import CORS

# ── .env 로더 ────────────────────────────────────────────────
# 외부 패키지(python-dotenv) 없이 읽는다. KEY=VALUE 한 줄씩.
def load_env(path):
    if not path.is_file():
        return {}
    out = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        v = v.strip()
        if len(v) >= 2 and v[0] == v[-1] and v[0] in "\"'":
            v = v[1:-1]
        k = k.strip()
        # GMS_key / gms_base 처럼 대소문자가 섞여 들어와도 받는다
        if k.lower().startswith("gms"):
            k = k.upper()
        out[k] = v
    return out


ENV = {}


LOG_PATH = pathlib.Path(__file__).resolve().parent / "api-calls.log"
LOG_LOCK = threading.Lock()


def api_log(**kw):
    """호출 한 건을 JSONL 한 줄로 남긴다.

    🔴 키를 절대 넣지 않는다. 호출부에서 key 를 넘기지 않도록 하고,
    혹시 섞여 들어와도 아래에서 걸러낸다."""
    kw = {k: v for k, v in kw.items() if "key" not in k.lower()}
    kw["ts"] = time.strftime("%Y-%m-%dT%H:%M:%S")
    line = json.dumps(kw, ensure_ascii=False)
    try:
        with LOG_LOCK:                      # 병렬 3장을 동시에 쓰므로 잠근다
            with open(LOG_PATH, "a", encoding="utf-8") as f:
                f.write(line + "\n")
    except OSError as e:
        print("  [log] 기록 실패: %s" % e, flush=True)


def mask(v):
    """키를 로그·응답에 그대로 내보내지 않는다. 명세 §5 로그 키 마스킹."""
    if not v:
        return ""
    return v[:4] + "…" + v[-4:] if len(v) > 12 else "…"


def pick_path(obj, path):
    cur = obj
    for k in path.split("."):
        if cur is None:
            return None
        if isinstance(cur, list):
            try:
                cur = cur[int(k)]
            except (ValueError, IndexError):
                return None
        elif isinstance(cur, dict):
            cur = cur.get(k)
        else:
            return None
    return cur


# ── 진행 상태. /sdapi/v1/progress 가 이걸 읽는다 ──────────────
STATE = {
    "active": False,
    "progress": 0.0,
    "step": 0,
    "steps": 0,
    "started": 0.0,
    "preview": None,     # base64 png
    "interrupt": False,
}
LOCK = threading.Lock()   # 6GB VRAM 이라 생성은 한 번에 하나만


def b64_png(img):
    buf = io.BytesIO()
    img.save(buf, format="PNG")
    return base64.b64encode(buf.getvalue()).decode("ascii")


def build_app(pipe, args):
    app = Flask(__name__)
    # 🔴 allow_headers 를 명시해야 한다.
    # X-Token 은 커스텀 헤더라 브라우저가 **예비요청(OPTIONS)** 을 먼저 보내는데,
    # 허용 목록에 없으면 본 요청이 아예 안 나가고 `Failed to fetch` 로 보인다.
    # 기본값에 기대지 않고 적어둔다 — flask-cors 버전마다 기본이 다르다.
    CORS(app, origins=args.allow,
         allow_headers=["Content-Type", "X-Token"],
         methods=["GET", "POST", "OPTIONS"],
         max_age=600)

    @app.before_request
    def _gate():
        """토큰을 설정했으면 생성 요청에만 요구한다.
        조회(/health · /gms/config)는 막지 않는다 — 연결 확인이 먼저 되어야
        사용자가 무엇이 잘못됐는지 알 수 있다."""
        if not args.token or request.method != "POST":
            return None
        if request.headers.get("X-Token") == args.token:
            return None
        return jsonify(error="토큰이 필요합니다. 프로토타입 좌측에 토큰을 넣으세요"), 401

    @app.get("/health")
    def health():
        return jsonify(ok=True, model=args.model, device=args.device)

    @app.get("/gms/config")
    def gms_config():
        """프록시가 준비됐는지. 키는 마스킹해서만 보여준다."""
        return jsonify(
            configured=bool(ENV.get("GMS_BASE") and ENV.get("GMS_KEY")),
            missing=[k for k in ("GMS_BASE", "GMS_KEY") if not ENV.get(k)],
            base=ENV.get("GMS_BASE", ""),
            path=ENV.get("GMS_PATH", "/images/generations"),
            model=ENV.get("GMS_MODEL", ""),
            pick=ENV.get("GMS_PICK", "data.0.b64_json"),
            key=mask(ENV.get("GMS_KEY", "")),
        )

    @app.post("/gms/images")
    def gms_images():
        """GMS(또는 OpenAI 호환) 이미지 생성 API 프록시.

        브라우저는 프롬프트만 보낸다. 키·주소는 서버의 .env 에서 읽는다.
        응답은 { images:[base64] } 또는 { image_url } 로 정규화해 돌려준다."""
        base = (ENV.get("GMS_BASE") or "").rstrip("/")
        key = ENV.get("GMS_KEY") or ""
        if not base or not key:
            miss = [k for k in ("GMS_BASE", "GMS_KEY") if not ENV.get(k)]
            return jsonify(error=".env 에 " + ", ".join(miss) + " 를 넣으세요",
                           missing=miss), 501

        body_in = request.get_json(force=True, silent=True) or {}
        prompt = (body_in.get("prompt") or "").strip()
        if not prompt:
            return jsonify(error="prompt 가 비었습니다"), 400
        size = body_in.get("size") or "1024x1024"
        seed = body_in.get("seed")

        tpl = ENV.get("GMS_BODY") or '{"model":"{{model}}","prompt":"{{prompt}}","size":"{{size}}","n":1}'
        filled = (tpl
                  .replace("{{prompt}}", json.dumps(prompt)[1:-1])
                  .replace("{{model}}", ENV.get("GMS_MODEL", ""))
                  .replace("{{size}}", str(size))
                  .replace("{{seed}}", str(seed if seed is not None else 0)))
        try:
            payload = json.loads(filled)
        except json.JSONDecodeError as e:
            return jsonify(error="GMS_BODY 가 올바른 JSON 이 아닙니다: %s" % e), 500

        hdr_name = ENV.get("GMS_AUTH_HEADER", "Authorization")
        hdr_fmt = ENV.get("GMS_AUTH_FORMAT", "Bearer {key}")
        headers = {"Content-Type": "application/json", hdr_name: hdr_fmt.format(key=key)}

        url = base + (ENV.get("GMS_PATH") or "/images/generations")
        print(f"  [gms] POST {url}  model={ENV.get('GMS_MODEL','')}  key={mask(key)}", flush=True)
        t0 = time.time()
        try:
            r = requests.post(url, headers=headers, json=payload, timeout=180)
        except requests.RequestException as e:
            # 연결 자체가 안 됐거나 타임아웃. 타임아웃은 요청이 닿았을 수 있어 sent 를 구분한다
            sent = not isinstance(e, (requests.ConnectionError,))
            took = round(time.time() - t0, 2)
            api_log(kind="gms_images", ok=False, status=502, took_sec=took, sent=sent,
                    model=ENV.get("GMS_MODEL", ""), size=size,
                    prompt=prompt[:160], error=str(e)[:200])
            return jsonify(error="GMS 호출 실패: %s" % e,
                           took_sec=took, sent=sent), 502

        took = time.time() - t0
        if r.status_code >= 400:
            # 응답 본문에 키가 섞여 올 수 있으니 잘라서만 넘긴다.
            # 4xx 는 대체로 요청이 거절된 것이고, 5xx 는 처리 중 실패라 과금 여부가 불확실하다
            billed = "unlikely" if r.status_code < 500 else "unknown"
            api_log(kind="gms_images", ok=False, status=r.status_code, took_sec=round(took, 2),
                    sent=True, billed=billed, model=ENV.get("GMS_MODEL", ""), size=size,
                    prompt=prompt[:160], error=r.text[:200])
            return jsonify(error="GMS HTTP %d: %s" % (r.status_code, r.text[:400]),
                           took_sec=round(took, 2), sent=True,
                           billed=billed), r.status_code
        try:
            j = r.json()
        except ValueError:
            api_log(kind="gms_images", ok=False, status=502, took_sec=round(took, 2),
                    sent=True, billed="likely", model=ENV.get("GMS_MODEL", ""), size=size,
                    prompt=prompt[:160], error="JSON 아님: " + r.text[:160])
            return jsonify(error="GMS 응답이 JSON 이 아닙니다: %s" % r.text[:300],
                           took_sec=round(took, 2), sent=True, billed="likely"), 502

        print(f"  [gms] {took:.1f}s  응답 키: {list(j.keys())}", flush=True)
        picked = pick_path(j, ENV.get("GMS_PICK", "data.0.b64_json"))
        if not picked:
            # 200 을 받았는데 경로가 안 맞는 경우다 — **과금은 이미 됐다**
            api_log(kind="gms_images", ok=False, status=502, took_sec=round(took, 2),
                    sent=True, billed="yes", model=ENV.get("GMS_MODEL", ""), size=size,
                    prompt=prompt[:160], response_keys=list(j.keys()),
                    error="GMS_PICK 경로에 이미지 없음")
            return jsonify(error="응답에서 이미지를 못 찾았습니다. GMS_PICK 을 확인하세요",
                           response_keys=list(j.keys()),
                           took_sec=round(took, 2), sent=True, billed="yes"), 502

        # 토큰·비용이 응답에 오면 함께 남긴다 (gpt-image 계열은 usage 를 준다)
        usage = j.get("usage") if isinstance(j, dict) else None
        api_log(kind="gms_images", ok=True, status=200, took_sec=round(took, 2), sent=True,
                billed="yes", model=ENV.get("GMS_MODEL", ""), size=size,
                prompt=prompt[:160], bytes=len(picked) if isinstance(picked, str) else 0,
                usage=usage, response_keys=list(j.keys()))

        if isinstance(picked, str) and picked.startswith("http"):
            return jsonify(image_url=picked, took_sec=round(took, 2), response_keys=list(j.keys()))
        return jsonify(images=[picked], took_sec=round(took, 2), response_keys=list(j.keys()))

    @app.get("/sdapi/v1/sd-models")
    def models():
        if pipe is None:
            return jsonify([])
        return jsonify([{ "title": args.model, "model_name": args.model, "hash": None }])

    @app.get("/sdapi/v1/progress")
    def progress():
        # A1111 응답 형태를 맞춘다. skip_current_image=false 면 중간 이미지를 함께 준다
        skip = request.args.get("skip_current_image", "false").lower() == "true"
        with LOCK if False else _null():   # 진행 조회는 락을 잡지 않는다
            p = STATE["progress"]
            elapsed = time.time() - STATE["started"] if STATE["active"] else 0.0
            eta = (elapsed / p - elapsed) if (STATE["active"] and p > 0.02) else 0.0
            return jsonify({
                "progress": p,
                "eta_relative": eta,
                "state": { "job_count": 1 if STATE["active"] else 0,
                           "sampling_step": STATE["step"], "sampling_steps": STATE["steps"],
                           "interrupted": STATE["interrupt"] },
                "current_image": None if skip else STATE["preview"],
                "textinfo": None,
            })

    @app.post("/sdapi/v1/interrupt")
    def interrupt():
        STATE["interrupt"] = True
        return jsonify(ok=True)

    @app.post("/sdapi/v1/txt2img")
    def txt2img():
        body = request.get_json(force=True, silent=True) or {}
        prompt = (body.get("prompt") or "").strip()
        if not prompt:
            return jsonify(error="prompt 가 비었습니다"), 400

        if pipe is None:
            return jsonify(error="--no-model 로 떠서 로컬 생성은 못 합니다. /gms/images 를 쓰세요"), 501

        negative = body.get("negative_prompt") or ""
        steps = int(body.get("steps") or 20)
        width = int(body.get("width") or 512)
        height = int(body.get("height") or 512)
        cfg = float(body.get("cfg_scale") or 7.0)
        seed = int(body.get("seed") if body.get("seed") is not None else -1)
        if seed < 0:
            seed = int(torch.randint(0, 2**31 - 1, (1,)).item())

        # 8의 배수로 맞춘다. 아니면 unet 이 거부한다
        width, height = (width // 8) * 8, (height // 8) * 8

        # 프로토타입은 세트 비교로 2~3장을 **동시에** 요청한다.
        # 전에는 blocking=False 라 두 번째부터 즉시 429 로 거부돼 「생성 실패」가 떴다.
        # 줄을 세워 차례로 처리한다 — GPU 는 하나뿐이라 어차피 순차 실행이다.
        if not LOCK.acquire(timeout=600):
            return jsonify(error="앞선 생성이 너무 오래 걸립니다. 잠시 후 다시 시도하세요"), 503
        try:
            STATE.update(active=True, progress=0.0, step=0, steps=steps,
                         started=time.time(), preview=None, interrupt=False)

            gen = torch.Generator(device=args.device).manual_seed(seed)

            def on_step(pipe_self, i, t, kw):
                # 진행률 갱신. 중간 미리보기는 VAE 디코드가 비싸서 몇 스텝마다만 만든다
                STATE["step"] = i + 1
                STATE["progress"] = min(1.0, (i + 1) / max(1, steps))
                if STATE["interrupt"]:
                    raise KeyboardInterrupt("사용자 중단")
                if args.preview_every > 0 and ((i + 1) % args.preview_every == 0):
                    try:
                        lat = kw["latents"]
                        with torch.no_grad():
                            img = pipe.vae.decode(
                                lat / pipe.vae.config.scaling_factor, return_dict=False
                            )[0]
                        img = pipe.image_processor.postprocess(img.detach(), output_type="pil")[0]
                        STATE["preview"] = b64_png(img)
                    except Exception:
                        pass   # 미리보기 실패가 생성을 막지 않는다
                return kw

            t0 = time.time()
            try:
                out = pipe(
                    prompt=prompt, negative_prompt=negative or None,
                    num_inference_steps=steps, guidance_scale=cfg,
                    width=width, height=height, generator=gen,
                    callback_on_step_end=on_step,
                    callback_on_step_end_tensor_inputs=["latents"],
                )
            except KeyboardInterrupt:
                return jsonify(error="중단되었습니다"), 499

            img = out.images[0]
            took = time.time() - t0
            info = {
                "prompt": prompt, "negative_prompt": negative, "seed": seed,
                "steps": steps, "cfg_scale": cfg, "width": width, "height": height,
                "sd_model_name": args.model, "took_sec": round(took, 2),
            }
            print(f"  생성 완료 {took:.1f}s  seed={seed}  {width}x{height}  steps={steps}", flush=True)
            api_log(kind="local_sd", ok=True, status=200, took_sec=round(took, 2),
                    model=args.model, size="%dx%d" % (width, height), steps=steps,
                    seed=seed, prompt=prompt[:160])
            return jsonify(images=[b64_png(img)], parameters=body, info=json.dumps(info))
        finally:
            STATE.update(active=False, progress=0.0, step=0, preview=None)
            LOCK.release()

    return app


class _null:
    def __enter__(self): return None
    def __exit__(self, *a): return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="CompVis/stable-diffusion-v1-4")
    ap.add_argument("--port", type=int, default=7860)
    ap.add_argument("--device", default=None, choices=[None, "cuda", "cpu"])
    ap.add_argument("--allow", default="*", help="CORS 허용 origin")
    ap.add_argument("--host", default="127.0.0.1",
                    help="바인딩 주소. 원격에서 부르려면 0.0.0.0. "
                         "🔴 이 API 에는 인증이 없으니 --token 을 함께 쓴다")
    ap.add_argument("--token", default=None,
                    help="설정하면 생성 요청에 X-Token 헤더가 필요하다")
    ap.add_argument("--preview-every", type=int, default=4,
                    help="몇 스텝마다 중간 미리보기를 만들지. 0 이면 안 만든다")
    ap.add_argument("--offload", action="store_true",
                    help="model CPU offload. 여유 VRAM 이 적을 때 SDXL 을 약 4GB 로 돌린다")
    ap.add_argument("--download", action="store_true",
                    help="캐시에 없으면 내려받는다. 기본은 캐시만 쓴다")
    ap.add_argument("--no-model", action="store_true",
                    help="SD 모델을 올리지 않는다. GMS 프록시만 쓸 때")
    ap.add_argument("--env", default=None, help=".env 경로. 기본은 이 파일과 같은 폴더")
    args = ap.parse_args()

    global ENV
    here = pathlib.Path(__file__).resolve().parent          # kca/
    cands = [pathlib.Path(args.env)] if args.env else [here / ".env", here.parent / ".env"]
    loaded = []
    for c in cands:
        got = load_env(c)
        if got:
            # 먼저 찾은 파일이 우선. 뒤 파일은 빈 값만 채운다
            for k, v in got.items():
                ENV.setdefault(k, v)
            loaded.append(str(c))
    ENV.update({k.upper(): v for k, v in os.environ.items() if k.upper().startswith("GMS_")})

    print(".env 탐색: " + (", ".join(loaded) if loaded else "찾은 파일 없음"))
    missing = [k for k in ("GMS_BASE", "GMS_KEY") if not ENV.get(k)]
    if missing:
        print("  ⚠ GMS 프록시 미설정 — 빠진 항목: " + ", ".join(missing))
        print("     .env 에 아래를 넣으면 /gms/images 가 동작한다")
        print("       GMS_BASE=https://<gms-host>/v1")
        print("       GMS_KEY=<발급받은 키>")
    else:
        print(f"  GMS_BASE={ENV['GMS_BASE']}  GMS_MODEL={ENV.get('GMS_MODEL','(미지정)')}  "
              f"GMS_KEY={mask(ENV['GMS_KEY'])}")

    if args.no_model:
        args.device = "-"
        app = build_app(None, args)
        print(f"\n준비됨 (프록시 전용) → http://127.0.0.1:{args.port}")
        print("프로토타입 좌측: 스택 = GMS, 주소 = "
              f"http://127.0.0.1:{args.port}\n")
        print(f"API 호출 기록 → {LOG_PATH}", flush=True)
        if args.host != "127.0.0.1" and not args.token:
            print("  ⚠ 인증 없이 외부에 열었다. --token 을 쓰는 편이 안전하다", flush=True)
        app.run(host=args.host, port=args.port, threaded=True)
        return

    args.device = args.device or ("cuda" if torch.cuda.is_available() else "cpu")
    dtype = torch.float16 if args.device == "cuda" else torch.float32

    print(f"모델 로드: {args.model}")
    print(f"  device={args.device}  dtype={dtype}")
    if args.device == "cpu":
        print("  ⚠ CPU 모드는 512px 20스텝에 1~3분 걸린다. 검증 반복에는 답답하다")

    # DiffusionPipeline 은 model_index.json 을 읽어 알맞은 클래스를 고른다.
    # 그래서 SD 1.x 와 SDXL 을 같은 코드로 받는다 (SDXL 은 텍스트 인코더가 둘이다)
    kw = dict(dtype=dtype,            # diffusers 0.40+ 는 torch_dtype 이 deprecated
              local_files_only=not args.download)
    if "xl" not in args.model.lower():
        # safety_checker 는 SD 1.x 전용 인자다. SDXL 에 주면 경고가 난다
        kw.update(safety_checker=None, requires_safety_checker=False)

    pipe = DiffusionPipeline.from_pretrained(args.model, **kw)
    print(f"  파이프라인: {type(pipe).__name__}")

    if args.device == "cuda" and args.offload:
        # 쓰는 블록만 GPU 에 올린다. SDXL 이 약 10GB -> 4GB 로 내려간다.
        # 장당 몇 초 느려지지만 여유가 적은 공용 서버에서는 이쪽이 안전하다
        pipe.enable_model_cpu_offload()
        print("  model CPU offload 켜짐")
    else:
        pipe = pipe.to(args.device)

    pipe.set_progress_bar_config(disable=True)
    if args.device == "cuda":
        # VRAM 대응. offload 와 함께 써도 무해하다
        pipe.enable_attention_slicing()
        try:
            pipe.enable_vae_slicing()
        except Exception:
            pass
        try:
            print(f"  VRAM: {torch.cuda.get_device_properties(0).total_memory/1024**3:.1f}GB "
                  f"({torch.cuda.get_device_name(0)})")
        except Exception:
            pass

    app = build_app(pipe, args)
    print(f"\n준비됨 → http://127.0.0.1:{args.port}")
    print("프로토타입 좌측: 스택 = A1111 / Forge,  주소 = "
          f"http://127.0.0.1:{args.port}\n")
    print(f"API 호출 기록 → {LOG_PATH}", flush=True)
    if args.host != "127.0.0.1" and not args.token:
        print("  ⚠ 인증 없이 외부에 열었다. --token 을 쓰는 편이 안전하다", flush=True)
    app.run(host=args.host, port=args.port, threaded=True)


if __name__ == "__main__":
    main()
