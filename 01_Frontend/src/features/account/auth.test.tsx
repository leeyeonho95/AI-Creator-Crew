import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { z } from 'zod'
import { API_BASE, request } from '@/shared/api/client'
import { AuthResultSchema } from '@/shared/api/schema'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import SignupPage from '@/pages/SignupPage'
import LoginPage from '@/pages/LoginPage'
import LandingPage from '@/pages/LandingPage'

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

describe('SC-02 회원가입', () => {
  /* 가입에서 지갑을 안 받는다. 2026-09-14 에 B안으로 가입 앞을 막았다가
     2026-09-18 에 다시 열었다(기능명세서 1185 와 같은 방향). 어느 쪽이든
     **폼 자체는 지갑을 모른다** — 지갑이 필요한 일은 그 동작 앞에서 요구한다.
     게이트 컴포넌트 자체의 검증은 walletGate.test.tsx 에 있다. */
  it('가입 폼은 지갑을 다루지 않는다', async () => {
    const { container } = renderWithProviders(<SignupPage />)
    expect(container.textContent).not.toMatch(/지갑|MetaMask|메타마스크|월렛/)
  })

  it('가입 응답은 지갑 연결 전 보상을 지급한 척하지 않는다', async () => {
    const result = await request('/auth/signup', AuthResultSchema, {
      method: 'POST',
      body: { handle: 'newbie99', password: 'abcd1234', nickname: '새사람' },
    })

    expect(result.grantedTokens).toBeNull()
    // 잔액은 세션 응답에 없다. `/api/tokens/balance` 로 따로 읽는다
    expect(result.me).not.toHaveProperty('tokenBalance')
    expect(result.me.walletAddress).toBeNull()
    expect(result.isNewAccount).toBe(true)
  })

  it('비밀번호가 다르면 알려준다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<SignupPage />)

    await user.type(screen.getByLabelText(/비밀번호$/), 'abcd1234')
    await user.type(screen.getByLabelText('비밀번호 확인'), 'abcd9999')

    expect(await screen.findByText('비밀번호가 다릅니다')).toBeInTheDocument()
  })

  it('비밀번호에 숫자가 없으면 알려준다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<SignupPage />)
    await user.type(screen.getByLabelText(/비밀번호$/), 'abcdefgh')
    expect(await screen.findByText('숫자를 포함해야 합니다')).toBeInTheDocument()
  })

  it('이미 쓰는 아이디면 가입 버튼이 막힌다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<SignupPage />)

    await user.type(screen.getByLabelText('아이디'), 'admin')
    expect(
      await screen.findByText('이미 쓰는 아이디입니다', {}, { timeout: 3000 }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /가입/ })).toBeDisabled()
  })

  it('쓸 수 있는 아이디면 그렇게 알려준다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<SignupPage />)

    await user.type(screen.getByLabelText('아이디'), 'newbie99')
    expect(await screen.findByText('쓸 수 있습니다', {}, { timeout: 3000 })).toBeInTheDocument()
  })

  it('필수 약관에 동의해야 가입할 수 있다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<SignupPage />)

    await user.type(screen.getByLabelText('아이디'), 'newbie99')
    await user.type(screen.getByLabelText('닉네임'), '새사람')
    await user.type(screen.getByLabelText(/비밀번호$/), 'abcd1234')
    await user.type(screen.getByLabelText('비밀번호 확인'), 'abcd1234')

    expect(screen.getByRole('button', { name: /가입/ })).toBeDisabled()

    await user.click(screen.getByLabelText(/\[필수\]/))
    await waitFor(() => expect(screen.getByRole('button', { name: /가입/ })).toBeEnabled(), {
      timeout: 3000,
    })
  })
})

