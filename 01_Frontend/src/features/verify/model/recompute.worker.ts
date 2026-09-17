import { applyMatch, INITIAL_RATING_MILLI, toDisplay, type Milli } from '@/shared/lib/elo'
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

    const rating = new Map<string, Milli>()
    const count = new Map<string, number>()
    const at = (id: string) => rating.get(id) ?? INITIAL_RATING_MILLI
    const cnt = (id: string) => count.get(id) ?? 0

    for (let i = 0; i < rows.length; i++) {
      const m = parseLogRow(rows[i]!)
      const a = m.workA.toString()
      const b = m.workB.toString()
      // choice 0 = A 승
      const winner = m.choice === 0 ? a : b
      const loser = m.choice === 0 ? b : a

      const out = applyMatch({
        winnerMilli: at(winner),
        loserMilli: at(loser),
        winnerMatchCount: cnt(winner),
      })
      rating.set(winner, out.winnerMilli)
      rating.set(loser, out.loserMilli)
      count.set(winner, cnt(winner) + 1)
      count.set(loser, cnt(loser) + 1)

      if (i % TICK === 0) {
        post({ type: 'progress', done: i, total: rows.length, step: 'elo' })
      }
    }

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
      matchCount: rows.length,
      ranking,
      ms: Date.now() - started,
    })
  } catch (err) {
    post({ type: 'error', message: err instanceof Error ? err.message : '재계산에 실패했습니다' })
  }
}
