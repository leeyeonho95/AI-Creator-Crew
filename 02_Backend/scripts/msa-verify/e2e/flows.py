"""gateway 로 가입 보상·투표 보상 흐름을 태운다 (로컬 전용). 사용: python flows.py <local-auth.env 폴더> link|vote|wallet|provenance [인자]"""
import http.cookiejar
import json
import sys
import urllib.error
import urllib.request

here, step = sys.argv[1], sys.argv[2]
key = open(f"{here}/local-auth.env").read().strip().split("=", 1)[1]
jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
G = "http://localhost:8080"


def call(method, path, body=None):
    headers = {"Accept": "application/json"}
    data = None
    if method != "GET":
        headers["Content-Type"] = "application/json"
        data = json.dumps(body or {}).encode()
        xsrf = next((c.value for c in jar if c.name == "AICC_XSRF_TOKEN"), None)
        if xsrf:
            headers["X-XSRF-TOKEN"] = xsrf
    req = urllib.request.Request(G + path, data=data, method=method, headers=headers)
    try:
        with opener.open(req, timeout=30) as r:
            raw = r.read().decode()
            return r.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        return e.code, json.loads(raw) if raw.startswith("{") else raw


call("GET", "/api/users/me")
st, body = call("POST", "/api/auth/local/login", {"key": key, "rememberMe": False})
assert st == 200, (st, body)

if step == "link":
    print("link", call("PATCH", "/api/users/me/wallet", {"walletAddress": sys.argv[3]}))
elif step == "vote":
    style = sys.argv[3]
    st, start = call("POST", "/api/play/start", {"styleId": style, "mode": "RECOMMENDED", "targetPairs": 1})
    print("start", st, start)
    sid = start["data"]["sessionId"]
    st, nxt = call("GET", f"/api/play/{sid}/next")
    print("next", st, json.dumps(nxt)[:300])
    pair = nxt["data"]["pairs"][0]
    winner = pair["a"]["workId"]
    print("pick", call("POST", f"/api/play/{sid}/pick", {"pairId": pair["pairId"], "winnerId": str(winner), "elapsedMs": 2100}))
    print("finish", call("POST", f"/api/play/{sid}/finish"))
elif step == "wallet":
    st, w = call("GET", "/api/users/me/wallet")
    print("wallet", st, json.dumps(w, ensure_ascii=False))
elif step == "provenance":
    print("provenance", call("GET", f"/api/works/{sys.argv[3]}/provenance"))
