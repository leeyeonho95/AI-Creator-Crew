"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const http = require("node:http");
const express = require("express");

const { opsRoutes, isDuplicateSubmission } = require("../src/routes/ops");
const { createTxStore } = require("../src/txStore");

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

async function startApp(chain, config = baseConfig(), store = createTxStore()) {
  const app = express();
  app.use("/ops", opsRoutes(chain, config, store));
  // index.js 의 핸들러와 같은 분기를 둔다. 여기가 다르면 프로덕션에서만 나는
  // 응답 코드를 테스트가 못 잡는다 — DUPLICATE_IN_FLIGHT 가 실제로 그랬다.
  app.use((err, req, res, _next) => {
    if (err.isDuplicate) {
      return res.status(409).json({ code: "DUPLICATE_IN_FLIGHT", message: err.message });
    }
    res.status(500).json({ error: { code: "INTERNAL_ERROR", message: err.message } });
  });
  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, resolve));
  const port = server.address().port;
  return {
    base: `http://127.0.0.1:${port}/ops`,
    store,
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

  for (const path of ["/reward-eligibility"]) {
    const res = await post(base, path, {}, AUTH);
    assert.equal(res.status, 501, `${path} 는 501이어야 한다`);
    assert.equal(res.body.error.code, "NOT_IMPLEMENTED");
  }
});

const VOTER = "0x" + "aa".repeat(20);
const PLAYER = "0x" + "bb".repeat(20);
const CREATOR = "0x" + "cc".repeat(20);

test("POST /reward/session-claim: 미배포면 503", async (t) => {
  const chain = { has: () => false };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: 1, pairCount: 10 }, AUTH);
  assert.equal(res.status, 503);
  assert.equal(res.body.error.code, "NOT_DEPLOYED");
});

test("POST /reward/session-claim: voterAddress/sessionId/pairCount 검증", async (t) => {
  const chain = { has: () => true };
  const { base, close } = await startApp(chain);
  t.after(close);

  const bad1 = await post(base, "/reward/session-claim", { voterAddress: "not-an-address", sessionId: 1, pairCount: 10 }, AUTH);
  assert.equal(bad1.status, 400);

  const bad2 = await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: -1, pairCount: 10 }, AUTH);
  assert.equal(bad2.status, 400);

  const bad3 = await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: 1, pairCount: 70000 }, AUTH);
  assert.equal(bad3.status, 400);
});

test("POST /reward/session-claim: 성공하면 claimSessionReward를 호출하고 202를 반환한다", async (t) => {
  let sentArgs = null;
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimSessionReward: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async (...args) => {
          sentArgs = args;
          return { hash: "0xreward1" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: 42, pairCount: 10 }, AUTH);
  assert.equal(res.status, 202);
  assert.equal(res.body.txHash, "0xreward1");
  assert.deepEqual(sentArgs, [VOTER, 42, 10]);
});

