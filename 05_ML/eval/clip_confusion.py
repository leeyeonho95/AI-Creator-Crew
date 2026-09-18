# -*- coding: utf-8 -*-
"""CLIP 제로샷으로 화풍을 맞혀보고 **혼동표**를 만든다.

정확도 한 숫자만 보면 무엇을 고쳐야 할지 모른다. 혼동표는 **어느 화풍끼리 섞이는지**를
보여주고, 그게 곧 다음 할 일이 된다 — 그 둘의 분류 문구만 손보면 된다.

분류 문구는 `taxonomy.py` 에서 가져온다. 생성 문구(`gen_samples.py`)와 일부러 다르다.
둘이 같으면 「우리가 쓴 말을 우리가 맞히는」 당연한 시험이 된다.

실행
    python 05_ML/eval/clip_confusion.py
    python 05_ML/eval/clip_confusion.py --model openai/clip-vit-base-patch32 --axis subject
"""
import argparse
import pathlib
import sys
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from tagging import taxonomy as T  # noqa: E402

SAMPLES = pathlib.Path(__file__).parent / "samples"

# 주제 축은 **파일 이름**이 정답이다. 같은 주제가 화풍 8개에 걸쳐 있으므로
# 「수채화로 그린 고양이도 반려동물로 보는가」를 잴 수 있다 — 화풍이 주제를 가리는지.
#
# street(거리) 와 robot(로봇) 은 뺐다. 정답이 하나로 안 떨어진다 —
# 거리는 여행·풍경과 건축·인테리어 둘 다 맞고, 로봇은 캐릭터·크리처인지 그 외인지 애매하다.
# **애매한 걸 정답이라 우기면 측정이 거짓말을 한다.**
# 분위기는 **화풍에서 옮겨 온 둘만** 정답을 안다. style-7/8 로 주문해 만든 그림이
# 그대로 사이버·빈티지 무드의 표본이 된다 — 폴더가 곧 라벨이다.
#
# 감정 7개(평온·따뜻·활기·웅장·몽환·쓸쓸·긴장)는 **라벨이 없어 못 잰다.**
# 재려면 사람이 보고 달아야 하고, 그것도 보는 사람마다 갈린다.
MOOD_TRUTH = {
    "style-7": "mood-9",       # 사이버·미래적
    "style-8": "mood-8",       # 빈티지·레트로
}

SUBJECT_TRUTH = {
    "cat": "subject-4",        # 반려동물·생물
    "portrait": "subject-1",   # 인물·프로필
    "mountain": "subject-5",   # 여행·풍경
    "fruit": "subject-7",      # 음식·F&B
}


def feats(out):
    """get_text_features / get_image_features 의 반환을 텐서로 맞춘다.

    transformers 5 부터 텐서가 아니라 BaseModelOutputWithPooling 이 오고
    실제 값은 pooler_output 에 들어 있다. 두 버전 다 돌아가게 둔다.
    """
    return out if hasattr(out, "norm") else out.pooler_output


# ── 문장 앙상블 ──────────────────────────────────────────────
# 항목당 문장 3개는 적다. 한 문장이 잘못 골라지면 그대로 점수에 남는다.
# CLIP 논문의 표준 수법은 **템플릿 x 표현**으로 수십 개를 만들어 평균 내는 것이다.
# 평균이 개별 문장의 실수를 눌러준다. 라벨이 필요 없어 공짜에 가깝다.
TEMPLATES = [
    "{}", "a photo in {} style", "an image in {} style",
    "an artwork in {} style", "a picture made in {} style",
]

STYLE_TERMS = {
    "style-1": ["realistic photography", "photorealistic", "a real camera photo"],
    "style-2": ["digital illustration", "concept art", "illustrated artwork"],
    "style-3": ["anime", "japanese animation", "cel shaded anime"],
    "style-4": ["3d render", "cgi", "computer graphics"],
    "style-5": ["watercolor painting", "oil painting", "traditional painting"],
    "style-6": ["minimal flat graphic design", "flat vector", "minimalist geometric"],
    "style-7": ["cyberpunk sci-fi", "futuristic neon", "science fiction concept art"],
    "style-8": ["vintage retro", "an old film photo", "faded analog photo"],
}


def prompts_for(entry, ensemble):
    """항목의 분류 문장들. ensemble 이면 템플릿을 곱해 늘린다."""
    out = list(entry.prompts)
    if ensemble:
        for term in STYLE_TERMS.get(entry.code, []):
            out += [t.format(term) for t in TEMPLATES]
    return out


