import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import AdminDashboardPage from '@/pages/AdminDashboardPage'
import AdminWorksPage from '@/pages/AdminWorksPage'
import AdminUsersPage from '@/pages/AdminUsersPage'
import AdminStylesPage from '@/pages/AdminStylesPage'
import AdminRewardsPage from '@/pages/AdminRewardsPage'
import { AdminOnly } from '@/app/guards/AdminOnly'
import { adminDashboard, adminStyles, adminUsers, reviewQueue, STYLES } from '@/mocks/fixtures'

/* SC-29 ~ SC-32 운영.
 *
 * 이 영역에서 무너지면 돌이킬 수 없는 것이 셋이다 —
 * **권한이 새는 것**, **사유 없는 반려**, **집계를 고치는 버튼이 생기는 것.**
 * 마지막 것이 가장 위험하다. 그 버튼이 생기는 순간
 * 「우리도 못 고칩니다」가 거짓말이 된다. §8.10
 */

const server = setupServer(...handlers)

/* 목의 역할 스위치. 운영 화면은 관리자로 들어가야 보인다.
 *
 * **주소를 손으로 쓰지 않는다.** msw 는 상대 경로를 `location` 기준으로
 * 푼다 — jsdom 의 기본 오리진은 `localhost:3000` 이라 `http://localhost/…`
 * 로 쏘면 포트가 달라서 아무 핸들러에도 안 걸린다. */
const setRole = (role: 'USER' | 'ADMIN') =>
  fetch('/api/__dev/role', {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ role }),
  })

const asAdmin = () => setRole('ADMIN')
const asUser = () => setRole('USER')

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
beforeEach(async () => {
  await asAdmin()
})
afterEach(() => server.resetHandlers())
afterAll(async () => {
  await asUser()
  server.close()
})

