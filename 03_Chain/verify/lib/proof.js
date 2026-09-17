// 작품별 개별 증명.
//
// 전체 대조(verify)는 경기 로그 전체를 받아야 한다. 48,000행짜리 CSV 를 받아
// 전부 해싱해야 하니 창작자 한 명이 "내 작품이 제대로 집계됐나" 를 보려고 하기에는
// 무겁다.
//
// 머클 트리는 그걸 우회하게 해준다. **경기 한 건이 봉인된 기록에 들어 있다는 것을,
// 나머지 경기를 하나도 모른 채로 증명할 수 있다.** 필요한 건 그 경기 한 줄과 형제
// 해시 몇 개(48,000건이면 최대 16개, 512바이트)뿐이다.
//
// ★ 증명되는 것과 안 되는 것을 헷갈리면 안 된다.
//
//   ✅ 이 경기가 봉인된 기록 안에 있다              (포함 증명)
//   ❌ 이것이 이 작품의 경기 전부다                  (완전성 — 증명 안 된다)
//
// 포함 증명은 "빠뜨린 경기가 없다" 를 말해주지 못한다. 불리한 경기 10건을 빼고
// 증명을 만들어도 남은 것들은 전부 통과한다. 그래서 전체 대조가 따로 필요하다.
"use strict";

const { buildFromMatches, proofFor, verifyProof, leafOf, normalizeMatch } = require("../../listener/src/merkle");

/**
 * 한 작품이 치른 경기들의 증명 묶음을 만든다.
 *
 * 전체 로그로 트리를 세운 뒤 해당 작품의 리프만 골라 형제 해시를 뽑는다.
 * 트리는 전체가 있어야 만들어진다 — 증명을 **만드는** 쪽은 전체를 알아야 하고,
 * **검증하는** 쪽은 몰라도 된다. 이 비대칭이 요점이다.
 */
function buildWorkProofs(matches, workId) {
  const target = BigInt(workId);
  const { root, levels, leaves, matches: normalized } = buildFromMatches(matches);

  const entries = [];
  for (let i = 0; i < normalized.length; i++) {
    const m = normalized[i];
    const a = BigInt(m.workA);
    const b = BigInt(m.workB);
    if (a !== target && b !== target) continue;

    const isA = a === target;
    // 정규화 후에는 choice 0 = workA 승, 1 = workB 승이다.
    const won = m.choice === 0 ? isA : !isA;

    entries.push({
      matchId: m.matchId,
      workA: m.workA,
      workB: m.workB,
      choice: m.choice,
      votedAt: m.votedAt,
      opponent: isA ? m.workB : m.workA,
      won,
      leaf: leaves[i],
      proof: proofFor(levels, i),
    });
  }

  return { root, workId: Number(workId), totalMatches: normalized.length, entries };
}

/**
 * 증명 묶음을 대조한다. **전체 경기 로그가 필요 없다.**
 *
 * root 는 호출자가 체인에서 직접 읽어 넘긴다 — 묶음 안의 값을 믿으면 아무 의미가 없다.
 * 묶음을 만든 사람이 root 까지 지어내면 그만이기 때문이다.
 */
function verifyWorkProofs(bundle, onchainRoot) {
  const results = bundle.entries.map((e) => {
    // 리프를 묶음에 적힌 값으로 믿지 않고 경기 내용으로 다시 만든다.
    // 그래야 "내용은 바꾸고 리프만 원래 것을 넣는" 경우가 걸린다.
    const recomputedLeaf = leafOf(normalizeMatch({
      matchId: e.matchId, workA: e.workA, workB: e.workB, choice: e.choice, votedAt: e.votedAt,
    }));

    const leafMatches = e.leaf === undefined || recomputedLeaf.toLowerCase() === String(e.leaf).toLowerCase();
    const included = verifyProof(recomputedLeaf, e.proof, onchainRoot);

    return { matchId: e.matchId, opponent: e.opponent, won: e.won, votedAt: e.votedAt, leafMatches, included };
  });

  return {
    ok: results.every((r) => r.included && r.leafMatches),
    results,
    verified: results.filter((r) => r.included && r.leafMatches).length,
    total: results.length,
  };
}

/** 승/패 집계. 증명된 경기들만 센다. */
function tally(results) {
  const valid = results.filter((r) => r.included && r.leafMatches);
  const won = valid.filter((r) => r.won).length;
  return { played: valid.length, won, lost: valid.length - won };
}

module.exports = { buildWorkProofs, verifyWorkProofs, tally };
