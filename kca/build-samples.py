"""선택지 보기 이미지 배치 생성기.

팀 피드백 3번 — "사용자 입장에서는 네온/간판 빛 이런 옵션들이 어떤 느낌인지 모름".
`neon signage glow` 가 무슨 느낌인지는 **글자로 배울 수 있는 게 아니다.**
그래서 선택지마다 예시 이미지를 붙인다.

설계 근거는 `작업로그/2026-09-10-AI코칭-이미지생성기준.md` §5 다.

  - 사용자 요청 경로에서 만들지 않는다. **오프라인 배치 · 운영 비용**이다
  - 한 기준 안에서는 **같은 주제 문장 · 같은 시드**로 그 기준만 바꿔서 만든다
    → 옵션 간 차이가 그 옵션 때문이라는 게 보장된다
  - 모델이 바뀌면 **다시 만들어야 한다.** 옛 모델 예시를 붙여두면 사용자를 속이는 셈이다

왜 GMS 가 아니라 로컬 SD 인가
  보기 이미지는 사용자 경로가 아니라 배치다. GMS 는 1장 22.5 크레딧인데
  로컬 SD 는 0 이고, 무엇보다 **시드가 재현된다**(GMS 는 안 된다 — 매뉴얼 R15).
  §5-1 의 「같은 시드로 그 기준만 바꾼다」가 로컬에서는 그대로 성립한다.
  단 화풍이 최종 모델과 다르므로 **시연·검증용**이고, 모델 확정 후 재생성한다.

쓰는 법
  1) 서버를 먼저 띄운다 (모델을 올려야 하므로 --no-model 을 빼고)
       kca/.venv/Scripts/python.exe kca/sd-server.py
  2) 이 스크립트를 돌린다
       kca/.venv/Scripts/python.exe kca/build-samples.py
       kca/.venv/Scripts/python.exe kca/build-samples.py --axes lighting
       kca/.venv/Scripts/python.exe kca/build-samples.py --dry-run

결과
  kca/samples/<기준>/<term>.jpg   프로토타입이 상대 경로로 참조한다
  kca/samples/manifest.json       무슨 문장·시드·모델로 만들었는지 기록
"""

import argparse
import base64
import io
import json
import pathlib
import re
import sys
import time
import urllib.error
import urllib.request

HERE = pathlib.Path(__file__).resolve().parent
PROTO = HERE / "prototype-ai-coaching.html"
OUT = HERE / "samples"

# ── 기준별 고정 주제 ─────────────────────────────────────────
#
# §5-3 "1차는 한 주제로 통일. 주제가 다르면 비교가 흐려진다" 는
# **한 기준 안에서** 지켜야 하는 규칙이다. 기준 사이에는 달라도 된다 —
# 오히려 달라야 한다. 렘브란트 조명을 산 풍경에 걸 수는 없다.
#
#   {clause}  자리에 사전의 clause 가 그대로 들어간다.
#   시드는 기준마다 하나로 고정한다. 그래야 옵션만 변수가 된다.
AXIS_BASE = {
    # 조명 11개 중 4개(렘브란트·버터플라이·하이키·로우키)가 인물 전용이다.
    # 기준 전체를 인물 주제로 통일한다 — 네온·역광·노을빛도 인물에 걸린다.
    "lighting": dict(seed=41822, bases={
        "*": "a portrait of a young person standing on a city street, {clause}"}),

    # 선택지 자체가 장소다. 주제에 장소를 넣으면 지시가 충돌한다.
    "environment": dict(seed=90114, bases={
        "*": "a lone figure {clause}"}),

    "composition_angle": dict(seed=20573, bases={
        "*": "a lone figure standing on a city street, {clause}"}),
    "composition_shot": dict(seed=33107, bases={
        "*": "a lone figure standing by a lake, {clause}"}),
    "mood": dict(seed=57291, bases={
        "*": "a narrow city alley after rain, {clause}"}),

    # ── 카테고리 전용 기준 (2026-09-11 확장) ──
    # 표정은 얼굴이 보여야 의미가 있다 -> 클로즈업 주제
    "expression": dict(seed=11204, bases={
        "person": "a close-up portrait of a young person, {clause}"}),

    # 자세는 인물과 동물이 선택지를 나눠 쓴다. 주제도 갈라야 한다 —
    # 「웅크린」을 사람에, 「기대선」을 고양이에 걸면 비교가 무의미해진다
    "pose": dict(seed=62815, bases={
        "person": "a full-body photograph of a young person {clause}, on a city street",
        "animal": "a photograph of a cat {clause}, in a sunlit room"}),

    "outfit": dict(seed=47390, bases={
        "person": "a full-body photograph of a young person {clause}, on a city street"}),

    # 재질은 셋으로 갈린다. 세라믹을 고양이에, 털을 건물에 걸 수 없다
    "material": dict(seed=75512, bases={
        "object": "a simple cup on a wooden table, {clause}",
        "animal": "a close-up of a cat, {clause}",
        "architecture": "a small museum building by a river, {clause}"}),

    # 개수 clause 는 이미 완결된 문장이다 ("There are two of them in frame.")
    # 그래서 주제 뒤에 마침표로 잇는다
    "count": dict(seed=98077, bases={
        "*": "coffee cups on a wooden table. {clause}"}),

    "weather": dict(seed=30649, bases={
        "landscape": "a mountain valley with a winding river, {clause}"}),
    "season": dict(seed=84120, bases={
        "landscape": "a mountain valley with a winding river, {clause}"}),
    "arch_style": dict(seed=25908, bases={
        "architecture": "a museum building by a river, {clause}"}),
    "time_of_day": dict(seed=68440, bases={
        "landscape": "a mountain valley with a winding river, {clause}"}),
}


