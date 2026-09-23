// 머클 트리 빌더 — 시즌 봉인에 들어갈 datasetRoot 를 만든다 (-208).
//
// 규칙 출처: 블록체인_기술_스펙.md 2-1 · 4-3
//   리프    keccak256(keccak256(abi.encode(uint64,uint64,uint64,uint8,uint64)))
//   내부    keccak256(sorted(left, right))
//   정렬    matchId 오름차순
//   홀수    다음 레벨로 승격 — 복제하지 않는다
//   정규화  workA < workB 가 되도록 재배치하고 choice 를 함께 뒤집는다
//
// 이 모듈은 순수 계산이다. DB·체인·네트워크를 건드리지 않는다. 경기 배열을 받아
// 루트와 프루프를 돌려줄 뿐이라, 브라우저(검증 화면 -162)에서도 같은 로직이 돌아야 한다.
//
// 골든 벡터는 test/fixtures/merkle-vector.json 에 있고 정본은
// 03_Chain/contracts/merkle/ 의 생성기다. 루트가 달라지면 규칙 해석이 갈린 것이므로
// 어느 쪽 코드를 고칠지가 아니라 스펙 2-1 을 먼저 봐야 한다.
"use strict";

const { AbiCoder, keccak256, concat } = require("ethers");

const coder = AbiCoder.defaultAbiCoder();

const UINT64_MAX = 18446744073709551615n;

/**
 * 리프 = 이중 해싱.
 *
 * 한 번만 해싱하면 리프와 내부 노드의 형태가 같아져서, 공격자가 내부 노드 값을
 * 리프인 것처럼 제시할 수 있다(second-preimage). OpenZeppelin 권장 방식이다.
 */
function leafOf(m) {
  const encoded = coder.encode(
    ["uint64", "uint64", "uint64", "uint8", "uint64"],
    [m.matchId, m.workA, m.workB, m.choice, m.votedAt]
  );
  return keccak256(keccak256(encoded));
}

/** 내부 노드 = 32바이트 값을 오름차순 정렬한 뒤 연결해서 해싱. */
function nodeOf(a, b) {
  return a.toLowerCase() <= b.toLowerCase()
    ? keccak256(concat([a, b]))
    : keccak256(concat([b, a]));
}

/**
 * 정규화 — 작은 ID 를 workA 로 두고 choice 를 함께 뒤집는다.
 *
 * ★ choice 를 같이 뒤집지 않으면 절반 가까운 경기의 승자가 반대로 기록된다.
 *   좌우 배치를 무작위로 하기 때문에(위치 편향 방지) DB 의 choice 는
 *   "화면에 보인 순서" 기준이다.
 *
 *   원본    workA=50 workB=20 choice=0 (A 승 = 50번 승)
 *   정규화  workA=20 workB=50 choice=1 (B 승 = 여전히 50번 승)  ✅
 */
function normalizeMatch(m) {
  if (m.workA <= m.workB) return { ...m };
  return { ...m, workA: m.workB, workB: m.workA, choice: m.choice === 0 ? 1 : 0 };
}

/** uint64/uint8 범위를 벗어나면 abi.encode 가 던지는데, 어느 필드인지 알 수 없다. */
function assertValid(m, i) {
  const at = `matches[${i}]${m.matchId !== undefined ? ` (matchId=${m.matchId})` : ""}`;
  for (const f of ["matchId", "workA", "workB", "votedAt"]) {
    const v = m[f];
    if (typeof v !== "number" && typeof v !== "bigint") {
      throw new Error(`${at}: ${f} 가 숫자가 아니다`);
    }
    const b = BigInt(v);
    if (b < 0n || b > UINT64_MAX) throw new Error(`${at}: ${f} 가 uint64 범위를 벗어났다`);
  }
  if (m.choice !== 0 && m.choice !== 1) {
    throw new Error(`${at}: choice 는 0(A 승) 또는 1(B 승)이어야 한다 — 무승부는 없다`);
  }
  if (BigInt(m.workA) === BigInt(m.workB)) {
    throw new Error(`${at}: workA 와 workB 가 같다`);
  }
}

/**
 * 리프 배열 → 트리.
 *
 * 홀수 노드는 다음 레벨로 승격한다. 마지막 노드를 자기 자신과 짝지으면
 * **서로 다른 경기 집합이 같은 루트를 만들 수 있어** 위조 여지가 생긴다.
 */
function buildTree(leaves) {
  if (leaves.length === 0) return { root: keccak256("0x"), levels: [[]] };

  const levels = [leaves.slice()];
  let cur = leaves.slice();
  while (cur.length > 1) {
    const next = [];
    for (let i = 0; i < cur.length; i += 2) {
      next.push(i + 1 < cur.length ? nodeOf(cur[i], cur[i + 1]) : cur[i]);
    }
    levels.push(next);
    cur = next;
  }
  return { root: cur[0], levels };
}

/**
 * 경기 배열 → 루트 + 트리.
 *
 * 정규화 → matchId 오름차순 정렬 → 리프 → 트리. 호출자가 정렬해서 줄 필요 없다.
 * matchId 가 중복이면 던진다 — 조용히 지나가면 루트만 달라지고 원인을 못 찾는다.
 */
function buildFromMatches(matches) {
  if (!Array.isArray(matches)) throw new Error("matches 는 배열이어야 한다");

  matches.forEach(assertValid);

  const normalized = matches.map(normalizeMatch);
  normalized.sort((a, b) => (BigInt(a.matchId) < BigInt(b.matchId) ? -1 : BigInt(a.matchId) > BigInt(b.matchId) ? 1 : 0));

  for (let i = 1; i < normalized.length; i++) {
    if (BigInt(normalized[i].matchId) === BigInt(normalized[i - 1].matchId)) {
      throw new Error(`matchId 가 중복이다: ${normalized[i].matchId}`);
    }
  }

  const leaves = normalized.map(leafOf);
  const { root, levels } = buildTree(leaves);
  return { root, levels, leaves, matches: normalized };
}

/**
 * 인덱스 하나에 대한 형제 해시 목록.
 *
 * 승격된 노드는 그 레벨에 형제가 없으므로 건너뛴다. 그래서 프루프 길이가
 * 항상 log2(n) 인 것은 아니다 — 경기 48,204건이면 최대 16개(512바이트)다.
 */
function proofFor(levels, index) {
  if (!Number.isInteger(index) || index < 0 || index >= levels[0].length) {
    throw new Error(`index 가 범위를 벗어났다: ${index}`);
  }
  const proof = [];
  let idx = index;
  for (let l = 0; l < levels.length - 1; l++) {
    const level = levels[l];
    const sibling = idx % 2 === 1 ? idx - 1 : idx + 1;
    if (sibling < level.length) proof.push(level[sibling]);
    idx = Math.floor(idx / 2);
  }
  return proof;
}

/**
 * 프루프 검증. 정렬 페어라 좌우 방향을 따로 넘길 필요가 없다.
 * 컨트랙트의 OpenZeppelin MerkleProof.verify 와 같은 계산이다.
 */
function verifyProof(leaf, proof, root) {
  let h = leaf;
  for (const sibling of proof) h = nodeOf(h, sibling);
  return h.toLowerCase() === root.toLowerCase();
}

module.exports = {
  leafOf,
  nodeOf,
  normalizeMatch,
  buildTree,
  buildFromMatches,
  proofFor,
  verifyProof,
};
