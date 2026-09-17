# -*- coding: utf-8 -*-
"""자유 태그를 모아 **사전에 올릴 후보**를 뽑는다.

하위 태그를 손으로 짜내는 건 끝이 없다. 「강아지·고양이·토끼·…」를 우리가 계속
적는 대신, 모델이 낸 말을 **상위별로 세어** 자주 나오는 것을 올린다.

    「토끼」가 subject-4 밑에서 37회  ->  subject-4-14 로 승격

그래서 **어느 상위 밑에서 나왔나**가 낱말 자체만큼 중요하다. CLIP 이 상위를 정하고
그 범위를 VLM 에 넣어주므로, 나온 말에 자리표가 같이 붙는다.

--no-scope 로 범위 없이도 돌려 본다. 좁혀서 받으면 수확물이 기존 분류 안쪽으로만
모이므로, 아예 새 칸이 필요한지는 조건 없는 쪽을 봐야 안다.

재는 것
    사전 적중      낸 말 중 이미 사전에 있는 비율. 높으면 사전이 충분하다는 뜻
    상위별 빈출어   승격 후보. 이게 이 스크립트의 본론이다
    범위 밖        CLIP 상위 오답의 신호 — 과일 그림을 「동물」로 좁힌 장
    형식 위반      프롬프트 강제가 실제로 먹히나
    속도           장당 몇 초

실행
    python 05_ML/eval/harvest.py
    python 05_ML/eval/harvest.py --dir samples_animal --limit 10
    python 05_ML/eval/harvest.py --no-scope
"""
import argparse
import asyncio
import collections
import pathlib
import sys

# 윈도우 콘솔이 cp949 라 em-dash 하나에 죽는다. 출력만 UTF-8 로 고정한다
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))

from tagging import taxonomy as T, vlm  # noqa: E402

ROOT = pathlib.Path(__file__).parent
KO_SUBJ = {e.code: e.ko for e in T.SUBJECT}


def clip_tagger():
    import config
    from tagging.clip import ClipTagger
    return ClipTagger(config.CLIP_MODEL)


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default="samples")
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--no-scope", action="store_true",
                    help="범위를 안 주고 돌린다. 새 상위가 필요한지 볼 때")
    a = ap.parse_args()

    base = ROOT / a.dir
    files = sorted(base.rglob("*.png"))
    if a.limit:
        files = files[: a.limit]
    assert files, "표본이 없다: %s" % base
    print("표본 %d장 · %s%s" % (len(files), base.name, "  (범위 없음)" if a.no_scope else ""))

    tag = None if a.no_scope else clip_tagger()
    if tag:
        print("CLIP 준비됨 (%s)" % tag.device)
    print()

    viol = collections.Counter()
    byparent = collections.defaultdict(collections.Counter)
    hit = miss = 0
    outside = []
    t0 = time.time()
    ms = []

    for f in files:
        data = f.read_bytes()
        top = None
        if tag:
            c = tag(data)
            mains = [t for t in c["subject"] if t.parent is None]
            top = mains[0].code if mains else None

        try:
            raw, meter = await vlm.ask(data, KO_SUBJ.get(top))
            raw, _ = await vlm.to_korean(raw)     # 영어로 받아 한국어로 옮긴다
        except Exception as e:
            print("  %-26s VLM 실패 %s" % (f.stem, str(e)[:40]))
            continue
        v = vlm.verify(raw, top)

        for n in v["notes"]:
            viol[n.split(" -> ")[0].split(" (")[0]] += 1
        hit += len(v["known_detail"])
        miss += len(v["free_detail"])
        for w in v["free_detail"]:
            byparent[top or "(범위 없음)"][w] += 1
        for e in v["known_detail"]:
            if top and e.parent != top:
                outside.append((f.stem, e.ko, top))
        ms.append(meter.get("total_ms") or 0)

        det = " · ".join([e.ko + "*" for e in v["known_detail"]] + v["free_detail"])
        print("%-26s %-12s %s" % (f.stem[:26], KO_SUBJ.get(top, "-"), det[:52]))

    # ── 본론 ───────────────────────────────────────────
    print("\n상위별 빈출어 — 2회 이상이면 승격 후보")
    for parent, ws in sorted(byparent.items()):
        top_ws = [(w, n) for w, n in ws.most_common(10)]
        if not top_ws:
            continue
        print("  %s" % KO_SUBJ.get(parent, parent))
        for w, n in top_ws:
            print("    %-16s %d회%s" % (w, n, "   <- 후보" if n >= 2 else ""))

    tot = hit + miss
    print("\n하위 태그  총 %d개 · 사전 적중 %d (%.0f%%) · 사전 밖 %d"
          % (tot, hit, 100 * hit / max(tot, 1), miss))

    if outside:
        print("\n범위 밖 사전 낱말 — **CLIP 상위 오답의 신호**")
        for stem, ko, top in outside[:15]:
            print("  %-26s %s (범위는 %s)" % (stem[:26], ko, KO_SUBJ.get(top, top)))

    if viol:
        print("\n형식 위반")
        for k, n in viol.most_common():
            print("  %-42s %d회" % (k[:42], n))
    else:
        print("\n형식 위반 없음")

    avg = sum(ms) / max(len(ms), 1) / 1000
    print("\n속도  VLM 장당 %.1f초 · 전체 %.0f초 (CLIP 은 0.1초)" % (avg, time.time() - t0))


if __name__ == "__main__":
    asyncio.run(main())
