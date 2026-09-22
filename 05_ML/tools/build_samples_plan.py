# -*- coding: utf-8 -*-
"""선택지 보기 이미지 계획을 만든다.

GPU 노트북(`kca/gpu-samples.ipynb`)이 읽는 `samples-plan.json` 을 뽑는다.
**사전에서 직접 읽는다** — 손으로 베끼면 사전이 바뀔 때 조용히 어긋난다.

    python tools/build_samples_plan.py                    조명 9장
    python tools/build_samples_plan.py --axis composition_shot
    python tools/build_samples_plan.py --no-init          text2img 로

왜 보기 이미지가 필요한가 — 「빛줄기」·「하이키」는 **이름만 보고 못 고른다.**
글자만 있는 선택지는 아는 사람만 쓸 수 있고, 그러면 가이드가 초보를 못 돕는다.

## 한 축 안에서 바뀌는 것은 하나뿐이다

주제·시드·나머지 설정을 전부 고정하고 **그 축의 clause 만** 갈아 끼운다.
안 그러면 차이가 조명 때문인지 주제 때문인지 알 수 없어 비교가 성립하지 않는다.

## 마스코트를 쓴다 (img2img)

텍스트만으로는 매번 다른 캐릭터가 나온다. 시드를 고정하면 세트 안에서는 같지만
**우리 마스코트는 아니다.** 보기 이미지는 화면에 계속 붙어 있는 것이라,
엉뚱한 캐릭터가 마스코트인 척하면 어색하다. 그래서 원본을 깔고 간다.

`strength` 가 관건이다 — 낮으면 조명이 안 바뀌고 높으면 캐릭터가 변한다.
`--strength` 로 몇 장 시험해 값을 찾는다.
"""
import argparse
import json
import os
import pathlib
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.stdout.reconfigure(encoding="utf-8")  # cp949 콘솔에서 한글이 깨진다

from coaching import taxonomy as T  # noqa: E402

# 마스코트를 다시 설명해 준다. img2img 라 원본이 정체성을 들고 있지만,
# 프롬프트가 비면 모델이 엉뚱한 쪽으로 끌고 간다
BASE = ("a cute 3d rendered chibi mascot character wearing a red beret, "
        "holding a paint palette and a brush, soft clay texture, "
        "centered, plain seamless background")

# 화풍·구도가 흔들리면 조명 차이가 안 보인다. 네거티브로 묶어둔다
NEGATIVE = "text, watermark, extra limbs, deformed, multiple characters, busy background"

# ⚠️ **확장자가 `.webp` 다.** 전에 `.png` 로 적어뒀는데 그런 파일이 없어서
#    GPU 에서 돌리면 「파일 없음」으로 죽는다. 브랜드 이미지는 전부 webp 다
INIT = "../01_Frontend/public/brand/mascot-painter.webp"


def slug(text: str) -> str:
    """`golden hour` -> `golden-hour`. 프로토타입의 `slug()` 와 같은 규칙이다 —
    파일 이름이 어긋나면 화면이 이미지를 못 찾는다."""
    return re.sub(r"^-+|-+$", "", re.sub(r"[^a-z0-9]+", "-", text.lower()))


def build(axis: str, seed: int, size: int, steps: int, cfg: float,
          strength: float, use_init: bool) -> dict:
    entries = T.DICT.get(axis)
    if not entries:
        raise SystemExit("그런 기준이 없다: %s" % axis)

    items = []
    for e in entries:
        items.append({
            "axis": axis,
            "ko": e["ko"],
            "term": e["term"],
            "file": "%s/%s.jpg" % (axis, slug(e["term"])),
            # **전부 같은 시드.** 바뀌는 것은 clause 하나뿐이어야 한다
            "seed": seed,
            "prompt": "%s, %s" % (BASE, e["clause"]),
        })

    plan = {
        "axis": axis,
        "size": size,
        "steps": steps,
        "cfg_scale": cfg,
        "negative": NEGATIVE,
        "seed": seed,
        "items": items,
    }
    if use_init:
        plan["init"] = INIT
        plan["strength"] = strength
    return plan


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--axis", default="lighting")
    p.add_argument("--out", default="samples-plan.json")
    p.add_argument("--seed", type=int, default=20260921)
    # SDXL 은 1024 에서 학습됐다. 768 로 내리면 눈에 띄게 뭉개진다
    p.add_argument("--size", type=int, default=1024)
    p.add_argument("--steps", type=int, default=30)
    p.add_argument("--cfg", type=float, default=7.0)
    p.add_argument("--strength", type=float, default=0.55,
                   help="img2img 에서 원본을 얼마나 바꿀지. 낮으면 조명이 안 바뀐다")
    p.add_argument("--no-init", action="store_true", help="img2img 대신 text2img")
    p.add_argument("--init", default=INIT, help="마스코트 원본 경로")
    a = p.parse_args()

    plan = build(a.axis, a.seed, a.size, a.steps, a.cfg, a.strength, not a.no_init)
    if not a.no_init:
        plan["init"] = a.init
    out = pathlib.Path(a.out)
    out.write_text(json.dumps(plan, ensure_ascii=False, indent=2), encoding="utf-8")

    print("%s  %d건 · %dpx · %dsteps · cfg %s%s"
          % (out, len(plan["items"]), a.size, a.steps, a.cfg,
             " · img2img strength %s" % a.strength if not a.no_init else " · text2img"))
    for i in plan["items"]:
        print("   %-14s %s" % (i["ko"], i["file"]))
    print()
    print("이 파일과 마스코트 원본을 GPU 서버의 노트북 폴더에 올린다.")


if __name__ == "__main__":
    main()
