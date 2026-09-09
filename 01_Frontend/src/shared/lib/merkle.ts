import { keccak256, concatHex, type Hex } from 'viem'

/* 머클 트리. 기능명세서 §10.1, BE-협의사항 §2-3
 *
 * 검증 화면의 핵심이다. 브라우저가 경기 로그로 루트를 직접 만들고
 * 체인의 값과 비교한다. 서버가 계산한 걸 받지 않는다.
 *
 * 라이브러리를 쓰지 않는 이유 — 이 화면의 논지가 「외부를 안 믿어도 확인된다」인데
 * 의존을 늘리면 그 설명이 꼬인다. keccak256 만 viem 에서 가져온다.
 */

/** 정렬 페어 해시. OpenZeppelin MerkleProof 와 같은 방식이다. */
export function hashPair(a: Hex, b: Hex): Hex {
  const [lo, hi] = a.toLowerCase() <= b.toLowerCase() ? [a, b] : [b, a]
  return keccak256(concatHex([lo, hi]))
}

/** 리프 배열에서 루트를 만든다.
 *
 *  노드 수가 홀수면 마지막 노드를 **그대로 위로 올린다.**
 *  자기 자신과 해시하지 않는다. 이 규칙이 BE 와 다르면 루트가 안 맞는다. */
export function merkleRoot(leaves: Hex[]): Hex | null {
  if (leaves.length === 0) return null

  let level = leaves
  while (level.length > 1) {
    const next: Hex[] = []
    for (let i = 0; i < level.length; i += 2) {
      const left = level[i]!
      const right = level[i + 1]
      next.push(right === undefined ? left : hashPair(left, right))
    }
    level = next
  }

  return level[0]!
}

/* ⚠ 아직 못 만든다 — leafOf()
 *
 * 리프 직렬화 규칙이 미결이다. 미결 3번. BE-협의사항 §2-3
 *
 * 프론트 제안은 아래와 같다. 전부 고정폭 big-endian.
 *
 *   leaf = keccak256(
 *       uint64  session_id
 *     ‖ uint32  pair_seq
 *     ‖ uint64  work_low     min(work_a, work_b)
 *     ‖ uint64  work_high    max(work_a, work_b)
 *     ‖ uint64  winner_id
 *     ‖ uint64  decided_at   unix seconds, UTC
 *   )
 *
 * SC·BE 가 확정하고 테스트 벡터(리프 1개·2개·5개)를 주면 여기에 구현한다.
 * 벡터 없이 구현하면 맞는지 확인할 방법이 없어서 만들지 않는다.
 */
