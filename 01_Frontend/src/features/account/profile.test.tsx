import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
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
  it('목 가입 보상도 실제 체인 지급과 같은 40 T다', () => {
    const signup = ledger.find((row) => row.reason === 'SIGNUP')

    expect(signup).toMatchObject({ amount: 40, balanceAfter: 40 })
    expect(signup?.txHash).toMatch(/^0x[0-9a-f]{64}$/)
  })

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
  const open = (userId: string) =>
    renderWithProviders(<PublicProfilePage />, {
      route: `/u/${userId}`,
      path: '/u/:userId',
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

  /* 2026-09-23. 「받은 것 / 쓴 것」을 뺐다. 잔액(체인 실측)과 **다른 것을 세고
     있어서** 나란히 놓으면 서로 안 맞았다 — 받은 것은 청구가 발급되기만 하면
     더해진다(지급 실패해도). 「+170 · −0 인데 잔액 131」이 실제로 있었다 */
  it('합계는 잔액 하나만 적는다 — 기준이 다른 수를 나란히 놓지 않는다', async () => {
    open()
    await screen.findByText('잔액', {}, { timeout: 4000 })
    expect(screen.queryByText(/받은 것 \+/)).not.toBeInTheDocument()
    expect(screen.queryByText(/쓴 것 −/)).not.toBeInTheDocument()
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

/* MSA 6단계 정책 6·8. 토큰 내역은 여러 서비스 조각을 합친다. 한 조각이 응답하지 않으면 서버가 그 사유를
   unavailable 로 알린다. 최근 1000건을 넘는 쪽은 서버가 400 으로 거절한다 */
describe('토큰 내역 — 부분 응답과 1000건 한도', () => {
  const walletBody = (over: Record<string, unknown>) => ({
    balance: 131,
    earned: 0,
    spent: 0,
    walletAddress: null,
    items: [],
    total: 0,
    page: 1,
    size: WALLET_SIZE,
    unavailable: [],
    ...over,
  })

  it('빠진 조각을 한 일의 이름으로 알린다', async () => {
    server.use(
      http.get('*/api/users/me/wallet', () =>
        HttpResponse.json(walletBody({ unavailable: ['STUDIO_GENERATE', 'CHAIN_HASH'] })),
      ),
    )
    renderWithProviders(<WalletPage />, { route: '/me/wallet' })

    const notice = await screen.findByRole('status', {}, { timeout: 4000 })
    expect(notice.textContent).toMatch(/작품 생성 · 체인 기록 해시/)
    expect(notice.textContent).not.toMatch(/STUDIO_GENERATE/)
  })

  it('1000건 넘는 쪽은 고장이 아니라 한도라고 말하고 첫 쪽으로 돌려보낸다', async () => {
    const user = userEvent.setup()
    server.use(
      http.get('*/api/users/me/wallet', () =>
        HttpResponse.json(
          { code: 'INVALID_REQUEST', message: '최근 1000건까지만 볼 수 있습니다.', fields: [] },
          { status: 400 },
        ),
      ),
    )
    const { router } = renderWithProviders(<WalletPage />, { route: '/me/wallet?page=101' })

    expect(await screen.findByRole('alert', {}, { timeout: 4000 })).toHaveTextContent(
      /최근 1,000건까지만/,
    )
    await user.click(screen.getByRole('button', { name: '첫 쪽으로' }))
    expect(router.state.location.search).not.toContain('page')
  })

  it('쪽 번호는 1000건까지만 보인다', async () => {
    server.use(
      http.get('*/api/users/me/wallet', () =>
        HttpResponse.json(
          walletBody({
            total: 2500,
            items: [
              {
                id: 'x',
                reason: 'VOTE_SESSION',
                amount: 2,
                balanceAfter: 2,
                at: '2026-09-24T00:00:00Z',
                txHash: null,
              },
            ],
          }),
        ),
      ),
    )
    renderWithProviders(<WalletPage />, { route: '/me/wallet' })

    expect(
      await screen.findByText(/최근 1,000건까지 볼 수 있습니다/, {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '101쪽' })).toBeNull()
  })
})

describe('SC-27 내 정보', () => {
  const open = () => renderWithProviders(<SettingsPage />, { route: '/me/settings' })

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

  /* 프로필 사진.
     **작품 규격을 대면 안 된다.** 스튜디오 업로드는 짧은 변 1024px · 10MB 인데
     얼굴 사진에 그대로 대면 휴대폰으로 찍은 것이 거의 다 거부된다 */

  it('사진이 없으면 「등록」만 있다 — 지울 게 없는데 지우기를 두지 않는다', async () => {
    open()
    await screen.findByText('사진', {}, { timeout: 4000 })
    expect(screen.getByRole('button', { name: '등록' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '지우기' })).toBeNull()
  })

  it('사진이 있으면 바꾸기와 지우기가 나온다', async () => {
    settings.profileImage = 'data:image/png;base64,iVBORw0KGgo='
    try {
      open()
      await screen.findByText('사진', {}, { timeout: 4000 })
      expect(screen.getByRole('button', { name: '바꾸기' })).toBeInTheDocument()
      expect(screen.getByRole('button', { name: '지우기' })).toBeInTheDocument()
    } finally {
      settings.profileImage = null
    }
  })

  it('2MB 를 넘으면 올리지 않는다 — 작품 규격 10MB 를 그대로 쓰지 않는다', async () => {
    open()
    await screen.findByText('사진', {}, { timeout: 4000 })

    const input = screen.getByLabelText('프로필 사진 고르기')
    const big = new File([new Uint8Array(3 * 1024 * 1024)], 'big.png', { type: 'image/png' })
    fireEvent.change(input, { target: { files: [big] } })

    expect(await screen.findByRole('alert')).toHaveTextContent('3.0MB 입니다. 2MB 까지 됩니다')
    expect(settings.profileImage).toBeNull()
  })

  it('PNG · JPG · WEBP 가 아니면 올리지 않는다', async () => {
    open()
    await screen.findByText('사진', {}, { timeout: 4000 })

    const input = screen.getByLabelText('프로필 사진 고르기')
    fireEvent.change(input, {
      target: { files: [new File(['x'], 'a.gif', { type: 'image/gif' })] },
    })

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'PNG · JPG · WEBP 만 올릴 수 있습니다',
    )
    expect(settings.profileImage).toBeNull()
  })

  it('지우면 설정에서 사진이 빠진다', async () => {
    const user = userEvent.setup()
    settings.profileImage = 'data:image/png;base64,iVBORw0KGgo='
    try {
      open()
      const del = await screen.findByRole('button', { name: '지우기' }, { timeout: 4000 })
      await user.click(del)
      await waitFor(() => expect(settings.profileImage).toBeNull())
    } finally {
      settings.profileImage = null
    }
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
