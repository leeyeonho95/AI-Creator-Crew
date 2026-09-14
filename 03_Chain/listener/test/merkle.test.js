// 머클 빌더 테스트 (-208).
//
// 골든 벡터의 정본은 03_Chain/contracts/merkle/ 의 생성기다. 여기 test/fixtures/ 의 것은
// 복사본인데, 06_Infra/scripts/test.sh:90 이 서비스 디렉터리만 컨테이너에 마운트해서
// (-v "${REPO_ROOT}/${dir}:/app") ../contracts 를 읽을 수 없기 때문이다.
// src/abi/ 에 ABI 를 복사해 둔 것과 같은 이유다.
//
// 1000건 케이스는 픽스처에 matches 가 없다(root 만 있다). 원본 입력이
// elo-golden.json(128KB) 이라 여기로 또 복사하지 않았다. 규칙 커버리지는 1·2·3·5·8 로
// 충분하고 — 홀수 승격이 레벨 0(3건)과 레벨 1(5건) 양쪽에서 걸린다 —
// 1000건 루트 대조는 contracts 쪽 생성기가 계속 담당한다.
// 여기서는 자체 생성 데이터로 스케일과 프루프를 본다.
"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const { keccak256, concat } = require("ethers");

const {
  leafOf,
  nodeOf,
  normalizeMatch,
  buildTree,
  buildFromMatches,
  proofFor,
  verifyProof,
} = require("../src/merkle");

const vector = require("./fixtures/merkle-vector.json");
const golden = vector.cases.filter((c) => c.matches); // 1·2·3·5·8건

// ── 골든 벡터 대조 ────────────────────────────────────

for (const c of golden) {
  test(`골든 ${c.name} — 루트가 일치한다`, () => {
    const { root } = buildFromMatches(c.matches);
    assert.equal(root, c.root);
  });

  test(`골든 ${c.name} — 리프도 일치한다`, () => {
    const { leaves } = buildFromMatches(c.matches);
    assert.deepEqual(leaves, c.leaves);
  });

  test(`골든 ${c.name} — 레벨 크기가 일치한다`, () => {
    const { levels } = buildFromMatches(c.matches);
    assert.deepEqual(levels.map((l) => l.length), c.levelSizes);
  });
}

// ── 홀수 노드: 승격이지 복제가 아니다 ─────────────────
//
// 복제 방식으로 구현하면 3건·5건만 다른 루트가 나온다. 프론트가 merkletreejs 를
// 옵션 없이 쓰면 정확히 여기서 갈린다.

test("홀수 노드는 승격한다 — 복제 구현과 루트가 다르다", () => {
  const three = golden.find((c) => c.matchCount === 3);
  const leaves = three.leaves;

  // 복제 방식 (틀린 구현)
  const dup = [];
  for (let i = 0; i < leaves.length; i += 2) {
    dup.push(i + 1 < leaves.length ? nodeOf(leaves[i], leaves[i + 1]) : nodeOf(leaves[i], leaves[i]));
  }
  const dupRoot = dup.length === 1 ? dup[0] : nodeOf(dup[0], dup[1]);

  assert.notEqual(dupRoot, three.root, "복제 구현이 같은 루트를 내면 이 테스트가 무의미하다");
  assert.equal(buildTree(leaves).root, three.root);
});

// ── 정규화 ────────────────────────────────────────────

test("정규화 — workA > workB 면 뒤집고 choice 도 함께 뒤집는다", () => {
  const m = { matchId: 1, workA: 50, workB: 20, choice: 0, votedAt: 1788800000 };
  const n = normalizeMatch(m);
  assert.equal(n.workA, 20);
  assert.equal(n.workB, 50);
  assert.equal(n.choice, 1, "choice 를 안 뒤집으면 승자가 반대로 기록된다");
});

test("정규화 — 이미 workA < workB 면 그대로 둔다", () => {
  const m = { matchId: 1, workA: 20, workB: 50, choice: 0, votedAt: 1788800000 };
  assert.deepEqual(normalizeMatch(m), m);
});

test("정규화 — 승자가 보존된다 (뒤집기 전후 실제 승자 동일)", () => {
  const raw = { matchId: 1, workA: 50, workB: 20, choice: 0, votedAt: 1788800000 };
  const winnerBefore = raw.choice === 0 ? raw.workA : raw.workB;
  const n = normalizeMatch(raw);
  const winnerAfter = n.choice === 0 ? n.workA : n.workB;
  assert.equal(winnerAfter, winnerBefore);
  assert.equal(winnerAfter, 50);
});

test("정규화한 것과 안 한 것은 같은 루트를 낸다", () => {
  const swapped = { matchId: 1, workA: 50, workB: 20, choice: 0, votedAt: 1788800000 };
  const already = { matchId: 1, workA: 20, workB: 50, choice: 1, votedAt: 1788800000 };
  assert.equal(buildFromMatches([swapped]).root, buildFromMatches([already]).root);
});

// ── 정렬 ──────────────────────────────────────────────

test("입력 순서가 달라도 같은 루트가 나온다 (matchId 오름차순 정렬)", () => {
  const five = golden.find((c) => c.matchCount === 5);
  const shuffled = [...five.matches].reverse();
  assert.equal(buildFromMatches(shuffled).root, five.root);
});

// ── 프루프 ────────────────────────────────────────────

