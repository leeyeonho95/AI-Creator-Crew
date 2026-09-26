"""gateway 경유 응답과 소유 서비스 직접 응답을 경로마다 비교한다 (MSA 0단계 이슈 5번 검증).

--legacy 를 주면 artwork·evaluation·studio 몫 경로를 옛 app 직접 응답과도 비교한다 — 옮긴 뒤에도 같은 상태 코드를 내는지.
공용 계정으로 띄운 app 에서만 뜻이 있다. 전용 계정(aicc_app)으로 띄운 MSA 스택의 app 은 그 표를 볼 수 없어 500 이 나므로 빼고 돌린다.

사용: python route_check.py <local-auth.env 가 있는 폴더> [--legacy]. 절차는 docs/features/msa-work-log.md "환경 메모".
"""
import http.cookiejar
import json
import re
import sys
import urllib.error
import urllib.request

GATEWAY = "http://localhost:8080"
APP = "http://localhost:18080"
IDENTITY = "http://localhost:8081"
ARTWORK = "http://localhost:8082"
EVALUATION = "http://localhost:8083"
STUDIO = "http://localhost:8085"
MENTORING = "http://localhost:8086"
here = sys.argv[1]  # local-auth.env(LOCAL_AUTH_KEY=...) 가 있는 저장소 밖 폴더
compare_legacy = "--legacy" in sys.argv[2:]
local_key = open(f"{here}/local-auth.env").read().strip().split("=", 1)[1]

jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def call(base, method, path, body=None, auth=True):
    headers = {"Accept": "application/json"}
    data = None
    if method != "GET":
        headers["Content-Type"] = "application/json"
        data = json.dumps(body if body is not None else {}).encode()
        xsrf = next((c.value for c in jar if c.name == "AICC_XSRF_TOKEN"), None)
        if xsrf and auth:
            headers["X-XSRF-TOKEN"] = xsrf
    req = urllib.request.Request(base + path, data=data, method=method, headers=headers)
    o = opener if auth else urllib.request.build_opener()
    try:
        with o.open(req, timeout=20) as r:
            return r.status, r.read()[:300]
    except urllib.error.HTTPError as e:
        return e.code, e.read()[:300]
    except Exception as e:  # 연결 실패 등
        return f"ERR {type(e).__name__}", b""


def owner(method, path):
    if path == "/api/auth" or path.startswith("/api/auth/"):
        return "identity", IDENTITY
    if path == "/api/users/me":
        return "identity", IDENTITY
    if path == "/api/users/me/wallet" and method == "PATCH":
        return "identity", IDENTITY
    # infra/nginx/msa.conf 와 같은 규칙(3b). 리포트·열람권·출처·Rating 은 app 에 남는다
    if re.fullmatch(r"/api/users/me/works/[^/]+/report/?", path):
        return "app", APP
    if path == "/api/users/me/works" or path.startswith("/api/users/me/works/"):
        return "artwork", ARTWORK
    if re.fullmatch(r"/api/works/[^/]+/rating/?", path):
        return "evaluation", EVALUATION
    if path == "/api/works" or path.startswith("/api/works/") or path == "/api/styles"             or path.startswith("/api/tags/") or path.startswith("/api/admin/ai/"):
        return "artwork", ARTWORK
    # 5단계: 스튜디오의 분류·출품 경로 셋은 artwork-service, 나머지 스튜디오·코칭·토큰 잔액은 studio-service(결정 #28)
    if path == "/api/studio/classify" or re.fullmatch(r"/api/studio/works/[^/]+/(classification|submit)/?", path):
        return "artwork", ARTWORK
    if path.startswith("/api/studio/") or path.startswith("/api/coach/") or path == "/api/tokens/balance":
        return "studio", STUDIO
    # 6단계: 멘토 찾기·멘토링은 mentoring-service(정책 2)
    if any(path == p or path.startswith(p + "/") for p in ("/api/mentors", "/api/mentorings", "/api/admin/mentorings")):
        return "mentoring", MENTORING
    if path == "/api/admin/works" or path.startswith("/api/admin/works/"):
        return "artwork", ARTWORK
    if path == "/api/admin/rewards" or path.startswith("/api/admin/rewards/"):
        return "evaluation", EVALUATION
    # 4단계: 투표·랭킹·시즌·게임은 evaluation-service
    if any(path == p or path.startswith(p + "/") for p in ("/api/play", "/api/rankings", "/api/seasons", "/api/game")):
        return "evaluation", EVALUATION
    return "app", APP


# 1) CSRF 쿠키를 받고 gateway 로 로컬 로그인 (app 소유 경로)
call(GATEWAY, "GET", "/api/users/me")
st, body = call(GATEWAY, "POST", "/api/auth/local/login", {"key": local_key, "rememberMe": False})
print("gateway 로컬 로그인:", st, body[:120].decode("utf-8","replace"))
print("쿠키:", sorted(c.name for c in jar))
st, body = call(GATEWAY, "GET", "/api/users/me")
print("gateway /api/users/me (identity):", st, body[:160].decode("utf-8","replace"))

with urllib.request.urlopen(APP + "/v3/api-docs", timeout=20) as r:
    docs = json.load(r)
routes = [(m.upper(), p) for p, v in docs["paths"].items() for m in v
          if m in ("get", "post", "put", "patch", "delete") and p.startswith("/api")]
skip = {("POST", "/api/auth/logout"), ("POST", "/api/auth/local/login")}
rows = []
for method, path in routes:
    if (method, path) in skip:
        continue
    concrete = re.sub(r"\{[^}]+\}", "1", path)
    name, base = owner(method, path)
    g = call(GATEWAY, method, concrete)
    d = call(base, method, concrete)
    legacy = call(APP, method, concrete)[0] if compare_legacy and name in ("artwork", "evaluation", "studio") else d[0]
    rows.append((method, path, name, g[0], d[0], g[1][:90], legacy))

bad = [r for r in rows if r[3] != r[4] or r[3] in (502, 503, 504) or str(r[3]).startswith("ERR")]
print(f"\n검사 {len(rows)}개, gateway≠직접 또는 502/연결오류 {len(bad)}개")
for r in bad:
    print("  ", r)
moved = [r for r in rows if r[2] in ("artwork", "evaluation", "studio") and r[4] != r[6]]
if compare_legacy:
    print(f"artwork·evaluation 경로 {sum(1 for r in rows if r[2] in ('artwork', 'evaluation'))}개 중 옛 app 과 상태가 다른 것 {len(moved)}개")
    for r in moved:
        print("   ", r[0], r[1], r[2], r[4], "app", r[6], r[5][:60])
from collections import Counter
print("gateway 상태 분포:", Counter(r[3] for r in rows))
gw404 = [r for r in rows if r[3] in (404, 500)]
print("gateway 404·500 (본문 앞부분):")
for r in gw404:
    print("  ", r[0], r[1], r[2], r[5].decode("utf-8", "replace"))

# 2) 로그아웃은 마지막에: gateway 경유로 identity 가 받고 쿠키를 지우는지
st, body = call(GATEWAY, "POST", "/api/auth/logout")
print("\ngateway 로그아웃:", st, body[:120])
st, _ = call(GATEWAY, "GET", "/api/users/me")
print("로그아웃 뒤 /api/users/me:", st)
# CSRF 없이 쓰기 요청은 막혀야 한다
st, _ = call(GATEWAY, "PATCH", "/api/users/me", {}, auth=False)
print("CSRF·쿠키 없이 PATCH /api/users/me:", st)
