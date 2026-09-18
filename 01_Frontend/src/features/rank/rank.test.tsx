import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import RankWorksPage from '@/pages/RankWorksPage'
import RankUsersPage from '@/pages/RankUsersPage'
import RankMonthlyWorksPage from '@/pages/RankMonthlyWorksPage'
import MyWorksPage from '@/pages/MyWorksPage'
import { myWorks, rankAllround, rankCreators, rankWorks, workDetail } from '@/mocks/fixtures'
import { MEASURING_THRESHOLD, RANKING_THRESHOLD, tierOf } from '@/shared/lib/rating'

/* 랭킹 · 내 작품 통합 테스트.
 *
 * 배치보다 **규칙**을 본다. 여기서 지키려는 것은 다섯 가지다 —
 * 20경기 미만 제외, 상위 3개 평균, 승률로 정렬하지 않기, 스타일을 항상 하나
 * 고른 상태로 두기, 경기가 모자라면 「측정 중」.
 * 전부 화면을 조금만 손대면 조용히 깨지는 것들이다.
 *
 * 올라운더는 탭을 없앴지만 **집계 규칙은 남겨서 계속 검사한다.** 나중에 칭호
 * 뱃지로 되살릴 때 그대로 쓴다. §6.6
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

describe('§6.4 · §6.6 집계 규칙', () => {
  it('20경기 미만 작품은 랭킹에 없다', () => {
    const rows = rankWorks(null)
    expect(rows.length).toBeGreaterThan(0)
    for (const w of rows) expect(w.matchCount).toBeGreaterThanOrEqual(RANKING_THRESHOLD)
  })

  it('창작자 점수는 상위 3개의 평균이다 — 전체 평균이 아니다', () => {
    const ranked = rankWorks(null)
    const rows = rankCreators(null)
    expect(rows.length).toBeGreaterThan(0)

    // 전체 평균으로 바꿔도 통과하는 테스트면 의미가 없다.
    // 둘이 실제로 갈리는 창작자가 있는지 같이 확인한다
    let differs = false

    for (const c of rows) {
      const mine = ranked.filter((w) => workDetail(w.workId)!.creator.userId === c.handle)
      expect(mine).toHaveLength(c.countedWorks)
      expect(c.countedWorks).toBeGreaterThanOrEqual(3)

      const top3 = [...mine].sort((a, b) => b.rating - a.rating).slice(0, 3)
      const expected = Math.round(top3.reduce((s, w) => s + w.rating, 0) / 3)
      expect(c.score).toBe(expected)
      expect(c.tier).toBe(tierOf(expected))

      const overall = Math.round(mine.reduce((s, w) => s + w.rating, 0) / mine.length)
      if (overall !== expected) differs = true
    }

    expect(differs).toBe(true)
  })

  /* 화면에서 레이팅 열이 사라져 DOM 으로는 못 본다.
     「3전 3승 100%」가 1등이 되면 안 된다는 규칙이라 값 쪽에서 계속 지킨다 */
  it('작품 랭킹은 레이팅 내림차순이다', () => {
    const rows = rankWorks(null)
    expect(rows.length).toBeGreaterThan(5)
    for (let i = 1; i < rows.length; i++) {
      expect(rows[i - 1]!.rating).toBeGreaterThanOrEqual(rows[i]!.rating)
    }
  })

  it('창작자 랭킹은 점수 내림차순이다', () => {
    const rows = rankCreators(null)
    for (let i = 1; i < rows.length; i++) {
      expect(rows[i - 1]!.score).toBeGreaterThanOrEqual(rows[i]!.score)
    }
  })

  it('올라운더는 골드 이상 스타일 수로 센다 — 하나도 없으면 목록에 없다', () => {
    const rows = rankAllround()
    expect(rows.length).toBeGreaterThan(0)

    for (const r of rows) {
      expect(r.goldStyles).toBeGreaterThan(0)
      expect(r.styleIds).toHaveLength(r.goldStyles)
      // 골드로 센 스타일은 실제로 그 스타일에서 골드 이상이어야 한다
      for (const id of r.styleIds) {
        const at = rankCreators(id).find((c) => c.handle === r.handle)!
        expect(['GOLD', 'PLATINUM', 'DIAMOND']).toContain(at.tier)
      }
      if (r.titles.includes('ALLROUNDER')) expect(r.goldStyles).toBeGreaterThanOrEqual(3)
    }
  })

  it('올라운더는 스타일 수 내림차순, 동점이면 점수 합', () => {
    const rows = rankAllround()
    for (let i = 1; i < rows.length; i++) {
      const a = rows[i - 1]!
      const b = rows[i]!
      expect(a.goldStyles).toBeGreaterThanOrEqual(b.goldStyles)
      if (a.goldStyles === b.goldStyles) {
        expect(a.totalScore).toBeGreaterThanOrEqual(b.totalScore)
      }
    }
  })
})

