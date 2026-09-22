# -*- coding: utf-8 -*-
"""프로토타입 HTML 의 코칭 사전을 파이썬으로 옮긴다.

⛔ **역할이 끝난 도구다. 돌리지 마라.** (2026-09-21)

   `coaching/taxonomy.py` 가 이제 정본이다. 화면을 보면서 화풍을 17->9,
   조명을 11->9 로 줄이고 라벨도 고쳤는데, 프로토타입에는 그 결정이 없다.
   **다시 돌리면 오늘 이후의 결정이 전부 되돌아간다.**

   남겨두는 이유는 기록이다 — 무엇을 어디서 옮겨왔는지가 여기 적혀 있다.

    python 05_ML/tools/port_coaching.py            # 변환 + 검증
    python 05_ML/tools/port_coaching.py --check    # 검증만. 덮어쓰지 않는다

**손으로 옮기지 않는다.** 표현이 108개라 반드시 하나는 틀리고, **틀려도 티가 안 난다.**
전에 build-samples.py 의 정규식 하나 때문에 기준 6개를 조용히 잃은 적이 있다.
그래서 이 스크립트는 **개수가 안 맞으면 멈춘다.**

정규식으로 파싱하지 않는다 — 원본에 주석(/* */, //)과 작은따옴표 문자열,
꼬리 쉼표가 섞여 있어 정규식은 조용히 틀린 답을 낸다. 작은 파서를 쓴다.

원본은 다른 브랜치에 있으므로 `git show` 로 읽는다. 파일을 복사해오지 않는다 —
복사본은 원본이 바뀌어도 모른 채로 남는다.
"""
import argparse
import json
import pathlib
import re
import subprocess
import sys

# 윈도우 콘솔이 cp949 라 이모지 한 글자에 죽는다. **검증은 통과했는데**
# 결과를 찍다가 터지면 「이식이 실패했다」로 읽힌다. 출력만 UTF-8 로 고정한다.
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

SRC_REF = "feat/AI/Prompt_Coaching:kca/prototype-ai-coaching.html"
OUT = pathlib.Path(__file__).resolve().parents[1] / "coaching" / "taxonomy.py"

# 옮길 최상위 상수. 값은 「기대 개수」 — None 이면 개수를 안 본다
WANT = {
    "QUESTIONS": 15,      # 기준
    "DICT": None,         # 표현. 합계를 따로 센다
    "CATEGORIES": 5,
    "KNOWN_HARD": None,
    "VAGUE_KO": None,
    "AXIS_KO": None,
    "ORDER": None,
    "SLOT": None,
}
WANT_TERMS = 108          # 표현 총 개수


# ── JS 값 파서 ───────────────────────────────────────────────
class JsParser:
    """JS 객체 리터럴을 읽는다. 우리가 쓰는 만큼만 — 객체·배열·문자열·수·불리언.

    주석과 꼬리 쉼표를 건너뛰고, 따옴표 안의 내용은 건드리지 않는다.
    """

    def __init__(self, s, i=0):
        self.s, self.i = s, i

    def ws(self):
        s = self.s
        while self.i < len(s):
            c = s[self.i]
            if c in " \t\r\n":
                self.i += 1
            elif s.startswith("/*", self.i):
                j = s.index("*/", self.i)
                self.i = j + 2
            elif s.startswith("//", self.i):
                j = s.find("\n", self.i)
                self.i = len(s) if j < 0 else j + 1
            else:
                return

    def value(self):
        self.ws()
        c = self.s[self.i]
        if c == "{":
            return self.obj()
        if c == "[":
            return self.arr()
        if c in "'\"":
            return self.string()
        return self.atom()

    def obj(self):
        self.i += 1                      # {
        out = {}
        while True:
            self.ws()
            if self.s[self.i] == "}":
                self.i += 1
                return out
            key = self.string() if self.s[self.i] in "'\"" else self.ident()
            self.ws()
            assert self.s[self.i] == ":", "키 뒤에 : 가 없다: %r" % key
            self.i += 1
            out[key] = self.value()
            self.ws()
            if self.s[self.i] == ",":     # 꼬리 쉼표 허용
                self.i += 1

    def arr(self):
        self.i += 1                      # [
        out = []
        while True:
            self.ws()
            if self.s[self.i] == "]":
                self.i += 1
                return out
            out.append(self.value())
            self.ws()
            if self.s[self.i] == ",":
                self.i += 1

    def string(self):
        q = self.s[self.i]
        self.i += 1
        buf = []
        while True:
            c = self.s[self.i]
            if c == "\\":
                nx = self.s[self.i + 1]
                buf.append({"n": "\n", "t": "\t", "r": "\r"}.get(nx, nx))
                self.i += 2
            elif c == q:
                self.i += 1
                return "".join(buf)
            else:
                buf.append(c)
                self.i += 1

    def ident(self):
        m = re.compile(r"[A-Za-z_$][A-Za-z0-9_$]*").match(self.s, self.i)
        assert m, "키를 못 읽었다: %r" % self.s[self.i:self.i + 30]
        self.i = m.end()
        return m.group()

    def atom(self):
        m = re.compile(r"(true|false|null|-?\d+(?:\.\d+)?)").match(self.s, self.i)
        assert m, "값을 못 읽었다: %r" % self.s[self.i:self.i + 30]
        self.i = m.end()
        t = m.group()
        return {"true": True, "false": False, "null": None}.get(t) if t in (
            "true", "false", "null") else (float(t) if "." in t else int(t))


