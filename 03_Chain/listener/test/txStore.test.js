"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { createTxStore } = require("../src/txStore");

test("record: SUBMITTED 상태로 기본값과 함께 등록된다", () => {
  const store = createTxStore();
  store.record("0xabc", { kind: "season-seal", meta: { styleId: 1, seasonNo: 2 } });

  const r = store.get("0xabc");
  assert.equal(r.txHash, "0xabc");
  assert.equal(r.status, "SUBMITTED");
  assert.equal(r.confirmations, 0);
  assert.equal(r.blockNumber, null);
  assert.equal(r.revertReason, null);
  assert.equal(r.kind, "season-seal");
  assert.deepEqual(r.meta, { styleId: 1, seasonNo: 2 });
  assert.ok(typeof r.submittedAt === "number");
});

test("record: info를 생략하면 kind는 unknown, meta는 빈 객체다", () => {
  const store = createTxStore();
  store.record("0xabc");

  const r = store.get("0xabc");
  assert.equal(r.kind, "unknown");
  assert.deepEqual(r.meta, {});
});

test("get/has: 없는 txHash는 null/false", () => {
  const store = createTxStore();
  assert.equal(store.get("0xnope"), null);
  assert.equal(store.has("0xnope"), false);
});

test("update: 기존 필드를 덮어쓰고 updatedAt을 갱신한다", async () => {
  const store = createTxStore();
  store.record("0xabc");
  const before = store.get("0xabc").updatedAt;

  await new Promise((r) => setTimeout(r, 5));
  const updated = store.update("0xabc", { status: "CONFIRMED", confirmations: 3, blockNumber: 100 });

  assert.equal(updated.status, "CONFIRMED");
  assert.equal(updated.confirmations, 3);
  assert.equal(updated.blockNumber, 100);
  assert.ok(updated.updatedAt >= before);
  // record 시점 필드는 유지된다
  assert.equal(updated.txHash, "0xabc");
});

test("update: 없는 txHash면 null을 반환하고 아무 것도 안 만든다", () => {
  const store = createTxStore();
  assert.equal(store.update("0xnope", { status: "CONFIRMED" }), null);
  assert.equal(store.has("0xnope"), false);
});

test("pending: SUBMITTED/CONFIRMING만 반환하고 CONFIRMED/VOIDED는 뺀다", () => {
  const store = createTxStore();
  store.record("0x1"); // SUBMITTED
  store.record("0x2");
  store.update("0x2", { status: "CONFIRMING" });
  store.record("0x3");
  store.update("0x3", { status: "CONFIRMED" });
  store.record("0x4");
  store.update("0x4", { status: "VOIDED" });

  const pending = store.pending().map((r) => r.txHash).sort();
  assert.deepEqual(pending, ["0x1", "0x2"]);
});

test("list/size: 등록된 전체 레코드 수와 목록", () => {
  const store = createTxStore();
  assert.equal(store.size(), 0);
  store.record("0x1");
  store.record("0x2");
  assert.equal(store.size(), 2);
  assert.equal(store.list().length, 2);
});
