import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import PlayStartPage from '@/pages/PlayStartPage'
import PlayRunPage from '@/pages/PlayRunPage'
import PlayDonePage from '@/pages/PlayDonePage'
import { usePlayStore } from '@/features/vote/model/playStore'
import { finishPlay, settlePicks } from '@/features/vote/api/queries'
import { WORKS } from '@/mocks/fixtures'

/* 투표 통합 테스트.
 *
 * 가장 중요한 것은 블라인드다. 화면에도 응답에도 창작자가 없어야 한다.
 * 새어나가면 레이팅이 인기 순위가 된다.
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

beforeEach(() => {
  usePlayStore.getState().reset()
})

/** 세션을 만들고 진행 화면을 띄운다 */
async function startSession(target: number | null = 10) {
  const res = await fetch('/api/play/start', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ styleId: '1', mode: 'recommended', targetPairs: target }),
  })
  usePlayStore.getState().start(await res.json())
}

describe('SC-06 투표 시작', () => {
  it('스타일을 고르기 전에는 시작할 수 없다', async () => {
    renderWithProviders(<PlayStartPage />)
    expect(await screen.findByRole('button', { name: '시작하기' })).toBeDisabled()
  })

  it('참가작을 미리 보여주지 않는다 — 다시 돌려 조합을 만들 수 있다', async () => {
    const { container } = renderWithProviders(<PlayStartPage />)
    await screen.findByRole('button', { name: /사실적/ })
    expect(container.querySelectorAll('img')).toHaveLength(0)
  })

  it('스타일을 고르면 시작할 수 있다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PlayStartPage />)

    await user.click(await screen.findByRole('button', { name: /사실적/ }))
    await waitFor(() => expect(screen.getByRole('button', { name: '시작하기' })).toBeEnabled())
  })

  it('남은 한도를 토큰으로 센다 — 투표와 게임이 합산되므로 쌍으로 말하면 어긋난다', async () => {
    renderWithProviders(<PlayStartPage />)
    const line = await screen.findByText(/오늘 30쌍 비교/)
    expect(line).toHaveTextContent('한도까지 40 T')
    expect(line.textContent).not.toMatch(/한도까지 \d+쌍/)
  })
})

describe('SC-07 투표 진행 — 블라인드', () => {
  it('화면에 창작자·레이팅·티어가 하나도 없다', async () => {
    await startSession()
    const { container } = renderWithProviders(<PlayRunPage />)

    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })
    const text = container.textContent ?? ''

    for (const nick of ['도시산책', '밤의결', '오후네시', '무명', '레인']) {
      expect(text).not.toContain(nick)
    }
    expect(text).not.toMatch(/브론즈|실버|골드|플래티넘|다이아|레이팅|해시태그|프롬프트/)
  })

  it('받을 토큰과 지금까지 고른 것을 보여주지 않는다', async () => {
    await startSession()
    const { container } = renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    const text = container.textContent ?? ''
    expect(text).not.toMatch(/ T\b|토큰|고른 것|남은 시간/)
  })

  it('응답 자체에 창작자가 없다 — 개발자 도구로도 안 보인다', async () => {
    await startSession()
    const sid = usePlayStore.getState().session!.sessionId
    const raw = await (await fetch(`/api/play/${sid}/next?count=1`)).text()

    for (const forbidden of ['creator', 'nickname', 'rating', 'tier', 'hashtag', 'prompt']) {
      expect(raw).not.toContain(forbidden)
    }
  })
})

