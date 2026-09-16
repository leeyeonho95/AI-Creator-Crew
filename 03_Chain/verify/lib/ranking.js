// 최종 순위 해시.
//
// ★ 2026-09-15 신규 정의. SeasonRegistry 에 rankingHash 필드는 처음부터 있었지만
//   **계산 규칙이 어디에도 없었다** — 컨트랙트 주석은 "최종 순위 결과 해시(배열 원문
//   아님)" 라고만 한다. 규칙이 없으면 검증 화면이 이 값을 대조할 수 없으므로 여기서
//   정한다. 팀 확인 전까지는 잠정이다.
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