def base_for(ax, cats):
    """엔트리의 카테고리에 맞는 주제를 고른다.

    엔트리에 categories 가 없으면 ['*'] 로 들어온다.
    맞는 주제가 없으면 None -> 호출부에서 건너뛰고 이유를 출력한다."""
    bases = AXIS_BASE[ax]["bases"]
    for c in cats:
        if c in bases:
            return bases[c]
    return bases.get("*")


SUFFIX = "photograph, sharp focus"

STEPS, SIZE, CFG, THUMB = 20, 512, 7.0, 320

# 줄바꿈 리터럴. 문자열 안에 이스케이프로 적다가 깨진 적이 있어 상수로 둔다
CRLF, LF = chr(13) + chr(10), chr(10)


def slug(term):
    """term 을 파일명으로. 프로토타입의 slug() 와 반드시 같은 규칙이어야 한다."""
    return re.sub(r"[^a-z0-9]+", "-", term.lower()).strip("-")


def parse_dict():
    """프로토타입 HTML 의 DICT 를 읽는다.

    사전을 두 곳에 두면 반드시 어긋난다. HTML 이 원본이고 여기서 읽어 쓴다."""
    src = PROTO.read_text(encoding="utf-8")
    blk = src[src.index("const DICT"):src.index("const QUESTIONS")]
    out, cur = {}, None
    for line in blk.splitlines():
        # 들여쓰기 2칸만 기준 이름이다. \s* 로 느슨하게 두면
        # `categories:[...]` 같은 줄을 새 기준으로 착각해 뒤 항목들이
        # 가짜 기준으로 들어가고 **조용히 사라진다** (실제로 6개를 잃었다)
        m = re.match(r"  (\w+):\s*\[", line)
        if m:
            cur = m.group(1)
            out[cur] = []
            continue
        if cur is None:
            continue
        t = re.search(r"term:'([^']*)'", line)
        c = re.search(r"clause:'([^']*)'", line)
        k = re.search(r"ko:'([^']*)'", line)
        g = re.search(r"categories:\[([^\]]*)\]", line)
        if t and c:
            # categories 를 읽어야 주제를 고를 수 있다. 전에는 안 읽어서
            # 기준당 주제 하나만 쓸 수 있었다
            cats = ([x.strip().strip("'") for x in g.group(1).split(",")]
                    if g else ["*"])
            out[cur].append(dict(ko=k.group(1) if k else "", term=t.group(1),
                                 clause=c.group(1), cats=cats))
    # 가짜 기준이 섞였는지 확인한다. 조용히 사라지는 것보다 멈추는 게 낫다
    unknown = [k for k in out if k not in AXIS_BASE]
    if unknown:
        raise SystemExit("사전 파싱에 모르는 기준이 섞였다: %s" % ", ".join(unknown))
    return out


