// 최종 순위 해시.
//
// ★ 2026-09-15 신규 정의. SeasonRegistry 에 rankingHash 필드는 처음부터 있었지만
//   **계산 규칙이 어디에도 없었다** — 컨트랙트 주석은 "최종 순위 결과 해시(배열 원문
//   아님)" 라고만 한다. 규칙이 없으면 검증 화면이 이 값을 대조할 수 없으므로 여기서
//   정했다.
//
// ★★ 2026-09-21 확정. 더 이상 잠정이 아니다.
//
//   이 규칙으로 낸 rankingHash 가 **시즌 4건에 이미 봉인돼 있다.**
//
//     styleId 255 · 9999    0x13921357…ddab9aee
//                   9001    0xcf152861…a12964c9
//                   9002    0xe9980cb9…4813a6a4
//                   9003    0x8889edac…23306df5
//
//   (999001 은 이 규칙이 정해지기 전에 봉인돼 0x00…00 이다. 그 시즌만 영원히
//    순위 대조가 성립하지 않는다.)
//
//   「팀 확인 전까지는 잠정」이라고 적어뒀었는데, **봉인이 곧 확인이었다** —
//   바꿀 수 없게 된 시점이 확정된 시점이다. (가상용님 지적, 2026-09-21)
//
//   **여기를 고치면 위 네 건의 검증이 전부 깨진다.** 봉인은 되돌릴 수 없다.
//   화면·서버가 월별 순위를 다르게 내면 그쪽을 여기에 맞춰야지, 반대가 아니다.
//   (2026-09-18 에 월별 랭킹 기준을 표 수에서 이 규칙으로 맞춘 것이 그래서다.)
//
// 규칙이 한 번 봉인되면 바꿀 수 없다. 그래서 흔들릴 여지를 없애는 쪽으로 정했다.
//
//   대상   랭킹에 노출되는 작품만 (경기 20회 이상, elo-params.json rankingThreshold)
//   정렬   ratingMilli 내림차순, 같으면 workId 오름차순
//   직렬화 "workId:ratingMilli" 를 줄바꿈으로 이어 붙인 UTF-8 문자열
//   해시   keccak256
//
// 부동소수를 쓰지 않는다 — ratingMilli 는 정수(1/1000 단위)다. 순위 번호도 넣지 않는다
// (동점 처리 방식이 바뀌면 해시가 바뀐다). 작품 제목·창작자도 넣지 않는다 — 바뀔 수 있고,
// 바뀌면 과거 시즌 검증이 깨진다.
"use strict";

const { keccak256, toUtf8Bytes } = require("ethers");

/** elo.computeRatings 결과 → 랭킹 대상만 추린 정렬된 배열. */
function rankedList(ratings, rankingThreshold) {
  return ratings
    .filter((r) => r.matches >= rankingThreshold)
    .sort((a, b) => {
      const ra = BigInt(a.ratingMilli);
      const rb = BigInt(b.ratingMilli);
      if (ra !== rb) return rb > ra ? 1 : -1;
      // Number() 로 빼지 않는다 — 2^53 을 넘는 workId 에서 정밀도가 날아간다.
      const wa = BigInt(a.workId);
      const wb = BigInt(b.workId);
      if (wa === wb) return 0;
      return wa < wb ? -1 : 1;
    });
}

/** 위 규칙대로 직렬화한 원문. 불일치 시 어디가 다른지 보려면 이걸 찍어본다. */
function rankingPreimage(ranked) {
  return ranked.map((r) => `${r.workId}:${r.ratingMilli}`).join("\n");
}

function rankingHash(ranked) {
  return keccak256(toUtf8Bytes(rankingPreimage(ranked)));
}

module.exports = { rankedList, rankingPreimage, rankingHash };