test("POST /reward/session-claim: dry-run에서 AlreadyRewarded 나면 브로드캐스트 없이 409", async (t) => {
  let sendCalled = false;
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimSessionReward: mockMethod({
        staticCallImpl: async () => {
          throw revertError("AlreadyRewarded", [42n]);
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

  const res = await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: 42, pairCount: 10 }, AUTH);
  assert.equal(res.status, 409);
  assert.equal(res.body.code, "ALREADY_REWARDED");
  assert.equal(sendCalled, false, "revert 시 실제 트랜잭션을 보내면 안 된다");
});

test("POST /reward/session-claim: DailyCapExceeded → 409", async (t) => {
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimSessionReward: mockMethod({
        staticCallImpl: async () => {
          throw revertError("DailyCapExceeded", [VOTER, 20705, 0n, 0n]);
        },
        sendImpl: async () => ({ hash: "0x0" }),
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: 1, pairCount: 10 }, AUTH);
  assert.equal(res.status, 409);
  assert.equal(res.body.code, "DAILY_CAP_EXCEEDED");
});

test("POST /reward/game: amount는 10진 토큰 수량 문자열로 받아 wei로 변환해 넘긴다", async (t) => {
  let sentArgs = null;
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimGameReward: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async (...args) => {
          sentArgs = args;
          return { hash: "0xgame1" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/game", { playerAddress: PLAYER, setId: 7, amount: "15" }, AUTH);
  assert.equal(res.status, 202);
  assert.equal(sentArgs[0], PLAYER);
  assert.equal(sentArgs[1], 7);
  assert.equal(sentArgs[2], 15000000000000000000n);
});

test("POST /reward/game: amount 형식이 틀리면 400", async (t) => {
  const chain = { has: () => true };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/game", { playerAddress: PLAYER, setId: 7, amount: "not-a-number" }, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.error.code, "VALIDATION_ERROR");
});

test("POST /reward/accrued: 성공하면 claimAccruedReward를 호출하고 202를 반환한다", async (t) => {
  let sentArgs = null;
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimAccruedReward: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async (...args) => {
          sentArgs = args;
          return { hash: "0xaccrued1" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/accrued", { address: VOTER, amount: "220.5" }, AUTH);
  assert.equal(res.status, 202);
  assert.equal(sentArgs[0], VOTER);
  assert.equal(sentArgs[1], 220500000000000000000n);
});

test("POST /reward/accrued: 두 번째 호출은 AlreadySettled → 409", async (t) => {
  let sendCalled = false;
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimAccruedReward: mockMethod({
        staticCallImpl: async () => {
          throw revertError("AlreadySettled", [VOTER]);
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

  const res = await post(base, "/reward/accrued", { address: VOTER, amount: "100" }, AUTH);
  assert.equal(res.status, 409);
  assert.equal(res.body.code, "ALREADY_SETTLED");
  assert.equal(sendCalled, false, "revert 시 실제 트랜잭션을 보내면 안 된다");
});

test("POST /reward/accrued: AccruedTooLarge → 400", async (t) => {
  let sendCalled = false;
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimAccruedReward: mockMethod({
        staticCallImpl: async () => {
          throw revertError("AccruedTooLarge", [10001000000000000000000n]);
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

  const res = await post(base, "/reward/accrued", { address: VOTER, amount: "10001" }, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.code, "ACCRUED_TOO_LARGE");
  assert.equal(sendCalled, false, "revert 시 실제 트랜잭션을 보내면 안 된다");
});

test("POST /reward/accrued: address 형식이 틀리면 400", async (t) => {
  const chain = { has: () => true };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/accrued", { address: "not-an-address", amount: "100" }, AUTH);
  assert.equal(res.status, 400);
  assert.equal(res.body.error.code, "VALIDATION_ERROR");
});

test("POST /reward/accrued: 미배포면 503", async (t) => {
  const chain = { has: () => false };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/accrued", { address: VOTER, amount: "100" }, AUTH);
  assert.equal(res.status, 503);
  assert.equal(res.body.error.code, "NOT_DEPLOYED");
});

const validWorkBody = {
  styleId: 3,
  contentHash: "0x" + "44".repeat(32),
  metadataHash: "0x" + "55".repeat(32),
  origin: "generated",
  creatorAddress: CREATOR,
  metadataURI: "ipfs://bafy.../work.json",
};

test("POST /work/register: 미배포면 503", async (t) => {
  const chain = { has: () => false };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/work/register", validWorkBody, AUTH);
  assert.equal(res.status, 503);
  assert.equal(res.body.error.code, "NOT_DEPLOYED");
});

test("POST /work/register: styleId/hash/origin/creatorAddress/metadataURI 검증", async (t) => {
  const chain = { has: () => true };
  const { base, close } = await startApp(chain);
  t.after(close);

  const badStyle = await post(base, "/work/register", { ...validWorkBody, styleId: 256 }, AUTH);
  assert.equal(badStyle.status, 400);

  const badContentHash = await post(base, "/work/register", { ...validWorkBody, contentHash: "0x1234" }, AUTH);
  assert.equal(badContentHash.status, 400);

  const badMetadataHash = await post(base, "/work/register", { ...validWorkBody, metadataHash: "not-a-hash" }, AUTH);
  assert.equal(badMetadataHash.status, 400);

  const badOrigin = await post(base, "/work/register", { ...validWorkBody, origin: "scanned" }, AUTH);
  assert.equal(badOrigin.status, 400);

  const badCreator = await post(base, "/work/register", { ...validWorkBody, creatorAddress: "not-an-address" }, AUTH);
  assert.equal(badCreator.status, 400);

  const badUri = await post(base, "/work/register", { ...validWorkBody, metadataURI: "" }, AUTH);
  assert.equal(badUri.status, 400);
});

test("POST /work/register: 성공하면 register를 호출하고 202를 반환한다 (origin을 enum 정수로 변환)", async (t) => {
  let sentArgs = null;
  const chain = {
    has: () => true,
    workSigned: () => ({
      register: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async (...args) => {
          sentArgs = args;
          return { hash: "0xwork1" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/work/register", validWorkBody, AUTH);
  assert.equal(res.status, 202);
  assert.equal(res.body.txHash, "0xwork1");
  assert.deepEqual(sentArgs, [
    3,
    validWorkBody.contentHash,
    validWorkBody.metadataHash,
    0, // generated → 0
    CREATOR,
    validWorkBody.metadataURI,
  ]);
});

test("POST /work/register: origin \"uploaded\"는 enum 1로 변환한다", async (t) => {
  let sentArgs = null;
  const chain = {
    has: () => true,
    workSigned: () => ({
      register: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async (...args) => {
          sentArgs = args;
          return { hash: "0xwork2" };
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/work/register", { ...validWorkBody, origin: "uploaded" }, AUTH);
  assert.equal(res.status, 202);
  assert.equal(sentArgs[3], 1);
});

test("POST /work/register: dry-run에서 DuplicateContent 나면 브로드캐스트 없이 409", async (t) => {
  let sendCalled = false;
  const chain = {
    has: () => true,
    workSigned: () => ({
      register: mockMethod({
        staticCallImpl: async () => {
          throw revertError("DuplicateContent", [validWorkBody.contentHash, 7n]);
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

  const res = await post(base, "/work/register", validWorkBody, AUTH);
  assert.equal(res.status, 409);
  assert.equal(res.body.code, "DUPLICATE_CONTENT");
  assert.equal(res.body.contentHash, validWorkBody.contentHash);
  assert.equal(res.body.existingWorkId, 7);
  assert.equal(sendCalled, false, "revert 시 실제 트랜잭션을 보내면 안 된다");
});

test("POST /work/register: EmptyContentHash/EmptyMetadataHash/InvalidCreatorAddress → 400", async (t) => {
  const makeChain = (errorName, args = []) => ({
    has: () => true,
    workSigned: () => ({
      register: mockMethod({
        staticCallImpl: async () => {
          throw revertError(errorName, args);
        },
        sendImpl: async () => ({ hash: "0x0" }),
      }),
    }),
  });

  const cases = [
    ["EmptyContentHash", "EMPTY_CONTENT_HASH"],
    ["EmptyMetadataHash", "EMPTY_METADATA_HASH"],
    ["InvalidCreatorAddress", "INVALID_CREATOR_ADDRESS"],
  ];

  for (const [errorName, code] of cases) {
    const { base, close } = await startApp(makeChain(errorName));
    const res = await post(base, "/work/register", validWorkBody, AUTH);
    await close();
    assert.equal(res.status, 400, `${errorName} → 400`);
    assert.equal(res.body.code, code);
  }
});

// ── store 연동 (Jira -154) ─────────────────────────────────
// 브로드캐스트가 성공하면 각 라우트가 store에 올바른 kind/meta로 기록해야
// confirmWatcher가 나중에 season/checkpoint만 골라 Spring에 알릴 수 있다.

test("POST /season/seal 성공 시 store에 kind: season-seal로 기록된다", async (t) => {
  const chain = {
    has: () => true,
    seasonSigned: () => ({
      sealSeason: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async () => ({ hash: "0xseal1" }),
      }),
    }),
  };
  const { base, store, close } = await startApp(chain);
  t.after(close);

  await post(base, "/season/seal", validSealBody, AUTH);

  const r = store.get("0xseal1");
  assert.ok(r, "store에 기록돼야 한다");
  assert.equal(r.status, "SUBMITTED");
  assert.equal(r.kind, "season-seal");
  assert.deepEqual(r.meta, { styleId: validSealBody.styleId, seasonNo: validSealBody.seasonNo });
});

test("POST /checkpoint/seal 성공 시 store에 kind: checkpoint-seal, 계산된 dayDate로 기록된다", async (t) => {
  const chain = {
    has: () => true,
    season: () => ({ today: async () => 20705n }),
    seasonSigned: () => ({
      sealDailyCheckpoint: mockMethod({
        staticCallImpl: async () => {},
        sendImpl: async () => ({ hash: "0xcp1" }),
      }),
    }),
  };
  const { base, store, close } = await startApp(chain);
  t.after(close);

  await post(base, "/checkpoint/seal", { styleId: 2, dailyRoot: "0x" + "33".repeat(32) }, AUTH);

  const r = store.get("0xcp1");
  assert.equal(r.kind, "checkpoint-seal");
  assert.deepEqual(r.meta, { styleId: 2, dayDate: 20704 });
});

test("POST /reward/session-claim, /reward/game, /reward/accrued, /work/register 성공 시 각각의 kind로 기록된다", async (t) => {
  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimSessionReward: mockMethod({ staticCallImpl: async () => {}, sendImpl: async () => ({ hash: "0xr1" }) }),
      claimGameReward: mockMethod({ staticCallImpl: async () => {}, sendImpl: async () => ({ hash: "0xr2" }) }),
      claimAccruedReward: mockMethod({ staticCallImpl: async () => {}, sendImpl: async () => ({ hash: "0xr3" }) }),
    }),
    workSigned: () => ({
      register: mockMethod({ staticCallImpl: async () => {}, sendImpl: async () => ({ hash: "0xr4" }) }),
    }),
  };
  const { base, store, close } = await startApp(chain);
  t.after(close);

  await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: 1, pairCount: 10 }, AUTH);
  await post(base, "/reward/game", { playerAddress: PLAYER, setId: 1, amount: "1" }, AUTH);
  await post(base, "/reward/accrued", { address: VOTER, amount: "1" }, AUTH);
  await post(base, "/work/register", validWorkBody, AUTH);

  assert.equal(store.get("0xr1").kind, "reward-session-claim");
  assert.equal(store.get("0xr2").kind, "reward-game");
  assert.equal(store.get("0xr3").kind, "reward-accrued");
  assert.equal(store.get("0xr4").kind, "work-register");
});

test("dry-run에서 revert되면 store에 아무 것도 기록되지 않는다(브로드캐스트를 안 했으므로)", async (t) => {
  const chain = {
    has: () => true,
    seasonSigned: () => ({
      sealSeason: mockMethod({
        staticCallImpl: async () => {
          throw revertError("AlreadySealed", ["0x" + "aa".repeat(32)]);
        },
        sendImpl: async () => ({ hash: "0xshouldnothappen" }),
      }),
    }),
  };
  const { base, store, close } = await startApp(chain);
  t.after(close);

  await post(base, "/season/seal", validSealBody, AUTH);

  assert.equal(store.size(), 0);
});

test("GET /tx/:txHash: 내부 인증 필요, 있으면 레코드를 그대로 반환하고 없으면 404", async (t) => {
  const chain = { has: () => false };
  const store = createTxStore();
  store.record("0xabc", { kind: "work-register", meta: { creatorAddress: CREATOR } });
  const { base, close } = await startApp(chain, baseConfig(), store);
  t.after(close);

  const noAuth = await get(base, "/tx/0xabc");
  assert.equal(noAuth.status, 404, "내부 키 없이는 존재 자체를 노출하지 않는다");

  const found = await get(base, "/tx/0xabc", AUTH);
  assert.equal(found.status, 200);
  assert.equal(found.body.txHash, "0xabc");
  assert.equal(found.body.kind, "work-register");

  const notFound = await get(base, "/tx/0xdoesnotexist", AUTH);
  assert.equal(notFound.status, 404);
  assert.equal(notFound.body.error.code, "TX_NOT_FOUND");
});

// ── POST /ops/mentoring/release (Jira -207) ────────────────

function escrowChain(releaseImpl) {
  return { has: () => true, escrowSigned: () => ({ release: releaseImpl }) };
}

test("POST /mentoring/release: 미배포면 503", async (t) => {
  const chain = { has: () => false };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/mentoring/release", { requestId: 1 }, AUTH);
  assert.equal(res.status, 503);
  assert.equal(res.body.error.code, "NOT_DEPLOYED");
});

test("POST /mentoring/release: 정상이면 202 + txHash, store에 기록된다", async (t) => {
  let sent = null;
  const chain = escrowChain(mockMethod({
    staticCallImpl: async () => undefined,
    sendImpl: async (id) => {
      sent = id;
      return { hash: "0xrelease" };
    },
  }));
  const { base, store, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/mentoring/release", { requestId: 7 }, AUTH);
  assert.equal(res.status, 202);
  assert.equal(res.body.txHash, "0xrelease");
  assert.equal(res.body.status, "pending");
  assert.equal(sent, 7, "컨트랙트에 requestId 가 그대로 전달돼야 한다");

  const record = store.get("0xrelease");
  assert.equal(record.kind, "mentoring-release");
  assert.equal(record.meta.requestId, 7);
});

test("POST /mentoring/release: requestId 가 없거나 0 이하거나 정수가 아니면 400", async (t) => {
  // id 는 컨트랙트가 1부터 발급한다. 0 은 "발급된 적 없음"이라 여기서 막는다.
  const chain = escrowChain(mockMethod({
    staticCallImpl: async () => assert.fail("검증 전에 체인을 부르면 안 된다"),
    sendImpl: async () => assert.fail("검증 전에 체인을 부르면 안 된다"),
  }));
  const { base, close } = await startApp(chain);
  t.after(close);

  for (const requestId of [undefined, 0, -1, 1.5, "1", null]) {
    const res = await post(base, "/mentoring/release", { requestId }, AUTH);
    assert.equal(res.status, 400, `requestId=${String(requestId)} 는 400이어야 한다`);
    assert.equal(res.body.error.code, "VALIDATION_ERROR");
  }
});

test("POST /mentoring/release: 없는 id(None)면 404 — 재시도해도 소용없다", async (t) => {
  const chain = escrowChain(mockMethod({
    staticCallImpl: async () => {
      throw revertError("RequestNotPending", [99n, 0]);
    },
    sendImpl: async () => assert.fail("dry-run 이 실패하면 전송하면 안 된다"),
  }));
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/mentoring/release", { requestId: 99 }, AUTH);
  assert.equal(res.status, 404);
  assert.equal(res.body.error.code, "REQUEST_NOT_FOUND");
  assert.equal(res.body.error.requestId, "99");
});

test("POST /mentoring/release: 이미 종료된 건은 409 + 현재 상태 이름", async (t) => {
  // Released(2) / Declined(3) / Refunded(4) — 어느 쪽이든 이미 정산이 끝났다.
  // Spring 이 원인을 구분할 수 있게 숫자가 아니라 이름으로 내려준다.
  for (const [code, name] of [[2, "Released"], [3, "Declined"], [4, "Refunded"]]) {
    const chain = escrowChain(mockMethod({
      staticCallImpl: async () => {
        throw revertError("RequestNotPending", [5n, code]);
      },
      sendImpl: async () => assert.fail("전송하면 안 된다"),
    }));
    const { base, close } = await startApp(chain);

    const res = await post(base, "/mentoring/release", { requestId: 5 }, AUTH);
    assert.equal(res.status, 409, `status=${name} 는 409여야 한다`);
    assert.equal(res.body.error.code, "REQUEST_NOT_PENDING");
    assert.equal(res.body.error.status, name);
    assert.equal(res.body.error.requestId, "5");

    await close();
  }
});

test("POST /mentoring/release: 두 번 부르면 두 번째는 409 — 중복 지급이 막힌다", async (t) => {
  // ★ 같은 예치 건을 두 번 풀면 다른 사람 예치금이 나간다. 컨트랙트가 상태로 막고
  //    여기서는 그게 409로 올라오는지 확인한다.
  let released = false;
  const chain = escrowChain(mockMethod({
    staticCallImpl: async () => {
      if (released) throw revertError("RequestNotPending", [3n, 2]);
    },
    sendImpl: async () => {
      released = true;
      return { hash: "0xonce" };
    },
  }));
  const { base, close } = await startApp(chain);
  t.after(close);

  const first = await post(base, "/mentoring/release", { requestId: 3 }, AUTH);
  assert.equal(first.status, 202);

  const second = await post(base, "/mentoring/release", { requestId: 3 }, AUTH);
  assert.equal(second.status, 409);
  assert.equal(second.body.error.status, "Released");
});

test("POST /mentoring/release: 릴레이어에 ORACLE_ROLE 이 없으면 500", async (t) => {
  const relayer = "0x" + "dd".repeat(20);
  const chain = escrowChain(mockMethod({
    staticCallImpl: async () => {
      throw revertError("AccessControlUnauthorizedAccount", [relayer, "0x" + "00".repeat(32)]);
    },
    sendImpl: async () => assert.fail("전송하면 안 된다"),
  }));
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/mentoring/release", { requestId: 1 }, AUTH);
  assert.equal(res.status, 500);
  assert.equal(res.body.error.code, "MISSING_ORACLE_ROLE");
  assert.equal(res.body.error.account, relayer);
});

test("POST /mentoring/release: TransferFailed 는 502", async (t) => {
  const chain = escrowChain(mockMethod({
    staticCallImpl: async () => {
      throw revertError("TransferFailed", []);
    },
    sendImpl: async () => assert.fail("전송하면 안 된다"),
  }));
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/mentoring/release", { requestId: 1 }, AUTH);
  assert.equal(res.status, 502);
  assert.equal(res.body.error.code, "TRANSFER_FAILED");
});

test("POST /mentoring/release: 내부 키 없으면 404", async (t) => {
  const chain = escrowChain(mockMethod({
    staticCallImpl: async () => assert.fail("인증 전에 체인을 부르면 안 된다"),
    sendImpl: async () => assert.fail("인증 전에 체인을 부르면 안 된다"),
  }));
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/mentoring/release", { requestId: 1 });
  assert.equal(res.status, 404);
});

/* 확정 전에 같은 요청이 또 들어오는 경우 — 실체인 검증에서 발견(2026-09-14).
 *
 * dry-run 은 아직 상태가 안 바뀌어 통과하고, nonce·calldata 가 같아 바이트까지
 * 동일한 트랜잭션이 만들어진다. 노드가 "Known transaction" 으로 거절하는데 그게
 * 500 INTERNAL_ERROR 로 나가고 있었다. Spring 이 실패로 보고 재시도하면 상황이
 * 더 나빠진다 — 첫 호출은 이미 성공해 있으므로 폴링이 맞다. */
test("isDuplicateSubmission: 노드가 중복 전송을 거절하는 메시지들을 알아본다", () => {
  assert.equal(isDuplicateSubmission({ error: { message: "Known transaction" } }), true);
  assert.equal(isDuplicateSubmission({ message: "already known" }), true);
  assert.equal(isDuplicateSubmission({ shortMessage: "nonce too low" }), true);
  assert.equal(
    isDuplicateSubmission({ info: { error: { message: "replacement transaction underpriced" } } }),
    true,
  );
  // 진짜 장애는 중복으로 오인하면 안 된다 — 그러면 Spring 이 폴링만 하다 영영 못 받는다.
  assert.equal(isDuplicateSubmission({ message: "insufficient funds" }), false);
  assert.equal(isDuplicateSubmission({ message: "network timeout" }), false);
  assert.equal(isDuplicateSubmission({}), false);
});

test("확정 전 중복 호출은 500 이 아니라 409 DUPLICATE_IN_FLIGHT 로 답한다", async (t) => {
  const dup = new Error("could not coalesce error");
  dup.error = { code: -32000, message: "Known transaction" };

  const chain = {
    has: () => true,
    tokenSigned: () => ({
      claimSessionReward: mockMethod({
        // dry-run 은 통과한다 — 첫 트랜잭션이 아직 안 실렸으니 상태가 그대로다.
        staticCallImpl: async () => {},
        sendImpl: async () => {
          throw dup;
        },
      }),
    }),
  };
  const { base, close } = await startApp(chain);
  t.after(close);

  const res = await post(base, "/reward/session-claim", { voterAddress: VOTER, sessionId: 42, pairCount: 10 }, AUTH);
  assert.equal(res.status, 409);
  assert.equal(res.body.code, "DUPLICATE_IN_FLIGHT");
});
