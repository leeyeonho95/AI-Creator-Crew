// Elo 파라미터 해시 재계산.
//
// 온체인 eloParamsHash 는 "우리가 그때 쓴 계산 규칙이 이것이다" 를 못 박은 값이다.
// 이게 맞아야 재계산한 레이팅을 비교할 의미가 있다 — 규칙이 다르면 같은 경기 로그로도
// 다른 순위가 나온다.
"use strict";

const crypto = require("node:crypto");
const fs = require("node:fs");
const path = require("node:path");

const ELO_DIR = path.join(__dirname, "..", "..", "contracts", "elo", "lib");

/**
 * ⚠ keccak256 이 아니라 sha256 이다.
 *
 * 온체인 값과 대조하는 해시인데 EVM 관례(keccak256)를 안 쓴다. 이건 실수가 아니라
 * gen-golden-fixture.js 가 처음부터 sha256 으로 만들어 둔 값이라서다 — 이 해시는
 * 컨트랙트 안에서 계산되지 않고 밖에서 만들어 넣기만 하므로 EVM 해시일 필요가 없다.
 * 다만 **바꾸면 이미 봉인된 시즌의 검증이 영구히 깨진다.** keccak 으로 "고치지" 말 것.
 *
 * 파일을 파싱하지 않고 바이트 그대로 해싱한다. JSON.parse 후 재직렬화하면 키 순서나
 * 공백이 달라져 해시가 바뀐다.
 */
function eloParamsHash(dir = ELO_DIR) {
  const paramsJson = fs.readFileSync(path.join(dir, "elo-params.json"));
  const tableJson = fs.readFileSync(path.join(dir, "elo-table.json"));
  return crypto.createHash("sha256").update(paramsJson).update(tableJson).digest("hex");
}

module.exports = { eloParamsHash, ELO_DIR };
