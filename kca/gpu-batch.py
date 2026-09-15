"""선택지 보기 이미지 배치 — GPU 서버용 스크립트.

주피터 커널 등록 없이 터미널에서 바로 돌린다. 노트북(gpu-samples.ipynb)과 같은 일을 하는데
커널 문제에 걸리지 않고, **20분 배치 중 브라우저가 끊겨도 죽지 않는다.**

같은 폴더에 `samples-plan.json` 을 올려둔다. 로컬에서 이렇게 뽑은 것이다.
    python kca/build-samples.py --export kca/samples-plan.json --size 1024
사전을 서버에 복사하지 않는다 — 프로토타입 HTML 이 단일 출처다.

쓰는 법
    ~/sdenv2/bin/python gpu-batch.py --device 1 --test     # 한 장만. 품질·소요 확인
    nohup ~/sdenv2/bin/python gpu-batch.py --device 1 > batch.log 2>&1 &
    tail -f batch.log                                      # Ctrl+C 는 보기만 중단

이미 만든 파일은 건너뛴다. 중간에 끊겨도 다시 돌리면 이어서 한다.
"""

import argparse
import json
import os
import pathlib
import shutil
import sys
import time

HERE = pathlib.Path(__file__).resolve().parent


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--device", required=True,
                    help="배정받은 GPU 번호. 공용 서버이므로 남의 device 를 쓰지 않는다")
    ap.add_argument("--plan", default=str(HERE / "samples-plan.json"))
    ap.add_argument("--out", default=str(HERE / "samples"))
    ap.add_argument("--model", default="stabilityai/stable-diffusion-xl-base-1.0")
    ap.add_argument("--offload", choices=["auto", "on", "off"], default="auto",
                    help="여유 VRAM 이 12GB 미만이면 auto 가 켠다")
    ap.add_argument("--test", action="store_true", help="한 장만 만들고 끝낸다")
    ap.add_argument("--keep-full", action="store_true", help="원본 png 도 남긴다")
    ap.add_argument("--zip", action="store_true", default=True)
    a = ap.parse_args()

    # 🔴 torch 를 import 하기 전에 설정해야 적용된다
    os.environ["CUDA_VISIBLE_DEVICES"] = str(a.device)

    import torch
    if not torch.cuda.is_available():
        sys.exit("CUDA 를 못 쓴다. ~/sdenv2/bin/python 으로 돌렸는지 확인하라 "
                 "(기본 python 의 torch 는 cu130 빌드라 V100 에서 못 돈다)")
    if "sm_70" not in torch.cuda.get_arch_list():
        sys.exit("이 torch 빌드에 sm_70 이 없다 — V100 에서 커널이 없다. cu121 빌드를 쓴다")

    print("torch", torch.__version__, "· cuda", torch.version.cuda, flush=True)
    print("device", torch.cuda.get_device_name(0), torch.cuda.get_device_capability(0), flush=True)
    free, total = torch.cuda.mem_get_info(0)
    print(f"여유 {free/1e9:.1f} / {total/1e9:.1f} GB", flush=True)

    plan_path = pathlib.Path(a.plan)
    if not plan_path.is_file():
        sys.exit("계획 JSON 이 없다: %s" % plan_path)
    plan = json.loads(plan_path.read_text(encoding="utf-8"))
    items = plan["items"]
    print(f"계획 {len(items)}건 · {plan['size']}px · {plan['steps']}steps "
          f"· cfg {plan['cfg_scale']}", flush=True)

    offload = (free < 12e9) if a.offload == "auto" else (a.offload == "on")
    print("offload", offload, flush=True)

    from diffusers import StableDiffusionXLPipeline
    print("모델 로드 중 (처음이면 약 7GB 내려받는다)", flush=True)
    pipe = StableDiffusionXLPipeline.from_pretrained(
        a.model, torch_dtype=torch.float16, variant="fp16", use_safetensors=True)
    pipe.set_progress_bar_config(disable=True)   # 91번 찍히면 로그가 덮인다
    if offload:
        pipe.enable_model_cpu_offload()          # 쓰는 블록만 GPU 에 올린다
    else:
        pipe = pipe.to("cuda")
    pipe.enable_vae_slicing()                    # 1024px VAE 디코드 메모리를 줄인다
    free, _ = torch.cuda.mem_get_info(0)
    print(f"로드 후 여유 {free/1e9:.1f} GB", flush=True)

    OUT = pathlib.Path(a.out)
    THUMB = plan["thumb_px"]
    todo = items[:1] if a.test else items

    done, fail, t_all = [], [], time.time()
    for n, it in enumerate(todo, 1):
        path = OUT / it["file"]
        if path.exists() and not a.test:
            done.append(it["term"])
            continue
        path.parent.mkdir(parents=True, exist_ok=True)
        t0 = time.time()
        try:
            img = pipe(it["prompt"], num_inference_steps=plan["steps"],
                       guidance_scale=plan["cfg_scale"],
                       width=plan["size"], height=plan["size"],
                       generator=torch.Generator("cuda").manual_seed(it["seed"])).images[0]
            if a.keep_full:
                img.save(path.with_suffix(".full.png"))
            th = img.copy()
            th.thumbnail((THUMB, THUMB))
            th.convert("RGB").save(path, "JPEG", quality=86, optimize=True)
            done.append(it["term"])
            print(f"[{n:3}/{len(todo)}] {time.time()-t0:5.1f}s  {it['file']}", flush=True)
        except Exception as e:                   # OOM 도 여기로 온다
            fail.append((it["file"], str(e)[:160]))
            print(f"[{n:3}/{len(todo)}] 실패 {it['file']} — {e}", flush=True)

    took = time.time() - t_all
    print(f"\n완료 {len(done)} · 실패 {len(fail)} · {took/60:.1f}분", flush=True)
    for f, e in fail:
        print("   ", f, e, flush=True)

    if a.test:
        per = took / max(1, len(todo))
        print(f"\n한 장 {per:.1f}초 → 전체 {len(items)}장 예상 {per*len(items)/60:.0f}분")
        print(f"그림을 확인하라: {OUT / todo[0]['file']}")
        print("좋으면 nohup 으로 전체를 돌린다")
        return

    # 무슨 문장·시드·모델로 만들었는지 남긴다.
    # 모델이 바뀌면 예시를 다시 만들어야 하므로(이미지생성기준 §5 ⚠️) 그때 근거가 된다
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "manifest.json").write_text(json.dumps({
        "note": "선택지 보기 이미지. 기준마다 주제·시드를 고정하고 clause 만 바꿨다",
        "generated_at": time.strftime("%Y-%m-%d %H:%M"),
        "generator": f"{a.model} (diffusers, fp16, offload={offload})",
        "device": torch.cuda.get_device_name(0),
        "steps": plan["steps"], "size": plan["size"],
        "cfg_scale": plan["cfg_scale"], "thumb_px": THUMB, "suffix": plan["suffix"],
        "made": sorted(done), "failed": [f for f, _ in fail],
    }, ensure_ascii=False, indent=2), encoding="utf-8")

    if a.zip:
        zp = shutil.make_archive(str(HERE / "samples"), "zip",
                                 root_dir=str(OUT.parent), base_dir=OUT.name)
        print(f"{zp}  {pathlib.Path(zp).stat().st_size/1e6:.1f} MB", flush=True)
        print("왼쪽 파일 목록에서 samples.zip 우클릭 → Download", flush=True)


if __name__ == "__main__":
    main()
