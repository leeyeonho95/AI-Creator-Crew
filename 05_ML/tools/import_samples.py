# -*- coding: utf-8 -*-
"""손으로 뽑은 보기 이미지를 규격에 맞춰 넣는다.

    python tools/import_samples.py <들어있는 폴더> --axis composition_shot

png·jpg 를 받아 **320×320 webp** 로 바꾸고, 회벽(`#f2f2f0`) 바탕을 깔고,
화면이 찾는 이름으로 저장한다. 원본은 건드리지 않는다.

## 이름을 어떻게 맞추나

파일 이름에 **영어 표현이나 한국어 이름이 들어 있으면** 알아서 짝을 짓는다.

    close-up.png            -> close-up.webp
    close up.png            -> close-up.webp
    4_얼굴 클로즈업.png       -> close-up.webp
    macro_final_v2.png      -> macro.webp

짝을 못 지으면 **건너뛰고 알린다.** 엉뚱한 자리에 넣는 것보다 낫다 —
잘못 들어가면 조명 칩에 거리 그림이 붙어도 눈치채기 어렵다.

## 왜 회벽을 깔나

투명 png 를 그대로 쓰면 칩 배경이 비쳐서, 고른 칩(빛 바탕)과 안 고른 칩(흰
바탕)에서 같은 그림이 다르게 보인다. 바탕을 박아두면 어디서든 같다.
"""
import argparse
import pathlib
import re
import sys

from PIL import Image

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
sys.stdout.reconfigure(encoding="utf-8")  # cp949 콘솔에서 한글이 깨진다

from coaching import taxonomy as T  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT_ROOT = ROOT / "01_Frontend/public/coach/samples"

#: 회벽(`--color-sunken`)
BG = (242, 242, 240)
SIZE = 320


def slug(text: str) -> str:
    """`extreme wide shot` -> `extreme-wide-shot`. 화면의 `slug()` 와 같은 규칙"""
    return re.sub(r"^-+|-+$", "", re.sub(r"[^a-z0-9]+", "-", text.lower()))


def norm(text: str) -> str:
    """견주기용. 영숫자와 한글만 남긴다 — 구분자·번호·버전이 달라도 짝이 지어진다"""
    return re.sub(r"[^a-z0-9가-힣]", "", text.lower())


def match(stem: str, axis: str):
    """파일 이름에서 선택지를 찾는다. **긴 것부터 본다** —
    `wide shot` 이 `extreme wide shot` 을 가로채면 안 된다"""
    n = norm(stem)
    cands = []
    for e in T.DICT[axis]:
        for key in (e["term"], e["ko"]):
            k = norm(key)
            if k and k in n:
                cands.append((len(k), e))
    if not cands:
        return None
    return max(cands, key=lambda c: c[0])[1]


def square(im: Image.Image) -> Image.Image:
    """정사각으로 맞춘다. **자르지 않고 여백을 준다** — 잘라내면 「아주 넓게」의
    여백이 사라져 뜻이 바뀐다"""
    im = im.convert("RGBA")
    side = max(im.size)
    pad = Image.new("RGBA", (side, side), BG + (255,))
    pad.alpha_composite(im, ((side - im.width) // 2, (side - im.height) // 2))
    out = Image.new("RGBA", (SIZE, SIZE), BG + (255,))
    out.alpha_composite(pad.resize((SIZE, SIZE), Image.LANCZOS), (0, 0))
    return out


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("src", help="뽑은 이미지가 들어 있는 폴더")
    ap.add_argument("--axis", default="composition_shot",
                    help="lighting | composition_shot")
    ap.add_argument("--dry", action="store_true", help="어디로 갈지만 보여준다")
    args = ap.parse_args()

    if args.axis not in T.DICT:
        raise SystemExit("그런 기준이 없다: %s" % args.axis)

    src = pathlib.Path(args.src).expanduser()
    if not src.is_dir():
        raise SystemExit("그런 폴더가 없다: %s" % src)

    out = OUT_ROOT / args.axis
    files = sorted(p for p in src.iterdir()
                   if p.suffix.lower() in {".png", ".jpg", ".jpeg", ".webp"})
    if not files:
        raise SystemExit("이미지가 없다: %s" % src)

    taken, skipped = {}, []
    for f in files:
        e = match(f.stem, args.axis)
        if not e:
            skipped.append(f.name)
            continue
        name = slug(e["term"])
        # 같은 선택지에 두 장이 걸리면 **나중 것을 안 덮는다.** 조용히 덮으면
        # 어느 것이 들어갔는지 알 수 없다
        if name in taken:
            skipped.append("%s (이미 %s 가 차지)" % (f.name, taken[name]))
            continue
        taken[name] = f.name
        print("  %-22s <- %s" % (name + ".webp", f.name))
        if args.dry:
            continue
        out.mkdir(parents=True, exist_ok=True)
        square(Image.open(f)).convert("RGB").save(
            out / (name + ".webp"), "WEBP", quality=88, method=6)

    if skipped:
        print("\n짝을 못 지어 건너뛴 것:")
        for s in skipped:
            print("  -", s)
        print("파일 이름에 영어 표현이나 한국어 이름을 넣어주면 잡힌다")

    missing = [slug(e["term"]) for e in T.DICT[args.axis] if slug(e["term"]) not in taken]
    if missing:
        print("\n아직 없는 것 %d개: %s" % (len(missing), ", ".join(missing)))
    else:
        print("\n%s 전부 채웠다" % args.axis)

    if not args.dry:
        print("\n-> %s" % out)


if __name__ == "__main__":
    main()
