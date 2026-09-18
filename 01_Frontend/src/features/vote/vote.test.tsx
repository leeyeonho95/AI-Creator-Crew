import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import PlayStartPage from '@/pages/PlayStartPage'
import PlayRunPage from '@/pages/PlayRunPage'
import PlayDonePage from '@/pages/PlayDonePage'
import { usePlayStore } from '@/features/vote/model/playStore'
import { finishPlay, settlePicks } from '@/features/vote/api/queries'
import { WORKS } from '@/mocks/fixtures'
import { FRAME_CHROME } from '@/shared/ui/Frame'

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
  it('시작 버튼을 따로 두지 않는다 — 고르는 것이 곧 시작이다', async () => {
    renderWithProviders(<PlayStartPage />)
    await screen.findByRole('button', { name: /사실적/ })

    // 전에는 여기 회색 「시작하기」가 있어서 들어온 순간부터 막혀 있었다.
    // 고를 것이 하나뿐이면 비활성 버튼도 안내 문구도 필요 없다
    expect(screen.queryByRole('button', { name: '시작하기' })).not.toBeInTheDocument()
    expect(
      screen.getAllByRole('button').filter((b) => (b as HTMLButtonElement).disabled),
    ).toHaveLength(0)
  })

  it('참가작을 미리 보여주지 않는다 — 다시 돌려 조합을 만들 수 있다', async () => {
    const { container } = renderWithProviders(<PlayStartPage />)
    await screen.findByRole('button', { name: /사실적/ })
    expect(container.querySelectorAll('img')).toHaveLength(0)
  })

  it('스타일 → 방식 → 횟수 세 걸음으로 시작한다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PlayStartPage />)

    // ① 스타일. 누르면 다음 걸음이 올라온다
    await user.click(await screen.findByRole('button', { name: /사실적/ }))
    expect(await screen.findByRole('heading', { name: '어떻게 섞을까요' })).toBeInTheDocument()

    // ② 방식
    await user.click(screen.getByRole('button', { name: /추천/ }))
    expect(await screen.findByRole('heading', { name: '몇 쌍 볼까요' })).toBeInTheDocument()

    // ③ 횟수 — 고르는 순간 시작한다. 따로 시작 버튼이 없다
    await user.click(screen.getByRole('button', { name: /10쌍/ }))

    await waitFor(() => expect(usePlayStore.getState().session).not.toBeNull(), { timeout: 4000 })
    expect(usePlayStore.getState().session!.mode).toBe('recommended')
    expect(usePlayStore.getState().session!.targetPairs).toBe(10)
  })

  it('뒤로 누르면 앞 걸음으로 돌아간다 — 잘못 눌러도 막히지 않는다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PlayStartPage />)

    await user.click(await screen.findByRole('button', { name: /사실적/ }))
    await screen.findByRole('heading', { name: '어떻게 섞을까요' })

    await user.click(screen.getByRole('button', { name: '← 뒤로' }))

    // 스타일 고르는 자리로 돌아온다
    expect(await screen.findByRole('button', { name: /일러스트/ })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: '어떻게 섞을까요' })).not.toBeInTheDocument()
  })

  it('남은 한도를 토큰으로 센다 — 투표와 게임이 합산되므로 쌍으로 말하면 어긋난다', async () => {
    renderWithProviders(<PlayStartPage />)
    const line = await screen.findByText(/오늘 30쌍 비교/)
    expect(line).toHaveTextContent('한도까지 40 T')
    expect(line.textContent).not.toMatch(/한도까지 \d+쌍/)
  })
})