def grab(src, name):
    """`const NAME = <값>` 하나를 읽는다."""
    m = re.search(r"^const %s\s*=\s*" % re.escape(name), src, re.M)
    if not m:
        sys.exit("원본에서 %s 를 못 찾았다" % name)
    return JsParser(src, m.end()).value()


# ── 검증 ─────────────────────────────────────────────────────
MOJIBAKE = re.compile(r"[ÃÂìíîï][\x80-\xbf]")
HANGUL = re.compile(r"[가-힣]")


def check(data):
    """**틀리면 조용히 넘어가지 말고 멈춘다.**

    측정 코드가 틀리면 잘못된 결론을 확신하게 된다 — 판정 실측에서 세 번 겪었다.
    """
    bad = []
    Q, D, C = data["QUESTIONS"], data["DICT"], data["CATEGORIES"]

    if len(Q) != WANT["QUESTIONS"]:
        bad.append("기준 %d개 (기대 %d)" % (len(Q), WANT["QUESTIONS"]))
    n_terms = sum(len(v) for v in D.values())
    if n_terms != WANT_TERMS:
        bad.append("표현 %d개 (기대 %d)" % (n_terms, WANT_TERMS))
    if not data.get("VAGUE_KO"):
        bad.append("VAGUE_KO 가 비었다 — 막연한 표현을 되묻지 못하고 번역해버린다")
    if len(C) != WANT["CATEGORIES"]:
        bad.append("카테고리 %d개 (기대 %d)" % (len(C), WANT["CATEGORIES"]))

    # DICT 의 기준이 QUESTIONS 에도 있어야 한다. subject 는 질문이 따로 없다
    for ax in D:
        if ax not in Q and ax != "subject":
            bad.append("DICT 의 %s 가 QUESTIONS 에 없다" % ax)

    # SLOT/ORDER 오타 — 여기 없으면 **서술형 프롬프트에서 조용히 빠진다**
    known = set(Q) | {"subject"}
    for name in ("ORDER", "SLOT"):
        for ax in data[name]:
            if ax not in known:
                bad.append("%s 의 %s 가 기준 목록에 없다" % (name, ax))

    for ax, items in D.items():
        for e in items:
            if not e.get("ko") or not e.get("term"):
                bad.append("%s 에 ko/term 이 없는 항목: %r" % (ax, e))
            if "clause" not in e:
                bad.append("%s/%s 에 clause 가 없다" % (ax, e.get("ko")))
            for c in e.get("categories", []):
                if c not in C:
                    bad.append("%s/%s 의 카테고리 %r 가 목록에 없다" % (ax, e.get("ko"), c))

    # 한글이 깨졌는지 — 인코딩 사고를 세 번 겪었다
    blob = json.dumps(data, ensure_ascii=False)
    if MOJIBAKE.search(blob):
        bad.append("한글이 깨졌다 (mojibake)")
    if not HANGUL.search(blob):
        bad.append("한글이 하나도 없다 — 인코딩을 의심하라")

    return bad, n_terms