describe('SC-07 투표 진행 — 동작', () => {
  it('진행 표시가 나온다', async () => {
    await startSession(10)
    renderWithProviders(<PlayRunPage />)
    expect(await screen.findByText(/1번째 · 10쌍 중/, {}, { timeout: 4000 })).toBeInTheDocument()
  })

  it('고르면 즉시 다음 쌍으로 넘어간다', async () => {
    const user = userEvent.setup()
    await startSession(10)
    renderWithProviders(<PlayRunPage />)

    const first = await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })
    await user.click(first[0]!)

    expect(await screen.findByText(/2번째/)).toBeInTheDocument()
  })

  it('좌우 방향키로 고를 수 있다', async () => {
    const user = userEvent.setup()
    await startSession(10)
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    await user.keyboard('{ArrowLeft}')
    expect(await screen.findByText(/2번째/)).toBeInTheDocument()

    await user.keyboard('{ArrowRight}')
    expect(await screen.findByText(/3번째/)).toBeInTheDocument()
  })

  it('되돌리기가 없다', async () => {
    await startSession(10)
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    expect(screen.queryByRole('button', { name: /이전|되돌리|취소/ })).not.toBeInTheDocument()
  })

  it('큐를 미리 채워둔다 — 고를 때 왕복을 기다리지 않는다', async () => {
    await startSession(10)
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    await waitFor(() => expect(usePlayStore.getState().queue.length).toBeGreaterThan(1))
  })

  it('같은 작품끼리 붙지 않는다', async () => {
    await startSession(10)
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    for (const p of usePlayStore.getState().queue) {
      expect(p.a.workId).not.toBe(p.b.workId)
    }
  })

  it('고른 스타일의 작품만 나온다', async () => {
    await startSession(10)
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    const inStyle1 = new Set(WORKS.filter((w) => w.styleId === '1').map((w) => w.workId))
    for (const p of usePlayStore.getState().queue) {
      expect(inStyle1.has(p.a.workId)).toBe(true)
      expect(inStyle1.has(p.b.workId)).toBe(true)
    }
  })

  it('그만하기를 누르면 확인을 거친다', async () => {
    const user = userEvent.setup()
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false)

    await startSession(10)
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    await user.click(screen.getByRole('button', { name: '그만하기' }))
    expect(confirm).toHaveBeenCalled()
    confirm.mockRestore()
  })

  it('세션 없이 들어오면 시작 화면으로 보낸다', async () => {
    usePlayStore.getState().reset()
    const { router } = renderWithProviders(<PlayRunPage />)
    await waitFor(() => expect(router.state.location.pathname).toBe('/play'))
  })
})

/* 브라우저로 끝까지 돌려보다 잡은 것들. 회귀 방지용으로 고정한다. */
describe('SC-07 — 실제로 돌려보고 잡은 버그', () => {
  it('빠르게 연타해도 큐가 바닥나지 않는다', async () => {
    await startSession(20)
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    // **선반입이 끝나기 전에 누르기 시작하면 기계 속도 경주가 된다.**
    // 큐가 5장일 때 6번을 누르면 보충이 제때 도착해야만 통과하는데,
    // 그건 CI 부하에 따라 갈린다. 확인하려던 것은 「충분히 채워진 큐가
    // 연타로 바닥나는가」이므로 채워진 뒤에 시작한다.
    await waitFor(() => expect(usePlayStore.getState().queue.length).toBeGreaterThan(6))

    // 30ms 간격 연타에 큐가 0 이 되어 선택이 통째로 사라지던 조건이다
    const seen: number[] = []
    for (let i = 0; i < 6; i++) {
      seen.push(usePlayStore.getState().queue.length)
      await act(async () => {
        fireEvent.keyDown(window, { key: 'ArrowLeft' })
        await new Promise((r) => setTimeout(r, 30))
      })
    }

    expect(Math.min(...seen)).toBeGreaterThan(0)
    expect(usePlayStore.getState().donePairs).toBe(6)
  })

  it('세션을 끝내기 전에 남은 선택을 전부 보낸다', async () => {
    // 화면은 응답을 안 기다리고 넘어가므로, finish 가 먼저 가면
    // 마지막 한 표가 정산에서 빠진다. 실제로 10쌍이 9쌍으로 정산됐다
    await startSession(3)
    const sid = usePlayStore.getState().session!.sessionId
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    for (let i = 0; i < 3; i++) {
      await act(async () => {
        fireEvent.keyDown(window, { key: 'ArrowLeft' })
        await new Promise((r) => setTimeout(r, 10))
      })
    }

    await settlePicks()
    const res = await finishPlay(sid)
    expect(res.pairsDone).toBe(3)
    expect(res.picked).toHaveLength(3)
    expect(res.tokensEarned).toBe(6) // 쌍당 2 T
  })
})

