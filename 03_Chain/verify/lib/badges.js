// 시즌 배지 — 「그 시즌 표 수 상위 10%」.
//
// ★ 이 계산에 Elo 가 들어가지 않는다. 표 수는 경기 로그에서 바로 세어진다.
//   그래서 배지는 rankingHash 가 아니라 **datasetRoot** 로 증명된다.
//
//     체인의 datasetRoot  ←  경기 로그 CSV  ←  표 수 집계  ←  상위 10%
//
//   로그가 봉인된 그것과 같다는 것만 확인되면(머클루트 일치), 그 다음 계산은
//   누구 컴퓨터에서 해도 같은 답이 나온다. 규칙이 나눗셈과 정렬뿐이라서다.
//
// 2026-09-17 확정 (#167). 월별 랭킹을 표 수 기준으로 정하면서 배지도 같은 기준이
// 됐다. 화면과 자격이 서로 다른 것을 세면 "이 사람이 왜 멘토죠" 에 답할 수 없다.
"use strict";

/** 상위 몇 %에게 주는가. elo-params.json 에 넣지 않는다 — 그 파일은 해시가 봉인돼
 *  있어서 한 글자만 바뀌어도 이미 봉인된 시즌의 eloParamsHash 가 어긋난다.
 *  배지는 Elo 규칙이 아니므로 그 파일에 들어갈 값도 아니다. */
const BADGE_TOP_RATIO = 0.1;

/**
 * 작품별 표 수와 경기 수.
 *
 * **정규화된 경기를 넣어야 한다** (`recompute()` 의 `normalized`). 정규화는 work_a <
 * work_b 로 재배치하면서 choice 를 같이 뒤집으므로 승자는 그대로다. 정규화 전 입력을
 * 넣어도 답은 같지만, 머클 트리에 들어간 것과 같은 배열을 세는 편이 안전하다.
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

/** 배지 정렬. 표 수 내림차순 → 경기 수 내림차순 → workId 오름차순.
 *
 *  경기 수를 두 번째로 두는 이유 — 표가 같으면 더 많이 겨룬 쪽이 더 많이 검증된
 *  것이다. workId 는 마지막 결정자일 뿐 의미가 없다(있어야 순서가 안 흔들린다). */
function sortForBadge(rows) {
  return [...rows].sort(
    (x, y) => y.votes - x.votes || y.matches - x.matches || Number(x.workId) - Number(y.workId),
  );
}

/**
 * 배지 목록.
 *
 * 인원은 `ceil(전체 × ratio)` 이고 최소 1명이다 — 작품이 적은 시즌에서 0명이 되면
 * 그 스타일은 영영 멘토가 안 생긴다.
 *
 * **컷에 걸친 동점은 함께 받는다.** 표와 경기 수가 똑같은데 workId 가 작다는 이유로
 * 한쪽만 주면 설명할 수 없다. 그래서 배지 수가 10% 를 넘을 수 있다.
 */
function badgeList(rows, ratio = BADGE_TOP_RATIO) {
  const sorted = sortForBadge(rows);
  if (sorted.length === 0) return { sorted, cut: 0, badges: [], tied: 0 };

  const cut = Math.max(1, Math.ceil(sorted.length * ratio));
  const last = sorted[cut - 1];

  let end = cut;
  while (end < sorted.length && sorted[end].votes === last.votes && sorted[end].matches === last.matches) {
    end += 1;
  }

  return { sorted, cut, badges: sorted.slice(0, end), tied: end - cut };
}

module.exports = { BADGE_TOP_RATIO, voteCounts, sortForBadge, badgeList };