def gen(base_url, prompt, seed):
    """로컬 SD 서버에 1장 요청. 6GB VRAM 이라 서버가 한 번에 하나만 받는다."""
    body = json.dumps(dict(prompt=prompt, steps=STEPS, width=SIZE, height=SIZE,
                           cfg_scale=CFG, seed=seed)).encode()
    req = urllib.request.Request(base_url + "/sdapi/v1/txt2img", data=body,
                                 headers={"Content-Type": "application/json"})
    for attempt in range(30):
        try:
            with urllib.request.urlopen(req, timeout=300) as r:
                return base64.b64decode(json.loads(r.read())["images"][0])
        except urllib.error.HTTPError as e:
            if e.code == 429:          # 이미 생성 중. 순차로 돌려야 한다
                time.sleep(2)
                continue
            raise RuntimeError("HTTP %d %s" % (e.code, e.read()[:200].decode("utf-8", "replace")))
    raise RuntimeError("서버가 계속 사용 중입니다")


def save(png, path):
    """썸네일이라 320px jpg 로 줄인다. PIL 이 없으면 원본 png 로 떨어진다."""
    try:
        from PIL import Image
        im = Image.open(io.BytesIO(png)).convert("RGB")
        im.thumbnail((THUMB, THUMB), Image.LANCZOS)
        im.save(path, "JPEG", quality=86, optimize=True)
        return path
    except ImportError:
        alt = path.with_suffix(".png")
        alt.write_bytes(png)
        return alt