describe('SC-17 랭킹 화면', () => {
  it('상위 3작은 시상대, 4위부터는 칸을 맞춘 목록이다', async () => {
    renderWithProviders(<RankWorksPage />, { route: '/rank/total' })
    const works = await screen.findAllByAltText(/위 작품$/, {}, { timeout: 4000 })

    // 시상대 3 + 그 아래 목록
    expect(works.length).toBeGreaterThan(3)
    // 등수는 1위부터 빠짐없이 이어진다 — 목록이 순서를 안 뒤집는다
    const ranks = works.map((img) => Number(img.getAttribute('alt')!.replace('위 작품', '')))
    expect(ranks).toEqual(ranks.map((_, i) => i + 1))

    /* **세는 값은 정렬 기준만 남긴다.** 누적은 레이팅으로 줄을 세우므로
       레이팅·경기·승률이 그 근거다 */
    expect(screen.getByText('레이팅')).toBeInTheDocument()
    expect(screen.queryByText('창작자 랭킹')).toBeNull()

    /* 창작자와 티어는 **한 줄 안에 있다.** 넓은 화면에서 작품 이름 칸이
       912px 를 먹고 안에 글자가 60px 이던 것을 이걸로 채웠다. 서버가 이미
       한 줄에 실어 보내는 값이다(`RankedWorkResponse`) */
    expect(screen.getByText('티어')).toBeInTheDocument()
    expect(screen.getAllByText('오후네시').length).toBeGreaterThan(0)
  })

  /* 단상은 그림 한 장이고 액자를 그 위에 얹는다. **줄은 한 벌만 그린다** —
     좁은 화면용을 따로 두면 위 세 작품의 `<img>` 가 문서에 두 번 들어간다 */
  it('시상대 그림 위에 1·2·3 위가 한 번씩만 올라간다', async () => {
    renderWithProviders(<RankWorksPage />, { route: '/rank/total' })
    await screen.findAllByAltText(/위 작품$/, {}, { timeout: 4000 })

    for (const rank of [1, 2, 3]) {
      expect(screen.getAllByAltText(`${rank}위 작품`)).toHaveLength(1)
    }
  })

  it('「전체」가 없다 — 스타일이 항상 하나 골라져 있다', async () => {
    renderWithProviders(<RankWorksPage />, { route: '/rank/total' })
    await screen.findAllByAltText(/위 작품$/, {}, { timeout: 4000 })

    expect(screen.queryByRole('button', { name: '전체' })).toBeNull()
    // 주소에 아무것도 없이 들어와도 첫 스타일이 눌려 있다
    expect(screen.getByRole('button', { name: '사실적' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('스타일을 고르면 주소에 남는다 — 링크로 넘길 수 있어야 한다', async () => {
    const user = userEvent.setup()
    const { router } = renderWithProviders(<RankWorksPage />, { route: '/rank/total' })
    await screen.findAllByAltText(/위 작품$/, {}, { timeout: 4000 })

    await user.click(screen.getByRole('button', { name: '그래픽' }))
    expect(router.state.location.search).toBe('?style=6')
  })

  it('고른 스타일을 다시 눌러도 해제되지 않는다 — 빈 상태가 없는 필터다', async () => {
    const user = userEvent.setup()
    const { router } = renderWithProviders(<RankWorksPage />, { route: '/rank/total?style=3' })
    await screen.findAllByAltText(/위 작품$/, {}, { timeout: 4000 })

    await user.click(screen.getByRole('button', { name: '일러스트' }))
    expect(router.state.location.search).toBe('?style=3')
  })

  it('주소에 없는 스타일 id 가 박혀 있어도 첫 스타일로 흘려보낸다', async () => {
    renderWithProviders(<RankWorksPage />, { route: '/rank/total?style=999' })
    await screen.findAllByAltText(/위 작품$/, {}, { timeout: 4000 })

    expect(screen.getByRole('button', { name: '사실적' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('내 위치는 변화량을 등수보다 앞에 둔다', async () => {
    // 첫 스타일의 내 최고작은 이번 주에 막 올라온 것이라 변화량이 없다.
    // 순서를 보는 테스트라 변화량이 있는 스타일로 연다
    renderWithProviders(<RankWorksPage />, { route: '/rank/total?style=2' })
    // 화면 아래에 띄우면 1~3위 액자의 이름과 레이팅을 덮는다.
    // 지금은 도구막대 오른쪽 끝에 앉는다 — 좁아서 제목으로 설명을 넘겼다
    const link = await screen.findByTitle(/내 작품 중 최고/, {}, { timeout: 4000 })

    const line = link.textContent ?? ''
    expect(line).toMatch(/\d+위/)
    // 「전체 84등」이 먼저 보이면 그날로 떠난다. 변화량이 먼저다
    expect(line).toMatch(/[+-]\d+/)
    expect(line.search(/[+-]\d+/)).toBeLessThan(line.indexOf('위'))
  })

  /* **기본 주소가 월별이다.** `/rank` 로 들어오면 그 달 표 수가 먼저 나온다.
     누적은 `/rank/total` 이다. 이번 달에 무슨 일이 벌어지는지가 먼저 보여야
     다시 올 이유가 생긴다 — 누적은 한 번 굳으면 잘 안 바뀐다. */
  it('/rank 는 월별이다 — 누적이 아니다', async () => {
    renderWithProviders(<RankMonthlyWorksPage />, { route: '/rank' })
    await screen.findByText('순위표', {}, { timeout: 4000 })

    // 월별 탭이 골라져 있다
    const monthly = screen.getByRole('link', { name: '월별' })
    expect(monthly).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('link', { name: '누적' })).not.toHaveAttribute('aria-current')

    // 누적과 같은 모양이다 — 작품과 등수만
    await screen.findAllByAltText(/위 작품$/, {}, { timeout: 4000 })
    expect(screen.queryByRole('table')).toBeNull()
    // 어느 달인지가 제목 옆에 붙는다
    expect(screen.getByText(/\d{4}년 \d{1,2}월/)).toBeInTheDocument()
  })

  /* 내 위치는 **누적에만** 붙는다. /rank/me 가 누적 레이팅 순위라
     월별 옆에 두면 월별 순위인 줄로 읽힌다 */
  it('월별에는 내 위치를 안 붙인다', async () => {
    renderWithProviders(<RankMonthlyWorksPage />, { route: '/rank' })
    await screen.findByText('순위표', {}, { timeout: 4000 })
    expect(screen.queryByTitle(/내 작품 중 최고/)).toBeNull()
  })

  it('창작자 랭킹은 몇 장이 집계됐는지 보여준다', async () => {
    renderWithProviders(<RankUsersPage />, { route: '/rank/total/users' })

    // 3장 규칙이 눈에 보여야 한다
    const list = await screen.findByRole('list', {}, { timeout: 4000 })
    expect(within(list).getAllByText(/^\d+장$/).length).toBeGreaterThan(0)
  })
})

describe('SC-15 내 작품', () => {
  it('탭 두 개 — 출품한 작품과 보관함', async () => {
    renderWithProviders(<MyWorksPage />, { route: '/me/works' })
    expect(await screen.findByRole('button', { name: '출품한 작품' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '보관함' })).toBeInTheDocument()
  })

  it('경기가 모자란 작품은 레이팅 대신 「측정 중」이다', async () => {
    // 목에 실제로 그런 작품이 있어야 아래 검사가 의미를 갖는다
    expect(myWorks().some((w) => w.matchCount < MEASURING_THRESHOLD)).toBe(true)

    // 필터 칩에도 「측정 중」이 있으므로 목록 안에서만 찾는다.
    // 10개씩 끊기므로 필터를 걸어야 첫 쪽에 나온다
    renderWithProviders(<MyWorksPage />, { route: '/me/works?filter=measuring' })
    const list = await screen.findByRole('list', {}, { timeout: 4000 })
    const measuring = within(list).getAllByText(/측정 중/)
    expect(measuring.length).toBeGreaterThan(0)

    // 「3전 3패」 대신 얼마나 남았는지를 말한다
    expect(measuring[0]!.textContent).toMatch(new RegExp(`${MEASURING_THRESHOLD}경기 중 \\d+경기`))
  })

  it('측정 중인 작품에는 성적 리포트를 안 건다 — 분석할 표본이 없다', async () => {
    renderWithProviders(<MyWorksPage />, { route: '/me/works?filter=measuring' })
    const list = await screen.findByRole('list', {}, { timeout: 4000 })
    const row = within(list)
      .getAllByText(/측정 중/)[0]!
      .closest('li')!

    expect(within(row).queryByRole('link', { name: '성적' })).toBeNull()
    // 숨기기는 언제나 된다
    expect(within(row).getByRole('button', { name: '숨기기' })).toBeInTheDocument()
  })

  it('보관함에는 출품하지 않은 작품이 담긴다 — 경기도 레이팅도 없다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<MyWorksPage />, { route: '/me/works' })
    await screen.findByRole('list', {}, { timeout: 4000 })

    await user.click(screen.getByRole('button', { name: '보관함' }))

    // 새 탭 데이터가 올 때까지 이전 목록이 남아 있다. 내용이 바뀔 때까지 기다린다
    await waitFor(async () => {
      const rows = within(await screen.findByRole('list')).getAllByRole('listitem')
      expect(rows.length).toBeGreaterThan(0)
      // 리그에 올라간 적이 없다. 「측정 중」이 아니라 아직 안 낸 것이고,
      // 볼 성적도 숨길 것도 없다. 할 수 있는 일은 출품뿐이다
      for (const row of rows) {
        expect(within(row).getByText(/아직 출품하지 않았습니다/)).toBeInTheDocument()
        expect(within(row).queryByText(/측정 중/)).toBeNull()
        expect(within(row).queryByRole('link', { name: '성적' })).toBeNull()
        expect(within(row).queryByRole('button', { name: '숨기기' })).toBeNull()
        expect(within(row).getByRole('button', { name: '출품하기' })).toBeInTheDocument()
      }
    })
  })
})
