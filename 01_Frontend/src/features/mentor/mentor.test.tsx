import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest'

/* 예치는 체인을 탄다. 시험에서는 둘을 세워 둬야 흐름이 끝까지 간다.
 *
 *   주소        빌드 인자(VITE_CONTRACT_*)라 시험 환경에는 비어 있다.
 *               비면 훅이 「컨트랙트 주소가 설정되지 않았습니다」에서 멈춘다
 *   readAllowance  실제 RPC 로 나간다. 망을 타면 CI 에서 죽는다
 *
 * 서명 자체는 아래 installConnectedWallet 의 가짜 provider 가 받는다. */
vi.mock('@/shared/config/chain', async (orig) => ({
  ...(await orig<Record<string, unknown>>()),
  CREW_TOKEN_ADDRESS: '0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e',
  MENTORING_ESCROW_ADDRESS: '0x8e7f2fd0f78e125f8fc72C90D4291ea9E0DF143b',
}))
/* 체인을 읽는 둘은 시험에서 갈아 끼운다. 기본값은 「멘토가 설정을 올려 뒀고
   영수증도 곧 나온다」 — 아래 시험이 필요할 때 각자 덮어쓴다 */
const chainReads = {
  mentorConfig: { price: 30, dailyCap: 3, active: true } as {
    price: number
    dailyCap: number
    active: boolean
  } | null,
}
vi.mock('@/shared/lib/wallet', async (orig) => ({
  ...(await orig<Record<string, unknown>>()),
  // 승인이 없는 상태로 둔다 - 1차 서명까지 도는 것을 보려면 0 이어야 한다
  readAllowance: async () => 0,
  readMentorConfig: async () => chainReads.mentorConfig,
  // 실제 폴링은 RPC 로 나간다. 시험에서는 바로 실린 것으로 본다
  waitForReceipt: async () => {},
}))
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { setupServer } from 'msw/node'
import { http, HttpResponse } from 'msw'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import MentorFindPage from '@/pages/MentorFindPage'
import MentorProfilePage from '@/pages/MentorProfilePage'
import MentorAskPage from '@/pages/MentorAskPage'
import MentorInboxPage from '@/pages/MentorInboxPage'
import MentorThreadPage from '@/pages/MentorThreadPage'
import {
  MENTOR_BADGE_MIN,
  MENTOR_MIN_WORKS,
  seasonBadges,
  MY_HANDLE,
  STYLES,
  WORKS,
  isMentorHandle,
  mentorCredentials,
  mentorHandles,
  mentorInbox,
  mentorList,
  mentorProfile,
  mentoringThread,
  workDetail,
} from '@/mocks/fixtures'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'