describe('SC-07 투표 진행 — 블라인드', () => {
  it('두 작품의 표시 면적이 같고, 액자 안쪽을 넘지 않는다', async () => {
    /* 면적이 다르면 그 차이가 승패에 섞이고 Elo 가 그걸 작품 실력으로
       기록한다. 블록체인 스펙 v8 §5 파급효과 1

       **실제로 한 번 어긋나 있었다.** 면적 계산을 액자 바깥 치수로 하는데
       그림은 매트 안쪽에 놓여서, 가로로 긴 작품만 62px 넘쳐 눌렸다.
       면적이 10% 작아졌는데 화면은 멀쩡해 보였다 — 그래서 여기서 잰다. */
    await startSession()
    const { container } = renderWithProviders(<PlayRunPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })

    const imgs = [...container.querySelectorAll('img')]
    expect(imgs).toHaveLength(2)

    const sizeOf = (el: HTMLImageElement) => ({
      w: parseFloat(el.style.width),
      h: parseFloat(el.style.height),
    })
    const [a, b] = imgs.map(sizeOf) as [ReturnType<typeof sizeOf>, ReturnType<typeof sizeOf>]

    expect(a.w * a.h).toBeCloseTo(b.w * b.h, 0)

    /* 액자 바깥 치수는 Side 버튼 바로 안의 Frame 에 인라인으로 붙는다.
       거기서 몰딩+매트를 뺀 것이 그림이 실제로 놓이는 자리다 */
    const frame = imgs[0]!.closest('button')!.firstElementChild as HTMLElement
    const inner = {
      w: parseFloat(frame.style.width) - FRAME_CHROME.wall.sm,
      h: parseFloat(frame.style.height) - FRAME_CHROME.wall.sm,
    }

    for (const s of [a, b]) {
      expect(s.w).toBeLessThanOrEqual(inner.w + 0.5)
      expect(s.h).toBeLessThanOrEqual(inner.h + 0.5)
    }
  })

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
    expect(await screen.findByText('1번째', {}, { timeout: 4000 })).toBeInTheDocument()
  })

  /* **시작에서 고른 조건은 보여준다.** 지금까지 고른 작품과는 다르다 —
     저쪽은 이전 선택과 맞추려는 압력을 만들지만, 이건 지금 무엇을 보고
     있는지다. 몰입 레이아웃이라 네브바가 없어서 이게 없으면 어떤 판을
     돌리는 중인지 화면 어디에도 안 남는다 */
  it('고른 조건이 왼쪽 위에 남는다 — 스타일·방식·횟수', async () => {
    await startSession(10)
    const { container } = renderWithProviders(<PlayRunPage />)
    // 스타일 이름은 목록이 따로 온다. 그게 도착해야 줄이 완성된다
    await screen.findByText(/사실적/, {}, { timeout: 4000 })

    const line = container.textContent ?? ''
    expect(line).toContain('추천')
    expect(line).toContain('10쌍')
    expect(line).toContain('1번째')
  })

  /* 「계속」은 목을 거치면 안 나온다 — 서버가 그 스타일 최대치로 바꿔서
     돌려준다(15쌍). 세션을 직접 세워서 표기만 본다 */
  it('「계속」이면 쌍 수 대신 계속이라고 쓴다', async () => {
    usePlayStore.getState().start({
      sessionId: 'continuous',
      styleId: '1',
      mode: 'recommended',
      targetPairs: null,
      donePairs: 0,
    })
    const { container } = renderWithProviders(<PlayRunPage />)
    await screen.findByText(/사실적/, {}, { timeout: 4000 })
    expect(container.textContent).toContain('계속')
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
  it('작품이 모자란 스타일은 그 칸이 직접 왜인지 말한다', async () => {
    server.use(
      http.get('/api/play/availability', () =>
        HttpResponse.json([
          {
            styleId: '1',
            workCount: 3,
            maxPairs: 1,
            playable: false,
            reason: '작품 3장 · 8장부터 열립니다',
          },
        ]),
      ),
    )

    renderWithProviders(<PlayStartPage />)

    // 비활성 버튼 하나만 두면 사용자가 그 앞에서 멈춘다. 못 누르는 칸이 직접 말한다
    expect(
      await screen.findByText('작품 3장 · 8장부터 열립니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /사실적/ })).toBeDisabled()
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
