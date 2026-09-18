// 시즌 배지.
//
// **배지 = 그 시즌 Elo 순위 상위 10%.**
//
// 순위는 `rankingHash` 가 봉인한 바로 그 목록이다 — `rankedList()` 가 만들고
// `ranking.js` 가 해싱한다. 배지가 그 목록의 앞쪽 10% 이므로, **봉인된
// `rankingHash` 하나와 대조하면 배지가 증명된다.** 표를 따로 셀 필요가 없다.
//
//   체인의 rankingHash  ←  경기 로그 CSV  ←  Elo 재계산  ←  상위 10%  ←  배지
//
// 2026-09-18 결정. 그 전에는 「그 달에 받은 표 수」로 정했는데 공정하지 않았다.
// 표 수는 승률 × 경기 수라 많이 나온 작품이 유리하다. 시연 데이터 9001 에서
// 승률 89%(28경기)가 10위, 승률 66%(38경기)가 7위였다.
//
// 최소 경기 20회는 `rankingThreshold` 다. 누적 랭킹과 같은 값이라 설명이 하나로
// 끝나고, K 계수가 32→16 으로 떨어지는 「레이팅이 안정되는 지점」이기도 하다.
// 무엇보다 **rankingHash 가 이 값으로 봉인돼 있어서 다른 값을 쓰면 대조가 깨진다.**
"use strict";

/** 시즌 순위 상위 몇 퍼센트가 배지를 받는가.
 *
 *  `elo-params.json` 에 넣지 않는다. 그 파일은 바이트가 그대로 eloParamsHash 로
 *  들어가서 한 글자만 바뀌어도 이미 봉인된 시즌의 해시가 어긋난다.
 *  배지 비율은 Elo 계산 규칙이 아니므로 그 파일에 들어갈 값도 아니다. */
const BADGE_TOP_RATIO = 0.1;

/**
 * 작품별 표 수와 경기 수.
 *
 * **순위에는 쓰지 않는다.** 화면에 보조 지표로 같이 보여주기 위한 것이다
 * (「26표 / 30전」). 순위는 Elo 가 정한다.
 *
 * **정규화된 경기를 넣어야 한다** (`recompute()` 의 `normalized`). 정규화는 work_a <
 * work_b 로 재배치하면서 choice 를 같이 뒤집으므로 승자는 그대로다.
 *
 * `choice` 0 = workA 승, 1 = workB 승. 무승부는 없다(csv.js 가 0/1 만 받는다).
 */
function voteCounts(matches) {
  const acc = new Map();
  const touch = (id) => {
    const k = String(id);
    if (!acc.has(k)) acc.set(k, { workId: k, votes: 0, matches: 0 });
    return acc.get(k);
  };

  for (const m of matches) {
    const a = touch(m.workA);
    const b = touch(m.workB);
    a.matches += 1;
    b.matches += 1;
    if (Number(m.choice) === 0) a.votes += 1;
    else b.votes += 1;
  }
  return [...acc.values()];
}

/**
 * 배지 목록.
 *
 * **`recompute()` 의 `ranked` 를 그대로 받는다.** 그 배열이 `rankingHash` 의
 * 원문이고, 여기서 다시 정렬하지 않는다 — 다시 정렬하면 봉인된 순서와 어긋날
 * 여지가 생긴다. 순서는 레이팅 내림차순, 같으면 workId 오름차순이다(`ranking.js`).
 *
 * 인원은 `ceil(랭킹 대상 수 × ratio)` 이고 최소 1명이다 — 작품이 적은 시즌에서
 * 0명이 되면 그 스타일은 영영 멘토가 안 생긴다.
 *
 * **분모가 「그 달 참여 작품 수」가 아니라 「랭킹 대상 수」다.** 참여가 60 인데
 * 20경기를 채운 작품이 30 이면 배지는 6개가 아니라 3개다. `ranked` 가 이미
 * 20경기 미만을 걸러낸 배열이므로 여기서는 그 길이를 그대로 쓰면 된다.
 * 최소 경기 20 을 넣으면서 처음 생긴 구분이다 — 문턱이 없을 때는 두 수가 같았다.
 *
 * **정확히 cut 명이다.** 레이팅이 같아도 workId 가 순서를 정하므로 동점이 남지
 * 않는다. 컷 아래는 레이팅이 같아도 받지 못한다 — 순서 규칙이 공개돼 있고
 * CSV 로 재현되므로 설명할 수 있다.
 *
 * @param ranked `recompute().ranked` — 이미 정렬·필터(20경기)가 끝난 배열
 */
function badgeList(ranked, ratio = BADGE_TOP_RATIO) {
  if (ranked.length === 0) return { sorted: ranked, cut: 0, badges: [] };

  const cut = Math.max(1, Math.ceil(ranked.length * ratio));
  return { sorted: ranked, cut, badges: ranked.slice(0, cut) };
}

/** 표·경기 수를 workId 로 찾아 쓰기 좋게 Map 으로. 화면 보조 지표용. */
function countsByWork(matches) {
  return new Map(voteCounts(matches).map((r) => [r.workId, r]));
}

module.exports = { BADGE_TOP_RATIO, voteCounts, countsByWork, badgeList };