/* SC-18 ~ SC-22 멘토링.
 *
 * 돈이 움직이는 유일한 화면이라 지켜야 할 것이 분명하다 —
 * 자격을 숫자로 증명할 것, 예치한 토큰의 행방이 항상 보일 것,
 * 연락이 밖으로 새지 않을 것, 거절이 벌이 되지 않을 것. §8.7
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => {
  server.resetHandlers()
  chainReads.mentorConfig = { price: 30, dailyCap: 3, active: true }
})
afterAll(() => server.close())

describe('SC-19 멘토 자격', () => {
  it('두 조건을 그대로 건다 (-167 확정)', () => {
    for (const h of mentorHandles()) {
      for (const c of mentorCredentials(h)) {
        // 해당 스타일에 작품 3장 이상
        expect(c.works).toBeGreaterThanOrEqual(MENTOR_MIN_WORKS)
        // 최근 12개 시즌 중 배지 3개 이상
        expect(c.badges).toBeGreaterThanOrEqual(MENTOR_BADGE_MIN)
      }
    }
  })

  it('배지 수가 그 스타일 작품들의 배지 합과 같다', () => {
    const h = mentorHandles()[0]!
    const c = mentorCredentials(h)[0]!

    const counted = WORKS.filter(
      (w) => workDetail(w.workId)!.creator.userId === h && w.styleId === c.styleId,
    )

    expect(counted).toHaveLength(c.works)
    expect(counted.reduce((sum, w) => sum + seasonBadges(w.workId), 0)).toBe(c.badges)
  })

  /* **배지는 스타일 안에서만 센다.** 3D 에서 2개, 사실적에서 1개면 합쳐서 3개지만
     어느 쪽도 멘토가 아니다 — 멘토는 「그 스타일을 잘한다」는 자격이라 섞으면 뜻이 깨진다.
     규칙 문구가 「배지 3개 이상」이라 합산으로 읽힐 여지가 있어 여기서 못 박는다. */
  it('다른 스타일의 배지를 합치지 않는다', () => {
    for (const h of mentorHandles()) {
      const granted = new Set(mentorCredentials(h).map((c) => c.styleId))
      const mine = WORKS.filter((w) => workDetail(w.workId)!.creator.userId === h)

      for (const s of STYLES) {
        const inStyle = mine.filter((w) => w.styleId === s.id)
        const badges = inStyle.reduce((sum, w) => sum + seasonBadges(w.workId), 0)
        // 그 스타일 배지만으로 기준을 못 넘으면 자격이 없어야 한다
        if (badges < MENTOR_BADGE_MIN) expect(granted.has(s.id)).toBe(false)
      }
    }
  })

  /* 배지는 **그 시즌 경기 20회 이상**인 작품에만 간다. 측정 중인 작품을 아무리
     모아도 자격이 생기면 안 된다 — 예전 규칙에서 이 조건이 자격 쪽에 있었는데,
     이제는 배지 쪽에 있다. 옮겨 갔을 뿐 사라지지 않았는지 본다 */
  it('측정 중인 작품에는 배지가 없다', () => {
    const measuring = WORKS.filter((w) => w.matchCount < RANKING_THRESHOLD)
    expect(measuring.length).toBeGreaterThan(0)
    for (const w of measuring) expect(seasonBadges(w.workId)).toBe(0)
  })

  it('멘토 여부가 사람 단위로 한결같다', () => {
    /* 예전에는 작품 번호로 `i % 5 === 0` 이라 **같은 사람이 작품마다 멘토였다
       아니었다 했다.** 갤러리에서 작품을 넘길 때마다 배지가 깜빡였다 */
    const seen = new Map<string, boolean>()
    for (const w of WORKS) {
      const d = workDetail(w.workId)!
      const before = seen.get(d.creator.userId)
      if (before !== undefined) expect(d.creator.isMentor).toBe(before)
      seen.set(d.creator.userId, d.creator.isMentor)
    }

    for (const [handle, flag] of seen) expect(flag).toBe(isMentorHandle(handle))
  })

  it('자격이 없으면 프로필이 없다', () => {
    const notMentor = ['creator14', 'creator13'].find((h) => !isMentorHandle(h))!
    expect(mentorProfile(notMentor)).toBeNull()
  })
})

describe('SC-18 목록', () => {
  it('나는 목록에 없다 — 자기한테 물어볼 수는 없다', () => {
    expect(mentorList(null, 'rating').items.map((m) => m.handle)).not.toContain(MY_HANDLE)
  })

  it('추천에는 이유가 붙어 있다', () => {
    const l = mentorList(null, 'rating')
    expect(l.recommended.length).toBeGreaterThan(0)
    for (const m of l.recommended) expect(m.pickedByMe).toBeGreaterThan(0)
    // 추천은 목록과 나눠서 내려준다. 섞으면 왜 위에 있는지가 안 보인다
    for (const m of l.recommended) expect(l.items.some((x) => x.userId === m.userId)).toBe(true)
  })

  it('응답률순은 응답률이 높은 멘토부터 준다', () => {
    const rates = mentorList(null, 'response').items.map((m) => m.responseRate)
    expect([...rates]).toEqual([...rates].sort((a, b) => b - a))

    const byRating = mentorList(null, 'rating').items.map((m) => m.handle)
    expect(byRating).not.toEqual(mentorList(null, 'response').items.map((m) => m.handle))
  })

  it('스타일로 거르면 그 스타일을 가르치는 사람만 남는다', () => {
    for (const s of STYLES) {
      for (const m of mentorList(s.id, 'rating').items) {
        expect(m.styleIds).toContain(s.id)
      }
    }
  })

  it('대표작은 가르치는 스타일에서만 고른다 — 카드의 그림은 광고가 아니라 근거다', () => {
    for (const m of mentorList(null, 'rating').items) {
      for (const w of m.works) {
        const styleId = WORKS.find((x) => x.workId === w.workId)!.styleId
        expect(m.styleIds).toContain(styleId)
      }
    }
  })

  it('화면이 추천과 전체를 따로 보여준다', async () => {
    renderWithProviders(<MentorFindPage />, { route: '/mentor' })

    // 「전체」는 스타일 필터 칩에도 있다. 구획 제목만 본다
    await screen.findByRole('heading', { level: 2, name: '추천' }, { timeout: 4000 })
    expect(screen.getByRole('heading', { level: 2, name: '전체' })).toBeInTheDocument()
    expect(screen.getAllByText(/최근 투표에서 \d+번 고른 창작자/).length).toBeGreaterThan(0)
  })
})

