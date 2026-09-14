import { describe, expect, it } from 'vitest'
import type { Hex } from 'viem'
import { leafOf, merkleRoot, type MatchLeaf } from './merkle'

/* 머클 구현 크로스체크 — Jira S15P21A302-208
 *
 * 같은 계산을 프론트(여기), Node listener(03_Chain/listener/src/merkle.js),
 * 백엔드 세 곳에서 한다. **한 곳이라도 다르면 검증 화면(-162)이 항상 불일치를
 * 띄운다.** 코드는 멀쩡한데 화면이 거짓말을 하는 상태가 되므로, 셋이 바이트
 * 단위로 같음을 CI 가 계속 지켜야 한다.
 *
 * 직접 listener 코드를 불러오지 않는다. 대신 **공유 테스트 벡터를 계약으로 삼는다** —
 * listener 도 같은 파일로 테스트하므로(03_Chain/listener/test/merkle.test.js),
 * 양쪽이 각각 벡터를 통과하면 서로 일치한다. 패키지 경계를 넘지 않아도 된다.
 *
 * 벡터 파일이 정본이다. 기대값을 여기 베껴 적지 않는다 — 베끼면 벡터가 바뀌어도
 * 이 테스트는 통과해버린다. 그래서 03_Chain 의 파일을 그대로 import 한다(사본 금지).
 *
 * ⚠ 이 테스트가 깨졌을 때 기대값을 새 결과로 덮어쓰면 안 된다. 계산 규칙이 바뀌면
 *   eloParamsHash 와 datasetRoot 가 바뀌고, 이미 온체인에 봉인된 과거 시즌의 검증이
 *   영구히 깨진다. 규칙을 의도적으로 바꾼 게 아니라면 깨진 쪽은 항상 코드다.
 */

import vectorJson from '../../../../03_Chain/listener/test/fixtures/merkle-vector.json'
import goldenJson from '../../../../03_Chain/contracts/elo/fixtures/elo-golden.json'

interface RawMatch {
  matchId: number
  workA: number
  workB: number
  choice: 0 | 1
  votedAt: number
}
interface VectorCase {
  name: string
  matchCount: number
  matches?: RawMatch[]
  root: Hex
}

const vector = vectorJson as unknown as { rules: Record<string, string>; cases: VectorCase[] }
const golden = goldenJson as unknown as { matches: RawMatch[] }

/** 벡터 rules 의 정규화: workA < workB 가 되도록 재배치하고 choice 를 함께 뒤집는다.
 *  프론트 merkle.ts 는 정규화를 하지 않는다 — 이미 정규화된 입력을 받는 전제다.
 *  그 전제가 성립하는지를 여기서 같이 지킨다. */
function normalize(m: RawMatch): RawMatch {
  if (m.workA <= m.workB) return m
  return { ...m, workA: m.workB, workB: m.workA, choice: m.choice === 0 ? 1 : 0 }
}

const toLeaf = (m: RawMatch): MatchLeaf => ({
  matchId: BigInt(m.matchId),
  workA: BigInt(m.workA),
  workB: BigInt(m.workB),
  choice: m.choice,
  votedAt: BigInt(m.votedAt),
})

describe('머클 크로스체크 — 공유 벡터가 정본이다 (-208)', () => {
  it('벡터 파일을 읽을 수 있다 — 경로가 깨지면 나머지 테스트가 조용히 비어버린다', () => {
    expect(vector.cases.length).toBeGreaterThan(0)
    expect(golden.matches.length).toBeGreaterThanOrEqual(1000)
  })

  it.each(vector.cases.map((c) => [c.name, c] as const))(
    '%s — 프론트 계산이 벡터 root 와 일치한다',
    (_name, c) => {
      // 1000건 케이스는 matches 를 담지 않고 elo-golden.json 을 참조한다 (벡터 source 필드).
      const raw = c.matches ?? golden.matches.slice(0, c.matchCount)
      const normed = [...raw].map(normalize).sort((a, b) => a.matchId - b.matchId)
      const root = merkleRoot(normed.map((m) => leafOf(toLeaf(m))))
      expect(root.toLowerCase()).toBe(String(c.root).toLowerCase())
    },
  )

  it('온체인에 봉인된 테스트 시즌의 datasetRoot 와도 같다', () => {
    // styleId 255 · seasonNo 999001 로 실제 봉인한 값 (tx 0x30d7baed…, 블록 11269214).
    // 봉인은 되돌릴 수 없으므로 이 값이 바뀌면 그 시즌 검증이 영구히 깨진다.
    const SEALED = '0xe20cb4c2689e835a00593d39c7ae9014095648caf20d35f1d3d73e99b70da136'
    const raw = golden.matches
      .slice(0, 1000)
      .map(normalize)
      .sort((a, b) => a.matchId - b.matchId)
    expect(merkleRoot(raw.map((m) => leafOf(toLeaf(m)))).toLowerCase()).toBe(SEALED)
  })
})
