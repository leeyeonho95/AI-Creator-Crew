import { describe, expect, it } from 'vitest'
import { keccak256, toHex, type Hex } from 'viem'
import { hashPair, merkleRoot } from './merkle'

const leaf = (s: string): Hex => keccak256(toHex(s))

describe('hashPair', () => {
  it('순서를 바꿔도 같은 값이 나온다', () => {
    const a = leaf('a')
    const b = leaf('b')
    expect(hashPair(a, b)).toBe(hashPair(b, a))
  })
})

describe('merkleRoot', () => {
  it('비어 있으면 null', () => {
    expect(merkleRoot([])).toBeNull()
  })

  it('리프가 하나면 그게 곧 루트다', () => {
    const a = leaf('a')
    expect(merkleRoot([a])).toBe(a)
  })

  it('리프가 둘이면 정렬 페어 해시', () => {
    const a = leaf('a')
    const b = leaf('b')
    expect(merkleRoot([a, b])).toBe(hashPair(a, b))
  })

  it('홀수면 마지막 노드를 그대로 올린다', () => {
    const [a, b, c] = [leaf('a'), leaf('b'), leaf('c')]
    // 1단계: [hash(a,b), c]  ← c 를 자기 자신과 해시하지 않는다
    // 2단계: hash(hash(a,b), c)
    expect(merkleRoot([a, b, c])).toBe(hashPair(hashPair(a, b), c))
  })

  it('리프 5개', () => {
    const l = ['a', 'b', 'c', 'd', 'e'].map(leaf)
    const [a, b, c, d, e] = l as [Hex, Hex, Hex, Hex, Hex]
    const lv1 = [hashPair(a, b), hashPair(c, d), e]
    const lv2 = [hashPair(lv1[0]!, lv1[1]!), lv1[2]!]
    expect(merkleRoot(l)).toBe(hashPair(lv2[0]!, lv2[1]!))
  })
})

/* ⚠ 여기까지는 트리 구성 규칙만 검증한다.
 *
 * 진짜로 필요한 건 BE 가 만든 리프로 같은 루트가 나오는지다.
 * 미결 3번이 닫히고 테스트 벡터가 오면 아래 형태로 추가한다.
 *
 *   it.each(BE_VECTORS)('BE 벡터 %#', ({ leaves, expectedRoot }) => {
 *     expect(merkleRoot(leaves)).toBe(expectedRoot)
 *   })
 *
 * 이 테스트가 생기기 전에는 SC-28 을 완료로 올리지 않는다.
 */
