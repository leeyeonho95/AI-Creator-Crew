"""로컬 검증용 가짜 체인 (listener + JSON-RPC). 실제 체인에 닿지 않는다. 절차는 docs/features/msa-work-log.md "원격 모드 스택 검증".

- POST /ops/<kind>        : listener 제출. 새 txHash 를 만들고 {"txHash","status":"pending"} 를 돌려준다
- POST /                  : JSON-RPC. eth_getTransactionReceipt / eth_blockNumber / eth_call
- GET  /_txs              : 기록된 제출 목록 (검증용)
영수증은 경로별로 설정된 컨트랙트 주소를 to 로, 필요한 이벤트 로그를 붙여 돌려준다.
"""
import json
import os
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

# ── keccak-256 (Ethereum, 패딩 0x01) 순수 구현 ───────────────────────────
RC = [0x0000000000000001, 0x0000000000008082, 0x800000000000808A, 0x8000000080008000,
      0x000000000000808B, 0x0000000080000001, 0x8000000080008081, 0x8000000000008009,
      0x000000000000008A, 0x0000000000000088, 0x0000000080008009, 0x000000008000000A,
      0x000000008000808B, 0x800000000000008B, 0x8000000000008089, 0x8000000000008003,
      0x8000000000008002, 0x8000000000000080, 0x000000000000800A, 0x800000008000000A,
      0x8000000080008081, 0x8000000000008080, 0x0000000080000001, 0x8000000080008008]
ROT = [[0, 36, 3, 41, 18], [1, 44, 10, 45, 2], [62, 6, 43, 15, 61], [28, 55, 25, 21, 56], [27, 20, 39, 8, 14]]
M = (1 << 64) - 1


def _rol(x, n):
    return ((x << n) | (x >> (64 - n))) & M if n else x


def _f(a):
    for rc in RC:
        c = [a[x][0] ^ a[x][1] ^ a[x][2] ^ a[x][3] ^ a[x][4] for x in range(5)]
        d = [c[(x - 1) % 5] ^ _rol(c[(x + 1) % 5], 1) for x in range(5)]
        a = [[a[x][y] ^ d[x] for y in range(5)] for x in range(5)]
        b = [[0] * 5 for _ in range(5)]
        for x in range(5):
            for y in range(5):
                b[y][(2 * x + 3 * y) % 5] = _rol(a[x][y], ROT[x][y])
        a = [[b[x][y] ^ ((~b[(x + 1) % 5][y]) & b[(x + 2) % 5][y]) for y in range(5)] for x in range(5)]
        a[0][0] ^= rc
    return a


def keccak256(data: bytes) -> str:
    rate = 136
    msg = bytearray(data) + b"\x01"
    while len(msg) % rate:
        msg += b"\x00"
    msg[-1] |= 0x80
    a = [[0] * 5 for _ in range(5)]
    for off in range(0, len(msg), rate):
        block = msg[off:off + rate]
        for i in range(rate // 8):
            x, y = i % 5, i // 5
            a[x][y] ^= int.from_bytes(block[i * 8:i * 8 + 8], "little")
        a = _f(a)
    out = b"".join(a[i % 5][i // 5].to_bytes(8, "little") for i in range(4))
    return "0x" + out.hex()


assert keccak256(b"") == "0xc5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470"
assert keccak256(b"Transfer(address,address,uint256)").startswith("0xddf252ad")

WORK_TOPIC = keccak256(b"WorkRegistered(uint256,uint8,address,bytes32,bytes32,uint8,string,uint40)")
RELEASED_TOPIC = keccak256(b"Released(uint256,address,uint256)")
REFUNDED_TOPIC = keccak256(b"Refunded(uint256,address,uint256)")

TOKEN = os.environ["CONTRACT_TOKEN_ADDRESS"].lower()
WORK = os.environ["CONTRACT_WORK_ADDRESS"].lower()
ESCROW = os.environ["CONTRACT_ESCROW_ADDRESS"].lower()


def word(n: int) -> str:
    return "0x" + format(n, "064x")


def padded(address: str) -> str:
    return "0x" + "0" * 24 + address.lower()[2:]


lock = threading.Lock()
state = {"block": 1000, "txs": {}, "work_id": 0}


def submit(kind: str, body: dict) -> str:
    with lock:
        state["block"] += 1
        n = len(state["txs"]) + 1
        tx = "0x" + format(0xabc0000 + n, "064x")
        logs, to = [], TOKEN
        if kind == "work/register":
            state["work_id"] += 1
            to = WORK
            logs = [{"address": WORK, "topics": [WORK_TOPIC, word(state["work_id"]), word(int(body["styleId"])),
                                                   padded(body["creatorAddress"])], "data": "0x"}]
        elif kind in ("mentoring/release", "mentoring/refund"):
            to = ESCROW
            topic = RELEASED_TOPIC if kind == "mentoring/release" else REFUNDED_TOPIC
            logs = [{"address": ESCROW, "topics": [topic, word(int(body["requestId"])), padded("0x" + "1" * 40)],
                     "data": word(30 * 10 ** 18)}]
        state["txs"][tx] = {"kind": kind, "body": body, "block": state["block"], "to": to, "logs": logs}
        return tx


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write("fake-chain " + (fmt % args) + "\n")

    def _json(self, code, obj):
        raw = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self):
        if self.path == "/_txs":
            with lock:
                self._json(200, [{"tx": k, **v} for k, v in state["txs"].items()])
        else:
            self._json(404, {})

    def _body(self) -> bytes:
        if "chunked" in (self.headers.get("Transfer-Encoding") or "").lower():
            out = b""
            while True:
                size = int(self.rfile.readline().strip().split(b";")[0], 16)
                if size == 0:
                    self.rfile.readline()
                    return out
                out += self.rfile.read(size)
                self.rfile.readline()
        return self.rfile.read(int(self.headers.get("Content-Length", 0)))

    def do_POST(self):
        body = json.loads(self._body() or b"{}")
        if self.path.startswith("/ops/"):
            tx = submit(self.path[len("/ops/"):], body)
            self._json(200, {"txHash": tx, "status": "pending"})
            return
        method, rid = body.get("method"), body.get("id", 1)
        with lock:
            if method == "eth_blockNumber":
                result = hex(state["block"] + 10)
            elif method == "eth_getTransactionReceipt":
                t = state["txs"].get(body["params"][0].lower())
                result = None if t is None else {
                    "transactionHash": body["params"][0], "blockNumber": hex(t["block"]),
                    "blockHash": "0x" + format(t["block"], "064x"), "to": t["to"], "contractAddress": None,
                    "status": "0x1", "logs": t["logs"]}
            elif method == "eth_call":
                result = word(100 * 10 ** 18)
            else:
                self._json(200, {"jsonrpc": "2.0", "id": rid, "error": {"code": -32601, "message": method}})
                return
        self._json(200, {"jsonrpc": "2.0", "id": rid, "result": result})


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 18545
    print(f"fake chain on {port}; work topic {WORK_TOPIC}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