describe('SC-03 로그인', () => {
  it('실패 메시지를 필드별로 나누지 않는다 — 아이디 존재 여부가 새면 안 된다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<LoginPage />)

    await user.type(screen.getByLabelText('아이디'), 'nightwalker')
    await user.type(screen.getByLabelText('비밀번호'), 'wrongpass')
    await user.click(screen.getByRole('button', { name: '로그인' }))

    const alert = await screen.findByRole('alert', {}, { timeout: 3000 })
    expect(alert).toHaveTextContent('아이디 또는 비밀번호가 맞지 않습니다')
    expect(alert.textContent).not.toMatch(/아이디가 없|비밀번호가 틀/)
  })

  it('맞으면 홈으로 보낸다', async () => {
    const user = userEvent.setup()
    const { router } = renderWithProviders(<LoginPage />)

    await user.type(screen.getByLabelText('아이디'), 'nightwalker')
    await user.type(screen.getByLabelText('비밀번호'), 'password1')
    await user.click(screen.getByRole('button', { name: '로그인' }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/'), { timeout: 3000 })
  })
})

describe('SC-01 랜딩', () => {
  it('체험 투표가 바로 보인다', async () => {
    renderWithProviders(<LandingPage />)
    expect(
      await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 }),
    ).toHaveLength(2)
  })

  it('체험은 브라켓이 아니다 — 8강 같은 말이 없다', async () => {
    const { container } = renderWithProviders(<LandingPage />)
    await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })
    expect(container.textContent).not.toMatch(/8강|브라켓|토너먼트|우승/)
  })

  it('다섯 쌍을 끝내면 고른 것들과 가입 유도가 나온다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<LandingPage />)

    for (let i = 0; i < 5; i++) {
      const btns = await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })
      await user.click(btns[0]!)
    }

    expect(await screen.findByText('내가 고른 것')).toBeInTheDocument()
  })

  it('고른 다섯 장은 같은 액자에 같은 면적으로 걸린다', async () => {
    /* 전에는 96px 격자에 그림을 그대로 흘려 넣었다. 줄 높이는 제일 긴 것이
       정하고 나머지 아래로 흰 자리가 남아서 **잘린 것처럼 보였고**, 면적도
       5088 부터 9216 까지 갈렸다. 전시·투표와 같은 규칙으로 건다. SC-04 */
    const user = userEvent.setup()
    const { container } = renderWithProviders(<LandingPage />)

    for (let i = 0; i < 5; i++) {
      const btns = await screen.findAllByRole('button', { name: /작품 고르기/ }, { timeout: 4000 })
      await user.click(btns[0]!)
    }
    await screen.findByText('내가 고른 것')

    /* 액자 속 작품은 정사각 자리에 대한 **퍼센트**로 눕는다 —
       액자가 몇 픽셀이든(휴대폰 150, 넓은 화면 176) 다섯의 면적 비가 같다 */
    const hung = [...container.querySelectorAll<HTMLImageElement>('img[style*="%"]')]
    expect(hung).toHaveLength(5)

    const areas = hung.map((i) => parseFloat(i.style.width) * parseFloat(i.style.height))
    for (const a of areas) expect(a).toBeCloseTo(areas[0]!, 3)

    // 자르지 않는다. 액자 자리를 넘지도 않는다
    for (const i of hung) {
      expect(i.className).toContain('object-contain')
      expect(parseFloat(i.style.width)).toBeLessThanOrEqual(100.5)
      expect(parseFloat(i.style.height)).toBeLessThanOrEqual(100.5)
    }
  })
})

/* ⚠ CSRF 쿠키 이름이 **환경마다 다르다.** dev 배포는 `AICC_DEV_XSRF_TOKEN` 이다
 * (`06_Infra/docker-compose.dev.yml` 의 `CSRF_COOKIE_NAME`). 이름을 하나로
 * 박아두면 dev 에서 상태를 바꾸는 요청이 전부 403 이 된다. */
describe('CSRF 쿠키', () => {
  afterEach(() => {
    for (const name of ['AICC_XSRF_TOKEN', 'AICC_DEV_XSRF_TOKEN']) {
      document.cookie = `${name}=; Max-Age=0; path=/`
    }
  })

  async function sentHeader(): Promise<string | null> {
    let seen: string | null = null
    server.use(
      http.post(`${API_BASE}/auth/logout`, ({ request }) => {
        seen = request.headers.get('X-XSRF-TOKEN')
        return new HttpResponse(null, { status: 204 })
      }),
    )
    await request('/auth/logout', z.void(), { method: 'POST' })
    return seen
  }

  it('접두어가 붙은 이름도 찾는다 — dev 배포가 그렇다', async () => {
    document.cookie = 'AICC_DEV_XSRF_TOKEN=dev-token; path=/'
    expect(await sentHeader()).toBe('dev-token')
  })

  it('정확한 이름이 있으면 그쪽을 쓴다', async () => {
    document.cookie = 'AICC_DEV_XSRF_TOKEN=dev-token; path=/'
    document.cookie = 'AICC_XSRF_TOKEN=exact-token; path=/'
    expect(await sentHeader()).toBe('exact-token')
  })
})
