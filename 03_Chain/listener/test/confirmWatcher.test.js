"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createTxStore } = require("../src/txStore");
const { createConfirmWatcher } = require("../src/confirmWatcher");

const RELAYER = "0x" + "aa".repeat(20);

function baseConfig(overrides = {}) {
  return {
    chain: { confirmations: 3, pollIntervalMs: 5000, backfillBlocks: 500, ...overrides.chain },
    backend: { baseUrl: "http://backend:8080", internalKey: "test-internal-key", ...overrides.backend },
  };
}

function mockChain(overrides = {}) {
  return {
    relayerAddress: RELAYER,
    decodeRevertData: () => null,
    provider: {
      getTransactionReceipt: async () => null,
      getBlockNumber: async () => 0,
      getTransaction: async () => null,
      call: async () => {},
      getBlock: async () => null,
      ...overrides.provider,
    },
    ...overrides,
  };
}

// 테스트 동안만 global.fetch를 가로채고, 끝나면 원래대로 되돌린다.
function stubFetch(t, impl) {
  const original = global.fetch;
  const calls = [];
  global.fetch = async (url, opts) => {
    calls.push({ url, opts });
    return impl ? impl(url, opts) : { ok: true };
  };
  t.after(() => {
    global.fetch = original;
  });
  return calls;
}

test("tick: 영수증이 아직 없으면 SUBMITTED를 유지한다", async () => {
  const store = createTxStore();
  store.record("0xabc", { kind: "season-seal" });
  const chain = mockChain(); // getTransactionReceipt는 기본 null
  const watcher = createConfirmWatcher(chain, store, baseConfig());

  await watcher.tick();

  assert.equal(store.get("0xabc").status, "SUBMITTED");
});

test("tick: mined됐지만 컨펌 수가 기준 미만이면 CONFIRMING", async () => {
  const store = createTxStore();
  store.record("0xabc", { kind: "reward-game" });
  const chain = mockChain({
    provider: {
      getTransactionReceipt: async () => ({ status: 1, blockNumber: 100 }),
      getBlockNumber: async () => 101, // confirmations = 101-100+1 = 2 < 3
    },
  });
  const watcher = createConfirmWatcher(chain, store, baseConfig());

  await watcher.tick();

  const r = store.get("0xabc");
  assert.equal(r.status, "CONFIRMING");
  assert.equal(r.confirmations, 2);
  assert.equal(r.blockNumber, 100);
});

test("tick: 컨펌 수가 기준 이상이면 CONFIRMED로 바뀌고, season-seal이면 Spring에 알린다", async (t) => {
  const store = createTxStore();
  store.record("0xabc", { kind: "season-seal", meta: { styleId: 1, seasonNo: 2 } });
  const chain = mockChain({
    provider: {
      getTransactionReceipt: async () => ({ status: 1, blockNumber: 100 }),
      getBlockNumber: async () => 102, // confirmations = 3
    },
  });
  const calls = stubFetch(t);
  const watcher = createConfirmWatcher(chain, store, baseConfig());

  await watcher.tick();

  const r = store.get("0xabc");
  assert.equal(r.status, "CONFIRMED");
  assert.equal(r.confirmations, 3);

  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "http://backend:8080/internal/chain/confirmed");
  assert.equal(calls[0].opts.headers["X-Internal-Api-Key"], "test-internal-key");
  const body = JSON.parse(calls[0].opts.body);
  assert.equal(body.txHash, "0xabc");
  assert.equal(body.kind, "season-seal");
  assert.equal(body.styleId, 1);
  assert.equal(body.seasonNo, 2);
});

test("tick: reward/work 계열은 CONFIRMED가 돼도 Spring에 알리지 않는다", async (t) => {
  const store = createTxStore();
  store.record("0xabc", { kind: "work-register" });
  const chain = mockChain({
    provider: {
      getTransactionReceipt: async () => ({ status: 1, blockNumber: 100 }),
      getBlockNumber: async () => 102,
    },
  });
  const calls = stubFetch(t);
  const watcher = createConfirmWatcher(chain, store, baseConfig());

  await watcher.tick();

  assert.equal(store.get("0xabc").status, "CONFIRMED");
  assert.equal(calls.length, 0, "reward/work는 §4 예외 대상이 아니다");
});

