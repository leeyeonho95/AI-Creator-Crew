# -*- coding: utf-8 -*-
"""VLM 과 CLIP 을 같은 이미지에 나란히 돌려 비교한다.

**둘 중 무엇이 맞나**를 정하려는 게 아니라, 각자 무엇을 잘하는지 보려는 것이다.

재는 것
    화풍 일치율      VLM 이 CLIP 과 같은 답을 내나. 정답지(폴더 이름)와도 비교한다
    형식 위반        목록 밖 값을 내는 비율. 프롬프트 강제가 실제로 먹히나
    표기 흩어짐      같은 대상을 몇 가지 이름으로 부르나 (자유 태그의 핵심 위험)
    사전 적중        낸 하위 태그 중 우리 사전에 있는 비율
    속도            장당 몇 초. CLIP 은 0.1초다

실행
    python 05_ML/eval/vlm_vs_clip.py                     화풍 표본
    python 05_ML/eval/vlm_vs_clip.py --dir samples_animal 동물 표본
    python 05_ML/eval/vlm_vs_clip.py --limit 10
"""
import argparse
import asyncio
import collections
import pathlib
import sys
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))

from tagging import taxonomy as T, vlm  # noqa: E402

ROOT = pathlib.Path(__file__).parent
KO_STYLE = {e.code: e.ko for e in T.STYLE}
KO_SUBJ = {e.code: e.ko for e in T.SUBJECT}


def clip_tagger():
    import config
    from tagging.clip import ClipTagger
    return ClipTagger(config.CLIP_MODEL)


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default="samples")
    ap.add_argument("--limit", type=int, default=0)
    a = ap.parse_args()

    base = ROOT / a.dir
    files = sorted(base.rglob("*.png"))
    if a.limit:
        files = files[: a.limit]
    assert files, "표본이 없다: %s" % base
    print("표본 %d장 · %s" % (len(files), base.name))

    tag = clip_tagger()
    print("CLIP 준비됨 (%s)\n" % tag.device)

    rows = []
    viol = collections.Counter()
    words = collections.Counter()
    t0 = time.time()

    for f in files:
        data = f.read_bytes()
        c = tag(data)
        c_style = c["style"][0].code if c["style"] else None

        try:
            raw, meter = await vlm.ask(data)
        except Exception as e:
            print("  %-26s VLM 실패 %s" % (f.stem, str(e)[:40]))
            continue
        v = vlm.verify(raw)

        for n in v["notes"]:
            viol[n.split(" -> ")[0]] += 1
        for w in v["known_detail"] + v["free_detail"]:
            words[w] += 1

        truth = f.parent.name if f.parent.name.startswith("style-") else None
        rows.append({"file": "%s/%s" % (f.parent.name, f.stem), "truth": truth,
                     "clip": c_style, "vlm": v["style"],
                     "main": v["subject_main"],
                     "known": v["known_detail"], "free": v["free_detail"],
                     "mod": v["moderation"],
                     "ms": (meter.get("total_ms") or 0)})

    # ── 표 ─────────────────────────────────────────────
    print("%-26s %-12s %-12s %s" % ("파일", "CLIP", "VLM", "하위 태그"))
    print("-" * 96)
    for r in rows:
        mark = "" if r["clip"] == r["vlm"] else "  <>"
        det = " · ".join(["%s*" % w for w in r["known"]] + r["free"])
        print("%-26s %-12s %-12s %s%s" % (
            r["file"][:26], KO_STYLE.get(r["clip"], "-"), KO_STYLE.get(r["vlm"], "-"),
            det[:44], mark))

    n = len(rows)
    same = sum(r["clip"] == r["vlm"] for r in rows)
    withtruth = [r for r in rows if r["truth"]]
    print("\n화풍")
    print("  CLIP = VLM   %d/%d = %.0f%%" % (same, n, 100 * same / max(n, 1)))
    if withtruth:
        ct = sum(r["clip"] == r["truth"] for r in withtruth)
        vt = sum(r["vlm"] == r["truth"] for r in withtruth)
        print("  정답 대비    CLIP %d/%d · VLM %d/%d" % (ct, len(withtruth), vt, len(withtruth)))

    kn = sum(len(r["known"]) for r in rows)
    fr = sum(len(r["free"]) for r in rows)
    print("\n하위 태그  총 %d개 · 사전 적중 %d (%.0f%%) · 자유 %d"
          % (kn + fr, kn, 100 * kn / max(kn + fr, 1), fr))
    print("  자주 나온 말")
    for w, c in words.most_common(12):
        print("    %-14s %d회%s" % (w, c, "  (사전)" if w in vlm.KNOWN_SUB else ""))

    if viol:
        print("\n형식 위반")
        for k, c in viol.most_common():
            print("  %-42s %d회" % (k[:42], c))
    else:
        print("\n형식 위반 없음")

    avg = sum(r["ms"] for r in rows) / max(n, 1) / 1000
    print("\n속도  VLM 장당 %.1f초 · 전체 %.0f초 (CLIP 은 0.1초)" % (avg, time.time() - t0))


if __name__ == "__main__":
    asyncio.run(main())