describe('SC-21 받은 요청함', () => {
  it('곧 사라지는 것이 위로 온다 — 72시간이 지나면 자동 반환이다', () => {
    const left = mentorInbox().items.map((i) => i.minutesLeft)
    expect([...left]).toEqual([...left].sort((a, b) => a - b))
  })

  it('거절한 것은 목록에서 빠진다', () => {
    expect(mentorInbox().items.every((i) => i.status !== 'DECLINED')).toBe(true)
  })

  it('거절이 벌이 아니라는 것을 버튼 옆에서 말한다', async () => {
    renderWithProviders(<MentorInboxPage />, { route: '/mentor/inbox' })

    expect(
      await screen.findByText(/거절해도 응답률은 깎이지 않습니다/, {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '거절' })).toBeInTheDocument()
  })

  it('한 시간 밑으로 떨어진 요청을 분 단위로 말한다', async () => {
    renderWithProviders(<MentorInboxPage />, { route: '/mentor/inbox' })
    expect(await screen.findByText(/\d+분 남음/, {}, { timeout: 4000 })).toBeInTheDocument()
  })
})

describe('SC-20 요청', () => {
  const open = () => renderWithProviders(<MentorAskPage />, { route: '/mentor/ask?to=creator2' })

  it('연락처가 들어 있으면 보낼 수 없다', async () => {
    const user = userEvent.setup()
    open()

    const box = await screen.findByLabelText('질문', {}, { timeout: 4000 })
    await user.type(box, '색이 탁합니다. 010-1234-5678 로 연락 주세요')

    expect(await screen.findByText(/연락처가 들어 있어 보낼 수 없습니다/)).toBeInTheDocument()
    // 무엇이 걸렸는지 같이 보여준다. 안 그러면 같은 것을 다시 붙여넣는다
    expect(screen.getByText('010-1234-5678')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '요청 보내기' })).toBeDisabled()
  })

  it('멀쩡한 질문은 막지 않는다', async () => {
    const user = userEvent.setup()
    open()

    const box = await screen.findByLabelText('질문', {}, { timeout: 4000 })
    await user.type(box, '수채 번짐이 지저분해집니다. 어느 단계에서 잡아야 하나요')

    expect(screen.queryByText(/연락처가 들어 있어/)).toBeNull()
    await waitFor(() => expect(screen.getByRole('button', { name: '요청 보내기' })).toBeEnabled())
  })

  /* 예치 규칙은 **보내기 직전 확인 창**에서 말한다. 폼에 세 줄짜리 상자로
     깔아두면 매번 자리만 먹고, 정작 누를 때는 스크롤 밖이다.
     물음표에도 같은 내용을 접어 뒀다 */
  it('보내기 전에 돈이 어디로 가는지 말한다', async () => {
    const user = userEvent.setup()
    open()

    const box = await screen.findByLabelText('질문', {}, { timeout: 4000 })
    await user.type(box, '번짐을 어느 단계에서 잡아야 하는지 알고 싶습니다')
    await user.click(await screen.findByRole('button', { name: '요청 보내기' }))

    const dialog = await screen.findByRole('dialog')
    expect(within(dialog).getByText(/멘토에게 바로 가지 않습니다/)).toBeInTheDocument()
    expect(within(dialog).getByText(/72시간이 지나면 그대로 돌아옵니다/)).toBeInTheDocument()
    // 얼마가 나가는지 안 보이는 확인 창은 확인이 아니다
    expect(within(dialog).getByText('190 T')).toBeInTheDocument()
  })

  /* **동의 전에는 못 보낸다.** 기본이 꺼짐이라 창을 열 때마다 다시 받는다 */
  it('동의를 해야 보내기가 열린다', async () => {
    const user = userEvent.setup()
    open()

    const box = await screen.findByLabelText('질문', {}, { timeout: 4000 })
    await user.type(box, '번짐을 어느 단계에서 잡아야 하는지 알고 싶습니다')
    await user.click(await screen.findByRole('button', { name: '요청 보내기' }))

    const dialog = await screen.findByRole('dialog')
    const send = within(dialog).getByRole('button', { name: '보내기' })
    expect(send).toBeDisabled()

    await user.click(within(dialog).getByRole('checkbox'))
    expect(send).toBeEnabled()
  })

  /* **요청에는 지갑 서명이 두 번 붙는다.**
   *
   * 예치는 서버가 대신 못 한다 — `MentoringEscrow.request()` 가 호출자의 토큰을
   * 끌어가므로 멘티가 직접 서명해야 한다. 그래서 이 시험은 지갑을 세워 둔다.
   * 없으면 「지갑을 찾을 수 없습니다」에서 멈춘다. */
  it('요청하면 토큰이 예치되고 대화로 넘어간다', async () => {
    installConnectedWallet()
    const user = userEvent.setup()
    const { router } = open()

    const box = await screen.findByLabelText('질문', {}, { timeout: 4000 })
    await user.type(box, '번짐을 어느 단계에서 잡아야 하는지 알고 싶습니다')

    const send = await screen.findByRole('button', { name: '요청 보내기' })
    await waitFor(() => expect(send).toBeEnabled(), { timeout: 4000 })
    await user.click(send)

    // 확인 창에서 동의하고 한 번 더 눌러야 나간다
    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('checkbox'))
    await user.click(within(dialog).getByRole('button', { name: '보내기' }))

    await waitFor(() => expect(router.state.location.pathname).toMatch(/^\/mentor\/thread\//), {
      timeout: 4000,
    })

    const id = router.state.location.pathname.split('/').pop()!
    const t = mentoringThread(id)!
    expect(t.status).toBe('PENDING')
    expect(t.myRole).toBe('asker')
    expect(t.minutesLeft).toBe(72 * 60)
  })

  /* 2026-09-23. 멘토가 `setConfig` 를 한 번도 안 올려 `configs.active` 가 false 면
     컨트랙트가 `MentorInactive` 로 되돌린다. 그걸 모르고 서명을 청해서, 사용자는
     팝업 두 번에 가스를 태우고 「트랜잭션 실패」만 봤다. 읽기는 공짜다 — 먼저 본다 */
  it('멘토가 예치 설정을 안 올렸으면 서명을 청하지 않고 이유를 말한다', async () => {
    chainReads.mentorConfig = { price: 0, dailyCap: 0, active: false }
    fundWallet()
    const provider = installConnectedWallet()
    const user = userEvent.setup()
    open()

    const box = await screen.findByLabelText('질문', {}, { timeout: 4000 })
    await user.type(box, '번짐을 어느 단계에서 잡아야 하는지 알고 싶습니다')

    const send = await screen.findByRole('button', { name: '요청 보내기' })
    await waitFor(() => expect(send).toBeEnabled(), { timeout: 4000 })
    await user.click(send)

    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('checkbox'))
    await user.click(within(dialog).getByRole('button', { name: '보내기' }))

    await screen.findByText(/예치 설정을 올리지 않았습니다/, {}, { timeout: 4000 })

    // **서명을 한 번도 안 청했다.** 이게 이 시험의 핵심이다
    const sent = provider.request.mock.calls.filter(
      ([a]: [{ method: string }]) => a.method === 'eth_sendTransaction',
    )
    expect(sent).toHaveLength(0)
  })

  /* 서버는 영수증을 못 찾으면 409 를 내고 「같은 해시로 다시 부르라」고 한다
     (`MentoringAskService.verifyEscrow`). 새 트랜잭션을 만들면 30 T 가 두 번
     예치되고 되돌릴 수 없다 */
  it('서버가 409 면 같은 해시로 다시 묻는다 — 두 번 예치하지 않는다', async () => {
    const seen: string[] = []
    fundWallet()
    server.use(
      http.post('*/api/mentorings', async ({ request: req }) => {
        const body = (await req.json()) as { txHash: string }
        seen.push(body.txHash)
        if (seen.length === 1) {
          return HttpResponse.json(
            { code: 'CONFLICT', message: '예치가 아직 확인되지 않았습니다.' },
            { status: 409 },
          )
        }
        return HttpResponse.json({ data: { threadId: 'T1' } })
      }),
    )

    const provider = installConnectedWallet()
    const user = userEvent.setup()
    const { router } = open()

    const box = await screen.findByLabelText('질문', {}, { timeout: 4000 })
    await user.type(box, '번짐을 어느 단계에서 잡아야 하는지 알고 싶습니다')

    const send = await screen.findByRole('button', { name: '요청 보내기' })
    await waitFor(() => expect(send).toBeEnabled(), { timeout: 4000 })
    await user.click(send)

    const dialog = await screen.findByRole('dialog')
    await user.click(within(dialog).getByRole('checkbox'))
    await user.click(within(dialog).getByRole('button', { name: '보내기' }))

    await waitFor(() => expect(router.state.location.pathname).toMatch(/^\/mentor\/thread\//), {
      timeout: 15_000,
    })

    // 두 번 물었고, **두 번 다 같은 해시**다
    expect(seen).toHaveLength(2)
    expect(seen[0]).toBe(seen[1])

    // 예치 트랜잭션은 한 번만 나갔다 (승인 1 + 예치 1)
    const sent = provider.request.mock.calls.filter(
      ([a]: [{ method: string }]) => a.method === 'eth_sendTransaction',
    )
    expect(sent).toHaveLength(2)
  }, 20_000)
})

