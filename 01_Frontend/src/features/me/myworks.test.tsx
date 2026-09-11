import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { setupServer } from 'msw/node'
import { http, HttpResponse } from 'msw'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import MyWorksPage from '@/pages/MyWorksPage'
import { MY_WORKS_SIZE } from '@/features/me/api/queries'

/* SC-15 내 작품 — 필터와 쪽 넘기기.
 *
 * 목록이 길어지면서 붙인 것들이다. 지키려는 것은
 * 필터·쪽이 주소에 남는다, 필터를 바꾸면 쪽이 1로 돌아온다, 걸러서 빈 것과
 * 원래 없는 것을 다르게 말한다 — 셋이다.
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

const open = (route = '/me/works') => renderWithProviders(<MyWorksPage />, { route })
const list = () => screen.findByRole('list', {}, { timeout: 4000 })

describe('필터', () => {
  it('상태와 스타일로 거를 수 있다', async () => {
    open()
    await list()
    for (const name of ['전체', '랭킹 등재', '측정 중', '검수 중', '숨김', '모든 스타일']) {
      expect(screen.getByRole('button', { name })).toBeInTheDocument()
    }
  })

  it('고른 필터가 주소에 남는다 — 뒤로 왔을 때 그 자리여야 한다', async () => {
    const user = userEvent.setup()
    const { router } = open()
    await list()

    await user.click(screen.getByRole('button', { name: '숨김' }))
    expect(router.state.location.search).toContain('filter=hidden')

    await user.click(screen.getByRole('button', { name: '사실적' }))
    expect(router.state.location.search).toContain('style=1')
  })

  it('전체를 고르면 주소에서 빠진다 — 기본값을 주소에 남기지 않는다', async () => {
    const user = userEvent.setup()
    const { router } = open('/me/works?filter=hidden')
    await list()

    await user.click(screen.getByRole('button', { name: '전체' }))
    expect(router.state.location.search).not.toContain('filter')
  })

  it('숨김만 걸면 숨긴 작품만 남는다', async () => {
    open('/me/works?filter=hidden')
    const ul = await list()

    const rows = within(ul).getAllByRole('listitem')
    expect(rows.length).toBeGreaterThan(0)
    for (const row of rows) expect(within(row).getByText('숨김')).toBeInTheDocument()
  })

  it('걸러서 비면 원래 없는 것과 다르게 말한다', async () => {
    // 보관함에만 있는 스타일로 걸러 출품 목록을 비운다
    open('/me/works?filter=review&style=1')
    expect(
      await screen.findByText('조건에 맞는 작품이 없습니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    // 「스튜디오로」가 아니라 「필터 풀기」를 준다
    expect(screen.getByRole('button', { name: '필터 풀기' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: '스튜디오로' })).toBeNull()
  })

  it('보관함에는 상태 필터를 두지 않는다 — 아직 출품 전이라 상태가 하나다', async () => {
    const user = userEvent.setup()
    open()
    await list()

    await user.click(screen.getByRole('button', { name: '보관함' }))
    await list()
    expect(screen.queryByRole('button', { name: '랭킹 등재' })).toBeNull()
    expect(screen.queryByRole('button', { name: '모든 스타일' })).toBeNull()
  })

  it('탭을 옮기면 걸어둔 필터를 버린다 — 안 보이는 필터로 빈 화면이 되면 안 된다', async () => {
    const user = userEvent.setup()
    // 이 조합은 결과가 0이다. 걸러서 막힌 상태에서 탭을 옮기는 게 요점이라
    // 목록이 아니라 탭 버튼을 기다린다
    const { router } = open('/me/works?filter=hidden&style=1&page=2')
    const tab = await screen.findByRole('button', { name: '보관함' }, { timeout: 4000 })
    expect(await screen.findByText('조건에 맞는 작품이 없습니다')).toBeInTheDocument()

    await user.click(tab)
    expect(router.state.location.search).toBe('?tab=archive')

    // 「조건에 맞는 작품이 없습니다」가 아니라 실제 목록이 나온다
    await waitFor(async () => {
      expect(within(await list()).getAllByRole('listitem').length).toBeGreaterThan(0)
    })
    expect(screen.queryByText('조건에 맞는 작품이 없습니다')).toBeNull()
  })

  it('보관함이 정말 비면 스튜디오로 안내한다', async () => {
    server.use(
      http.get('/api/me/works', () =>
        HttpResponse.json({ items: [], total: 0, page: 1, size: MY_WORKS_SIZE }),
      ),
    )
    open('/me/works?tab=archive')

    expect(
      await screen.findByText('보관함이 비어 있습니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '스튜디오로' })).toBeInTheDocument()
  })
})

describe('쪽 넘기기', () => {
  it('한 쪽에 정해진 개수만 나온다', async () => {
    open()
    const ul = await list()
    expect(within(ul).getAllByRole('listitem')).toHaveLength(MY_WORKS_SIZE)
  })

  it('번호를 누르면 주소에 남고 목록이 바뀐다', async () => {
    const user = userEvent.setup()
    const { router } = open()
    const first = within(await list()).getAllByRole('listitem')[0]!.textContent

    await user.click(screen.getByRole('button', { name: '2쪽' }))
    expect(router.state.location.search).toContain('page=2')

    // 「N작」은 전체 수라 쪽을 넘겨도 안 변하고, 쪽 번호는 데이터보다 먼저
    // 바뀐다(이전 쪽을 남겨두므로). 내용이 실제로 바뀔 때까지 기다린다
    await waitFor(async () => {
      const now = within(await list()).getAllByRole('listitem')[0]!.textContent
      expect(now).not.toBe(first)
    })
  })

  it('새 쪽을 가져오는 동안 이전 쪽을 흐리게 둔다', async () => {
    const user = userEvent.setup()
    open()
    const ul = await list()
    expect(ul).not.toHaveAttribute('aria-busy', 'true')

    await user.click(screen.getByRole('button', { name: '2쪽' }))
    expect(await list()).toHaveAttribute('aria-busy', 'true')
  })

  it('1쪽은 주소에 남기지 않는다', async () => {
    const user = userEvent.setup()
    const { router } = open('/me/works?page=2')
    await list()

    await user.click(screen.getByRole('button', { name: '1쪽' }))
    expect(router.state.location.search).not.toContain('page')
  })

  it('첫 쪽에서는 이전으로 못 간다', async () => {
    open()
    await list()
    expect(screen.getByRole('button', { name: '이전 쪽' })).toBeDisabled()
    expect(screen.getByRole('button', { name: '다음 쪽' })).toBeEnabled()
  })

  it('끝 쪽에서는 다음으로 못 간다', async () => {
    open('/me/works?page=2')
    await list()
    expect(screen.getByRole('button', { name: '다음 쪽' })).toBeDisabled()
    expect(screen.getByRole('button', { name: '이전 쪽' })).toBeEnabled()
  })

  it('필터를 바꾸면 쪽이 1로 돌아온다 — 3쪽에서 걸면 빈 화면이 된다', async () => {
    const user = userEvent.setup()
    const { router } = open('/me/works?page=2')
    await list()

    await user.click(screen.getByRole('button', { name: '랭킹 등재' }))
    expect(router.state.location.search).toContain('filter=ranked')
    expect(router.state.location.search).not.toContain('page')
  })
})

describe('숨김', () => {
  it('무엇이 멈추는지 알려준다 — 갤러리에서만 감추는 게 아니다', async () => {
    open('/me/works?filter=hidden')
    const ul = await list()

    expect(within(ul).getAllByText('남에게 안 보이고 투표에도 안 나옵니다').length).toBeGreaterThan(
      0,
    )
  })
})