describe('권한', () => {
  it('관리자가 아니면 404 다 — 403 은 화면이 있다는 걸 알려준다', async () => {
    await asUser()

    renderWithProviders(
      <AdminOnly>
        <AdminDashboardPage />
      </AdminOnly>,
      { route: '/admin' },
    )

    expect(await screen.findByText(/404|찾을 수 없/, {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.queryByText('지금 처리해야 할 것')).toBeNull()
  })

  it('API 도 404 로 막는다 — 화면 가드는 브라우저에서 우회된다', async () => {
    await asUser()
    const r = await fetch('/api/admin/dashboard')
    expect(r.status).toBe(404)
  })
})

describe('SC-29 대시보드', () => {
  it('대기열이 맨 위에 온다 — 지표를 위에 두면 아무도 대기열을 안 비운다', async () => {
    const { container } = renderWithProviders(<AdminDashboardPage />, { route: '/admin' })

    await screen.findByText('지금 처리해야 할 것', {}, { timeout: 4000 })

    const heads = [...container.querySelectorAll('h1, h2')].map((h) => h.textContent)
    expect(heads.indexOf('지금 처리해야 할 것')).toBeLessThan(heads.indexOf('오늘'))
    expect(heads.indexOf('지금 처리해야 할 것')).toBeLessThan(heads.indexOf('스타일별 현황'))
  })

  it('대기열 숫자가 실제 큐와 맞는다', async () => {
    renderWithProviders(<AdminDashboardPage />, { route: '/admin' })
    await screen.findByText('지금 처리해야 할 것', {}, { timeout: 4000 })

    const d = adminDashboard()
    expect(d.queue.review).toBe(reviewQueue('pending').counts.pending)
    expect(screen.getByText(String(d.queue.review))).toBeInTheDocument()
  })

  it('분류 정확도를 스타일마다 보여준다 — 나빠지면 되돌릴 수 없다', async () => {
    renderWithProviders(<AdminDashboardPage />, { route: '/admin' })
    await screen.findByText('스타일별 현황', {}, { timeout: 4000 })

    expect(screen.getByText('분류 정확도')).toBeInTheDocument()
    expect(screen.getAllByText(/^\d+%$/).length).toBeGreaterThanOrEqual(STYLES.length)
  })

  it('어뷰징 의심에 근거가 문장으로 붙는다', async () => {
    renderWithProviders(<AdminDashboardPage />, { route: '/admin' })
    await screen.findByText('어뷰징 의심', {}, { timeout: 4000 })

    expect(screen.getAllByText(/골드 스탠다드 통과율 \d+%/).length).toBeGreaterThan(0)
  })
})

describe('SC-30 작품 검수', () => {
  it('경계 구간만 올라온다 — 명백한 것은 자동으로 처리된다', () => {
    for (const item of reviewQueue('pending').items) {
      const top = Math.max(item.scores.sexual, item.scores.violence, item.scores.hate)
      // 0.95 짜리가 대기열에 있으면 화면이 거짓말을 하는 것이다
      expect(top).toBeLessThan(0.9)
      expect(top).toBeGreaterThan(0.3)
    }
  })

  it('사유를 고르기 전에는 반려가 안 눌린다', async () => {
    renderWithProviders(<AdminWorksPage />, { route: '/admin/works' })

    const reject = await screen.findByRole('button', { name: '반려' }, { timeout: 4000 })
    expect(reject).toBeDisabled()
    expect(screen.getByText('반려하려면 사유를 고르세요')).toBeInTheDocument()

    // 승인은 사유가 필요 없다
    expect(screen.getByRole('button', { name: '승인' })).toBeEnabled()
  })

  it('사유를 고르면 반려가 열린다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AdminWorksPage />, { route: '/admin/works' })

    await screen.findByRole('button', { name: '반려' }, { timeout: 4000 })
    await user.click(screen.getByRole('button', { name: '선정성' }))

    await waitFor(() => expect(screen.getByRole('button', { name: '반려' })).toBeEnabled())
  })

  it('서버도 사유 없는 반려를 막는다 — 화면만 막으면 우회된다', async () => {
    const first = reviewQueue('pending').items[0]!
    const r = await fetch(`/api/admin/works/${first.workId}/decide`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ approved: false, reason: null, note: '' }),
    })
    expect(r.status).toBe(400)
  })

  it('좌우 방향키로 넘긴다 — 하루에 수백 건이면 클릭이 곧 비용이다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AdminWorksPage />, { route: '/admin/works' })

    await screen.findByText(/1 \/ \d+/, {}, { timeout: 4000 })
    await user.keyboard('{ArrowRight}')
    expect(await screen.findByText(/2 \/ \d+/)).toBeInTheDocument()

    await user.keyboard('{ArrowLeft}')
    expect(await screen.findByText(/1 \/ \d+/)).toBeInTheDocument()
  })

  it('이의신청에는 지난 반려 사유가 같이 나온다', async () => {
    renderWithProviders(<AdminWorksPage />, { route: '/admin/works?tab=appeal' })

    expect(await screen.findByText('이의신청', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(await screen.findByText(/반려 사유 · /)).toBeInTheDocument()
  })
})

describe('SC-31 유저 관리', () => {
  it('판정 근거가 문장이다 — 라벨만으로는 판단을 못 한다', () => {
    const flagged = adminUsers('', 'review').items
    expect(flagged.length).toBeGreaterThan(0)
    for (const u of flagged) {
      expect(u.note).toMatch(/작품 \d+개, 투표 [\d,]+회, 골드 스탠다드 통과율 \d+%/)
      // 숫자 나열로 끝내지 않는다. 무엇이 이상한지를 말한다
      expect(u.note).toMatch(/(파밍|검토가 필요|어뷰징으로 보기 어렵|특이사항)/)
    }
  })

  it('통과율이 낮아도 느리면 초보일 수 있다고 말한다', () => {
    const all = adminUsers('', 'all').items
    const slow = all.find((u) => u.goldPassRate! < 0.6 && u.secPerPair! > 3)
    expect(slow?.note).toMatch(/초보일 수 있습니다/)
  })

  it('집계를 고치는 버튼이 없다 — 있으면 「우리도 못 고칩니다」가 거짓말이 된다', async () => {
    renderWithProviders(<AdminUsersPage />, { route: '/admin/users?filter=review' })
    await screen.findByText('판정 근거', {}, { timeout: 4000 })

    for (const b of screen.getAllByRole('button')) {
      expect(b.textContent).not.toMatch(/(집계|레이팅|점수).*(수정|되돌|정정|초기화)/)
    }
    expect(screen.getByText(/이미 쌓인 집계는 고치지/)).toBeInTheDocument()
  })

  it('제재하면 상태가 바뀐다', async () => {
    const user = userEvent.setup()
    /* 걸러진 목록에서 제재하면 그 사람이 목록을 떠난다 — 검수 대기열과 같다.
       여기서 보려는 건 상태 전환이므로 전체 목록에서 한다 */
    renderWithProviders(<AdminUsersPage />, { route: '/admin/users?q=무작위' })

    await screen.findByText('판정 근거', {}, { timeout: 4000 })
    await user.click(screen.getByRole('button', { name: '보상 차감' }))

    await waitFor(() =>
      expect(screen.getByRole('button', { name: '보상 차감 해제' })).toBeInTheDocument(),
    )
  })

  it('검색이 닉네임과 아이디 둘 다 본다', () => {
    expect(adminUsers('빠른손', 'all').total).toBe(1)
    expect(adminUsers('farm01', 'all').total).toBe(1)
    expect(adminUsers('없는사람', 'all').total).toBe(0)
  })
})

