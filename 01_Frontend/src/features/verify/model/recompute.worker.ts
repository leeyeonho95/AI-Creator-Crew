import { keccak256, toBytes } from 'viem'
import { applyMatch, INITIAL_RATING_MILLI, toDisplay, type Milli } from '@/shared/lib/elo'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { parseLogRow, rootFromCsv } from '@/shared/lib/merkle'

/* 재계산 워커.
 *
 * **메인 스레드에서 돌리면 안 된다.** 한 시즌 재계산이 7.2초 걸린다. 그동안
 * 화면이 통째로 멎어서 사용자는 브라우저가 죽은 줄 안다. 「검증 중」이라고
 * 띄워봐야 그 글자도 안 그려진다.
 *
 * 워커는 진행률을 중간중간 올려 보낸다. 오래 걸리는 건 어쩔 수 없으니
 * **얼마나 남았는지라도 보여준다.**
 */

export interface RecomputeRequest {
  csv: string
}

export type RecomputeMessage =
  | { type: 'progress'; done: number; total: number; step: 'merkle' | 'elo' }
  | {
      type: 'result'
      matchRoot: string
      /** 위 순위 규칙으로 만든 최종 순위 해시. 체인의 `rankingHash` 와 대조한다 */
      rankingHash: string
      matchCount: number
      /** 레이팅 내림차순. 상위만 보낸다 — 전부 보내면 직렬화가 더 오래 걸린다 */
      ranking: Array<{ workId: string; rating: number; matches: number }>
      ms: number
    }
  | { type: 'error'; message: string }

/** 진행률을 이만큼마다 올린다. 매 경기마다 보내면 postMessage 가 계산보다 비싸진다 */
const TICK = 2000

function post(m: RecomputeMessage) {
  self.postMessage(m)
}

self.onmessage = (e: MessageEvent<RecomputeRequest>) => {
  const started = Date.now()
  try {
    const { csv } = e.data

    // 1. 머클 루트 — 로그 그대로에서 만든다
    post({ type: 'progress', done: 0, total: 1, step: 'merkle' })
    const matchRoot = rootFromCsv(csv)

    // 2. Elo 재계산
    // rootFromCsv 와 같은 방식으로 잘라야 한다. 헤더 한 줄을 버린다 —
    // 여기서만 안 버리면 머클 루트와 Elo 가 서로 다른 데이터를 본다
    const rows = csv
      .trim()
      .split('\n')
      .slice(1)
      .filter((l) => l.trim().length > 0)

    /* ★ **정렬 기준이 둘이다. 하나로 쓰면 틀린다.**
     *
     *     머클루트  match_id ASC                  (`rootFromCsv` 가 내부에서 한다)
     *     Elo      voted_at ASC, match_id ASC     (elo-params.json 의 matchOrder)
     *
     * Elo 는 순서에 의존한다 — K 계수가 「그 작품의 이전 경기 수」로 정해지므로
     * 순서가 바뀌면 최종 레이팅이 달라진다. 머클은 순서가 루트를 정하지만
     * 계산 자체는 순서와 무관하다. **같은 배열을 두 곳에 그대로 넘기면 안 된다.**
     *
     * ⚠ 실제로 그렇게 두고 있었다. 머클 루트는 맞는데 순위 해시만 어긋나서
     *   시즌 9001 이 「순위 대조 실패」로 떴다 (2026-09-21).
     *
     * BigInt 로 견준다. `parseUint` 가 2^53 을 넘는 id 를 BigInt 로 주는데
     * Number 로 바꿔 빼면 그 구간에서 서로 다른 id 가 같아 보인다. */
    const parsed = rows.map((r) => parseLogRow(r))
    parsed.sort((x, y) => {
      if (x.votedAt !== y.votedAt) return x.votedAt < y.votedAt ? -1 : 1
      if (x.matchId === y.matchId) return 0
      return x.matchId < y.matchId ? -1 : 1
    })

    const rating = new Map<string, Milli>()
    const count = new Map<string, number>()
    const at = (id: string) => rating.get(id) ?? INITIAL_RATING_MILLI
    const cnt = (id: string) => count.get(id) ?? 0

    for (let i = 0; i < parsed.length; i++) {
      const m = parsed[i]!
      const a = m.workA.toString()
      const b = m.workB.toString()
      // choice 0 = A 승
      const winner = m.choice === 0 ? a : b
      const loser = m.choice === 0 ? b : a

      const out = applyMatch({
        winnerMilli: at(winner),
        loserMilli: at(loser),
        winnerMatchCount: cnt(winner),
        loserMatchCount: cnt(loser),
      })
      rating.set(winner, out.winnerMilli)
      rating.set(loser, out.loserMilli)
      count.set(winner, cnt(winner) + 1)
      count.set(loser, cnt(loser) + 1)

      if (i % TICK === 0) {
        post({ type: 'progress', done: i, total: parsed.length, step: 'elo' })
      }
    }

    /* 최종 순위 해시.
     *
     * ⛔ **규칙을 여기서 바꾸면 안 된다.** `03_Chain/verify/lib/ranking.js` 와
     *   글자 하나까지 같아야 하고, 그 규칙으로 낸 해시가 시즌 4건에 이미
     *   봉인돼 있다. 다르면 멀쩡한 시즌이 ❌ 로 뜬다.
     *
     *     대상   그 시즌 20경기 이상
     *     정렬   ratingMilli 내림차순 → 같으면 workId 오름차순
     *     직렬화 "workId:ratingMilli" 를 줄바꿈으로 이어 붙인 UTF-8
     *     해시   keccak256
     *
     * 순위 번호도 작품 이름도 안 넣는다. 동점 처리나 제목이 바뀌면 해시가
     * 바뀌기 때문이다. `workId` 는 2^53 을 넘을 수 있어 BigInt 로 견준다. */
    const ranked = [...rating.entries()]
      .filter(([workId]) => cnt(workId) >= RANKING_THRESHOLD)
      .sort(([wx, mx], [wy, my]) => {
        // Milli 가 bigint 라 빼면 bigint 가 나온다. 비교 결과만 number 로 돌려준다
        if (mx !== my) return my > mx ? 1 : -1
        const bx = BigInt(wx)
        const by = BigInt(wy)
        return bx === by ? 0 : bx < by ? -1 : 1
      })
    const preimage = ranked.map(([workId, milli]) => `${workId}:${milli}`).join('\n')
    const rankingHash = keccak256(toBytes(preimage))

    /* 화면에 보여줄 상위 목록. 해시와 달리 문턱을 안 걸고 전부 담는다 —
       「왜 순위에 없지」를 눈으로 확인할 수 있어야 한다 */
    const ranking = [...rating.entries()]
      .map(([workId, milli]) => ({
        workId,
        rating: toDisplay(milli),
        matches: cnt(workId),
      }))
      .sort((x, y) => y.rating - x.rating)

    post({
      type: 'result',
      matchRoot,
      rankingHash,
      matchCount: rows.length,
      ranking,
      ms: Date.now() - started,
    })
  } catch (err) {
    post({ type: 'error', message: err instanceof Error ? err.message : '재계산에 실패했습니다' })
  }
}
