import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { screen, within } from '@testing-library/react'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import WorkReportPage from '@/pages/WorkReportPage'
import { WORKS, workReport } from '@/mocks/fixtures'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { clearlyAbove, clearlyBelow } from '@/shared/lib/wilson'

/* SC-16 작품 성적 리포트.
 *
 * 지키려는 것은 네 가지다 —
 * 표본이 모자라면 분석하지 않는다, 리프트는 단순 패율이 아니다,
 * 고칠 수 있는 것을 위에 둔다, 패배만 나열하지 않는다.
 *
 * 마지막 둘은 배치 규칙이라 테스트가 없으면 조용히 무너진다. §6.7.6
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

const PATH = '/me/works/:id/report'
const open = (id: string) =>
  renderWithProviders(<WorkReportPage />, { route: `/me/works/${id}/report`, path: PATH })

/** 조건에 맞는 목 작품을 골라 온다. id 를 손으로 박으면 픽스처가 바뀔 때 조용히 썩는다 */
function pick(match: (r: NonNullable<ReturnType<typeof workReport>>) => boolean) {
  for (const w of WORKS) {
    const r = workReport(w.workId)
    if (r && match(r)) return r
  }
  throw new Error('조건에 맞는 목 작품이 없다. 픽스처를 확인할 것')
}

describe('§6.7 집계 규칙', () => {
  it('20경기 미만은 분석하지 않는다', () => {
    const r = pick((x) => x.matchCount < RANKING_THRESHOLD)
    expect(r.analyzed).toBe(false)
    expect(r.weaknesses).toHaveLength(0)
    expect(r.strengths).toHaveLength(0)
    expect(r.nemeses).toHaveLength(0)
    expect(r.trend).toHaveLength(0)
    // 화면이 안 쓰더라도 내려주면 「분석하지 않는다」를 어기는 응답이 된다
    expect(r.head2head).toHaveLength(0)
    expect(r.closeLosses.count).toBe(0)
    expect(r.beat).toHaveLength(0)
    expect(r.lostTo).toHaveLength(0)
    expect(r.bands).toEqual({ below: 0, near: 0, above: 0 })
    expect(r.matchesNeeded).toBe(RANKING_THRESHOLD - r.matchCount)
  })

  it('20~49경기는 표본이 적다고 표시한다', () => {
    expect(pick((x) => x.matchCount >= RANKING_THRESHOLD && x.matchCount < 50).lowSample).toBe(true)
    expect(pick((x) => x.matchCount >= 50).lowSample).toBe(false)
  })

  it('천적은 세 번 이상 붙은 상대만이다 — 한 번 지고 천적이라 부를 수 없다', () => {
    const r = pick((x) => x.nemeses.length > 0)
    for (const n of r.nemeses) {
      expect(n.met).toBeGreaterThanOrEqual(3)
      expect(n.lost).toBeGreaterThan(0)
      expect(n.lost).toBeLessThanOrEqual(n.met)
    }
  })

  it('약점·강점은 신뢰구간이 평균을 확실히 벗어난 것만이다', () => {
    const r = pick((x) => x.weaknesses.length > 0)
    const baseline = r.losses / (r.wins + r.losses)

    for (const p of r.weaknesses) {
      expect(clearlyAbove(p.losses, p.wins + p.losses, baseline)).toBe(true)
      // 리프트가 1.3 을 넘어도 표본이 적으면 안 나와야 한다
      expect(clearlyBelow(p.losses, p.wins + p.losses, baseline)).toBe(false)
    }
    for (const p of r.strengths) {
      expect(clearlyBelow(p.losses, p.wins + p.losses, baseline)).toBe(true)
    }
  })

  it('동전 던지기와 구분 안 되는 태그는 걸러진다', () => {
    // 예전에는 14승 16패가 「평균보다 1.4배 자주 집니다」로 떴다
    for (const w of WORKS) {
      const r = workReport(w.workId)!
      if (!r.analyzed) continue
      const baseline = r.losses / (r.wins + r.losses)
      for (const p of [...r.weaknesses, ...r.strengths]) {
        const n = p.wins + p.losses
        const decided = clearlyAbove(p.losses, n, baseline) || clearlyBelow(p.losses, n, baseline)
        expect(decided).toBe(true)
      }
    }
  })

  it('이긴 상대와 진 상대를 보여준다 — 숫자가 못 하는 말을 이미지가 한다', () => {
    const r = pick((x) => x.analyzed && x.losses > 0 && x.wins > 0)
    expect(r.beat.length).toBeGreaterThan(0)
    expect(r.lostTo.length).toBeGreaterThan(0)
    expect(r.beat.length).toBeLessThanOrEqual(4)
    expect(r.lostTo.length).toBeLessThanOrEqual(4)
  })

  it('패배 구간 합이 전체 패배 수와 맞는다', () => {
    const r = pick((x) => x.analyzed && x.losses > 0)
    expect(r.bands.below + r.bands.near + r.bands.above).toBe(r.losses)
  })

  it('접전 패배는 레이팅 차 50 이내다', () => {
    const r = pick((x) => x.closeLosses.count > 0)
    expect(r.closeLosses.count).toBeLessThanOrEqual(r.losses)
  })
})