def load(model_name):
    import torch
    from transformers import AutoModel, AutoProcessor
    dev = "cuda" if torch.cuda.is_available() else "cpu"
    # AutoModel 로 받으면 CLIP 과 SigLIP 을 같은 코드로 쓴다
    m = AutoModel.from_pretrained(model_name).to(dev).eval()
    p = AutoProcessor.from_pretrained(model_name)
    return torch, dev, m, p


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="openai/clip-vit-large-patch14")
    ap.add_argument("--axis", default="style", choices=list(T.AXES))
    ap.add_argument("--ensemble", action="store_true", help="문장을 템플릿으로 늘린다")
    # 항목을 빼면 나머지가 좋아지는지 본다. taxonomy 를 고치지 않고 재볼 수 있어야
    # 「빼는 게 맞나」를 싸게 시험할 수 있다. 뺀 항목의 표본도 같이 제외한다 —
    # 정답 칸이 없어진 그림을 채점에 넣으면 숫자가 거짓말을 한다.
    ap.add_argument("--exclude", default="", help="뺄 코드, 쉼표로 (예: style-7,style-8)")
    a = ap.parse_args()

    ax = T.AXES[a.axis]
    assert ax.entries, "%s 축은 어휘가 비어 있다" % a.axis
    drop = {c.strip() for c in a.exclude.split(",") if c.strip()}
    unknown = drop - {e.code for e in ax.entries}
    assert not unknown, "모르는 코드: %s" % unknown
    entries = [e for e in ax.entries if e.code not in drop]
    codes = [e.code for e in entries]
    ko = {e.code: e.ko for e in entries}
    if drop:
        print("제외: %s" % ", ".join(sorted(drop)))

    # 화풍은 **폴더 이름**, 주제는 **파일 이름**이 정답이다
    if a.axis == "style":
        truth_of = lambda f: f.parent.name
        files = sorted(p for c in codes for p in (SAMPLES / c).glob("*.png"))
    elif a.axis == "mood":
        truth_of = lambda f: MOOD_TRUTH[f.parent.name]
        files = sorted(p for c in MOOD_TRUTH for p in (SAMPLES / c).glob("*.png"))
    else:
        truth_of = lambda f: SUBJECT_TRUTH[f.stem]
        files = sorted(p for p in SAMPLES.rglob("*.png") if p.stem in SUBJECT_TRUTH)
    assert files, "표본이 없다. gen_samples.py 를 먼저 돌린다: %s" % SAMPLES
    print("모델 %s · 표본 %d장" % (a.model, len(files)))

    torch, dev, model, proc = load(a.model)
    print("장치 %s" % dev)

    # 후보 문장 임베딩 — 항목마다 여러 문장을 평균 낸다
    with torch.no_grad():
        vecs = []
        npr = 0
        # SigLIP 은 텍스트를 고정 길이로 채워야 한다. padding=True 면 결과가 망가진다
        pad = "max_length" if "siglip" in a.model.lower() else True
        for e in entries:
            ps = prompts_for(e, a.ensemble)
            npr += len(ps)
            b = proc(text=ps, return_tensors="pt", padding=pad).to(dev)
            v = feats(model.get_text_features(**b))
            v = v / v.norm(dim=-1, keepdim=True)
            vecs.append(v.mean(dim=0, keepdim=True))
        txt = torch.cat(vecs)
        txt = txt / txt.norm(dim=-1, keepdim=True)
    print("분류 문장 %d개 (항목당 평균 %.0f)" % (npr, npr / len(entries)))

    from PIL import Image
    n = len(codes)
    conf = [[0] * n for _ in range(n)]      # [정답][예측]
    wrong = []
    t0 = time.time()

    for f in files:
        truth = truth_of(f)
        img = Image.open(f).convert("RGB")
        with torch.no_grad():
            b = proc(images=img, return_tensors="pt").to(dev)
            v = feats(model.get_image_features(**b))
        v = v / v.norm(dim=-1, keepdim=True)
        probs = (100.0 * v @ txt.T).softmax(dim=-1)[0]
        pred = codes[int(probs.argmax())]
        conf[codes.index(truth)][codes.index(pred)] += 1
        if pred != truth:
            # 주제 축에서는 「어느 화풍의 그림이 틀렸나」가 알고 싶은 것이다
            tag = f.stem if a.axis != "subject" else f.parent.name
            wrong.append((tag, truth, pred, float(probs.max())))

    # ── 혼동표 ──────────────────────────────────────────────
    print("\n행=정답 · 열=예측")
    print("%-14s %s  정확도" % ("", " ".join("%4s" % c.split("-")[1] for c in codes)))
    hit = tot = 0
    for i, c in enumerate(codes):
        row = conf[i]
        s = sum(row)
        hit += row[i]
        tot += s
        acc = ("%3d%%" % (100 * row[i] / s)) if s else "  - "
        cells = " ".join(("%4d" % v) if v else "   ." for v in row)
        print("%-3s %-10s %s  %s" % (c.split("-")[1], ko[c][:9], cells, acc))
    print("\n전체 %d/%d = %.0f%% · %.0f초" % (hit, tot, 100 * hit / tot, time.time() - t0))

    # ── 어디서 섞이나 ───────────────────────────────────────
    pairs = {}
    for i in range(n):
        for j in range(n):
            if i != j and conf[i][j]:
                pairs[(codes[i], codes[j])] = conf[i][j]
    if pairs:
        print("\n많이 섞인 짝")
        for (t_, p_), v in sorted(pairs.items(), key=lambda x: -x[1])[:6]:
            print("  %-14s -> %-14s %d장" % (ko[t_], ko[p_], v))

    if wrong:
        print("\n틀린 것 (%d)" % len(wrong))
        for stem, t_, p_, pr in wrong[:15]:
            print("  %-10s %-12s -> %-12s (%.2f)" % (stem, ko[t_], ko[p_], pr))


if __name__ == "__main__":
    main()