describe('SC-32 스타일 관리', () => {
  it('삭제 버튼이 없다 — 쌓인 레이팅이 갈 곳이 없다', async () => {
    const { container } = renderWithProviders(<AdminStylesPage />, { route: '/admin/styles' })
    await screen.findByText('스타일 관리', {}, { timeout: 4000 })

    for (const b of within(container).getAllByRole('button')) {
      expect(b.textContent).not.toMatch(/삭제|제거|지우기/)
    }
  })

  it('비활성으로 바꿀 수 있다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AdminStylesPage />, { route: '/admin/styles' })

    await screen.findByText('스타일 관리', {}, { timeout: 4000 })
    const [first] = screen.getAllByRole('button', { name: '비활성' })
    await user.click(first!)

    await waitFor(() => expect(adminStyles().styles.some((s) => !s.isActive)).toBe(true))
  })

  it('추가하려면 경고를 먼저 읽는다 — 스타일이 늘면 표본이 희석된다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AdminStylesPage />, { route: '/admin/styles' })

    await screen.findByText('스타일 관리', {}, { timeout: 4000 })
    expect(screen.queryByLabelText('새 스타일 이름')).toBeNull()

    await user.click(screen.getByRole('button', { name: '새 스타일 추가' }))
    expect(screen.getByText(/각 스타일의 표본이 희석됩니다/)).toBeInTheDocument()
    expect(screen.getByText(/한 번 만들면 지울 수 없습니다/)).toBeInTheDocument()
  })

  it('이의신청에 두 스타일의 AI 점수가 같이 온다 — 근거 없이 인용하면 정확도 지표가 의미를 잃는다', () => {
    for (const a of adminStyles().appeals) {
      expect(a.confidence.from).toBeGreaterThan(0)
      expect(a.confidence.to).toBeGreaterThan(0)
      expect(a.fromStyleId).not.toBe(a.toStyleId)
    }
  })
})

/* MSA 6단계 정책 6·7. 조각이 응답하지 않으면 서버는 그 칸만 null 로, 빠진 조각 이름을 unavailable 로 보낸다.
   화면은 0 으로 그리지 않고 하이픈으로 그리며, 무엇이 빠졌는지 한 줄로 알린다 */