def sync_flags(made):
    """DICT 의 sample 플래그를 실제 생성된 파일에 맞춘다.

    지금까지는 4개에만 손으로 붙어 있어서 **파일 유무와 무관했다.**
    「보기 이미지 있음」이라고 표시하면서 그림이 없으면 그게 거짓말이다.

    HTML 이 사전의 원본이므로 여기서 되쓴다. 줄바꿈은 파일 것을 그대로 지킨다."""
    src = open(PROTO, encoding="utf-8", newline="").read()
    nl = CRLF if CRLF in src else LF
    i, j = src.index("const DICT"), src.index("const QUESTIONS")
    head, blk, tail = src[:i], src[i:j], src[j:]

    lines, changed = [], 0
    for line in blk.split(nl):
        t = re.search(r"term:'([^']*)'", line)
        if t:
            has, was = t.group(1) in made, "sample:1" in line
            line = re.sub(r",\s*sample:1", "", line)
            if has:
                # 엔트리의 닫는 중괄호 앞에 붙인다
                k = line.rindex("}")
                line = line[:k].rstrip().rstrip(",") + ", sample:1 " + line[k:]
            if has != was:
                changed += 1
        lines.append(line)

    with open(PROTO, "w", encoding="utf-8", newline="") as f:
        f.write(head + nl.join(lines) + tail)
    return changed


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base", default="http://127.0.0.1:7860")
    ap.add_argument("--axes", nargs="*", help="비우면 전부")
    ap.add_argument("--force", action="store_true", help="이미 있는 것도 다시 만든다")
    ap.add_argument("--dry-run", action="store_true", help="보낼 문장만 출력하고 끝")
    ap.add_argument("--export", metavar="JSON",
                    help="생성 계획을 JSON 으로 저장하고 끝낸다. "
                         "GPU 서버(주피터)가 이 파일만 읽어 생성한다 — 사전을 복사하지 않는다")
    ap.add_argument("--sync", metavar="JSON", nargs="?", const="kca/samples-plan.json",
                    help="GPU 서버에서 받은 samples/ 를 훑어 sample 플래그를 맞춘다. "
                         "계획 JSON 의 file -> term 대응표를 쓴다 (slug 는 되돌릴 수 없다)")
    ap.add_argument("--size", type=int, default=SIZE,
                    help="생성 크기. 로컬 SD 1.5 는 512, 서버 SDXL 은 1024")
    a = ap.parse_args()

    if a.sync:
        # 서버에서 만든 파일을 받은 뒤 부르는 마지막 단계.
        # 파일이 실제로 있는 것만 플래그를 세운다 — 「보기 이미지 있음」이
        # 파일 유무와 어긋나면 그게 거짓말이다
        pj = pathlib.Path(a.sync)
        if not pj.is_file():
            sys.exit("계획 JSON 이 없다: %s  (먼저 --export 로 뽑는다)" % pj)
        items = json.loads(pj.read_text(encoding="utf-8"))["items"]
        made, missing = {}, []
        for it in items:
            f = OUT / it["file"]
            alt = f.with_suffix(".png")          # PIL 이 없던 환경의 대비
            if f.exists() or alt.exists():
                made[it["term"]] = f if f.exists() else alt
            else:
                missing.append(it["file"])
        changed = sync_flags(made)
        print("이미지 %d/%d개 확인 · sample 플래그 %d곳 갱신"
              % (len(made), len(items), changed))
        if missing:
            print("없는 파일 %d개 (해당 선택지에는 그림이 안 붙는다):" % len(missing))
            for f in missing[:15]:
                print("   " + f)
            if len(missing) > 15:
                print("   ... 외 %d개" % (len(missing) - 15))
        return

    DICT = parse_dict()
    axes = a.axes or list(AXIS_BASE)
    unknown = [x for x in axes if x not in AXIS_BASE]
    if unknown:
        sys.exit("주제 문장이 없는 기준: " + ", ".join(unknown))

    plan, skipped = [], []
    for ax in axes:
        cfg = AXIS_BASE[ax]
        for e in DICT.get(ax, []):
            base = base_for(ax, e["cats"])
            if not base:
                skipped.append((ax, e["term"], "/".join(e["cats"])))
                continue
            path = OUT / ax / (slug(e["term"]) + ".jpg")
            # count 의 clause 는 완결된 문장이라 접미사를 붙이면 어색해진다
            prompt = base.format(clause=e["clause"])
            if not prompt.rstrip().endswith("."):
                prompt += ", " + SUFFIX
            plan.append((ax, e, path, prompt, cfg["seed"]))

    if skipped:
        print("주제가 없어 건너뜀 %d개:" % len(skipped))
        for ax, t, c in skipped:
            print("   %-18s %-28s (카테고리 %s)" % (ax, t, c))

    todo = [p for p in plan if a.force or not p[2].exists()]
    print("%d개 선택지 · 생성 대상 %d개 · 이미 있음 %d개"
          % (len(plan), len(todo), len(plan) - len(todo)))
    print("예상 시간 약 %d분 (1장 8초 가정) · 비용 0" % max(1, round(len(todo) * 8 / 60)))

    if a.export:
        out = dict(
            note="선택지 보기 이미지 생성 계획. 기준마다 주제·시드를 고정하고 clause 만 바꿨다",
            created=time.strftime("%Y-%m-%d %H:%M"),
            steps=STEPS, size=a.size, cfg_scale=CFG, thumb_px=THUMB, suffix=SUFFIX,
            items=[dict(axis=ax, term=e["term"], ko=e["ko"],
                        file="%s/%s.jpg" % (ax, slug(e["term"])),
                        prompt=prompt, seed=seed)
                   for ax, e, path, prompt, seed in plan],
        )
        p = pathlib.Path(a.export)
        p.write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding="utf-8")
        print("계획 %d건 -> %s" % (len(out["items"]), p))
        return

    if a.dry_run:
        for ax, e, path, prompt, seed in plan:
            print("\n[%s] %s (%s)\n  seed=%d\n  %s" % (ax, e["ko"], e["term"], seed, prompt))
        return

    made, fail = {}, []
    for i, (ax, e, path, prompt, seed) in enumerate(todo, 1):
        path.parent.mkdir(parents=True, exist_ok=True)
        print("[%d/%d] %s / %s ... " % (i, len(todo), ax, e["term"]), end="", flush=True)
        t0 = time.time()
        try:
            out = save(gen(a.base, prompt, seed), path)
            made[e["term"]] = out
            print("%.1fs  %s" % (time.time() - t0, out.name))
        except Exception as ex:
            fail.append((ax, e["term"], str(ex)))
            print("실패 — %s" % ex)

    # 이미 있던 것도 플래그 대상이다
    for ax, e, path, _, _ in plan:
        if path.exists():
            made.setdefault(e["term"], path)

    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "manifest.json").write_text(json.dumps(dict(
        note="선택지 보기 이미지. 기준마다 주제·시드를 고정하고 clause 만 바꿨다",
        generated_at=time.strftime("%Y-%m-%d %H:%M"),
        generator="local SD via sd-server.py", steps=STEPS, size=SIZE,
        cfg_scale=CFG, thumb_px=THUMB, suffix=SUFFIX,
        axes={ax: AXIS_BASE[ax] for ax in axes},
        files={t: str(p.relative_to(HERE)).replace("\\", "/") for t, p in sorted(made.items())},
    ), ensure_ascii=False, indent=2), encoding="utf-8")

    changed = sync_flags(made)
    print("\n생성 %d · 실패 %d · sample 플래그 %d곳 갱신" % (len(made) - (len(plan) - len(todo)), len(fail), changed))
    print("manifest: %s" % (OUT / "manifest.json"))
    for ax, term, err in fail:
        print("  실패 %s / %s — %s" % (ax, term, err))
    if fail:
        print("\n실패한 것만 다시: --axes %s" % " ".join(sorted({f[0] for f in fail})))


if __name__ == "__main__":
    main()
