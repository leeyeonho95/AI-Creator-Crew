import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import MyProfilePage from '@/pages/MyProfilePage'
import PublicProfilePage from '@/pages/PublicProfilePage'
import WalletPage from '@/pages/WalletPage'
import SettingsPage from '@/pages/SettingsPage'
import { ledger, publicProfile, settings, standingsOf } from '@/mocks/fixtures'
import { WALLET_SIZE } from '@/features/account/api/queries'

/* 계정 · 프로필 · 토큰.
 *
 * 지키려는 것 —
 * 변화량이 등수보다 앞, 공개 프로필은 숫자가 아니라 문장, 남의 프로필에는
 * 변화량을 안 보여준다, 랭킹 노출을 꺼도 레이팅은 쌓인다고 적는다,
 * 계정 삭제해도 기록이 남는다고 적는다.
 *
 * 전부 문구와 배치라 테스트가 없으면 조용히 무너진다.
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

describe('SC-24 내 프로필', () => {
  it('변화량을 등수보다 앞에 둔다', async () => {
    renderWithProviders(<MyProfilePage />, { route: '/me' })
    const list = await screen.findByRole('list', { name: '스타일별 성적' }, { timeout: 4000 })

    const row = within(list).getAllByRole('listitem')[0]!
    const line = row.textContent ?? ''
    expect(line).toMatch(/\d+위/)
    // 목에 변화량이 있는 스타일이 하나라도 있어야 검사가 의미를 갖는다
    if (/[+-]\d/.test(line)) {
      expect(line.search(/[+-]\d/)).toBeLessThan(line.indexOf('위'))
    }
  })

  it('공개 프로필 주소를 복사할 수 있게 준다', async () => {
    renderWithProviders(<MyProfilePage />, { route: '/me' })
    expect(
      await screen.findByRole('button', { name: '링크 복사' }, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByText(/\/u\/creator5$/)).toBeInTheDocument()
  })

  it('잔액과 활동을 보여준다', async () => {
    renderWithProviders(<MyProfilePage />, { route: '/me' })
    // 숫자를 박아두면 원장이 바뀔 때 조용히 갈린다. 원장에서 가져온다
    const balance = ledger[0]!.balanceAfter.toLocaleString()
    expect(await screen.findByText(`${balance} T`, {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.getByText('비교한 쌍')).toBeInTheDocument()
  })

  it('잔액을 한 군데서만 센다 — 네브바와 토큰 내역이 같은 숫자여야 한다', async () => {
    renderWithProviders(<MyProfilePage />, { route: '/me' })
    await screen.findByText('비교한 쌍', {}, { timeout: 4000 })

    const shown = screen.getAllByText(/^[\d,]+ T$/).map((e) => e.textContent)
    expect(new Set(shown).size).toBe(1)
  })
})

describe('SC-25 공개 프로필', () => {
  const open = (handle: string) =>
    renderWithProviders(<PublicProfilePage />, {
      route: `/u/${handle}`,
      path: '/u/:handle',
    })

  it('숫자가 아니라 문장으로 말한다', async () => {
    open('creator1')
    const line = await screen.findByText(/블라인드 평가 기준/, {}, { timeout: 4000 })
    expect(line).toBeInTheDocument()
    // 「레이팅 1840」 같은 맨 숫자만 있으면 처음 보는 사람에게 의미가 없다
    expect(line.textContent).toMatch(/경기 블라인드 평가 기준 .+ 스타일/)
  })

  it('모수가 작으면 상위 N% 를 쓰지 않는다 — 4명 중 3등은 상위 75%가 아니다', () => {
    for (const h of ['creator1', 'creator5', 'creator9', 'creator14']) {
      const p = publicProfile(h)!
      const m = /상위 (\d+)%/.exec(p.headline)
      if (!m) continue
      const best = standingsOf(h)[0]!
      expect(best.total).toBeGreaterThanOrEqual(10)
      expect(Number(m[1])).toBeLessThanOrEqual(30)
    }
  })

  it('남의 프로필에는 변화량을 안 보여준다', async () => {
    open('creator1')
    const standing = await screen.findByRole('list', { name: '스타일별 성적' }, { timeout: 4000 })
    // 내 프로필에는 +8 같은 값이 붙는다. 남의 것에는 없어야 한다
    expect(standing.textContent).toMatch(/위 \//)
    expect(standing.textContent).not.toMatch(/[+-]\d+\s/)
  })

  it('이 숫자가 조작이 아님을 확인할 길을 준다', async () => {
    open('creator1')
    expect(
      await screen.findByRole('link', { name: '직접 검증하기' }, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  it('없는 사용자면 그렇게 말한다', async () => {
    open('nobody')
    expect(await screen.findByText('없는 사용자입니다', {}, { timeout: 4000 })).toBeInTheDocument()
  })
})

describe('SC-26 토큰 내역', () => {
  const open = (route = '/me/wallet') => renderWithProviders(<WalletPage />, { route })

  it('잔액과 받은 것·쓴 것을 같이 보여준다', async () => {
    open()
    await screen.findByText('잔액', {}, { timeout: 4000 })
    expect(screen.getByText(/받은 것 \+/)).toBeInTheDocument()
    expect(screen.getByText(/쓴 것 −/)).toBeInTheDocument()
  })

  it('사유를 코드가 아니라 한 일로 적는다', async () => {
    open()
    const list = await screen.findByRole('list', {}, { timeout: 4000 })
    expect(list.textContent).not.toMatch(/VOTE_SESSION|STUDIO_GENERATE/)
    expect(within(list).getAllByText('투표 완주').length).toBeGreaterThan(0)
  })

  it('한 쪽에 정해진 개수만 나오고 번호로 넘긴다', async () => {
    const user = userEvent.setup()
    const { router } = open()
    const list = await screen.findByRole('list', {}, { timeout: 4000 })
    expect(within(list).getAllByRole('listitem')).toHaveLength(WALLET_SIZE)

    await user.click(screen.getByRole('button', { name: '2쪽' }))
    expect(router.state.location.search).toContain('page=2')
  })

  it('사유로 거를 수 있고 쪽은 1로 돌아온다', async () => {
    const user = userEvent.setup()
    const { router } = open('/me/wallet?page=3')
    await screen.findByRole('list', {}, { timeout: 4000 })

    await user.click(screen.getByRole('button', { name: '투표 완주' }))
    expect(router.state.location.search).toContain('reason=VOTE_SESSION')
    expect(router.state.location.search).not.toContain('page')
  })

  it('체인 기록이 있는 것만 링크를 건다 — 지갑 연결 전 적립은 해시가 없다', async () => {
    expect(ledger.some((r) => r.txHash === null)).toBe(true)
    expect(ledger.some((r) => r.txHash !== null)).toBe(true)

    open()
    const list = await screen.findByRole('list', {}, { timeout: 4000 })
    const rows = within(list).getAllByRole('listitem')
    for (const row of rows) {
      const link = within(row).queryByRole('button', { name: /체인 기록/ })
      const plain = within(row).queryByText(/· 적립/)
      // 둘 중 하나는 있고 둘 다는 아니다
      expect(Boolean(link) !== Boolean(plain)).toBe(true)
    }
  })
})

describe('SC-27 내 정보', () => {
  const open = () => renderWithProviders(<SettingsPage />, { route: '/me/settings' })

  it('랭킹 노출을 꺼도 레이팅은 쌓인다고 적는다', async () => {
    open()
    expect(
      await screen.findByText(/꺼도 레이팅은 그대로 쌓입니다/, {}, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  it('계정을 삭제해도 기록이 남는다고 버튼 옆에 적는다 — 나중에 분쟁이 된다', async () => {
    open()
    const note = await screen.findByText(/작품과 경기 기록은 남습니다/, {}, { timeout: 4000 })
    const box = note.closest('div')!
    expect(within(box).getByRole('button', { name: '계정 삭제' })).toBeInTheDocument()
  })

  it('아이디는 바꿀 수 없다 — 공개 프로필 주소라 링크가 깨진다', async () => {
    open()
    await screen.findByText('아이디', {}, { timeout: 4000 })
    expect(screen.getByText(/공개 프로필 주소로 쓰여 바꿀 수 없습니다/)).toBeInTheDocument()
    expect(screen.queryByLabelText('아이디')).toBeNull()
  })

  it('스위치를 누르면 바로 저장된다 — 저장 버튼이 없다', async () => {
    const user = userEvent.setup()
    open()
    const sw = await screen.findByRole('switch', { name: '랭킹 노출' }, { timeout: 4000 })
    expect(sw).toHaveAttribute('aria-checked', 'true')

    await user.click(sw)
    await waitFor(() => expect(sw).toHaveAttribute('aria-checked', 'false'))
    expect(settings.rankVisible).toBe(false)

    // 다음 테스트를 위해 되돌린다
    await user.click(sw)
    await waitFor(() => expect(settings.rankVisible).toBe(true))
  })

  it('멘토 자격이 없으면 멘토 칸이 아예 없다 — 신청하는 게 아니다', async () => {
    const keep = settings.mentor
    settings.mentor = null as unknown as typeof keep
    try {
      open()
      await screen.findByText('알림', {}, { timeout: 4000 })
      expect(screen.queryByText('멘토 활동')).toBeNull()
    } finally {
      settings.mentor = keep
    }
  })
})
