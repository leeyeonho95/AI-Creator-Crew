"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const http = require("node:http");
const express = require("express");

const { opsRoutes } = require("../src/routes/ops");

const INTERNAL_KEY = "test-internal-key";

function baseConfig() {
  return { backend: { internalKey: INTERNAL_KEY } };
}

// ethers v6 스타일 컨트랙트 메서드 모킹: 함수 자체에 .staticCall 을 붙인다.
function mockMethod({ staticCallImpl, sendImpl }) {
  const fn = async (...args) => sendImpl(...args);
  fn.staticCall = async (...args) => staticCallImpl(...args);
  return fn;
}

function revertError(name, args = []) {
  const e = new Error(`execution reverted: ${name}`);
  e.revert = { name, args };
  return e;
}

async function startApp(chain, config = baseConfig()) {
  const app = express();
  app.use("/ops", opsRoutes(chain, config));
  app.use((err, req, res, _next) => {
    res.status(500).json({ error: { code: "INTERNAL_ERROR", message: err.message } });
  });
  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, resolve));
  const port = server.address().port;
  return {
    base: `http://127.0.0.1:${port}/ops`,
    close: () => new Promise((resolve) => server.close(resolve)),
  };
}

async function post(base, path, body, headers = {}) {
  const res = await fetch(`${base}${path}`, {
    method: "POST",
    headers: { "content-type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, body: text ? JSON.parse(text) : null };
}

async function get(base, path, headers = {}) {
  const res = await fetch(`${base}${path}`, { headers });
  const text = await res.text();
  return { status: res.status, body: text ? JSON.parse(text) : null };
}

const AUTH = { "X-Internal-Api-Key": INTERNAL_KEY };

const validSealBody = {
  styleId: 1,
  seasonNo: 3,
  startsAt: 1000,
  endsAt: 2000,
  matchCount: 50,
  workCount: 10,
  datasetRoot: "0x" + "11".repeat(32),
  eloParamsHash: "0x" + "22".repeat(32),
};

test("internalAuth: 키 없으면 404, 틀리면 404, 맞으면 통과", async (t) => {
  const chain = { has: () => false, status: async () => ({}) };
  const { base, close } = await startApp(chain);
  t.after(close);

  const noKey = await get(base, "/health");
  assert.equal(noKey.status, 404);

  const wrongKey = await get(base, "/health", { "X-Internal-Api-Key": "wrong" });
  assert.equal(wrongKey.status, 404);

  const ok = await get(base, "/health", AUTH);
  assert.equal(ok.status, 200);
});

test("GET /health: chain.status() 결과와 배포 여부를 합쳐 반환한다", async (t) => {
  const chain = {
    has: (name) => name === "season",
    status: async () => ({ relayerAddress: "0xabc", ethBalance: "0", blockNumber: 5, pendingNonce: 1 }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await get(base, "/health", AUTH);
  assert.equal(res.status, 200);
  assert.equal(res.body.relayerAddress, "0xabc");
  assert.deepEqual(res.body.contracts, { season: true, token: false, escrow: false, work: false });
});

test("POST /season/seal: 미배포면 503", async (t) => {
  const chain = { has: () => false };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/season/seal", validSealBody, AUTH);
  assert.equal(res.status, 503);
  assert.equal(res.body.error.code, "NOT_DEPLOYED");
});

test("POST /season/seal: 필드 타입/범위가 틀리면 400", async (t) => {
  const chain = { has: () => true };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/season/seal", { ...validSealBody, styleId: "1" }, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.error.code, "VALIDATION_ERROR");
});

test("POST /season/seal: hash 형식이 틀리면 400", async (t) => {
  const chain = { has: () => true };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/season/seal", { ...validSealBody, datasetRoot: "0x1234" }, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.error.code, "VALIDATION_ERROR");
});

test("POST /season/seal: rankingHash/voterAuditRoot 생략 시 0-hash로 채우고 통과한다", async (t) => {
  let sentArgs = null;
  const chain = {
    has: () => true,
    seasonSigned: () => ({
      sealSeason: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async (...args) => {
          sentArgs = args;
          return { hash: "0xdeadbeef" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/season/seal", validSealBody, AUTH);
  assert.equal(res.status, 202);
  assert.equal(res.body.txHash, "0xdeadbeef");
  assert.equal(res.body.status, "pending");
  assert.equal(sentArgs[8], "0x" + "0".repeat(64));
  assert.equal(sentArgs[9], "0x" + "0".repeat(64));
});

test("POST /season/seal: dry-run에서 AlreadySealed 나면 브로드캐스트 없이 409", async (t) => {
  let sendCalled = false;
  const chain = {
    has: () => true,
    seasonSigned: () => ({
      sealSeason: mockMethod({
        staticCallImpl: async () => {
          throw revertError("AlreadySealed", ["0x" + "aa".repeat(32)]);
        },
        sendImpl: async () => {
          sendCalled = true;
          return { hash: "0xshouldnothappen" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/season/seal", validSealBody, AUTH);
  assert.equal(res.status, 409);
  assert.equal(res.body.code, "ALREADY_SEALED");
  assert.equal(sendCalled, false, "revert 시 실제 트랜잭션을 보내면 안 된다");
});

test("POST /season/seal: InvalidPeriod → 400", async (t) => {
  const chain = {
    has: () => true,
    seasonSigned: () => ({
      sealSeason: mockMethod({
        staticCallImpl: async () => {
          throw revertError("InvalidPeriod", [2000, 1000]);
        },
        sendImpl: async () => ({ hash: "0x0" }),
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/season/seal", validSealBody, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.code, "INVALID_PERIOD");
});

test("POST /checkpoint/seal: dayDate는 온체인 today()-1로 서버가 계산한다", async (t) => {
  let sentArgs = null;
  const chain = {
    has: () => true,
    season: () => ({ today: async () => 20705n }),
    seasonSigned: () => ({
      sealDailyCheckpoint: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async (...args) => {
          sentArgs = args;
          return { hash: "0xcp" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/checkpoint/seal", { styleId: 2, dailyRoot: "0x" + "33".repeat(32) }, AUTH);
  assert.equal(res.status, 202);
  assert.equal(res.body.dayDate, 20704);
  assert.equal(sentArgs[1], 20704);
});

test("POST /checkpoint/seal: AlreadyCheckpointed → 409 with styleId/dayDate", async (t) => {
  const chain = {
    has: () => true,
    season: () => ({ today: async () => 100n }),
    seasonSigned: () => ({
      sealDailyCheckpoint: mockMethod({
        staticCallImpl: async () => {
          throw revertError("AlreadyCheckpointed", [2, 99]);
        },
        sendImpl: async () => ({ hash: "0x0" }),
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/checkpoint/seal", { styleId: 2, dailyRoot: "0x" + "33".repeat(32) }, AUTH);
  assert.equal(res.status, 409);
  assert.equal(res.body.code, "ALREADY_CHECKPOINTED");
  assert.equal(res.body.styleId, 2);
  assert.equal(res.body.dayDate, 99);
});

test("POST /checkpoint/seal: FutureCheckpoint → 400", async (t) => {
  const chain = {
    has: () => true,
    season: () => ({ today: async () => 100n }),
    seasonSigned: () => ({
      sealDailyCheckpoint: mockMethod({
        staticCallImpl: async () => {
          throw revertError("FutureCheckpoint", [99]);
        },
        sendImpl: async () => ({ hash: "0x0" }),
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/checkpoint/seal", { styleId: 2, dailyRoot: "0x" + "33".repeat(32) }, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.code, "FUTURE_CHECKPOINT");
});

test("POST /checkpoint/seal: dailyRoot 형식이 틀리면 400", async (t) => {
  const chain = { has: () => true };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/checkpoint/seal", { styleId: 2, dailyRoot: "not-a-hash" }, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.error.code, "VALIDATION_ERROR");
});

test("미구현 스텁은 501을 반환한다", async (t) => {
  const chain = { has: () => false };
  const { base, close } = await startApp(chain);
  t.after(close);

  for (const path of [
    "/reward/signup",
    "/reward/session-claim",
    "/reward/game",
    "/reward-eligibility",
    "/work/register",
    "/mentoring/release",
  ]) {
    const res = await post(base, path, {}, AUTH);
    assert.equal(res.status, 501, `${path} 는 501이어야 한다`);
    assert.equal(res.body.error.code, "NOT_IMPLEMENTED");
  }
});