test("tick: 이미 CONFIRMED였던 tx는 다시 알리지 않는다 (1회성)", async (t) => {
  const store = createTxStore();
  store.record("0xabc", { kind: "checkpoint-seal" });
  let blockNumber = 102;
  const chain = mockChain({
    provider: {
      getTransactionReceipt: async () => ({ status: 1, blockNumber: 100 }),
      getBlockNumber: async () => blockNumber,
    },
  });
  const calls = stubFetch(t);
  const watcher = createConfirmWatcher(chain, store, baseConfig());

  await watcher.tick(); // 여기서 CONFIRMED + 알림 1회
  blockNumber = 105; // 컨펌 수만 더 늘어남
  await watcher.tick(); // pending()에서 이미 빠져있어 다시 폴링되지 않는다

  assert.equal(calls.length, 1);
});

test("tick: mined됐는데 revert면 VOIDED로 바뀌고 revertReason을 채운다", async () => {
  const store = createTxStore();
  store.record("0xabc", { kind: "season-seal" });
  const revertData = "0xdeadbeef";
  const chain = mockChain({
    decodeRevertData: (data) => {
      assert.equal(data, revertData);
      return { errorName: "AlreadySealed", args: ["0xseasonkey"] };
    },
    provider: {
      getTransactionReceipt: async () => ({ status: 0, blockNumber: 50 }),
      getTransaction: async () => ({ to: "0xcontract", from: RELAYER, data: "0x", value: 0n }),
      call: async () => {
        const e = new Error("execution reverted");
        e.data = revertData;
        throw e;
      },
    },
  });
  const watcher = createConfirmWatcher(chain, store, baseConfig());

  await watcher.tick();

  const r = store.get("0xabc");
  assert.equal(r.status, "VOIDED");
  assert.equal(r.blockNumber, 50);
  assert.deepEqual(r.revertReason, { errorName: "AlreadySealed", args: ["0xseasonkey"] });
});

test("tick: revert 재현에 실패하면(getTransaction이 null) revertReason 없이 VOIDED만 남긴다", async () => {
  const store = createTxStore();
  store.record("0xabc", { kind: "reward-accrued" });
  const chain = mockChain({
    provider: {
      getTransactionReceipt: async () => ({ status: 0, blockNumber: 50 }),
      getTransaction: async () => null,
    },
  });
  const watcher = createConfirmWatcher(chain, store, baseConfig());

  await watcher.tick();

  const r = store.get("0xabc");
  assert.equal(r.status, "VOIDED");
  assert.equal(r.revertReason, null);
});

test("backfill: relayer가 보낸, 아직 모르는 트랜잭션을 unknown으로 복구한다", async () => {
  const store = createTxStore();
  const OTHER = "0x" + "bb".repeat(20);
  const blocks = {
    100: { prefetchedTransactions: [{ hash: "0xnew", from: RELAYER }, { hash: "0xother", from: OTHER }] },
    99: { prefetchedTransactions: [{ hash: "0xold", from: RELAYER }] },
  };
  const chain = mockChain({
    provider: {
      getBlockNumber: async () => 100,
      getBlock: async (n) => blocks[n] ?? null,
      getTransactionReceipt: async () => null, // backfill 뒤 tick()에서 그냥 SUBMITTED 유지
    },
  });
  const watcher = createConfirmWatcher(chain, store, baseConfig({ chain: { backfillBlocks: 1 } }));

  const recovered = await watcher.backfill();

  assert.equal(recovered, 2); // 0xnew, 0xold — 0xother는 relayer가 아니라서 제외
  assert.equal(store.get("0xnew").kind, "unknown");
  assert.equal(store.get("0xold").kind, "unknown");
  assert.equal(store.has("0xother"), false);
});

test("backfill: 이미 store에 있는 tx는 다시 등록하지 않는다(진행 상태를 안 지운다)", async () => {
  const store = createTxStore();
  store.record("0xknown", { kind: "work-register" });
  store.update("0xknown", { status: "CONFIRMING", confirmations: 1 });

  const chain = mockChain({
    provider: {
      getBlockNumber: async () => 100,
      getBlock: async (n) =>
        n === 100 ? { prefetchedTransactions: [{ hash: "0xknown", from: RELAYER }] } : null,
      getTransactionReceipt: async () => null,
    },
  });
  const watcher = createConfirmWatcher(chain, store, baseConfig({ chain: { backfillBlocks: 0 } }));

  const recovered = await watcher.backfill();

  assert.equal(recovered, 0);
  assert.equal(store.get("0xknown").status, "CONFIRMING", "기존 진행 상태가 덮어써지면 안 된다");
});
