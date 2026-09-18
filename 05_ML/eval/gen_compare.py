# -*- coding: utf-8 -*-
"""이미지 생성 모델 후보를 나란히 돌려 비교한다.

**고르는 기준이 미적 품질이 아니다.** 탈락 기준이 둘 있고, 그걸 통과한 것만 순위를 본다.

    ① 시드 재현    같은 시드로 두 번 뽑아 **픽셀이 같은가**
                  「시드 파라미터가 있다」가 아니라 **실제로 같은지**를 본다.
                  라이브러리가 조용히 비결정적으로 도는 경우가 있다(cuDNN autotune, TF32)
    ② 화풍 범용성  화풍 7개를 고르게 내는가. **한 화풍이라도 무너지면 탈락**

②가 중요한 이유 — 플랫폼이 사실적·일러스트·애니·3D·수채·미니멀·픽셀 7개를 다 다룬다.
애니 특화 모델은 애니를 잘 뽑지만 사실적 사진이 무너져서 쓸 수 없다.
**미적 품질을 1번에 두면 특화 모델을 고르게 된다.**

시드 재현이 필요한 이유 — 기획의 「토큰으로 상위 프롬프트 열람」은 산 프롬프트로
같은 그림이 나와야 성립한다. 지금 쓰는 GMS 는 시드 파라미터가 없어 불가능하다.

실행 (주피터 서버, device 3)
    CUDA_VISIBLE_DEVICES=3 python 05_ML/eval/gen_compare.py --list
    CUDA_VISIBLE_DEVICES=3 python 05_ML/eval/gen_compare.py --model sdxl-base
    CUDA_VISIBLE_DEVICES=3 python 05_ML/eval/gen_compare.py --model sdxl-base --repro-only
    python 05_ML/eval/gen_compare.py --report          # HTML 격자 (GPU 불필요)

결과
    05_ML/eval/gen_compare/<모델키>/<화풍코드>-<주제>-<시드>.png
    05_ML/eval/gen_compare/<모델키>/result.json
    05_ML/eval/gen_compare/report.html
"""
import argparse
import json
import pathlib
import sys
import time

# 윈도우 콘솔이 cp949 라 이모지 한 글자에 죽는다. 출력만 UTF-8 로 고정한다
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from tagging import taxonomy as T  # noqa: E402

OUT = pathlib.Path(__file__).parent / "gen_compare"

# 생성 문구는 gen_samples.py 와 **같은 것**을 쓴다. 두 곳에 적으면 어긋난다
from gen_samples import GEN_STYLE, SUBJECTS  # noqa: E402

# 화풍 7개를 다 보되 주제는 둘로 줄인다 (7 × 2 = 14장/모델).
# 주제를 늘리면 장수가 금방 불어나고, 여기서 보려는 건 **화풍 범용성**이다.
TEST_SUBJECTS = ["cat", "mountain"]

# 시드 셋. 재현 확인은 첫 시드로만 한다 (같은 걸 두 번 더 뽑음)
SEEDS = [1234, 777]

# ── 후보 ────────────────────────────────────────────────────
# V100(compute 7.0)은 bf16·fp8 을 지원하지 않는다. 그래서 전부 **fp16** 이고
# FLUX 계열은 애초에 목록에 없다 — fp16 으로 24GB 라 나머지 모델과 합쳐 한도를 넘는다.
#
# lora 가 있는 항목은 base 위에 얹는 것이라 VRAM 이 따로 들지 않는다.
CANDIDATES = {
    "sdxl-base": {
        "repo": "stabilityai/stable-diffusion-xl-base-1.0",
        "steps": 30, "cfg": 7.0,
        "note": "품질 기준선. 이게 없으면 나머지가 좋은지 나쁜지 알 수 없다",
    },
    "sdxl-lightning": {
        "repo": "stabilityai/stable-diffusion-xl-base-1.0",
        "lora": ("ByteDance/SDXL-Lightning", "sdxl_lightning_8step_lora.safetensors"),
        "steps": 8, "cfg": 1.0,      # Lightning 은 CFG 를 1 로 둔다. 높이면 뭉개진다
        "note": "속도. base 와 같은 가중치라 「스텝을 줄이면 얼마나 잃나」를 통제해 잰다",
    },
    "juggernaut-xl": {
        "repo": "RunDiffusion/Juggernaut-XL-v9",
        "steps": 30, "cfg": 7.0,
        "note": "범용 파인튜닝. 사실적 계열 비교",
    },
    "dreamshaper-xl": {
        "repo": "Lykon/dreamshaper-xl-1-0",
        "steps": 30, "cfg": 7.0,
        "note": "범용 파인튜닝. 일러스트·아트 계열 비교",
    },
    "sd35-medium": {
        "repo": "stabilityai/stable-diffusion-3.5-medium",
        "steps": 28, "cfg": 4.5,
        "pipeline": "sd3",
        "note": "다른 아키텍처. 프롬프트 반영 비교. "
                "⚠️ T5-XXL 때문에 10~12GB — 여유(8GB)를 넘을 수 있다",
    },
}

