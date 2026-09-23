# -*- coding: utf-8 -*-
"""화풍 평가용 이미지를 만든다 — **정답을 아는 표본**.

「수채화로 그려달라」고 주문해서 나온 그림은 수채화다. 그래서 라벨을 손으로 달 필요가 없다.
보통 분류기 검증에서 제일 비싼 게 라벨 모으기인데, 우리는 그게 공짜다.

    05_ML/eval/samples/<화풍코드>/<주제>.png

⚠️ **생성 문구와 분류 문구를 일부러 다르게 썼다.**
   둘이 같으면 「watercolor painting 으로 만든 그림을 watercolor painting 으로 맞히는」
   당연한 시험이 된다. 실제 업로드는 우리 문구로 만들어지지 않으므로
   **말이 달라도 맞히는지**를 봐야 한다.

⚠️ 그래도 이건 **생성 이미지**다. 실제 업로드는 더 지저분하다.
   여기서 나온 숫자는 상한선으로 읽어야 한다 — 실제로는 이보다 나쁘다.

실행
    python 05_ML/eval/gen_samples.py --server http://<주소>:7860 --token <토큰>
    이미 있는 파일은 건너뛴다. 중간에 끊겨도 다시 돌리면 이어서 한다.
"""
import argparse
import base64
import json
import pathlib
import sys

# 윈도우 콘솔이 cp949 라 이모지 한 글자에 죽는다. 출력만 UTF-8 로 고정한다
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
import time
import urllib.request

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from tagging import taxonomy as T  # noqa: E402

OUT = pathlib.Path(__file__).parent / "samples"

# 화풍별 **생성** 문구. taxonomy.py 의 분류 문구와 겹치지 않게 골랐다.
GEN_STYLE = {
    "style-1": "shot on a DSLR camera, natural lighting, sharp focus, fine detail",
    "style-2": "hand-drawn artwork, painterly brush strokes, concept art",
    "style-3": "anime key visual, cel shaded, studio animation look",
    "style-4": "octane render, ray traced, blender 3d, subsurface scattering",
    "style-5": "watercolour on rough paper, wet-on-wet washes, visible paper grain",
    "style-6": "flat design, bold simple shapes, limited palette, vector poster",
    "style-7": "neon-lit dystopian future, chrome and holograms, rain-slick streets",
    "style-8": "1970s film grain, faded colours, analog kodachrome photo",
    "style-9": "16-bit pixel art sprite, chunky square pixels, limited palette, retro game screen",
}

# 주제는 **화풍을 가리지 않는 것**으로 고른다. 어느 화풍으로도 그릴 수 있어야
# 「화풍만 달라진 세트」가 된다. 로봇은 사이버 쪽으로 쏠릴 수 있어 일부러 넣었다 —
# 주제가 화풍 판정에 얼마나 새는지도 같이 보인다.
SUBJECTS = {
    "cat": "a cat sitting by a window",
    "portrait": "a portrait of a young woman",
    "mountain": "a mountain lake at sunrise",
    "street": "a busy city street",
    "fruit": "a bowl of fruit on a table",
    "robot": "a humanoid robot standing in a room",
}

NEG = "lowres, blurry, watermark, text, signature, jpeg artifacts"


def gen(server, token, prompt, steps, size, seed):
    body = json.dumps({
        "prompt": prompt, "negative_prompt": NEG, "steps": steps,
        "width": size, "height": size, "cfg_scale": 7, "seed": seed,
    }).encode()
    req = urllib.request.Request(server.rstrip("/") + "/sdapi/v1/txt2img",
                                 data=body,
                                 headers={"Content-Type": "application/json",
                                          "X-Token": token})
    with urllib.request.urlopen(req, timeout=600) as f:
        o = json.loads(f.read())
    if not o.get("images"):
        raise RuntimeError("이미지가 안 왔다: " + str(list(o))[:80])
    return base64.b64decode(o["images"][0])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--server", default="http://70.12.130.103:7860")
    ap.add_argument("--token", default="a302test")
    ap.add_argument("--steps", type=int, default=25)
    ap.add_argument("--size", type=int, default=768)
    ap.add_argument("--seed", type=int, default=-1)
    a = ap.parse_args()

    codes = [e.code for e in T.STYLE]
    missing = [c for c in codes if c not in GEN_STYLE]
    # taxonomy 에 화풍이 늘었는데 여기 문구를 안 넣으면 조용히 빠진다. 막는다
    assert not missing, "생성 문구가 없는 화풍: %s" % missing

    todo = [(c, s) for c in codes for s in SUBJECTS]
    done = fail = skip = 0
    t0 = time.time()
    print("%d개 (화풍 %d x 주제 %d) · %s" % (len(todo), len(codes), len(SUBJECTS), a.server))

    for i, (code, sub) in enumerate(todo, 1):
        p = OUT / code / (sub + ".png")
        if p.exists():
            skip += 1
            continue
        p.parent.mkdir(parents=True, exist_ok=True)
        prompt = "%s, %s" % (SUBJECTS[sub], GEN_STYLE[code])
        try:
            t = time.time()
            p.write_bytes(gen(a.server, a.token, prompt, a.steps, a.size, a.seed))
            done += 1
            print("[%2d/%d] %-9s %-9s %.1fs" % (i, len(todo), code, sub, time.time() - t))
        except Exception as e:
            fail += 1
            print("[%2d/%d] %-9s %-9s 실패 %s" % (i, len(todo), code, sub, str(e)[:60]))

    print("\n생성 %d · 건너뜀 %d · 실패 %d · %.0f초" % (done, skip, fail, time.time() - t0))
    print("저장 위치: %s" % OUT)


if __name__ == "__main__":
    main()
