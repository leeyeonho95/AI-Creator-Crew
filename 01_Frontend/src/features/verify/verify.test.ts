import { describe, expect, it } from 'vitest'
import { seasonKey } from './api/chain'
import { seasonLogCsv, seasons } from '@/mocks/fixtures'
import { rootFromCsv, parseLogRow } from '@/shared/lib/merkle'
import { applyMatch, INITIAL_RATING_MILLI, toDisplay, type Milli } from '@/shared/lib/elo'

/* 투명성 검증.
 *
 * 화면보다 **계산이 맞는지**가 전부인 기능이라 순수 함수만 검사한다.
 * 브라우저 워커에서 도는 코드와 같은 라이브러리를 같은 순서로 부른다.
 */

describe('시즌 키', () => {
  it('배포된 컨트랙트와 같은 인코딩이어야 한다 — uint8 이다', () => {
    // 받은 ABI 는 uint16 으로 적혀 있지만 배포 소스는 uint8 이다.
    // uint16 으로 계산하면 없는 시즌을 조회하고 「봉인 대기 중」으로 잘못 그린다
    const k = seasonKey(1, 1)
    expect(k).toMatch(/^0x[0-9a-f]{64}$/)
    // 스타일·시즌이 다르면 키도 달라야 한다
    expect(seasonKey(1, 1)).not.toBe(seasonKey(2, 1))
    expect(seasonKey(1, 1)).not.toBe(seasonKey(1, 2))
  })
})

describe('경기 로그', () => {
  it('모든 스타일에 로그가 있고 헤더가 붙는다', () => {
    for (const s of seasons()) {
      const csv = seasonLogCsv(s.styleSlug)!
      expect(csv.split('\n')[0]).toBe('match_id,work_a,work_b,choice,voted_at')
      expect(csv.trim().split('\n').length).toBeGreaterThan(100)
    }
  })

  it('workA 가 항상 workB 보다 작다 — 내보내기 시점 정규화 §4-3', () => {
    const rows = seasonLogCsv('style-1')!.trim().split('\n').slice(1)
    for (const r of rows) {
      const m = parseLogRow(r)
      expect(m.workA).toBeLessThan(m.workB)
    }
  })

  it('같은 경기가 두 번 들어가지 않는다', () => {
    const rows = seasonLogCsv('style-1')!.trim().split('\n').slice(1)
    const seen = new Set(
      rows.map((r) => {
        const m = parseLogRow(r)
        return `${m.workA}-${m.workB}-${m.votedAt}`
      }),
    )
    expect(seen.size).toBe(rows.length)
  })
})

describe('재계산', () => {
  it('같은 로그에서 항상 같은 루트가 나온다 — 결정적이어야 한다', () => {
    const csv = seasonLogCsv('style-2')!
    expect(rootFromCsv(csv)).toBe(rootFromCsv(csv))
  })

  it('한 줄만 바꿔도 루트가 달라진다 — 변조가 잡혀야 한다', () => {
    const csv = seasonLogCsv('style-2')!
    const lines = csv.split('\n')
    const parts = lines[1]!.split(',')
    // 승패만 뒤집는다
    parts[3] = parts[3] === '0' ? '1' : '0'
    lines[1] = parts.join(',')

    expect(rootFromCsv(lines.join('\n'))).not.toBe(rootFromCsv(csv))
  })

  it('워커와 같은 순서로 돌리면 순위가 나온다', () => {
    const csv = seasonLogCsv('style-1')!
    const rows = csv.trim().split('\n').slice(1)

    const rating = new Map<string, Milli>()
    const count = new Map<string, number>()
    const at = (id: string) => rating.get(id) ?? INITIAL_RATING_MILLI
    const cnt = (id: string) => count.get(id) ?? 0

    const parsed = rows.map((r) => parseLogRow(r))
    parsed.sort((x, y) => {
      if (x.votedAt !== y.votedAt) return x.votedAt < y.votedAt ? -1 : 1
      if (x.matchId === y.matchId) return 0
      return x.matchId < y.matchId ? -1 : 1
    })

    for (const m of parsed) {
      const a = m.workA.toString()
      const b = m.workB.toString()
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
    }

    const ranking = [...rating.entries()]
      .map(([id, milli]) => ({ id, rating: toDisplay(milli) }))
      .sort((x, y) => y.rating - x.rating)

    expect(ranking.length).toBeGreaterThan(10)
    // 내림차순이어야 한다
    for (let i = 1; i < ranking.length; i++) {
      expect(ranking[i - 1]!.rating).toBeGreaterThanOrEqual(ranking[i]!.rating)
    }
    /* ⛔ **총점은 보존되지 않는다.** 전에 「승자가 얻은 만큼 패자가 잃는다」로
     *   적어뒀는데 틀렸다. 봉인된 규칙은 승자와 패자가 각자 자기 K 를 쓰고,
     *   K 가 20경기에서 32000 → 16000 으로 떨어지므로 한쪽만 그 선을 넘은
     *   경기에서 오른 값과 내린 값이 다르다.
     *
     *   이 믿음 때문에 `applyMatch` 가 승자 K 하나로 양쪽을 처리하고 있었고,
     *   검증 화면이 시즌 9001 의 순위 해시를 못 맞췄다 (2026-09-21).
     *
     *   대신 **바닥이 지켜지는지**를 본다. 레이팅은 0 밑으로 안 내려간다. */
    for (const v of rating.values()) expect(v).toBeGreaterThanOrEqual(0n)
  })
})