# ── 출력 ─────────────────────────────────────────────────────
HEAD = '''# -*- coding: utf-8 -*-
"""AI 코칭 — 기준과 표현. **자동 생성 파일이다. 직접 고치지 마라.**

    원본  kca/prototype-ai-coaching.html  (브랜치 feat/AI/Prompt_Coaching)
    생성  python 05_ML/tools/port_coaching.py
    원본 커밋  %(sha)s

고칠 일이 생기면 **프로토타입을 고치고 다시 변환한다.** 여기서 고치면
다음 변환 때 덮어써지고, 프로토타입과 서버가 조용히 어긋난다.

기준 %(n_axes)d개 · 표현 %(n_terms)d개 · 카테고리 %(n_cat)d개

용어
    기준(axis)   되물을 항목. lighting, mood 처럼
    표현(entry)  그 기준의 선택지. {ko, term, clause, verified, categories}
    clause       서술형 문장에 들어갈 영어 구절
    verified     공식 문서나 우리 실측으로 확인된 것. 배지로 보여준다
    categories   그 표현이 맞는 주제. 없으면 전부
"""
'''


def dump(name, val, comment=""):
    body = json.dumps(val, ensure_ascii=False, indent=4)
    body = body.replace(": true", ": True").replace(": false", ": False")
    return "%s%s = %s\n" % (comment, name, body)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="검증만 한다")
    a = ap.parse_args()

    root = pathlib.Path(__file__).resolve().parents[2]
    src = subprocess.run(["git", "show", SRC_REF], cwd=root, check=True,
                         capture_output=True).stdout.decode("utf-8")
    sha = subprocess.run(["git", "rev-parse", "--short",
                          SRC_REF.split(":")[0]], cwd=root, check=True,
                         capture_output=True).stdout.decode().strip()

    data = {k: grab(src, k) for k in WANT}
    bad, n_terms = check(data)

    print("기준 %d · 표현 %d · 카테고리 %d · 한계 %d · 원본 %s"
          % (len(data["QUESTIONS"]), n_terms, len(data["CATEGORIES"]),
             len(data["KNOWN_HARD"]), sha))
    print("기준별 표현 수")
    for ax, items in data["DICT"].items():
        v = sum(1 for e in items if e.get("verified"))
        print("  %-18s %3d개 (검증 %d)" % (ax, len(items), v))

    if bad:
        print("\n❌ 검증 실패 %d건" % len(bad))
        for b in bad:
            print("  -", b)
        sys.exit(1)
    print("\n✅ 검증 통과")

    if a.check:
        return

    OUT.parent.mkdir(parents=True, exist_ok=True)
    parts = [HEAD % {"sha": sha, "n_axes": len(data["QUESTIONS"]),
                     "n_terms": n_terms, "n_cat": len(data["CATEGORIES"])}]
    parts.append(dump("CATEGORIES", data["CATEGORIES"]))
    parts.append(dump("AXIS_KO", data["AXIS_KO"]))
    parts.append(dump(
        "QUESTIONS", data["QUESTIONS"],
        "# 되묻기 항목. priority 가 낮을수록 먼저 묻는다.\n"
        "# categories 가 있으면 그 주제에서만 묻는다.\n"))
    parts.append(dump(
        "DICT", data["DICT"],
        "# 기준별 표현. **닫힌 집합이 아니다** — 사전에 없는 말도 영어면 살린다.\n"
        "# 다만 verified 배지는 사전 안의 것에만 붙는다.\n"))
    parts.append(dump(
        "ORDER", data["ORDER"], "# 프롬프트에 넣는 순서\n"))
    parts.append(dump(
        "SLOT", data["SLOT"],
        "# 서술형 조립에서 어느 문장에 들어갈지.\n"
        "# **여기 없으면 서술형 프롬프트에 안 들어간다** — 기준을 추가하면 반드시 등록한다.\n"))
    parts.append(dump(
        "VAGUE_KO", data["VAGUE_KO"],
        "# 막연한 표현. 번역하지 말고 **되물어야** 하는 말들.\n"
        "# 판정 프롬프트에 반드시 같이 보낸다 — 코드에만 두고 LLM 에 안 보내서\n"
        "# 「좀 예쁘게」를 beautifully 로 번역해버린 적이 있다 (D11).\n"))
    parts.append(dump(
        "KNOWN_HARD", data["KNOWN_HARD"],
        "# 모델이 원래 잘 못하는 것. 되묻지 말고 한계를 알려야 한다.\n"
        "# hints 는 한국어 힌트 — 판정 프롬프트에 **반드시 같이 보낸다.**\n"
        "# 코드에만 두고 LLM 에 안 보내서 오판했던 적이 있다 (D11).\n"))

    OUT.write_text("\n".join(parts), encoding="utf-8")
    print("생성: %s (%d줄)" % (OUT, OUT.read_text(encoding="utf-8").count("\n")))


if __name__ == "__main__":
    main()