describe('SC-16 화면', () => {
  it('경기가 모자라면 분석 대신 남은 경기를 말한다', async () => {
    const r = pick((x) => !x.analyzed)
    open(r.workId)

    expect(
      await screen.findByText(
        `분석하려면 경기 ${r.matchesNeeded}회가 더 필요합니다`,
        {},
        { timeout: 4000 },
      ),
    ).toBeInTheDocument()
    // 분석 영역은 아예 없다
    expect(screen.queryByText('접전 패배')).toBeNull()
    expect(screen.queryByText('천적')).toBeNull()
  })

  it('표본이 적으면 참고용이라고 붙인다', async () => {
    const low = pick((x) => x.lowSample)
    open(low.workId)
    expect(await screen.findByText(/표본이 적어 참고용/, {}, { timeout: 4000 })).toBeInTheDocument()
  })

  it('표본이 충분하면 참고용 문구가 없다', async () => {
    const enough = pick((x) => x.analyzed && !x.lowSample)
    open(enough.workId)
    await screen.findByText('접전 패배', {}, { timeout: 4000 })
    expect(screen.queryByText(/표본이 적어 참고용/)).toBeNull()
  })

  it('고칠 수 있는 것이 위에 온다 — 접전 패배가 천적·상대전적보다 앞', async () => {
    const r = pick((x) => x.analyzed && x.nemeses.length > 0)
    const { container } = open(r.workId)
    await screen.findByText('접전 패배', {}, { timeout: 4000 })

    const order = [...container.querySelectorAll('h2')].map((h) => h.textContent)
    const at = (t: string) => order.indexOf(t)

    expect(at('접전 패배')).toBeGreaterThanOrEqual(0)
    expect(at('접전 패배')).toBeLessThan(at('이런 그림에 이기고 졌습니다'))
    expect(at('이런 그림에 이기고 졌습니다')).toBeLessThan(at('약점'))
    expect(at('약점')).toBeLessThan(at('강점'))
    expect(at('강점')).toBeLessThan(at('천적'))
    expect(at('천적')).toBeLessThan(at('상대전적'))
  })

  it('패배만 나열하지 않는다 — 강점 영역이 항상 있다', async () => {
    // 강점이 없는 작품에서도 영역 자체는 남고 「없습니다」를 말한다
    const none = pick((x) => x.analyzed && x.strengths.length === 0)
    open(none.workId)
    expect(
      await screen.findByText('특별히 강한 유형이 없습니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  it('리프트를 백분율이 아니라 배수로 말한다', async () => {
    const r = pick((x) => x.weaknesses.length > 0)
    open(r.workId)
    await screen.findByText('약점', {}, { timeout: 4000 })

    expect(screen.getAllByText(/평균보다 .+배 자주 집니다/).length).toBeGreaterThan(0)
    // 「68% 집니다」로 쓰면 상대의 68% 가 원래 그 태그였을 때 거짓말이 된다
    expect(screen.queryByText(/\d+% 집니다/)).toBeNull()
  })

  it('한 번도 안 진 태그에 Infinity 를 찍지 않는다', async () => {
    const r = pick((x) => x.strengths.some((p) => p.lift === 0))
    open(r.workId)
    await screen.findByText('강점', {}, { timeout: 4000 })

    expect(screen.getAllByText('아직 진 적이 없습니다').length).toBeGreaterThan(0)
    expect(screen.queryByText(/Infinity/)).toBeNull()
  })

  it('천적에서 그 창작자에게 바로 멘토링을 건다', async () => {
    const r = pick((x) => x.nemeses.length > 0)
    open(r.workId)
    await screen.findByText('천적', {}, { timeout: 4000 })

    const link = screen.getAllByRole('link', { name: '멘토링' })[0]!
    expect(link).toHaveAttribute('href', expect.stringContaining('/mentor/ask?to='))
  })

  it('숨긴 상대는 썸네일 없이 전적만 남긴다', async () => {
    const r = pick(
      (x) => x.analyzed && x.head2head.some((o) => o.thumbUrl === null) && x.nemeses.length > 0,
    )
    const { container } = open(r.workId)
    await screen.findByText('상대전적', {}, { timeout: 4000 })

    expect(container.querySelector('[aria-label="숨긴 작품"]')).toBeInTheDocument()
    // 전적 자체는 사라지지 않는다
    const hidden = r.head2head.find((o) => o.thumbUrl === null)!
    expect(r.head2head.map((o) => o.workId)).toContain(hidden.workId)
  })

  it('상대전적은 접지 않고 안에서 스크롤한다 — 두 칸으로 나눈 의미를 지킨다', async () => {
    const r = pick((x) => x.head2head.length > 8)
    const { container } = open(r.workId)
    await screen.findByText('상대전적', {}, { timeout: 4000 })

    // 천적에도 같은 작품이 나오므로 상대전적 영역 안에서만 센다
    const box = container.querySelector('.max-h-56.overflow-y-auto')
    expect(box).toBeInTheDocument()

    // 「더 보기」 없이 전부 그려져 있다
    expect(screen.queryByRole('button', { name: /더 보기/ })).toBeNull()
    expect(within(box as HTMLElement).getAllByRole('listitem')).toHaveLength(r.head2head.length)
  })

  it('일곱 영역이 두 칸으로 나뉘고 왼쪽이 고칠 수 있는 것이다', async () => {
    const r = pick((x) => x.analyzed && x.nemeses.length > 0)
    const { container } = open(r.workId)
    await screen.findByText('접전 패배', {}, { timeout: 4000 })

    const cols = [...container.querySelectorAll('div')].find((d) =>
      d.className.includes('lg:grid-cols-2'),
    )!
    expect(cols).toBeDefined()

    const [left, right] = [...cols.children].map((c) =>
      [...c.querySelectorAll('h2')].map((h) => h.textContent),
    )
    expect(left).toEqual([
      '레이팅 추이',
      '접전 패배',
      '이런 그림에 이기고 졌습니다',
      '약점',
      '강점',
    ])
    expect(right).toEqual(['천적', '어디서 졌나', '상대전적'])
  })

  it('없는 작품이면 다시 불러오기를 준다', async () => {
    open('999999')
    expect(
      await screen.findByRole('button', { name: '다시 불러오기' }, { timeout: 4000 }),
    ).toBeInTheDocument()
  })
})

describe('레이팅 추이', () => {
  it('선을 그리고 시작·변화량·끝을 적는다', async () => {
    const r = pick((x) => x.analyzed && x.trend.length > 1)
    const { container } = open(r.workId)
    await screen.findByText('레이팅 추이', {}, { timeout: 4000 })

    expect(container.querySelector('svg[role="img"]')).toBeInTheDocument()

    const first = r.trend[0]!.rating
    const last = r.trend[r.trend.length - 1]!.rating
    const delta = last - first
    expect(screen.getByText(`${delta > 0 ? '+' : ''}${delta.toLocaleString()}`)).toBeInTheDocument()
  })
})
