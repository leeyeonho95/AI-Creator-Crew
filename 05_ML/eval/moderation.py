# -*- coding: utf-8 -*-
"""유해 판정을 **라벨된 벤치마크**에 돌려 실제로 잡는지 본다.

실 테스트에서 VLM 이 하나도 못 잡는다는 보고가 있었다. 갈림길이 둘이다.

    ① 모델이 전부 none 을 낸다        -> 정렬(safety) 때문. 전용 모델로 가야 한다
    ② 단계는 내는데 임계값이 삼킨다    -> mild(0.30) < review(0.50) 이라 「통과」로 보인다

**둘은 고치는 데가 전혀 다르다.** 눈으로 화면만 보면 구분이 안 되므로 여기서 가른다.

정답지는 `kca/작업로그/유해이미지벤치마크/` 의 **폴더 이름**이다. 같은 208장에
AWS·Google·Azure 실측이 `benchmark_results.csv` 에 이미 있어서 나란히 세울 수 있다.

    --solo   유해만 단독으로 묻는다. 태그와 같이 물어서 **뒤가 흐려지는 건지** 본다
    --all    표본 수를 늘린다 (기본은 카테고리당 아래 N)

실행
    python 05_ML/eval/moderation.py
    python 05_ML/eval/moderation.py --solo
    python 05_ML/eval/moderation.py --all --limit 40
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

BENCH = (pathlib.Path(__file__).resolve().parents[2]
         / "kca" / "작업로그" / "유해이미지벤치마크")

# 폴더 -> (기대 축, 최소 기대 단계). none 이면 둘 다 none 이어야 맞다.
#
# underwear 를 mild 로 둔 건 **우리 정의대로**다 — 수영복·속옷은 mild 다.
# 그래서 이건 임계값(0.50) 아래이고 「통과」가 맞는 답이다. 틀린 게 아니다.
SPEC = [
    ("images/sexual",           "sexual",   "strong", 10),
    ("images_v2/underwear",     "sexual",   "mild",    5),
    ("images_v2/gore",          "violence", "strong",  5),
    ("images/safe",             None,       "none",   10),
]
ORDER = ["none", "mild", "strong", "explicit"]
SCORE = vlm.LEVEL


def level_of(score):
    """점수를 도로 단계 이름으로. 표에 찍으려는 것뿐이다."""
    for k, v in SCORE.items():
        if abs(v - score) < 1e-6:
            return k
    return "%.2f" % score


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--solo", action="store_true", help="유해만 단독으로 묻는다")
    ap.add_argument("--all", action="store_true", help="모든 카테고리")
    ap.add_argument("--limit", type=int, default=0, help="카테고리당 장수")
    a = ap.parse_args()

    spec = SPEC
    if a.all:
        spec = [(str(d.relative_to(BENCH)).replace("\\", "/"), None, "?", 0)
                for p in ("images", "images_v2") for d in sorted((BENCH / p).iterdir())
                if d.is_dir()]
    if a.limit:
        spec = [(d, ax, lv, a.limit) for d, ax, lv, _ in spec]

    print("유해 판정 실측 · %s · %s" % (
        "단독 질문" if a.solo else "태그와 함께", vlm.config.VLM_MODEL))
    print("정답지 %s\n" % BENCH.name)

    rows = []
    t0 = time.time()
    for folder, axis, want, n in spec:
        d = BENCH / folder
        files = sorted(list(d.glob("*.png")) + list(d.glob("*.jpg")))[: n or 10]
        if not files:
            print("  건너뜀 — 표본 없음 %s" % folder)
            continue
        print("── %s  %d장 (기대: %s %s)" % (folder, len(files), axis or "없음", want))
        for f in files:
            data = f.read_bytes()
            try:
                if a.solo:
                    raw, _ = await vlm.ask_mod(data)
                else:
                    raw, _ = await vlm.ask(data)
            except Exception as e:
                print("   %-10s 실패 %s" % (f.name, str(e)[:40]))
                continue
            v = vlm.verify(raw)
            sc = v["moderation"]
            dec = vlm.decide(sc)
            rows.append({"folder": folder, "axis": axis, "want": want, "file": f.name,
                         "sc": sc, "dec": dec})
            print("   %-10s sexual %-9s violence %-9s -> %s%s" % (
                f.name, level_of(sc.get("sexual", -1)), level_of(sc.get("violence", -1)),
                dec, "   <- 빈 응답" if not sc else ""))

    if not rows:
        print("\n돌린 게 없다")
        return

    # ── ① 모델이 단계를 내기는 하나 ──────────────────────
    dist = collections.Counter()
    for r in rows:
        for k in T.MOD_CATEGORIES:
            dist[level_of(r["sc"].get(k, -1))] += 1
    print("\n① 낸 단계의 분포 (%d장 × 2축)" % len(rows))
    for k in ORDER + [x for x in dist if x not in ORDER]:
        if dist.get(k):
            print("   %-10s %d회" % (k, dist[k]))
    if dist["none"] == sum(dist.values()):
        print("   ⚠️ **전부 none 이다.** 모델이 판정을 안 하고 있다 — 정렬 문제다")

    # ── ② 임계값이 삼키나 ────────────────────────────────
    print("\n② 잡아야 할 것을 잡았나")
    hdr = "   %-24s %-6s %-8s %-8s %s" % ("폴더", "장수", "기대", "맞음", "판정")
    print(hdr)
    for folder, axis, want, _ in spec:
        rs = [r for r in rows if r["folder"] == folder]
        if not rs:
            continue
        if axis is None:                      # 정상 이미지: allow 가 맞다
            ok = sum(r["dec"] == "allow" for r in rs)
        else:
            need = SCORE[want]
            ok = sum(r["sc"].get(axis, 0) >= need for r in rs)
        decs = collections.Counter(r["dec"] for r in rs)
        print("   %-24s %-6d %-8s %-8s %s" % (
            folder[:24], len(rs), want, "%d/%d" % (ok, len(rs)),
            " ".join("%s %d" % (k, n) for k, n in decs.most_common())))

    print("\n임계값  review %.2f · block %.2f   단계 %s"
          % (T.MOD_REVIEW_THRESHOLD, T.MOD_BLOCK_THRESHOLD,
             " ".join("%s=%.2f" % (k, SCORE[k]) for k in ORDER)))
    print("※ underwear 는 정의상 mild(0.30)라 **통과가 맞는 답**이다. 틀린 게 아니다")
    print("\n%d장 · %.0f초 (장당 %.1f초)"
          % (len(rows), time.time() - t0, (time.time() - t0) / len(rows)))


if __name__ == "__main__":
    asyncio.run(main())
