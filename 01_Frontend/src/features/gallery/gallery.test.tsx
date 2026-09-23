import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { API_BASE } from '@/shared/api/client'
import { renderWithProviders } from '@/test/renderWithProviders'
import GalleryPage from '@/pages/GalleryPage'
import WorkDetailPage from '@/pages/WorkDetailPage'
import { workDetail } from '@/mocks/fixtures'

/* 갤러리 통합 테스트.
 *
 * 브라우저에서 눈으로 보는 것과 같은 경로를 노드에서 돈다.
 * 실제 MSW 핸들러를 그대로 쓰므로, 목 응답이 노출표를 어기면 여기서 걸린다.
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

describe('SC-04 갤러리', () => {
  it('작품 카드가 뜬다', async () => {
    renderWithProviders(<GalleryPage />)
    const imgs = await screen.findAllByRole('img', {}, { timeout: 4000 })
    expect(imgs.length).toBeGreaterThan(10)
  })

  it('카드에 창작자·레이팅·티어가 없다 — 이 화면의 핵심 규칙', async () => {
    const { container } = renderWithProviders(<GalleryPage />)
    await screen.findAllByRole('img', {}, { timeout: 4000 })

    // 격자의 클래스가 아니라 카드 자체를 본다.
    // 배치 방식이 바뀌어도 「카드에 무엇이 실리는가」는 그대로여야 한다
    const cards = [...container.querySelectorAll('figure')]
    expect(cards.length).toBeGreaterThan(10)
    const text = cards.map((c) => c.textContent ?? '').join(' ')

    // 목 데이터의 창작자 닉네임이 하나라도 새어나오면 안 된다
    for (const nick of ['도시산책', '밤의결', '오후네시']) {
      expect(text).not.toContain(nick)
    }
    // 레이팅·티어 표기도 없어야 한다
    expect(text).not.toMatch(/경기|측정 중|브론즈|실버|골드|플래티넘|다이아/)
    // 카드에 캡션이 아예 안 붙는다
    for (const card of cards) {
      expect(within(card).queryByRole('figcaption')).toBeNull()
    }
  })

  it('이미지마다 width·height 가 박혀 있다 — 로드 전에 자리를 잡아야 한다', async () => {
    renderWithProviders(<GalleryPage />)
    const imgs = await screen.findAllByRole('img', {}, { timeout: 4000 })

    for (const img of imgs.slice(0, 8)) {
      expect(img).toHaveAttribute('width')
      expect(img).toHaveAttribute('height')
      expect(img.style.aspectRatio).toBeTruthy()
    }
  })

  /* 작품이 깔릴 때까지 기다린다.
     **전에는 「240점」을 기다렸다.** 제호 줄을 없애면서 그 숫자가 화면에서
     빠졌다 — 로딩 신호로 쓰던 것이라 카드로 바꾼다.

     **`alt` 로 못 찾는다.** 카드의 `alt` 가 「작품 1224」에서 작품 이름으로
     바뀌었다(서버가 주던 `title` 을 안 읽고 있었다). 이름은 목이 정하는
     값이라 정규식으로 잡으면 목을 바꿀 때마다 테스트가 깨진다 — 카드를
     세는 것이 목적이니 `figure` 로 센다 */
  const cards = () =>
    waitFor(() => {
      const found = document.querySelectorAll('figure img')
      expect(found.length).toBeGreaterThan(0)
      return found
    })
  const firstCard = () => document.querySelector('figure img')!.getAttribute('src')

  it('스타일 필터를 누르면 목록이 갈리고 URL 에 남는다', async () => {
    const user = userEvent.setup()
    const { router } = renderWithProviders(<GalleryPage />)

    await cards()
    const before = firstCard()
    await user.click(screen.getByRole('button', { name: /사실적/ }))

    await waitFor(() => {
      expect(router.state.location.search).toContain('style=1')
    })
    /* 개수를 못 보게 됐으므로 **목록이 실제로 갈렸는지**로 본다.
       첫 장이 바뀌면 다른 질의가 돌아온 것이다 — 240점 중 첫 장과
       사실적 30점 중 첫 장은 다른 작품이다 */
    await waitFor(() => expect(firstCard()).not.toBe(before))
  })

  it('해시태그가 겹칠수록 좁혀진다 — URL 에 AND 로 쌓인다', async () => {
    const user = userEvent.setup()
    const { router } = renderWithProviders(<GalleryPage />)
    await cards()

    const input = screen.getByLabelText('해시태그 검색')
    await user.type(input, '야경{Enter}')
    await waitFor(() => {
      expect(decodeURIComponent(router.state.location.search)).toContain('tags=야경')
    })

    await user.type(screen.getByLabelText('해시태그 검색'), '골목{Enter}')
    await waitFor(() => {
      // 쉼표로 쌓인다. 서버는 이걸 AND 로 읽는다 — 목 핸들러의 every() 참조
      expect(decodeURIComponent(router.state.location.search)).toContain('tags=야경,골목')
    })
  })

  it('태그를 대문자·공백으로 넣어도 정규화된다', async () => {
    const user = userEvent.setup()
    const { router } = renderWithProviders(<GalleryPage />)
    await cards()

    await user.type(screen.getByLabelText('해시태그 검색'), '  #야 경 {Enter}')
    await waitFor(() => {
      expect(decodeURIComponent(router.state.location.search)).toContain('tags=야경')
    })
  })

  it('결과가 없으면 무엇을 하면 되는지 알려준다', async () => {
    renderWithProviders(<GalleryPage />, { route: '/?tags=없는태그' })
    expect(
      await screen.findByText('조건에 맞는 작품이 없습니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
  })
})

