import { describe, expect, it } from 'vitest'
import { keccak256, toHex, type Hex } from 'viem'
import { EMPTY_ROOT, hashPair, leafOf, merkleRoot, parseLogRow, rootFromCsv } from './merkle'

const h = (s: string): Hex => keccak256(toHex(s))

describe('leafOf — 이중 해싱', () => {
  const m = { matchId: 1n, workA: 12n, workB: 57n, choice: 1 as const, votedAt: 1_756_000_000n }

  it('결정적이다', () => {
    expect(leafOf(m)).toBe(leafOf({ ...m }))
  })

  it('한 필드만 달라도 값이 바뀐다', () => {
    expect(leafOf({ ...m, choice: 0 })).not.toBe(leafOf(m))
    expect(leafOf({ ...m, votedAt: m.votedAt + 1n })).not.toBe(leafOf(m))
    expect(leafOf({ ...m, matchId: 2n })).not.toBe(leafOf(m))
  })

  it('내부 노드와 구별된다 — second-preimage 방어', () => {
    // 리프를 한 번만 해싱하면 내부 노드 값을 리프로 위장할 수 있다.
    // 이중 해싱이라 두 공간이 겹치지 않는다
    const a = leafOf(m)
    const b = leafOf({ ...m, matchId: 2n })
    const internal = hashPair(a, b)
    expect(internal).not.toBe(a)
    expect(internal).not.toBe(b)
  })
})

describe('hashPair', () => {
  it('순서를 바꿔도 같은 값이 나온다 — OpenZeppelin 정렬 페어', () => {
    expect(hashPair(h('a'), h('b'))).toBe(hashPair(h('b'), h('a')))
  })
})

describe('merkleRoot', () => {
  it('비어 있으면 0', () => {
    expect(merkleRoot([])).toBe(EMPTY_ROOT)
  })

  it('리프가 하나면 그게 곧 루트다', () => {
    expect(merkleRoot([h('a')])).toBe(h('a'))
  })

  it('리프가 둘이면 정렬 페어 해시', () => {
    expect(merkleRoot([h('a'), h('b')])).toBe(hashPair(h('a'), h('b')))
  })

  it('홀수면 마지막 노드를 그대로 올린다 — 복제하지 않는다', () => {
    const [a, b, c] = [h('a'), h('b'), h('c')]
    expect(merkleRoot([a, b, c])).toBe(hashPair(hashPair(a, b), c))
    // 복제 방식이었다면 이 값이 나온다. 달라야 정상
    expect(merkleRoot([a, b, c])).not.toBe(hashPair(hashPair(a, b), hashPair(c, c)))
  })

  it('리프 5개', () => {
    const l = ['a', 'b', 'c', 'd', 'e'].map(h)
    const [a, b, c, d, e] = l as [Hex, Hex, Hex, Hex, Hex]
    const lv1 = [hashPair(a, b), hashPair(c, d), e]
    const lv2 = [hashPair(lv1[0]!, lv1[1]!), lv1[2]!]
    expect(merkleRoot(l)).toBe(hashPair(lv2[0]!, lv2[1]!))
  })

  it('쌍 안에서 순서를 바꾸면 루트가 같다 — 정렬 페어의 성질', () => {
    const [a, b, c, d] = ['a', 'b', 'c', 'd'].map(h) as [Hex, Hex, Hex, Hex]
    // (a,b)(c,d) 와 (b,a)(d,c) 는 같은 쌍이다
    expect(merkleRoot([b, a, d, c])).toBe(merkleRoot([a, b, c, d]))
  })

  it('쌍을 가로질러 섞으면 루트가 달라진다 — match_id 오름차순이 규칙인 이유', () => {
    const [a, b, c, d] = ['a', 'b', 'c', 'd'].map(h) as [Hex, Hex, Hex, Hex]
    // (a,c)(b,d) 는 다른 짝짓기다
    expect(merkleRoot([a, c, b, d])).not.toBe(merkleRoot([a, b, c, d]))
  })
})

describe('parseLogRow', () => {
  it('CSV 한 행을 리프 재료로', () => {
    expect(parseLogRow('42,12,57,1,1756000000')).toEqual({
      matchId: 42n,
      workA: 12n,
      workB: 57n,
      choice: 1,
      votedAt: 1_756_000_000n,
    })
  })
})

describe('rootFromCsv', () => {
  const csv = [
    'match_id,work_a,work_b,choice,voted_at',
    '1,10,20,0,1756000000',
    '2,15,30,1,1756000060',
    '3,11,44,0,1756000120',
  ].join('\n')

  it('헤더를 버리고 계산한다', () => {
    const manual = merkleRoot([
      leafOf({ matchId: 1n, workA: 10n, workB: 20n, choice: 0, votedAt: 1_756_000_000n }),
      leafOf({ matchId: 2n, workA: 15n, workB: 30n, choice: 1, votedAt: 1_756_000_060n }),
      leafOf({ matchId: 3n, workA: 11n, workB: 44n, choice: 0, votedAt: 1_756_000_120n }),
    ])
    expect(rootFromCsv(csv)).toBe(manual)
  })

  it('한 글자만 바뀌어도 루트가 달라진다 — 이게 검증의 실체다', () => {
    const tampered = csv.replace('1,10,20,0,', '1,10,20,1,')
    expect(rootFromCsv(tampered)).not.toBe(rootFromCsv(csv))
  })

  it('빈 로그는 0', () => {
    expect(rootFromCsv('match_id,work_a,work_b,choice,voted_at\n')).toBe(EMPTY_ROOT)
  })
})