SIZE = 1024      # SDXL 은 1024 학습. 512 로 내리면 구도가 무너진다
NEG = ""         # 네거티브는 안 쓴다 — 코칭이 매뉴얼 §6 에서 기각한 것이라 기준을 맞춘다


def prompt_for(style_code: str, subject_key: str) -> str:
    return "%s, %s" % (SUBJECTS[subject_key], GEN_STYLE[style_code])


def load(key: str, cfg: dict):
    """후보 하나를 GPU 에 올린다. **fp16 고정** (V100 은 bf16 이 없다)."""
    import torch
    if cfg.get("pipeline") == "sd3":
        from diffusers import StableDiffusion3Pipeline as Pipe
    else:
        from diffusers import StableDiffusionXLPipeline as Pipe

    pipe = Pipe.from_pretrained(cfg["repo"], torch_dtype=torch.float16,
                                use_safetensors=True)
    if "lora" in cfg:
        repo, weight = cfg["lora"]
        pipe.load_lora_weights(repo, weight_name=weight)
        pipe.fuse_lora()
        # Lightning 은 학습 때 쓴 스케줄러를 맞춰야 한다. 안 맞추면 뭉개진다
        from diffusers import EulerDiscreteScheduler
        pipe.scheduler = EulerDiscreteScheduler.from_config(
            pipe.scheduler.config, timestep_spacing="trailing")
    pipe = pipe.to("cuda")
    pipe.set_progress_bar_config(disable=True)
    return pipe


def gen(pipe, cfg: dict, prompt: str, seed: int):
    """한 장 만든다. **generator 를 매번 새로 만들어 시드를 박는다** —
    재사용하면 상태가 남아 두 번째 호출이 달라진다."""
    import torch
    g = torch.Generator(device="cuda").manual_seed(seed)
    t0 = time.time()
    img = pipe(prompt=prompt, negative_prompt=NEG or None,
               num_inference_steps=cfg["steps"], guidance_scale=cfg["cfg"],
               width=SIZE, height=SIZE, generator=g).images[0]
    return img, time.time() - t0


def sha(path: pathlib.Path) -> str:
    import hashlib
    return hashlib.sha256(path.read_bytes()).hexdigest()[:16]


def run(key: str, repro_only: bool = False) -> dict:
    import torch
    cfg = CANDIDATES[key]
    d = OUT / key
    d.mkdir(parents=True, exist_ok=True)
    print("== %s  (%s)" % (key, cfg["repo"]), flush=True)
    print("   %s" % cfg["note"], flush=True)

    t0 = time.time()
    pipe = load(key, cfg)
    load_s = time.time() - t0
    print("   올리기 %.0f초 · VRAM %.1f GB" % (
        load_s, torch.cuda.memory_allocated() / 1e9), flush=True)

    rows, times = [], []

    # ── ① 시드 재현 — 같은 조건으로 두 번 ─────────────────
    style0 = T.STYLE[0].code
    p0 = prompt_for(style0, TEST_SUBJECTS[0])
    a, _ = gen(pipe, cfg, p0, SEEDS[0])
    b, _ = gen(pipe, cfg, p0, SEEDS[0])
    pa, pb = d / "_repro-a.png", d / "_repro-b.png"
    a.save(pa)
    b.save(pb)
    same = sha(pa) == sha(pb)
    print("   ① 시드 재현  %s" % ("동일 ✅" if same else "**다름 ❌ — 탈락**"), flush=True)

    if repro_only:
        peak = torch.cuda.max_memory_allocated() / 1e9
        return {"model": key, "repo": cfg["repo"], "reproducible": same,
                "peak_vram_gb": round(peak, 2), "images": []}

    # ── ② 화풍 범용성 — 7개 × 주제 2개 ────────────────────
    for e in T.STYLE:
        for subj in TEST_SUBJECTS:
            seed = SEEDS[TEST_SUBJECTS.index(subj) % len(SEEDS)]
            f = d / ("%s-%s-%d.png" % (e.code, subj, seed))
            if f.exists():                   # 끊겨도 이어서 한다
                rows.append({"style": e.code, "ko": e.ko, "subject": subj,
                             "seed": seed, "file": f.name, "sec": None})
                continue
            img, sec = gen(pipe, cfg, prompt_for(e.code, subj), seed)
            img.save(f)
            times.append(sec)
            rows.append({"style": e.code, "ko": e.ko, "subject": subj,
                         "seed": seed, "file": f.name, "sec": round(sec, 2)})
            print("   %-10s %-9s %4.1f초" % (e.ko, subj, sec), flush=True)

    peak = torch.cuda.max_memory_allocated() / 1e9
    avg = sum(times) / len(times) if times else None
    res = {"model": key, "repo": cfg["repo"], "note": cfg["note"],
           "steps": cfg["steps"], "cfg": cfg["cfg"], "size": SIZE,
           "reproducible": same, "load_sec": round(load_s, 1),
           "avg_sec": round(avg, 2) if avg else None,
           "peak_vram_gb": round(peak, 2), "images": rows}
    (d / "result.json").write_text(
        json.dumps(res, ensure_ascii=False, indent=1), encoding="utf-8")
    print("   장당 %s초 · VRAM 피크 %.1f GB\n" % (res["avg_sec"], peak), flush=True)
    return res


