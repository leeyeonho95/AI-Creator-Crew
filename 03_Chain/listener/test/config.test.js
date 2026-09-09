"use strict";

const { test } = require("node:test");
const assert = require("node:assert/strict");
const { load, requireContract, isDeployed, ZERO } = require("../src/config");

const KEY = "0x" + "11".repeat(32);
const ADDR = "0xf900e5BCA291637c31CC9D28C8AA93ff4de4fc61";

function baseEnv(extra = {}) {
  return {
    ADMIN_PRIVATE_KEY: KEY,
    INTERNAL_KEY: "test-internal-key",
    ...extra,
  };
}

test("최소 환경변수로 로드된다", () => {
  const c = load(baseEnv());
  assert.equal(c.port, 3000);
  assert.equal(c.chain.chainId, 11155111);
  assert.equal(c.backend.baseUrl, "http://backend:8080");
});

test("ADMIN_PRIVATE_KEY 가 없으면 시작하지 않는다", () => {
  assert.throws(
    () => load({ INTERNAL_KEY: "x" }),
    /ADMIN_PRIVATE_KEY 가 비어 있다/
  );
});

test("개인키 형식이 틀리면 거부하고, 값을 메시지에 노출하지 않는다", () => {
  try {
    load(baseEnv({ ADMIN_PRIVATE_KEY: "0xdeadbeef" }));
    assert.fail("throw 하지 않았다");
  } catch (e) {
    assert.match(e.message, /개인키 형식이 아니다/);
    assert.ok(!e.message.includes("deadbeef"), "키 값이 에러 메시지에 노출됐다");
  }
});

test("INTERNAL_KEY 가 없으면 시작하지 않는다", () => {
  assert.throws(() => load({ ADMIN_PRIVATE_KEY: KEY }), /INTERNAL_KEY 가 비어 있다/);
});

test("주소 형식이 틀리면 거부한다", () => {
  assert.throws(
    () => load(baseEnv({ CONTRACT_SEASON_ADDRESS: "0x123" })),
    /주소 형식이 아니다/
  );
});

test("미배포 컨트랙트는 0 주소로 시작할 수 있다", () => {
  const c = load(baseEnv());
  assert.equal(c.contracts.token, ZERO);
  assert.equal(isDeployed(c, "token"), false);
});

test("배포된 주소는 isDeployed 가 true 다", () => {
  const c = load(baseEnv({ CONTRACT_SEASON_ADDRESS: ADDR }));
  assert.equal(c.contracts.season, ADDR);
  assert.equal(isDeployed(c, "season"), true);
});

test("미배포 컨트랙트를 쓰려 하면 명확히 막는다", () => {
  const c = load(baseEnv());
  assert.throws(() => requireContract(c, "escrow"), /배포되지 않았다/);
});

test("load 가 process.env 를 오염시키지 않는다", () => {
  const sentinel = process.env.ADMIN_PRIVATE_KEY;
  load(baseEnv({ PORT: "9999" }));
  assert.equal(process.env.ADMIN_PRIVATE_KEY, sentinel);
  assert.notEqual(process.env.PORT, "9999");
});