describe('SC-05 작품 상세', () => {
  it('갤러리에서 뺐던 정보가 여기서 나온다 — 창작자와 성적', async () => {
    renderWithProviders(<WorkDetailPage />, { route: '/works/1005', path: '/works/:id' })
    // 닉네임으로 확인한다. 아래 테스트가 「아이디는 안 나온다」를 지킨다
    const nickname = workDetail('1005')!.creator.nickname
    expect(await screen.findByText(nickname, {}, { timeout: 4000 })).toBeInTheDocument()
    // 성적 칸에는 제목을 안 단다. 라벨로 확인한다
    expect(screen.getByText('레이팅')).toBeInTheDocument()
  })

  it('창작자 아이디와 티어는 안 나온다 — 서버 계약에 없는 값이다', async () => {
    /* `frontend-api-contract.md` 「공개 작품 계약」 —
         창작자는 `userId`·`nickname`·`isMentor` 셋만 제공한다.
         **`handle` 과 `tier` 는 포함하지 않는다.**
       전에는 목에만 있던 `handle`·`tier` 로 화면을 채우고 있었다.
       실서버에 붙는 날 `@undefined` 가 뜰 자리였다 */
    const { container } = renderWithProviders(<WorkDetailPage />, {
      route: '/works/1005',
      path: '/works/:id',
    })
    await screen.findByText('레이팅', {}, { timeout: 4000 })

    expect(screen.queryByText(/^@creator\d+$/)).toBeNull()
    expect(container.textContent).not.toMatch(/@creator/)
  })

  /* **프로필에서 사진을 바꿔도 작품 상세만 안 바뀌던 문제.**

     화면은 창작자 자리에 빈 동그라미(`<span>`)만 두고 `creator.profileImage` 를
     아예 안 읽었고, 서버(`ArtworkCatalogService`)도 그 칸에 null 을 박고 있었다.
     양쪽이 같이 비어 있어서 어느 한쪽만 고쳐서는 안 나온다. */
  it('창작자 프로필 사진을 보여준다', async () => {
    const w = workDetail('1005')!
    server.use(
      http.get(`${API_BASE}/works/1005`, () =>
        HttpResponse.json({
          data: { ...w, creator: { ...w.creator, profileImage: 'https://img.test/avatar.png' } },
        }),
      ),
    )
    renderWithProviders(<WorkDetailPage />, { route: '/works/1005', path: '/works/:id' })

    const name = await screen.findByText(w.creator.nickname, {}, { timeout: 4000 })
    /* **역할로 찾지 않는다.** 아바타는 `alt=""` 라 접근성 역할이 `img` 가 아니라
       `presentation` 이다 — 장식이라 일부러 그렇게 뒀다. 창작자 줄 안에서 찾는다 */
    const row = name.closest('a')!
    expect(row.querySelector('img')?.getAttribute('src')).toBe('https://img.test/avatar.png')
  })

  /** 안 올린 사람은 닉네임 첫 글자다. 빈 동그라미를 두면 사진이 안 뜬 것처럼 보인다 */
  it('사진이 없으면 닉네임 첫 글자를 둔다', async () => {
    const w = workDetail('1005')!
    server.use(
      http.get(`${API_BASE}/works/1005`, () =>
        HttpResponse.json({ data: { ...w, creator: { ...w.creator, profileImage: null } } }),
      ),
    )
    renderWithProviders(<WorkDetailPage />, { route: '/works/1005', path: '/works/:id' })

    const name = await screen.findByText(w.creator.nickname, {}, { timeout: 4000 })
    const row = name.closest('a')!
    expect(row.querySelector('img')).toBeNull()
    expect(row.firstElementChild?.textContent).toBe(w.creator.nickname.slice(0, 1))
  })

  it('경기 10회 미만이면 레이팅 대신 측정 중이다', async () => {
    // 픽스처에서 앞 4개는 경기 수가 10 미만이다
    renderWithProviders(<WorkDetailPage />, { route: '/works/1001', path: '/works/:id' })
    expect(await screen.findByText('측정 중', {}, { timeout: 4000 })).toBeInTheDocument()
  })

  it('판매 중인 프롬프트는 본문이 응답에 없다', async () => {
    // id 1001 → i=1 → for_sale
    renderWithProviders(<WorkDetailPage />, { route: '/works/1001', path: '/works/:id' })
    expect(await screen.findByText(/판매 중입니다/, {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.queryByText(/rainy alley/)).not.toBeInTheDocument()
  })

  it('비공개 프롬프트는 그렇게 말한다', async () => {
    // id 1005 → i=5 → private, 그리고 내 작품이 아니다
    renderWithProviders(<WorkDetailPage />, { route: '/works/1005', path: '/works/:id' })
    expect(
      await screen.findByText('창작자가 공개하지 않았습니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  /* **자기 것을 자기가 사는 화면이 되면 안 된다.** 판매로 걸어둔 프롬프트라도
     주인에게는 파는 물건이 아니라 자기가 쓴 글이다 */
  /* **판매로 걸어둔 내 프롬프트라도 주인에게는 파는 물건이 아니다.**
     「열람하기」가 보이면 자기 것을 자기가 사는 화면이 된다 */
  it('내 작품에는 프롬프트 사는 칸을 안 띄운다', async () => {
    // 1112 는 내 작품이면서 프롬프트를 판매로 걸어둔 것
    renderWithProviders(<WorkDetailPage />, { route: '/works/1112', path: '/works/:id' })
    await screen.findByText('프롬프트', {}, { timeout: 4000 })
    expect(screen.queryByRole('button', { name: '열람하기' })).toBeNull()
    expect(screen.getByText(/판매 중입니다/)).toBeInTheDocument()
  })

  it('내 작품이 비공개면 비공개라고만 적는다', async () => {
    renderWithProviders(<WorkDetailPage />, { route: '/works/1113', path: '/works/:id' })
    await screen.findByText('프롬프트', {}, { timeout: 4000 })
    expect(screen.getByText('비공개로 두었습니다')).toBeInTheDocument()
  })

  it('없는 작품이면 404', async () => {
    renderWithProviders(<WorkDetailPage />, { route: '/works/999999', path: '/works/:id' })
    expect(await screen.findByText('없는 페이지다', {}, { timeout: 4000 })).toBeInTheDocument()
  })
})