/** 설치 + 승인된 계정 + 싸피 체인. 서명은 가짜 해시를 돌려준다.
 *
 *  `eth_sendTransaction` 을 막지 않으면 훅이 지갑 응답을 영영 기다린다 —
 *  시험이 5초에서 죽는 것이 그 증상이다. */
/** 잔액을 넉넉히 고정한다.
 *
 *  목의 `mockBalance` 는 모듈 상태라 앞 시험이 예치하면 그만큼 깎인 채 남는다.
 *  그러면 뒤 시험은 「토큰이 모자랍니다」로 버튼이 잠겨서, 정작 보려던 것을
 *  보기도 전에 죽는다. 이 시험들이 볼 것은 잔액이 아니다 */
function fundWallet(amount = 1000) {
  server.use(
    http.get('*/api/tokens/balance', () =>
      HttpResponse.json({
        data: {
          balance: amount,
          held: 0,
          available: amount,
          provider: 'chain',
          asOf: new Date().toISOString(),
        },
      }),
    ),
  )
}

function installConnectedWallet() {
  const request = vi.fn().mockImplementation(({ method }: { method: string }) => {
    if (method === 'eth_accounts' || method === 'eth_requestAccounts') {
      return Promise.resolve(['0xabc0000000000000000000000000000000000001'])
    }
    if (method === 'eth_chainId') return Promise.resolve('0x79f5')
    if (method === 'eth_sendTransaction') return Promise.resolve('0x' + '11'.repeat(32))
    return Promise.resolve(null)
  })
  const provider = { request, on: vi.fn(), removeListener: vi.fn() }
  ;(window as unknown as { ethereum: unknown }).ethereum = provider
  return provider
}

