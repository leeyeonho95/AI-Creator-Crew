// 머클 트리 테스트 벡터 생성기.
// 규칙 출처: 블록체인_기술_스펙.md 2-1 (리프 이중 해싱, 정렬 페어, 홀수 노드 승격)
const fs = require('fs');
const path = require('path');
const { AbiCoder, keccak256, concat } = require('ethers');

const coder = AbiCoder.defaultAbiCoder();

// 리프 = keccak256(keccak256(abi.encode(...)))
// 이중 해싱은 리프와 내부 노드를 혼동시키는 second-preimage 공격을 막는다.
function leafOf(m) {
  const encoded = coder.encode(
    ['uint64', 'uint64', 'uint64', 'uint8', 'uint64'],
    [m.matchId, m.workA, m.workB, m.choice, m.votedAt]
  );
  return keccak256(keccak256(encoded));
}

// 내부 노드 = keccak256(sorted(left, right))
function nodeOf(a, b) {
  return a.toLowerCase() <= b.toLowerCase()
    ? keccak256(concat([a, b]))
    : keccak256(concat([b, a]));
}

// 홀수 노드는 다음 레벨로 승격한다. 복제하면 서로 다른 경기 집합이 같은 루트를 만들 수 있다.
function buildTree(leaves) {
  if (leaves.length === 0) return { root: keccak256('0x'), levels: [[]] };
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

// 정규화: 작은 ID 를 A 로 두고, 그에 맞춰 choice 를 뒤집는다.
// ★ choice 를 같이 뒤집지 않으면 절반 가까운 경기의 승자가 반대로 기록된다.
function normalize(m) {
  if (m.workA <= m.workB) return { ...m };
  return { ...m, workA: m.workB, workB: m.workA, choice: m.choice === 0 ? 1 : 0 };
}

const golden = require('../../elo/fixtures/elo-golden.json');
const all = golden.matches.map(normalize).sort((a, b) => a.matchId - b.matchId);

const cases = [];
for (const n of [1, 2, 3, 5, 8, 1000]) {
  const subset = all.slice(0, n);
  const leaves = subset.map(leafOf);
  const { root, levels } = buildTree(leaves);
  cases.push({
    name: `${n}건`,
    matchCount: n,
    note: n % 2 === 1 && n > 1 ? '홀수 — 승격 규칙이 걸린다' : undefined,
    matches: n <= 8 ? subset : undefined,
    leaves: n <= 8 ? leaves : undefined,
    levelSizes: levels.map((l) => l.length),
    root,
  });
}

const out = {
  note: '머클 트리 규칙 확인용 테스트 벡터. 같은 입력에 같은 root 가 나와야 한다.',
  rules: {
    leaf: 'keccak256(keccak256(abi.encode(uint64 matchId, uint64 workA, uint64 workB, uint8 choice, uint64 votedAt)))',
    node: 'keccak256(sorted(left, right))  // 32바이트 값을 오름차순 정렬 후 연결',
    leafOrder: 'matchId 오름차순',
    oddNode: '다음 레벨로 승격 (복제 금지)',
    normalization: 'workA < workB 가 되도록 재배치하고 choice 를 함께 뒤집는다',
  },
  source: 'elo-golden.json 의 matches 를 정규화·정렬해 사용',
  cases,
};

// 두 곳에 쓴다.
//   contracts/merkle/fixtures/   정본
//   listener/test/fixtures/      복사본
//
// 복사본이 필요한 이유: 06_Infra/scripts/test.sh:90 이 서비스 디렉터리만 컨테이너에
// 마운트해서 listener 테스트가 ../contracts 를 못 읽는다. listener/src/abi/ 에 ABI 를
// 복사해 둔 것과 같은 제약이다. 손으로 복사하면 반드시 갈라지므로 생성기가 직접 쓴다.
const targets = [
  path.join(__dirname, '..', 'fixtures', 'merkle-vector.json'),
  path.join(__dirname, '..', '..', '..', 'listener', 'test', 'fixtures', 'merkle-vector.json'),
];

const json = JSON.stringify(out, null, 2) + '\n';
for (const outPath of targets) {
  fs.mkdirSync(path.dirname(outPath), { recursive: true });
  fs.writeFileSync(outPath, json);
  console.log('생성:', path.relative(process.cwd(), outPath));
}
for (const c of cases) console.log(`  ${c.name.padStart(6)}  ${c.root}`);