for (const c of golden) {
  test(`프루프 ${c.name} — 모든 리프가 검증된다`, () => {
    const { levels, leaves, root } = buildFromMatches(c.matches);
    for (let i = 0; i < leaves.length; i++) {
      const proof = proofFor(levels, i);
      assert.ok(verifyProof(leaves[i], proof, root), `index ${i} 의 프루프가 실패했다`);
    }
  });
}

test("프루프 길이는 트리 높이를 넘지 않는다", () => {
  const eight = golden.find((c) => c.matchCount === 8);
  const { levels, leaves } = buildFromMatches(eight.matches);
  const height = levels.length - 1;
  for (let i = 0; i < leaves.length; i++) {
    assert.ok(proofFor(levels, i).length <= height);
  }
});

test("승격된 노드는 그 레벨의 형제를 갖지 않는다 — 3건 마지막 리프", () => {
  const three = golden.find((c) => c.matchCount === 3);
  const { levels } = buildFromMatches(three.matches);
  // 리프 3개 → 레벨0 [3], 레벨1 [2], 레벨2 [1]. index 2 는 레벨0에서 승격된다.
  assert.deepEqual(levels.map((l) => l.length), [3, 2, 1]);
  assert.equal(proofFor(levels, 2).length, 1, "승격으로 한 레벨을 건너뛴다");
  assert.equal(proofFor(levels, 0).length, 2);
});

test("틀린 프루프는 검증에 실패한다", () => {
  const five = golden.find((c) => c.matchCount === 5);
  const { levels, leaves, root } = buildFromMatches(five.matches);
  const proof = proofFor(levels, 0);
  assert.ok(verifyProof(leaves[0], proof, root));

  const tampered = [...proof];
  tampered[0] = keccak256(concat([tampered[0], tampered[0]]));
  assert.equal(verifyProof(leaves[0], tampered, root), false);

  assert.equal(verifyProof(leaves[1], proof, root), false, "다른 리프에 같은 프루프가 통과하면 안 된다");
});

// ── 입력 검증 ─────────────────────────────────────────

test("matchId 가 중복이면 던진다", () => {
  const m = { matchId: 7, workA: 1, workB: 2, choice: 0, votedAt: 1788800000 };
  assert.throws(() => buildFromMatches([m, { ...m, workA: 3, workB: 4 }]), /matchId 가 중복/);
});

test("choice 가 0·1 이 아니면 던진다", () => {
  assert.throws(
    () => buildFromMatches([{ matchId: 1, workA: 1, workB: 2, choice: 2, votedAt: 1 }]),
    /choice 는 0\(A 승\) 또는 1\(B 승\)/
  );
});

test("workA 와 workB 가 같으면 던진다", () => {
  assert.throws(
    () => buildFromMatches([{ matchId: 1, workA: 5, workB: 5, choice: 0, votedAt: 1 }]),
    /workA 와 workB 가 같다/
  );
});

test("uint64 범위를 벗어나면 어느 필드인지 알려준다", () => {
  assert.throws(
    () => buildFromMatches([{ matchId: 1, workA: 1, workB: 2, choice: 0, votedAt: 2n ** 64n }]),
    /votedAt 가 uint64 범위를 벗어났다/
  );
});

test("숫자가 아니면 어느 경기인지 알려준다", () => {
  assert.throws(
    () => buildFromMatches([{ matchId: 42, workA: "1", workB: 2, choice: 0, votedAt: 1 }]),
    /matchId=42.*workA 가 숫자가 아니다/
  );
});

test("빈 배열은 고정된 루트를 낸다", () => {
  const { root, levels } = buildFromMatches([]);
  assert.equal(root, keccak256("0x"));
  assert.deepEqual(levels, [[]]);
});

test("index 가 범위를 벗어나면 던진다", () => {
  const { levels } = buildFromMatches(golden[0].matches);
  assert.throws(() => proofFor(levels, 99), /범위를 벗어났다/);
});

// ── 스케일 ────────────────────────────────────────────
//
// 실제 시즌은 48,204건까지 간다. 자체 생성 데이터로 깊은 트리를 확인한다.

test("1000건 — 모든 프루프가 검증되고 프루프가 10개를 넘지 않는다", () => {
  const matches = [];
  for (let i = 1; i <= 1000; i++) {
    matches.push({
      matchId: i,
      workA: (i * 7) % 500 + 1,
      workB: (i * 13) % 500 + 501,
      choice: i % 2,
      votedAt: 1788800000 + i,
    });
  }
  const { levels, leaves, root } = buildFromMatches(matches);
  assert.equal(levels[0].length, 1000);

  for (let i = 0; i < leaves.length; i++) {
    const proof = proofFor(levels, i);
    assert.ok(proof.length <= 10, `index ${i} 의 프루프가 ${proof.length} 개다`);
    assert.ok(verifyProof(leaves[i], proof, root), `index ${i} 검증 실패`);
  }
});

test("경기 하나만 바뀌어도 루트가 달라진다", () => {
  const five = golden.find((c) => c.matchCount === 5);
  const before = buildFromMatches(five.matches).root;

  const tampered = five.matches.map((m, i) =>
    i === 2 ? { ...m, choice: m.choice === 0 ? 1 : 0 } : m
  );
  assert.notEqual(buildFromMatches(tampered).root, before, "승자를 뒤집었는데 루트가 같으면 봉인이 무의미하다");
});
