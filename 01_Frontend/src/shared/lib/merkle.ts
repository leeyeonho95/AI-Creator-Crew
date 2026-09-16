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

/** `03_Chain/docs/백엔드_검증_요청.md` §2 에서 고정한 순서. 바꾸면 검증이 깨진다.
 *  `03_Chain/verify/lib/csv.js` 의 COLUMNS 와 같은 값이어야 한다. */
const COLUMNS = ['match_id', 'work_a', 'work_b', 'choice', 'voted_at'] as const

const UINT64_MAX = 18446744073709551615n

/** 10진 uint64 한 칸. 빈 칸·음수·소수·문자를 전부 거부한다.
 *
 *  `BigInt('')` 은 예외를 던지지 않고 **0n 을 준다.** 그대로 두면 빈 칸이 0 으로
 *  둔갑해 조용히 틀린 루트가 나온다. */
function parseUint(raw: string, field: string, line: number): bigint {
  const s = raw.trim()
  if (!/^\d+$/.test(s)) {
    throw new Error(`${line}행 ${field}: 10진 정수여야 한다 (받은 값 "${raw}")`)
  }
  const v = BigInt(s)
  if (v > UINT64_MAX) throw new Error(`${line}행 ${field}: uint64 범위를 넘는다`)
  return v
}

/** 공개 CSV 한 행을 리프 재료로 바꾼다.
 *
 *  **관대하게 읽지 않는다.** 예전에는 `choice` 를 `=== '1' ? 1 : 0` 으로만 봐서
 *  9 든 abc 든 빈 칸이든 전부 0 이 됐다 — 에러 없이 틀린 루트가 나오고, 화면은
 *  "불일치" 만 띄우며 왜 그런지는 알려주지 않는다. 검증 도구가 낼 수 있는 최악의
 *  출력이다.
 *
 *  `03_Chain/listener/src/merkle.js` 의 `assertValid` 와 같은 규칙을 본다.
 *  (이연호님 지적, 2026-09-16)
 *
 *  @param line 오류 메시지에 쓸 행 번호(1부터). 어느 줄이 깨졌는지 알려준다 */
export function parseLogRow(row: string, line = 0): MatchLeaf {
  const cells = row.split(',')
  if (cells.length !== 5) {
    throw new Error(`${line}행: 컬럼이 ${cells.length}개다 (5개여야 한다)`)
  }

  const choice = parseUint(cells[3]!, 'choice', line)
  if (choice !== 0n && choice !== 1n) {
    throw new Error(`${line}행 choice: 0(A 승) 또는 1(B 승)이어야 한다 — 무승부는 없다`)
  }

  const workA = parseUint(cells[1]!, 'work_a', line)
  const workB = parseUint(cells[2]!, 'work_b', line)
  if (workA === workB) throw new Error(`${line}행: work_a 와 work_b 가 같다`)

  return {
    matchId: parseUint(cells[0]!, 'match_id', line),
    workA,
    workB,
    choice: choice === 1n ? 1 : 0,
    votedAt: parseUint(cells[4]!, 'voted_at', line),
  }
}

/** 작은 ID 를 workA 로 두고 choice 를 함께 뒤집는다.
 *
 *  **choice 를 같이 뒤집지 않으면 절반 가까운 경기의 승자가 반대로 기록된다.**
 *  좌우 배치를 무작위로 하기 때문에(위치 편향 방지) 원본의 choice 는 "왼쪽이
 *  이겼나"이지 "작은 ID 가 이겼나"가 아니다.
 *
 *    원본    workA=50 workB=20 choice=0 (A 승 = 50번 승)
 *    정규화  workA=20 workB=50 choice=1 (B 승 = 여전히 50번 승)
 *
 *  `03_Chain/listener/src/merkle.js` 의 normalizeMatch 와 같은 규칙이다. */
export function normalizeMatch(m: MatchLeaf): MatchLeaf {
  if (m.workA <= m.workB) return m
  return { ...m, workA: m.workB, workB: m.workA, choice: m.choice === 0 ? 1 : 0 }
}

/** 시즌 로그 CSV 전체 → 루트. 검증 화면 2단계.
 *
 *  **CSV 가 이미 정규화·정렬돼 있다고 가정하지 않는다.** 예전에는 그렇게 가정했는데,
 *  내려오는 순서가 조금만 달라도 루트가 달라져서 **조작이 없는데 화면이 "조작됨" 을
 *  띄운다.** 검증 화면이 내는 거짓 경보는 기능이 없는 것보다 나쁘다.
 *
 *  리스너(buildFromMatches)와 같은 순서를 밟는다 — 정규화 → matchId 오름차순 →
 *  중복 검사. 그래야 두 구현이 같은 입력에 같은 루트를 낸다.
 *
 *  **헤더도 검사한다.** 예전에는 1행을 그냥 버렸다 — 컬럼 순서가 바뀐 CSV 가
 *  통과했고, `work_a` 자리에 `work_b` 값이 들어가면 정규화가 한 번 더 뒤집어서
 *  **승자가 반대로 기록된 채 에러 없이 틀린 루트**가 나왔다. CLI(`verify/lib/csv.js`)
 *  는 여기서 던지는데 화면만 통과시켜서, 같은 파일에 두 구현이 다르게 답했다.
 *
 *  matchId 가 중복이면 던진다. 조용히 지나가면 루트만 달라지고 원인을 못 찾는다.
 *  (이연호님 지적, 2026-09-16) */
export function rootFromCsv(csv: string): Hex {
  // BOM 은 엑셀로 한 번 열었다 저장하면 붙는다. 헤더를 비교하기 전에 걷어낸다
  const body = csv.replace(/^\uFEFF/, '').trim()
  if (body.length === 0) throw new Error('CSV 가 비어 있다')

  // 행 번호를 보존한다 — 빈 줄을 걸러낸 뒤 세면 오류 메시지가 엉뚱한 줄을 가리킨다
  // CRLF 도 받는다. 윈도우에서 손으로 저장한 파일이 흔하고, 줄바꿈은 의미를 안 바꾼다
  const lines = body.split(/\r?\n/).map((text, n) => ({ text, line: n + 1 }))

  const header = lines[0]!.text.split(',').map((c) => c.trim())
  if (header.length !== COLUMNS.length || header.some((h, i) => h !== COLUMNS[i])) {
    throw new Error(`헤더가 다르다.\n  기대: ${COLUMNS.join(',')}\n  받음: ${header.join(',')}`)
  }

  const rows = lines.slice(1).filter((r) => r.text.trim().length > 0)

  const normalized = rows.map((r) => normalizeMatch(parseLogRow(r.text, r.line)))
  normalized.sort((a, b) => (a.matchId < b.matchId ? -1 : a.matchId > b.matchId ? 1 : 0))

  for (let i = 1; i < normalized.length; i++) {
    if (normalized[i]!.matchId === normalized[i - 1]!.matchId) {
      throw new Error(`matchId 가 중복이다: ${normalized[i]!.matchId}`)
    }
  }

  return merkleRoot(normalized.map(leafOf))
}