describe('부분 응답', () => {
  it('대시보드 — 빠진 칸은 0 이 아니라 하이픈이고, 무엇이 빠졌는지 알린다', async () => {
    const base = adminDashboard()
    server.use(
      http.get('*/api/admin/dashboard', () =>
        HttpResponse.json({
          ...base,
          queue: { ...base.queue, review: null, appeals: null },
          today: { ...base.today, uploads: null, sessions: null, generates: null },
          unavailable: ['ARTWORK', 'EVALUATION', 'STUDIO'],
        }),
      ),
    )
    renderWithProviders(<AdminDashboardPage />, { route: '/admin' })

    const notice = await screen.findByRole('status', {}, { timeout: 4000 })
    expect(notice.textContent).toMatch(/작품 · 평가·투표 · 이미지 생성/)
    expect(notice.textContent).toMatch(/0 이 아니라 확인하지 못한 값/)
    const review = screen.getByText('검수 대기').closest('a')!
    expect(review.textContent).toMatch(/^-/)
  })

  it('유저 목록 — 작품·투표 수를 못 받으면 하이픈으로 그린다', async () => {
    const base = adminUsers('', 'all')
    server.use(
      http.get('*/api/admin/users', () =>
        HttpResponse.json({
          ...base,
          items: base.items.map((u) => ({
            ...u,
            works: null,
            votes: null,
            unavailable: ['ARTWORK', 'EVALUATION'],
          })),
          unavailable: ['ARTWORK', 'EVALUATION'],
        }),
      ),
    )
    renderWithProviders(<AdminUsersPage />, { route: '/admin/users' })

    expect((await screen.findByRole('status', {}, { timeout: 4000 })).textContent).toMatch(
      /회원 지표 일부/,
    )
  })

  it('스타일 — 경기 수를 못 받은 줄은 하이픈이다', async () => {
    const base = adminStyles()
    server.use(
      http.get('*/api/admin/styles', () =>
        HttpResponse.json({
          ...base,
          styles: base.styles.map((st) => ({
            ...st,
            matches: null,
            avgRating: null,
            unavailable: ['EVALUATION'],
          })),
          unavailable: ['EVALUATION'],
        }),
      ),
    )
    renderWithProviders(<AdminStylesPage />, { route: '/admin/styles' })

    expect((await screen.findByRole('status', {}, { timeout: 4000 })).textContent).toMatch(
      /평가·투표/,
    )
  })
})

describe('자기 제재 금지', () => {
  it('자기 자신에게 제재를 걸면 이유를 말한다', async () => {
    const user = userEvent.setup()
    server.use(
      http.post('*/api/admin/users/:handle/sanction', () =>
        HttpResponse.json(
          {
            code: 'SELF_SANCTION_FORBIDDEN',
            message: '자기 자신에게는 제재를 적용할 수 없습니다.',
            fields: [],
          },
          { status: 403 },
        ),
      ),
    )
    renderWithProviders(<AdminUsersPage />, { route: '/admin/users?q=무작위' })

    await screen.findByText('판정 근거', {}, { timeout: 4000 })
    // 앞 테스트가 목의 상태를 바꿨을 수 있다(보상 차감 ↔ 해제). 어느 쪽이든 제재 요청이다. 위의 거르기 칩과 겹치지 않게
    // 「처리」 칸 안에서 누른다
    const panel = screen.getByRole('heading', { name: '처리' }).parentElement!
    await user.click(within(panel).getAllByRole('button')[0]!)

    expect(await screen.findByRole('alert')).toHaveTextContent(
      /자기 자신에게는 제재를 적용할 수 없습니다/,
    )
  })
})

describe('보상 청구 운영', () => {
  it('실패한 청구를 같은 번호로 다시 보낸다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<AdminRewardsPage />, { route: '/admin/rewards' })

    expect(await screen.findByText('투표 #9001', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.getByText(/RETRY_EXHAUSTED/)).toBeInTheDocument()

    const row = screen.getByText('투표 #9001').closest('tr')!
    await user.click(within(row).getByRole('button', { name: '다시 보내기' }))

    expect(await screen.findByRole('status')).toHaveTextContent(/청구 9001 을 다시 보냈습니다/)
  })

  it('보내는 중인 청구에는 다시 보내기가 없다 — 재전송 worker 가 알아서 보낸다', async () => {
    renderWithProviders(<AdminRewardsPage />, { route: '/admin/rewards?kind=GAME&status=PENDING' })

    expect(await screen.findByText('안목 게임 #7001', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '다시 보내기' })).toBeNull()
  })

  it('실패가 아닌 청구를 다시 보내려 하면 이유를 말한다', async () => {
    const user = userEvent.setup()
    server.use(
      http.post('*/api/admin/rewards/:kind/:claimId/retry', () =>
        HttpResponse.json(
          { code: 'CONFLICT', message: '실패한 청구만 다시 보낼 수 있습니다.', fields: [] },
          { status: 409 },
        ),
      ),
    )
    renderWithProviders(<AdminRewardsPage />, { route: '/admin/rewards' })

    const row = (await screen.findByText('투표 #9002', {}, { timeout: 4000 })).closest('tr')!
    await user.click(within(row).getByRole('button', { name: '다시 보내기' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(
      /실패한 청구만 다시 보낼 수 있습니다/,
    )
  })
})
