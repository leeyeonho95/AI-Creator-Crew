// 파라미터가 실제로 어떻게 움직이는지 눈으로 확인하는 스크립트.
// node elo/scripts/demo.js
const { computeRatings, applyMatch, expectedPpm, kFor, tierOf, format, PARAMS } = require("../lib/elo");

console.log("=== 파라미터 ===");
console.log("초기 레이팅 :", format(BigInt(PARAMS.initialRating)));
console.log("K (0경기)   :", format(kFor(0)));
console.log("K (20경기)  :", format(kFor(20)));
console.log("티어 경계   : SILVER 1000 / GOLD 1200 / PLATINUM 1400 / DIAMOND 1600\n");

console.log("=== 동급(1000 vs 1000) 승리 시 변동 ===");
const s1 = new Map([["A", { rating: 1000000n, matches: 0 }], ["B", { rating: 1000000n, matches: 0 }]]);
const r1 = applyMatch(s1, "A", "B");
console.log("기대승률    :", (Number(r1.eW) / 10000).toFixed(2) + "%");
console.log("승자 +", format(r1.deltaW), " 패자", format(r1.deltaL));
console.log("결과        : A", format(s1.get("A").rating), "/ B", format(s1.get("B").rating), "\n");

console.log("=== 신규작(1000)이 강자(1600)를 이겼을 때 ===");
const s2 = new Map([["신규", { rating: 1000000n, matches: 0 }], ["강자", { rating: 1600000n, matches: 200 }]]);
const r2 = applyMatch(s2, "신규", "강자");
console.log("신규 기대승률:", (Number(r2.eW) / 10000).toFixed(2) + "%");
console.log("신규 +", format(r2.deltaW), "(K=32)   강자", format(r2.deltaL), "(K=16)");
console.log("결과        : 신규", format(s2.get("신규").rating), "/ 강자", format(s2.get("강자").rating), "\n");

console.log("=== 신규작 10연승 (스펙: 골드 진입해야 함) ===");
const matches = [];
for (let i = 0; i < 10; i++) matches.push({ matchId: i + 1, workA: 1, workB: 100 + i, choice: 0 });
const st = computeRatings(matches);
const w = st.get(1);
console.log("10연승 후    :", format(w.rating), "→", tierOf(w.rating));
console.log("경기 수      :", w.matches);
