// 경기 로그로부터 봉인값 네 개를 다시 계산한다.
//
// 계산 코드를 여기서 새로 쓰지 않는다. 머클은 listener 의 merkle.js, Elo 는 contracts 의
// elo.js 를 그대로 가져다 쓴다 — 사본을 만들면 한쪽만 고쳤을 때 검증 화면이 멀쩡한
// 코드를 두고 불일치를 띄운다(프론트 merkle.crosscheck.test.ts 와 같은 이유).
"use strict";

const { buildFromMatches } = require("../../listener/src/merkle");
const elo = require("../../contracts/elo/lib/elo");
const { eloParamsHash } = require("./params");
const { rankedList, rankingHash, rankingPreimage } = require("./ranking");
const { workCountOf } = require("./csv");

/**
 * ★ 정렬 기준이 둘이다. 하나로 쓰면 틀린다.
 *
 *   머클루트  match_id ASC                     (merkle.js 가 내부에서 정렬한다)
 *   Elo      voted_at ASC, match_id ASC        (elo-params.json 의 matchOrder)
 *
 * Elo 는 순서에 의존한다 — K 계수가 "그 작품의 이전 경기 수" 로 정해지므로 순서가
 * 바뀌면 최종 레이팅이 달라진다. 머클은 순서가 루트를 정하지만 계산 자체는 순서와
 * 무관하다. 그래서 같은 배열을 그대로 두 곳에 넘기면 안 된다.
 */
function sortForElo(matches) {
  // BigInt 로 비교한다. csv.js 의 parseUint 는 2^53 을 넘는 id 를 BigInt 로 돌려주는데,
  // Number() 로 바꿔 빼면 그 구간에서 정밀도가 날아가 서로 다른 id 가 같아 보인다.
  // Elo 는 순서에 의존하므로 순서가 흔들리면 레이팅이 달라진다.
  return [...matches].sort((a, b) => {
    const va = BigInt(a.votedAt);
    const vb = BigInt(b.votedAt);
    if (va !== vb) return va < vb ? -1 : 1;
    const ma = BigInt(a.matchId);
    const mb = BigInt(b.matchId);
    if (ma === mb) return 0;
    return ma < mb ? -1 : 1;
  });
}

/** Map<workId, {rating, matches}> → 배열. ratingMilli 는 문자열로 고정한다(BigInt 직렬화 사고 방지). */
function ratingsToArray(state) {
  return [...state.entries()].map(([workId, v]) => ({
    workId: Number(workId),
    ratingMilli: v.rating.toString(),
    matches: v.matches,
    tier: elo.tierOf(v.rating),
    rating: elo.format(v.rating),
  }));
}

/**
 * @param {Array} matches CSV 에서 읽은 원본 경기 배열 (정규화 전)
 */
function recompute(matches) {
  // 머클: normalizeMatch(work_a<work_b 재배치 + choice 뒤집기)를 merkle.js 가 한다.
  // 이미 정규화된 입력이어도 결과가 같다 — 멱등이라 CSV 가 어느 쪽이든 안전하다.
  const { root, levels, leaves, matches: normalized } = buildFromMatches(matches);

  // Elo: 머클이 정규화한 결과를 쓴다. 정규화 전 choice 를 쓰면 승자가 반대가 된다.
  const state = elo.computeRatings(sortForElo(normalized));
  const ratings = ratingsToArray(state);
  const ranked = rankedList(ratings, elo.PARAMS.rankingThreshold);

  return {
    datasetRoot: root,
    eloParamsHash: "0x" + eloParamsHash(),
    rankingHash: rankingHash(ranked),
    rankingPreimage: rankingPreimage(ranked),
    matchCount: normalized.length,
    workCount: workCountOf(normalized),
    ratings,
    ranked,
    levels,
    leaves,
    normalized,
  };
}

module.exports = { recompute, sortForElo, ratingsToArray };
