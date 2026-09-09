import { concatHex, encodeAbiParameters, keccak256, type Hex } from 'viem'

/* 머클 트리. 블록체인 스펙 v8 §2-1 + 프론트 회신 합의 (2026-09-08)
 *
 * 검증 화면의 핵심이다. 브라우저가 경기 로그로 루트를 직접 만들고
 * 체인의 값과 비교한다. 서버가 계산한 걸 받지 않는다.
 *
 * 라이브러리를 쓰지 않는 이유 — 이 화면의 논지가 「외부를 안 믿어도 확인된다」인데
 * 의존을 늘리면 그 설명이 꼬인다. keccak256 만 viem 에서 가져온다.
 */

/** 리프 한 장의 재료. 공개 CSV 한 행과 1:1 이다. §4-3 */
export interface MatchLeaf {
  matchId: bigint
  /** 항상 workB 보다 작다. 내보내기 시점에 정규화한다 */
  workA: bigint
  workB: bigint
  /** 0 = workA 승, 1 = workB 승. 정규화된 A/B 기준이다 */
  choice: 0 | 1
  /** unix seconds, UTC */
  votedAt: bigint
}

/** 리프 해시.
 *
 *  **이중 해싱한다.** 한 번만 하면 리프와 내부 노드를 구별할 수 없어서,
 *  공격자가 내부 노드 값을 리프인 것처럼 제시할 수 있다(second-preimage).
 *  OpenZeppelin 권장 방식이고 SC 와 합의됐다.
 *
 *  `abi.encode` 다. `encodePacked` 와는 바이트열이 완전히 다르다. */
export function leafOf(m: MatchLeaf): Hex {
  const inner = encodeAbiParameters(
    [
      { type: 'uint64' },
      { type: 'uint64' },
      { type: 'uint64' },
      { type: 'uint8' },
      { type: 'uint64' },
    ],
    [m.matchId, m.workA, m.workB, m.choice, m.votedAt],
  )
  return keccak256(keccak256(inner))
}

/** 정렬 페어 해시. OpenZeppelin MerkleProof 와 같은 방식이다. */
export function hashPair(a: Hex, b: Hex): Hex {
  const [lo, hi] = a.toLowerCase() <= b.toLowerCase() ? [a, b] : [b, a]
  return keccak256(concatHex([lo, hi]))
}

/** 빈 트리의 루트. 시즌에 경기가 하나도 없을 때 쓴다. */
export const EMPTY_ROOT: Hex = `0x${'0'.repeat(64)}`

/** 리프 배열에서 루트를 만든다.
 *
 *  - 비어 있으면 `EMPTY_ROOT`
 *  - 하나면 그 리프가 곧 루트
 *  - 홀수면 마지막 노드를 **그대로 위로 올린다.** 자기 자신과 해시하지 않는다.
 *    복제하면 서로 다른 경기 집합이 같은 루트를 만들 수 있다 */
export function merkleRoot(leaves: Hex[]): Hex {
  if (leaves.length === 0) return EMPTY_ROOT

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

/** 공개 CSV 한 행을 리프 재료로 바꾼다.
 *
 *  `work_a` 는 이미 작은 ID 로 정규화돼 있고 `choice` 도 그 기준으로
 *  재계산된 상태로 내려온다. 프론트는 다시 뒤집지 않는다. §4-3 */
export function parseLogRow(row: string): MatchLeaf {
  const [matchId, workA, workB, choice, votedAt] = row.split(',')
  return {
    matchId: BigInt(matchId!),
    workA: BigInt(workA!),
    workB: BigInt(workB!),
    choice: choice!.trim() === '1' ? 1 : 0,
    votedAt: BigInt(votedAt!),
  }
}

/** 시즌 로그 CSV 전체 → 루트. 검증 화면 2단계. */
export function rootFromCsv(csv: string): Hex {
  const lines = csv.trim().split('\n')
  // 헤더 1행을 버린다
  const rows = lines.slice(1).filter((l) => l.trim().length > 0)
  return merkleRoot(rows.map((r) => leafOf(parseLogRow(r))))
}