describe('SC-06 — 왜 못 누르는지 알려준다', () => {
  it('스타일을 안 고르면 안내가 뜬다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PlayStartPage />)

    expect(await screen.findByText('스타일을 하나 골라주세요')).toBeInTheDocument()
    await user.click(await screen.findByRole('button', { name: /사실적/ }))
    await waitFor(() =>
      expect(screen.queryByText('스타일을 하나 골라주세요')).not.toBeInTheDocument(),
    )
  })
})

describe('SC-08 결과 화면', () => {
  it('작품 상세에 갔다 돌아와도 결과가 남아 있다', async () => {
    await startSession(2)
    const sid = usePlayStore.getState().session!.sessionId
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    for (let i = 0; i < 2; i++) {
      await act(async () => {
        fireEvent.keyDown(window, { key: 'ArrowLeft' })
        await new Promise((r) => setTimeout(r, 10))
      })
    }
    await settlePicks()
    usePlayStore.getState().finish(await finishPlay(sid))

    // 세션은 지워졌지만 결과는 남는다.
    // 이게 없으면 결과 화면이 「세션 없음」으로 보고 시작 화면으로 튕긴다
    expect(usePlayStore.getState().session).toBeNull()
    expect(usePlayStore.getState().result).not.toBeNull()

    const { router } = renderWithProviders(<PlayDonePage />, { route: '/play/done' })
    expect(await screen.findByText('내가 고른 것들', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/play/done')
  })

  it('같은 작품을 여러 번 골라도 격자에 한 번만 걸린다', async () => {
    await startSession(4)
    const sid = usePlayStore.getState().session!.sessionId
    renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    for (let i = 0; i < 4; i++) {
      await act(async () => {
        fireEvent.keyDown(window, { key: 'ArrowLeft' })
        await new Promise((r) => setTimeout(r, 10))
      })
    }
    await settlePicks()
    const res = await finishPlay(sid)
    usePlayStore.getState().finish(res)

    renderWithProviders(<PlayDonePage />, { route: '/play/done' })
    await screen.findByText('내가 고른 것들', {}, { timeout: 4000 })

    const unique = new Set(res.picked.map((w) => w.workId)).size
    expect(screen.getAllByRole('figure')).toHaveLength(unique)
  })

  it('결과도 세션도 없으면 시작 화면으로 보낸다', async () => {
    usePlayStore.getState().reset()
    const { router } = renderWithProviders(<PlayDonePage />, { route: '/play/done' })
    await waitFor(() => expect(router.state.location.pathname).toBe('/play'))
  })
})

describe('SC-07 자리 고정', () => {
  it('쌍이 바뀌어도 이미지 슬롯과 버튼 자리가 안 움직인다', async () => {
    await startSession(10)
    const { container } = renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    // 이미지 폭에 맞추면 쌍마다 좌우로 미끄러진다. 슬롯 폭은 화면 크기에만
    // 의존해야 한다 — jsdom 은 레이아웃을 안 하므로 인라인 폭으로 확인한다
    const widths: string[] = []
    for (let i = 0; i < 4; i++) {
      const slots = [...container.querySelectorAll<HTMLElement>('.shrink-0.items-end')]
      widths.push(slots.map((s) => s.style.width).join('|'))

      await act(async () => {
        fireEvent.keyDown(window, { key: 'ArrowLeft' })
        await new Promise((r) => setTimeout(r, 20))
      })
    }

    expect(new Set(widths).size).toBe(1)
  })

  it('선택 버튼 크기가 이미지와 무관하게 항상 같다', async () => {
    await startSession(10)
    const { container } = renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    const sizes: string[] = []
    for (let i = 0; i < 3; i++) {
      const arrows = [...container.querySelectorAll<HTMLElement>('button')].filter((b) =>
        ['←', '→'].includes(b.textContent?.trim() ?? ''),
      )
      sizes.push(arrows.map((b) => `${b.style.width}x${b.style.height}`).join('|'))

      await act(async () => {
        fireEvent.keyDown(window, { key: 'ArrowLeft' })
        await new Promise((r) => setTimeout(r, 20))
      })
    }

    expect(new Set(sizes).size).toBe(1)
    expect(sizes[0]).toBe('132pxx48px|132pxx48px')
  })
})
