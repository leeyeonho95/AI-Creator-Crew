// Elo 기대승률 룩업 테이블 생성기.
//
// 왜 테이블인가:
//   E = 1 / (1 + 10^(d/400)) 을 런타임에 계산하면 언어·라이브러리마다 마지막 비트가 갈린다.
//   48,204 경기를 누적하면 그 차이가 정수 레이팅 단위로 올라와 /verify 의 "10/10 일치"가 깨진다.
//   그래서 한 번만 계산해서 상수 배열로 커밋하고, 런타임은 읽기만 한다.
//   생성 시점에는 부동소수점을 써도 무방하다. 결과가 고정되므로 재현성은 테이블이 보장한다.
//
// 실행: node elo/scripts/gen-elo-table.js
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");

const MIN_D = -800;   // 레이팅 차 하한 (이 밖은 포화)
const MAX_D = 800;
const SCALE = 1_000_000; // 백만분율(ppm)

// 반올림 규칙: 0.5 는 절댓값이 큰 쪽으로 (round-half-away-from-zero). 한 번만 쓰이고 고정된다.
function roundHalfAway(x) {
  return x >= 0 ? Math.floor(x + 0.5) : Math.ceil(x - 0.5);
}

const table = [];
for (let d = MIN_D; d <= MAX_D; d++) {
  // d = R_상대 - R_본인. d 가 크면(상대가 강하면) 기대승률이 낮아진다.
  const e = 1 / (1 + Math.pow(10, d / 400));
  table.push(roundHalfAway(e * SCALE));
}

const payload = {
  description: "Elo 기대승률 룩업 테이블. index = (R_opponent - R_self) + 800, 단위 = ppm",
  minDelta: MIN_D,
  maxDelta: MAX_D,
  scale: SCALE,
  length: table.length,
  rounding: "half-away-from-zero",
  table,
};

const outFile = path.join(__dirname, "..", "lib", "elo-table.json");
const json = JSON.stringify(payload, null, 0) + "\n";
fs.writeFileSync(outFile, json);

const hash = crypto.createHash("sha256").update(json).digest("hex");

console.log("항목 수      :", table.length);
console.log("d=-800 (상대가 800 약함) :", table[0], "ppm  →", (table[0] / SCALE * 100).toFixed(3) + "%");
console.log("d=-400                   :", table[400], "ppm  →", (table[400] / SCALE * 100).toFixed(3) + "%");
console.log("d=   0 (동급)            :", table[800], "ppm  →", (table[800] / SCALE * 100).toFixed(3) + "%");
console.log("d= 400 (상대가 400 강함) :", table[1200], "ppm →", (table[1200] / SCALE * 100).toFixed(3) + "%");
console.log("d= 800                   :", table[1600], "ppm →", (table[1600] / SCALE * 100).toFixed(3) + "%");
console.log("\n파일         :", path.relative(process.cwd(), outFile));
console.log("SHA-256      :", hash);