describe('SC-22 대화', () => {
  const openThread = (id: string) =>
    renderWithProviders(<MentorThreadPage />, {
      route: `/mentor/thread/${id}`,
      path: '/mentor/thread/:id',
    })

  it('답변에 파생 이미지가 붙는다 — 말보다 고친 그림이 빠르다', async () => {
    const { container } = openThread('T1')
    await screen.findByText('답변', {}, { timeout: 4000 })

    const t = mentoringThread('T1')!
    expect(t.answer!.images.length).toBeGreaterThan(0)
    await waitFor(() =>
      expect(container.querySelectorAll('img').length).toBeGreaterThanOrEqual(
        t.answer!.images.length,
      ),
    )
    expect(screen.getByText('주제만 +1스톱, 배경 그대로')).toBeInTheDocument()
  })

  it('공개 아카이브는 무엇이 공개되는지와 분배 비율을 같이 말한다', async () => {
    openThread('T1')
    const toggle = await screen.findByRole('switch', {}, { timeout: 4000 })

    expect(toggle).toHaveAttribute('aria-checked', 'false')
    expect(screen.getByText(/수익은 멘토 \d+% · 나 \d+% 로 나눕니다/)).toBeInTheDocument()
    expect(screen.getByText(/질문과 답변 전문이 그대로 공개됩니다/)).toBeInTheDocument()
  })

  it('요청자가 켜면 공개로 바뀐다', async () => {
    const user = userEvent.setup()
    openThread('T1')

    const toggle = await screen.findByRole('switch', {}, { timeout: 4000 })
    await user.click(toggle)

    await waitFor(() => expect(mentoringThread('T1')!.archived).toBe(true))
  })

  it('거절된 대화는 토큰이 돌아갔다고 말한다', async () => {
    openThread('T3')
    expect(
      await screen.findByText(/답변 없이 끝났습니다/, {}, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  it('멘토 화면에는 평가 버튼이 없다 — 평가는 돈을 낸 쪽이 한다', async () => {
    openThread('R1')
    await screen.findByText('질문', {}, { timeout: 4000 })

    expect(mentoringThread('R1')!.myRole).toBe('mentor')
    expect(screen.queryByRole('switch')).toBeNull()
    expect(screen.queryByText('도움이 됐습니까')).toBeNull()
  })

  it('멘토가 답을 쓸 때도 연락처를 막는다', async () => {
    const user = userEvent.setup()
    openThread('R1')

    const box = await screen.findByLabelText('답변', {}, { timeout: 4000 })
    await user.type(box, '자세한 건 디스코드로 알려드리겠습니다. 이쪽이 편합니다')

    expect(await screen.findByText(/연락처가 들어 있어 보낼 수 없습니다/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /답변 올리고/ })).toBeDisabled()
  })
})

describe('SC-19 화면', () => {
  it('자격을 숫자로 보여준다 — 「고수입니다」는 아무 말도 아니다', async () => {
    const { container } = renderWithProviders(<MentorProfilePage />, {
      route: '/mentor/creator2',
      path: '/mentor/:userId',
    })

    await screen.findByText('멘토 자격', {}, { timeout: 4000 })
    expect(screen.getByText(new RegExp(`배지 ${MENTOR_BADGE_MIN}개 이상`))).toBeInTheDocument()

    // 스타일마다 한 줄씩 나온다. 같은 문구가 겹칠 수 있어 수로 센다
    const creds = mentorCredentials('creator2')
    for (const c of creds) {
      expect(screen.getAllByText(`${c.works}작 · 배지 ${c.badges}개`).length).toBeGreaterThan(0)
    }

    // 과거 답변이 가장 설득력 있는 칸이다. 레이팅은 그림 실력이지 가르치는 실력이 아니다
    const answers = within(container).getByText('과거 답변')
    expect(answers).toBeInTheDocument()
  })

  /* 2026-09-23 피드백. 예치 규칙과 못 누르는 이유를 회색 두 줄로 깔아 뒀더니
     「유저 입장에서 이렇게까지 보일 필요는 없다」고 했다. 지우지 않고 접었다 —
     지우면 「요청 불가」만 보고 왜인지 모른다 */
  it('예치 안내는 물음표 안에 접혀 있다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<MentorProfilePage />, {
      route: '/mentor/creator2',
      path: '/mentor/:userId',
    })
    await screen.findByText('멘토 자격', {}, { timeout: 4000 })

    // 평소에는 지면에 없다
    expect(screen.queryByText(/요청 시 예치됩니다/)).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '멘토링 요청 안내' }))
    expect(await screen.findByText(/요청 시 예치됩니다/)).toBeInTheDocument()
  })
})