def report():
    """모델 × 화풍 격자 HTML. **눈으로 비교하는 게 최종 판단**이라 이게 결과물이다."""
    models = []
    for key in CANDIDATES:
        f = OUT / key / "result.json"
        if f.exists():
            models.append(json.loads(f.read_text(encoding="utf-8")))
    if not models:
        print("결과가 없다. 먼저 --model 로 돌릴 것")
        return

    h = ["<!doctype html><meta charset=utf-8><title>생성 모델 비교</title>",
         "<style>body{font:14px/1.6 system-ui;margin:20px;background:#faf9f7}",
         "table{border-collapse:collapse}td,th{border:1px solid #ddd;padding:4px;"
         "text-align:center;vertical-align:top}img{width:200px;display:block}",
         "th{background:#f0ede8;font-size:12px}.bad{color:#b91c1c;font-weight:600}",
         ".ok{color:#2d6a4f}.meta{font-size:12px;color:#666}</style>",
         "<h1>이미지 생성 모델 비교</h1>",
         "<p class=meta>탈락 기준 — ① 시드 재현 ② 화풍 7개 범용성. "
         "둘을 통과한 것만 프롬프트 반영력·속도·미적 품질로 순위를 본다.</p>",
         "<table><tr><th>모델</th>"]
    for e in T.STYLE:
        h.append("<th>%s<br><span class=meta>%s</span></th>" % (e.ko, e.code))
    h.append("</tr>")

    for m in models:
        rep = ("<span class=ok>재현 ✅</span>" if m["reproducible"]
               else "<span class=bad>재현 ❌ 탈락</span>")
        h.append("<tr><th>%s<br>%s<br><span class=meta>%s초/장 · %sGB</span></th>"
                 % (m["model"], rep, m.get("avg_sec"), m.get("peak_vram_gb")))
        by = {}
        for r in m["images"]:
            by.setdefault(r["style"], []).append(r)
        for e in T.STYLE:
            cell = ""
            for r in by.get(e.code, []):
                cell += '<img src="%s/%s" title="%s %s seed=%d">' % (
                    m["model"], r["file"], e.ko, r["subject"], r["seed"])
            h.append("<td>%s</td>" % (cell or "-"))
        h.append("</tr>")
    h.append("</table>")

    p = OUT / "report.html"
    p.write_text("\n".join(h), encoding="utf-8")
    print("만들었다: %s" % p)
    print("모델 %d종 · 브라우저로 열어 화풍마다 무너진 칸이 있는지 본다" % len(models))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", choices=list(CANDIDATES), help="후보 하나를 돌린다")
    ap.add_argument("--all", action="store_true", help="후보 전부 (오래 걸린다)")
    ap.add_argument("--repro-only", action="store_true",
                    help="시드 재현만 확인. 탈락 여부를 먼저 가릴 때")
    ap.add_argument("--list", action="store_true")
    ap.add_argument("--report", action="store_true", help="HTML 격자. GPU 불필요")
    a = ap.parse_args()

    if a.list:
        print("후보 %d종\n" % len(CANDIDATES))
        for k, c in CANDIDATES.items():
            lora = "  + LoRA %s" % c["lora"][0] if "lora" in c else ""
            print("  %-16s %s%s" % (k, c["repo"], lora))
            print("  %-16s steps %-3d cfg %-4s  %s\n" % ("", c["steps"], c["cfg"], c["note"]))
        return
    if a.report:
        report()
        return
    if not (a.model or a.all):
        ap.error("--model 또는 --all 또는 --report 가 필요하다")

    keys = list(CANDIDATES) if a.all else [a.model]
    for k in keys:
        try:
            run(k, a.repro_only)
        except Exception as e:
            print("   실패: %s\n" % str(e)[:200], flush=True)
    report()


if __name__ == "__main__":
    main()
