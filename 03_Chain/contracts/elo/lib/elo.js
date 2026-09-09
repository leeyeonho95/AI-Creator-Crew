// 정수 전용 Elo 계산기 (참조 구현).
//
// 스펙 4-2 규약:
//   · 레이팅과 K 는 1/1000 단위 정수(milli). 1842.375 → 1842375n
//   · BigInt 전용. Number 경로는 쓰지 않는다.
//     BigInt 나눗셈은 0 방향 절단이라 Java 의 정수 나눗셈과 결과가 같다.
//   · 기대승률은 런타임 계산 금지. 커밋된 룩업 테이블만 읽는다.
//   · 무승부 없음. 1:1 선택이라 항상 승자가 정해진다.
const TABLE = require("./elo-table.json");
const PARAMS = require("./elo-params.json");

const PPM = 1_000_000n;
const MILLI = 1000n;

/** 경기 수에 따른 K 계수. 이 경기 이전까지의 경기 수를 넣는다. */
function kFor(matchCount) {
  for (const step of PARAMS.kFactors) {
    if (step.maxMatches === null || matchCount <= step.maxMatches) {
      return BigInt(step.k);
    }
  }
  throw new Error("kFactors 정의가 잘못됐다");
}

/**
 * 기대승률(ppm). selfRating 입장에서 oppRating 을 상대할 때의 값.
 * 테이블 인덱스 = 점수차 + 800.
 */
function expectedPpm(selfRating, oppRating) {
  const diffMilli = oppRating - selfRating;

  // 점수 단위로 환산. BigInt 나눗셈은 0 방향 절단이므로 음수에서도 안전하다.
  let dPts = diffMilli / MILLI;

  // ±800 밖은 포화시킨다. 그 밖은 승률이 사실상 0/1 이라 정보량이 없다.
  const min = BigInt(TABLE.minDelta);
  const max = BigInt(TABLE.maxDelta);
  if (dPts < min) dPts = min;
  if (dPts > max) dPts = max;

  return BigInt(TABLE.table[Number(dPts) + 800]);
}

/**
 * 한 경기를 적용한다. state 는 { rating: BigInt, matches: Number } 를 담은 Map.
 * 승자와 패자의 K 가 각각 자기 경기 수로 결정되므로 변동폭이 서로 다르다.
 */
function applyMatch(state, winnerId, loserId) {
  const w = state.get(winnerId);
  const l = state.get(loserId);
  if (!w || !l) throw new Error(`작품 상태가 없다: ${winnerId} / ${loserId}`);

  const eW = expectedPpm(w.rating, l.rating);
  const eL = expectedPpm(l.rating, w.rating);

  // 승자 S=1, 패자 S=0. 각자 자기 K 를 쓴다.
  const deltaW = (kFor(w.matches) * (PPM - eW)) / PPM;
  const deltaL = (kFor(l.matches) * (0n - eL)) / PPM;

  w.rating += deltaW;
  l.rating += deltaL;

  const floor = BigInt(PARAMS.ratingFloor);
  if (w.rating < floor) w.rating = floor;
  if (l.rating < floor) l.rating = floor;

  w.matches += 1;
  l.matches += 1;

  return { deltaW, deltaL, eW, eL };
}

/**
 * 경기 목록을 순서대로 적용해 최종 레이팅을 낸다.
 * matches 는 { matchId, workA, workB, choice } 배열이며 이미 정렬돼 있어야 한다.
 * (스펙 4-1: voted_at 오름차순, 동시각은 match_id 오름차순. Elo 는 비가환이다)
 */
function computeRatings(matches) {
  const state = new Map();
  const initial = BigInt(PARAMS.initialRating);

  const ensure = (id) => {
    if (!state.has(id)) state.set(id, { rating: initial, matches: 0 });
  };

  for (const m of matches) {
    ensure(m.workA);
    ensure(m.workB);
    const winner = m.choice === 0 ? m.workA : m.workB;
    const loser = m.choice === 0 ? m.workB : m.workA;
    applyMatch(state, winner, loser);
  }
  return state;
}

/** 레이팅(milli)을 티어로 변환한다. */
function tierOf(ratingMilli) {
  const b = PARAMS.tierBounds;
  if (ratingMilli >= BigInt(b.DIAMOND)) return "DIAMOND";
  if (ratingMilli >= BigInt(b.PLATINUM)) return "PLATINUM";
  if (ratingMilli >= BigInt(b.GOLD)) return "GOLD";
  if (ratingMilli >= BigInt(b.SILVER)) return "SILVER";
  return "BRONZE";
}

/** 표시용 문자열. 1842375n → "1842.375" */
function format(ratingMilli) {
  const neg = ratingMilli < 0n;
  const abs = neg ? -ratingMilli : ratingMilli;
  const int = abs / MILLI;
  const frac = (abs % MILLI).toString().padStart(3, "0");
  return `${neg ? "-" : ""}${int}.${frac}`;
}

module.exports = { kFor, expectedPpm, applyMatch, computeRatings, tierOf, format, PARAMS, TABLE };
