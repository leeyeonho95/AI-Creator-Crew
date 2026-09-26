"""gateway 로 로컬 로그인 후 지갑을 연결한다 (MSA 0단계 이슈 6번 검증).

사용: python wallet_link.py <local-auth.env 가 있는 폴더> <지갑 주소>. 지갑 연결은 되돌릴 수 없으니 로컬 DB 에서만 쓴다.
"""
import http.cookiejar
import json
import sys
import urllib.error
import urllib.request

here, wallet = sys.argv[1], sys.argv[2]
key = open(f"{here}/local-auth.env").read().strip().split("=", 1)[1]
jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def call(method, path, body=None):
    headers = {"Accept": "application/json"}
    data = None
    if method != "GET":
        headers["Content-Type"] = "application/json"
        data = json.dumps(body or {}).encode()
        xsrf = next((c.value for c in jar if c.name == "AICC_XSRF_TOKEN"), None)
        if xsrf:
            headers["X-XSRF-TOKEN"] = xsrf
    req = urllib.request.Request("http://localhost:8080" + path, data=data, method=method, headers=headers)
    try:
        with opener.open(req, timeout=20) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()


call("GET", "/api/users/me")
print("login", *call("POST", "/api/auth/local/login", {"key": key, "rememberMe": False}))
print("link", *call("PATCH", "/api/users/me/wallet", {"walletAddress": wallet}))
print("me", *call("GET", "/api/users/me"))
