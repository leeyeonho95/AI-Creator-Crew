import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import StudioResultPage from '@/pages/StudioResultPage'
import { studioCreations } from '@/mocks/fixtures'
import { renderWithProviders } from '@/test/renderWithProviders'
import StudioCreatePage from '@/pages/StudioCreatePage'
import UploadPage from '@/pages/UploadPage'
import UploadReviewPage from '@/pages/UploadReviewPage'
import { Canvas } from '@/features/studio/ui/Canvas'
import { checkImage, MIN_SIDE } from '@/features/studio/model/imageCheck'
import { useUploadDraft } from '@/features/studio/model/uploadDraft'
import { API_BASE } from '@/shared/api/client'

/* 스튜디오 통합 테스트.
 *
 * 브라우저로 끝까지 돌려보며 확인한 것을 고정한다.
 * 지갑이 없는 환경이므로 생성 흐름은 「지갑이 필요합니다」에서 멈추는 것까지 본다.
 *
 * **다만 문은 지갑을 붙여야 열린다.** 이젤의 버튼이 지금 막고 있는 것 하나를
 * 골라 그 일을 시키기 때문에, 지갑이 없으면 큰 버튼이 「MetaMask 설치」다.
 * 안을 보는 테스트는 연결된 지갑을 흉내 내서 「스튜디오 입장」을 띄운다.
 */

/** 설치 + 승인된 계정 + 싸피 체인(0x79f5). 이젤이 「스튜디오 입장」을 띄우는 상태 */
function installConnectedWallet() {
  ;(window as unknown as { ethereum: unknown }).ethereum = {
    request: vi.fn().mockImplementation(({ method }: { method: string }) => {
      if (method === 'eth_accounts' || method === 'eth_requestAccounts') {
        return Promise.resolve(['0xAbC0000000000000000000000000000000000001'])
      }
      if (method === 'eth_chainId') return Promise.resolve('0x79f5')
      return Promise.resolve(null)
    }),
    on: vi.fn(),
    removeListener: vi.fn(),
  }
}

function uninstallWallet() {
  delete (window as unknown as { ethereum?: unknown }).ethereum
}

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => {
  server.resetHandlers()
  /* **지갑도 치운다.** 안 치우면 앞 테스트가 붙여둔 지갑이 남아서,
     「지갑이 없으면」을 보는 테스트가 있는 지갑을 만난다 */
  uninstallWallet()
  /* **문을 지난 기록도 지운다.** 한 번 들어가면 세션에 표시가 남는데,
     지갑까지 갖춘 상태에서는 그 표시만으로 이젤을 건너뛴다(StudioGate).
     안 지우면 두 번째 테스트부터 이젤이 아예 안 뜬다 */
  try {
    sessionStorage.removeItem('arc:studio-entered')
  } catch {
    // jsdom 이 막아도 상관없다. 그러면 애초에 기록이 안 남는다
  }
})
afterAll(() => server.close())

/* 작업실에는 문이 하나 있다 — 들어가기 전에 잔액·단가·지갑을 보여준다.
   안을 보는 테스트는 문을 지나서 시작한다 */
async function openStudio() {
  installConnectedWallet()
  const user = userEvent.setup()
  renderWithProviders(<StudioCreatePage />, { route: '/studio' })
  await user.click(await screen.findByRole('button', { name: '스튜디오 입장' }, { timeout: 4000 }))
  return user
}

describe('SC-12 작업실 문', () => {
  it('들어가기 전에 잔액과 한 장 값과 지갑을 보여준다', async () => {
    renderWithProviders(<StudioCreatePage />, { route: '/studio' })

    await screen.findByRole('heading', { name: '작업실' }, { timeout: 4000 })
    expect(screen.getByText('잔액')).toBeInTheDocument()
    expect(screen.getByText('한 장 만들기')).toBeInTheDocument()
    // 여기서만 토큰이 나간다. 들어가서야 「부족합니다」를 만나면 늦다
    expect(screen.getByText(/\d+ T 부터/)).toBeInTheDocument()
    expect(screen.getByText('설치되지 않았습니다')).toBeInTheDocument()
  })

  it('지갑이 없으면 큰 버튼이 설치로 바뀐다 — 들어가기와 나란히 두지 않는다', async () => {
    uninstallWallet()
    renderWithProviders(<StudioCreatePage />, { route: '/studio' })

    expect(
      await screen.findByRole('link', { name: 'MetaMask 설치' }, { timeout: 4000 }),
    ).toBeInTheDocument()
    // 지갑 없이 들어가는 길은 없다. 들어가 봐야 아무것도 못 만든다
    expect(screen.queryByRole('button', { name: '스튜디오 입장' })).toBeNull()
  })

  it('지갑을 다 갖추면 스튜디오 입장이 되고 안으로 들어간다', async () => {
    const user = await openStudio()
    expect(await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(user).toBeDefined()
  })
})

describe('SC-12 만들기', () => {
  it('모델 목록에 이름과 단가만 있다 — 설명을 붙이지 않는다', async () => {
    await openStudio()
    const select = await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    const options = [...(select as HTMLSelectElement).options].map((o) => o.text)
    expect(options.length).toBeGreaterThan(3)
    for (const text of options) {
      // 「이름 · 숫자 T」 말고 다른 게 붙으면 안 된다
      expect(text).toMatch(/^.+ · \d+ T$/)
    }
  })

  it('가이드를 켜면 고칠 수 있는 모델이 기본이 된다', async () => {
    /* 고쳐가기는 「바꾼 곳만 달라진다」를 보여주는 기능인데, 못 고치는 모델은
       시드만 물려주고 구도가 안 남는다 — 화풍만 바꿔도 통째로 달라졌다
       (2026-09-26 실측). 기본이 그쪽이면 가이드가 제 값을 못 낸다. */
    const user = await openStudio()
    const select = (await screen.findByLabelText(
      '생성 모델',
      {},
      { timeout: 4000 },
    )) as HTMLSelectElement

    expect(select.value).toBe('sdxl-turbo') // 평소에는 목록 첫째

    await user.click(screen.getByRole('switch', { name: /AI 가이드/ }))
    await waitFor(() => expect(select.value).toBe('dalle3')) // mock 에서 canEdit 인 것
  })

  it('가이드를 켜면 고른 모델보다 앞선다', async () => {
    /* **고쳐가기가 되는 모델이 아니면 가이드가 거짓말을 한다.**
       못 고치는 모델은 시드만 물려주고 구도가 안 남는다 (2026-09-26 실측).
       그래서 고른 것보다 앞세운다. */
    const user = await openStudio()
    const select = (await screen.findByLabelText(
      '생성 모델',
      {},
      { timeout: 4000 },
    )) as HTMLSelectElement

    await user.selectOptions(select, 'flux-dev')
    await user.click(screen.getByRole('switch', { name: /AI 가이드/ }))

    await waitFor(() => expect(select.value).toBe('dalle3'))
  })

  it('고정하면 셀렉트를 잠그고 이유를 적는다', async () => {
    /* **고정만 하고 열어두면 더 나쁘다.** 골라도 되돌아가니 고장으로 보인다.
       잠그기만 해도 왜 잠겼는지 모른다 */
    const user = await openStudio()
    const select = (await screen.findByLabelText(
      '생성 모델',
      {},
      { timeout: 4000 },
    )) as HTMLSelectElement

    expect(select).toBeEnabled()

    await user.click(screen.getByRole('switch', { name: /AI 가이드/ }))

    await waitFor(() => expect(select).toBeDisabled())
    expect(screen.getByText(/AI 가이드를 켜면/)).toBeInTheDocument()
  })

  it('가이드를 끄면 다시 고를 수 있다', async () => {
    const user = await openStudio()
    const select = (await screen.findByLabelText(
      '생성 모델',
      {},
      { timeout: 4000 },
    )) as HTMLSelectElement
    const toggle = screen.getByRole('switch', { name: /AI 가이드/ })

    await user.click(toggle)
    await waitFor(() => expect(select).toBeDisabled())
    await user.click(toggle)

    await waitFor(() => expect(select).toBeEnabled())
  })

  it('모델이 지원하지 않는 비율·해상도는 고를 수 없다', async () => {
    const user = await openStudio()
    const select = await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    // DALL·E 3 는 4:5 를 지원하지 않는다
    await user.selectOptions(select, 'dalle3')
    await waitFor(() => {
      expect(screen.getByRole('button', { name: '4:5' })).toBeDisabled()
    })
  })

  it('지원하지 않는 비율을 고른 채로 모델을 바꾸면 지원하는 쪽으로 옮겨간다', async () => {
    const user = await openStudio()
    const select = await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    await user.selectOptions(select, 'flux-dev')
    await user.click(await screen.findByRole('button', { name: '4:5' }))
    expect(screen.getByRole('button', { name: '4:5' })).toHaveAttribute('aria-pressed', 'true')

    // 4:5 를 못 쓰는 모델로 바꾼다. 고른 값이 남아 있으면 생성이 실패한다
    await user.selectOptions(select, 'dalle3')
    await waitFor(() => {
      expect(screen.getByRole('button', { name: '1:1' })).toHaveAttribute('aria-pressed', 'true')
    })
  })

  it('지시가 비면 보낼 수 없다', async () => {
    const user = await openStudio()
    await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    const send = screen.getByRole('button', { name: '보내기' })
    expect(send).toBeDisabled()

    await user.type(screen.getByLabelText('그리고 싶은 것'), '골목')
    await waitFor(() => expect(send).toBeEnabled())
  })

  /* 잔액을 모를 때 버튼을 잠그면 **서버보다 엄격해진다.**
     `StudioGenerateTransaction.requireAffordable` 은 잔액을 모르면 -1 을 돌려주고
     통과시킨다 — 체인 미연동·지갑 미연결이 거기 해당한다. 화면만 막으면 서버는
     허용하는데 버튼이 죽어 있고, 실제로 그렇게 잠겨서 못 만들었다. */
  it('잔액을 몰라도 보낼 수 있다 — 판정은 서버가 한다', async () => {
    server.use(
      http.get(`${API_BASE}/tokens/balance`, () =>
        HttpResponse.json({
          data: {
            balance: null,
            held: 0,
            available: null,
            provider: 'none',
            asOf: '2026-09-21T10:00:00Z',
          },
        }),
      ),
    )
    const user = await openStudio()
    await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    await user.type(screen.getByLabelText('그리고 싶은 것'), '골목')
    await waitFor(() => expect(screen.getByRole('button', { name: '보내기' })).toBeEnabled())
    // 막지 않는 대신 왜 「—」인지는 말해준다
    expect(screen.getByText(/지갑을 연결하면 잔액이 보입니다/)).toBeInTheDocument()
  })

  /** 조회가 실패해도 마찬가지다. 경로가 아직 배포되지 않았을 때가 여기 해당한다 */
  it('잔액 조회가 실패해도 보낼 수 있다', async () => {
    server.use(
      http.get(`${API_BASE}/tokens/balance`, () =>
        HttpResponse.json({ code: 'EXTERNAL_SERVICE_UNAVAILABLE', message: '' }, { status: 503 }),
      ),
    )
    const user = await openStudio()
    await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    await user.type(screen.getByLabelText('그리고 싶은 것'), '골목')
    await waitFor(() => expect(screen.getByRole('button', { name: '보내기' })).toBeEnabled())
    expect(screen.getByText(/잔액을 확인하지 못했습니다/)).toBeInTheDocument()
  })

  /** 반대로 **확실히** 모자라면 막는다. 서버에 헛걸음시킬 이유가 없다 */
  it('잔액이 모자라면 막는다', async () => {
    server.use(
      http.get(`${API_BASE}/tokens/balance`, () =>
        HttpResponse.json({
          data: {
            balance: 0,
            held: 0,
            available: 0,
            provider: 'chain',
            asOf: '2026-09-21T10:00:00Z',
          },
        }),
      ),
    )
    const user = await openStudio()
    await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    await user.type(screen.getByLabelText('그리고 싶은 것'), '골목')
    await waitFor(() => expect(screen.getByText(/개 부족/)).toBeInTheDocument())
    expect(screen.getByRole('button', { name: '보내기' })).toBeDisabled()
  })

  /* 「안에서 지갑이 없으면 안내가 뜬다」를 보던 자리였다. 이제 문이 지갑을
     요구해서 **안에서는 그 상태에 닿을 수 없다** — 문을 지나려면 설치·연결·
     싸피 체인이 다 갖춰져야 한다.

     같은 것을 「SC-12 작업실 문」의 `지갑이 없으면 큰 버튼이 설치로 바뀐다` 가
     본다. WalletNotice 자체는 방어로 남겨 두었다(들어간 뒤 연결이 끊길 수 있다). */
})

describe('SC-11 올리기 · 규격 검사', () => {
  it('짧은 변이 모자라면 몇 px 인지 말해준다', async () => {
    const file = await pngFile(512, 512)
    const r = await checkImage(file)
    expect(r.ok).toBe(false)
    expect(r.reason).toContain('512px')
    expect(r.reason).toContain(`${MIN_SIDE}px`)
  })

  it('규격을 만족하면 통과한다', async () => {
    const r = await checkImage(await pngFile(1280, 1024))
    expect(r.ok).toBe(true)
    expect(r.width).toBe(1280)
    expect(r.height).toBe(1024)
  })

  it('허용하지 않는 형식은 거부한다', async () => {
    const r = await checkImage(new File(['x'], 'a.gif', { type: 'image/gif' }))
    expect(r.ok).toBe(false)
    expect(r.reason).toMatch(/PNG/)
  })
})

/* 만들고 나면 갈림길을 물어본다.
 *
 * **지갑이 없는 환경이라 진짜 생성은 못 돌린다.** 그래서 캔버스에 결과를
 * 직접 물려서 그 자리만 본다 — 여기서 확인할 것은 생성이 아니라 「올릴지
 * 보관할지」를 묻느냐다.
 *
 * 이게 없으면 조용히 깨진다. 예전처럼 「출품하기」 하나만 남아도 화면은
 * 멀쩡히 그려지고, 안 올리기로 한 사람이 방금 만든 게 어디 갔는지 모르게 된다. */
describe('SC-13 만든 뒤 — 올릴지 보관할지', () => {
  const RESULT = {
    jobId: 'j1',
    status: 'done',
    workId: '1127',
    mediumUrl: '/x.webp',
    width: 1024,
    height: 1024,
  } as const

  function renderDone() {
    return renderWithProviders(
      <Canvas
        phase="done"
        label=""
        progress={100}
        etaSec={null}
        error={null}
        result={RESULT}
        onRetry={() => {}}
        onPublish={() => {}}
      />,
      { route: '/studio' },
    )
  }

  it('둘 다 내놓는다 — 올리기와 보관함에 두기', async () => {
    renderDone()
    expect(screen.getByText('이 그림 올리시겠습니까')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '올리기' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '보관함에 두기' })).toBeInTheDocument()
  })

  it('보관함을 고르면 어디로 갔는지 말해준다 — 그걸 모르는 게 문제였다', async () => {
    const user = userEvent.setup()
    renderDone()
    await user.click(screen.getByRole('button', { name: '보관함에 두기' }))

    expect(screen.getByText(/보관함에 담아뒀습니다/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '내 작품에서 보기' })).toHaveAttribute(
      'href',
      '/me/works',
    )
  })
})

/* 업로드는 스튜디오 밖이다. 두 입구가 같은 걸음으로 합류하는지를 본다 */
describe('SC-11 업로드 창구', () => {
  it('스튜디오에서 넘어오면 파일을 다시 안 고르게 한다', async () => {
    renderWithProviders(<UploadPage />, { route: '/upload?work=1127' })

    expect(
      await screen.findByText('스튜디오에서 만든 그림', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    // 이미 서버에 있는 그림이다. 드롭존을 띄우면 내려받아 다시 올리라는 말이 된다
    expect(screen.queryByText(/끌어다 놓으세요/)).toBeNull()
    expect(screen.getByRole('button', { name: '올리기' })).toBeInTheDocument()
  })

  it('그냥 들어오면 파일을 받는다', async () => {
    renderWithProviders(<UploadPage />, { route: '/upload' })
    expect(await screen.findByText(/끌어다 놓으세요/, {}, { timeout: 4000 })).toBeInTheDocument()
  })

  it('넘어온 그림을 못 찾으면 막다른 길로 두지 않는다', async () => {
    renderWithProviders(<UploadPage />, { route: '/upload?work=999999' })
    expect(await screen.findByText(/찾지 못했습니다/, {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.getByText(/끌어다 놓으세요/)).toBeInTheDocument()
  })
})

/** 화면에 떠 있는 화풍 칸. `Chip` 은 role="button" 이라 둘 다 걸린다 */
const STYLE_NAMES = ['사실적', '애니', '일러스트', '수채화', '3D 렌더', '그래픽', '픽셀아트']
const shownStyles = () =>
  STYLE_NAMES.filter((n) => screen.queryByRole('button', { name: n }) !== null)

describe('SC-14 분류 확인', () => {
  /* 전에는 확신도가 낮으면 후보 셋을 열어 고르게 했다. 대표 스타일은
     **어느 리그에서 겨룰지**를 정하는 값이라, 고를 수 있으면 다들 이길 만한
     리그를 고른다 — 명세가 걱정한 레이팅 세탁이다. 1순위로 확정한다 */
  it('확신도가 낮아도 고르게 하지 않는다 — 1순위로 확정한다', async () => {
    // 픽스처에서 1003 은 확신도가 낮게 나오게 해뒀다
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1003' })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })
    // 판정 하나만 걸린다. 나머지 화풍은 화면에 없다
    expect(shownStyles()).toHaveLength(1)
  })

  it('차단이면 올릴 수 없다', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1019' })
    expect(
      await screen.findByText('올릴 수 없는 작품입니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '출품하기' })).toBeDisabled()
  })

  it('경계면 사람이 본다고 알려주되 올리는 건 막지 않는다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1007' })
    expect(
      await screen.findByText('사람이 한 번 더 봅니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()

    /* 제목은 두 경로 모두 필수다. **경계 판정이 막는 것과 제목이 비어서 잠기는 것은
       다른 일**이라, 제목을 채운 뒤에 버튼이 열리는지 본다 */
    await user.type(screen.getByLabelText('제목'), '젖은 골목')
    expect(screen.getByRole('button', { name: '출품하기' })).toBeEnabled()
  })

  /* **모델·프롬프트가 미리 채워져야 한다.**
   *
   * 전에는 두 칸이 빈 채로 떴다. 스튜디오에서 만든 그림은 프롬프트와 모델이 이미
   * 서버에 있는데(`artwork_generation_metadata`) 화면이 안 읽었다. 사용자는 자기가 쓴
   * 것을 확인할 수도 고칠 수도 없었고, 그대로 등록하면 서버에 null 이 가서
   * 「모델·프롬프트가 반영이 안 된다」로 보였다.
   *
   * 값의 출처는 `GET /api/works/:id` 의 `prompt` 다 — **주인은 공개 범위와 무관하게
   * 본문을 받는다**(`ArtworkCatalogService.forOwner`). */
  it('스튜디오에서 온 그림은 모델·프롬프트가 미리 채워져 있다', async () => {
    server.use(
      http.get(`${API_BASE}/works/2000`, () =>
        HttpResponse.json({
          data: {
            workId: '2000',
            title: '내 그림',
            mediumUrl: 'https://example.test/m.png',
            originalUrl: null,
            width: 1024,
            height: 1024,
            creator: { userId: '1', nickname: '나', profileImage: null, isMentor: false },
            styleId: '1',
            styleName: '사실적',
            subStyleIds: [],
            hashtags: [],
            description: null,
            rating: null,
            matchCount: 0,
            winRate: null,
            styleRank: null,
            // **private 인데 본문이 온다.** 주인이라서다
            prompt: { visibility: 'private', text: 'a sleeping cat', model: 'sdxl-base' },
            status: 'approved',
            isHidden: true,
            isMine: true,
            createdAt: new Date().toISOString(),
          },
        }),
      ),
      http.get(`${API_BASE}/studio/works/2000/classification`, () =>
        HttpResponse.json({
          data: {
            primary: { styleId: '1', confidence: 0.92 },
            candidates: [],
            secondary: [],
            tags: [],
            safety: { verdict: 'pass', reason: null },
            styleChangeLeft: 1,
          },
        }),
      ),
    )

    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=2000' })

    expect(await screen.findByLabelText('프롬프트', {}, { timeout: 4000 })).toHaveValue(
      'a sleeping cat',
    )
    expect(screen.getByLabelText('모델')).toHaveValue('sdxl-base')
  })

  /* **분석이 끝나기 전에 등록 화면에 온 경우.**
   *
   * 생성된 작품은 `ANALYSIS_PENDING` 으로 만들어지고 분석이 끝나야 `ACTIVE` 가 된다.
   * 그 사이 `GET /api/works/{id}` 는 **404** 다. 그런데 화면은 그림이 나오자마자
   * 「올리기」를 눌러 여기로 온다 — 2026-09-23 실측으로 그 틈이 26초였다.
   *
   * 전에는 그동안 그림 자리가 비고 모델·프롬프트도 빈 채로 떴다. 보관함 줄에 같은
   * 값이 다 있으므로 그걸로 그린다. */
  it('분석이 안 끝나 상세가 404 여도 그림과 프롬프트가 나온다', async () => {
    server.use(
      http.get(`${API_BASE}/works/2001`, () =>
        HttpResponse.json({ code: 'RESOURCE_NOT_FOUND', message: '' }, { status: 404 }),
      ),
      http.get(`${API_BASE}/studio/creations`, () =>
        HttpResponse.json({
          data: [
            {
              workId: '2001',
              mediumUrl: 'https://example.test/pending.png',
              width: 1024,
              height: 1024,
              prompt: 'a duck on a lake',
              modelName: 'sdxl-lightning-4',
              createdAt: new Date().toISOString(),
              submitted: false,
            },
          ],
        }),
      ),
      http.get(`${API_BASE}/studio/works/2001/classification`, () =>
        HttpResponse.json({
          data: {
            // 분석 전이라 대표 화풍을 아직 모른다. 그래도 화면은 떠야 한다
            primary: null,
            candidates: [],
            secondary: [],
            tags: [],
            safety: { verdict: 'pass', reason: null },
            styleChangeLeft: 1,
          },
        }),
      ),
    )

    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=2001' })

    expect(await screen.findByLabelText('프롬프트', {}, { timeout: 4000 })).toHaveValue(
      'a duck on a lake',
    )
    expect(screen.getByLabelText('모델')).toHaveValue('sdxl-lightning-4')
    const shown = screen.getAllByRole('img', { hidden: true })
    expect(shown.some((el) => el.getAttribute('src') === 'https://example.test/pending.png')).toBe(
      true,
    )
  })

  it('AI 가 확신하면 스타일을 고를 수 없다 — 여기서 바꾸게 두면 분류가 장식이 된다', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })

    // 판정 칩 하나만 있고 고를 수 있는 다른 스타일이 없다
    expect(screen.queryByText('다른 스타일로 바꾸기')).toBeNull()
    expect(shownStyles()).toHaveLength(1)
  })

  /* 규칙은 라벨 옆 물음표에 접어 둔다. 칸 밑에 회색 줄로 깔아 두면
     고르는 자리가 설명하는 자리가 된다 */
  it('나중에 고칠 수 있다는 것은 물음표 안에 있다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })

    // 접혀 있다
    expect(screen.queryByRole('tooltip')).toBeNull()

    await user.click(screen.getByRole('button', { name: '대표 스타일 설명' }))
    // 글이 여러 조각으로 쪼개져 있어서 말풍선 전체를 읽는다
    expect(screen.getByRole('tooltip').textContent).toMatch(/내 작품에서 1번 고칠 수 있습니다/)
  })

  /* **무엇으로 분류됐는지가 반드시 적혀 있어야 한다.** 확인 화면에 와서
     화풍 이름을 모르면 확인할 것이 없다. 확신이 낮아도 이름은 적고,
     대신 낮다는 것을 옆에 말한다 — 그래도 고칠 수는 없다 */
  it('확신이 낮아도 정해진 화풍 이름을 적는다', async () => {
    // 픽스처에서 1003 은 확신도가 낮게 나온다
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1003' })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })

    expect(shownStyles()).toHaveLength(1)
    expect(screen.getByText('확신이 낮습니다')).toBeInTheDocument()
  })

  it('고른 그림도 넘어온 작품도 없으면 올리기로 보낸다', () => {
    useUploadDraft.getState().clear()
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review' })
    expect(screen.getByText('올릴 그림이 없습니다')).toBeInTheDocument()
  })
})

/* 파일로 올리는 길은 **실제로 구현된 API** 를 탄다.
 * `POST /api/works` → PUT presigned → `POST /api/works/{id}/upload-complete`.
 * 목이 세 걸음을 그대로 받으므로 걸음이 빠지면 여기서 걸린다. */
describe('SC-14 파일로 올리기 — presigned 3단계', () => {
  function seedDraft() {
    const file = new File([new Uint8Array([1, 2, 3])], '1280x1024.png', { type: 'image/png' })
    useUploadDraft.getState().set({
      file,
      previewUrl: 'blob:mock/draft',
      width: 1280,
      height: 1024,
    })
    return file
  }

  it('제목·프롬프트·모델이 다 있어야 올릴 수 있다 — 서버가 @NotBlank 로 막는다', async () => {
    const user = userEvent.setup()
    seedDraft()
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review' })

    await screen.findByLabelText('제목', {}, { timeout: 4000 })
    const submit = screen.getByRole('button', { name: '출품하기' })
    expect(submit).toBeDisabled()
    // 회색 버튼만 두면 왜 안 눌리는지 모른다
    expect(screen.getByText(/채우면 올릴 수 있습니다/)).toBeInTheDocument()

    await user.type(screen.getByLabelText('제목'), '젖은 골목')
    await user.type(screen.getByLabelText('프롬프트'), 'wet alley at dusk')
    expect(submit).toBeDisabled()

    await user.type(screen.getByLabelText('모델'), 'FLUX.1 dev')
    expect(submit).toBeEnabled()
  })

  /* 제목은 갤러리 카드와 작품 상세에 벽 라벨처럼 걸린다. 서버는 150자까지
     받지만 그만큼 들어오면 라벨이 아니라 설명문이 된다 */
  it('제목은 15자에서 끊는다', async () => {
    const user = userEvent.setup()
    seedDraft()
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review' })

    const title = await screen.findByLabelText('제목', {}, { timeout: 4000 })
    await user.type(title, '열여섯글자를넘겨서써봅니다정말로')

    expect((title as HTMLInputElement).value).toHaveLength(15)
    expect(screen.getByText('15 / 15')).toBeInTheDocument()
  })

  it('출품하면 준비 → 저장소 PUT → 완료 세 걸음을 밟는다', async () => {
    const user = userEvent.setup()
    seedDraft()

    const seen: string[] = []
    let prepared: Record<string, unknown> | null = null
    let putContentType: string | null = null

    server.use(
      http.post(`${API_BASE}/works`, async ({ request }) => {
        seen.push('prepare')
        prepared = (await request.json()) as Record<string, unknown>
        return HttpResponse.json({
          data: {
            workId: '9001',
            status: 'UPLOAD_PENDING',
            upload: {
              method: 'PUT',
              url: 'http://storage.test/put/9001',
              expiresAt: new Date(Date.now() + 900000).toISOString(),
              requiredHeaders: { 'Content-Type': 'image/png' },
            },
          },
        })
      }),
      http.put('http://storage.test/put/:id', ({ request }) => {
        seen.push('put')
        putContentType = request.headers.get('Content-Type')
        return new HttpResponse(null, { status: 200 })
      }),
      http.post(`${API_BASE}/works/:id/upload-complete`, () => {
        seen.push('complete')
        return HttpResponse.json({
          data: {
            workId: '9001',
            status: 'ACTIVE',
            mediumUrl: '/x.webp',
            width: 1280,
            height: 1024,
          },
        })
      }),
    )

    const { router } = renderWithProviders(<UploadReviewPage />, { route: '/upload/review' })
    await screen.findByLabelText('제목', {}, { timeout: 4000 })

    await user.type(screen.getByLabelText('제목'), '젖은 골목')
    await user.type(screen.getByLabelText('프롬프트'), 'wet alley at dusk')
    await user.type(screen.getByLabelText('모델'), 'FLUX.1 dev')
    await user.click(screen.getByRole('button', { name: '출품하기' }))

    await waitFor(() => expect(seen).toEqual(['prepare', 'put', 'complete']))

    // 서버가 준 requiredHeaders 를 그대로 실어야 서명 검증을 통과한다
    expect(putContentType).toBe('image/png')

    expect(prepared).toMatchObject({
      title: '젖은 골목',
      prompt: 'wet alley at dusk',
      model: 'FLUX.1 dev',
      // 요청은 대문자 enum 이다. 응답의 소문자와 다르다
      promptVisibility: 'PUBLIC',
      file: { filename: '1280x1024.png', contentType: 'image/png' },
    })
    // 스타일 id 는 서버에서 Long 이다
    expect(typeof (prepared as { primaryStyleId: unknown }).primaryStyleId).toBe('number')

    await waitFor(() => expect(router.state.location.pathname).toBe('/me/works'))
  })

  /* 2단계가 깨졌을 때 **작품을 또 만들면 안 된다.**
     1단계에서 이미 `UPLOAD_PENDING` 행이 생겼기 때문에, 다시 누를 때
     `POST /works` 를 또 부르면 유령 작품이 하나씩 쌓인다. 계약이 그래서
     `upload-url` 재발급을 따로 뒀다. */
  it('저장소 PUT 이 실패하면 다시 누를 때 작품을 새로 만들지 않는다', async () => {
    const user = userEvent.setup()
    seedDraft()

    const seen: string[] = []
    let putAttempts = 0

    server.use(
      http.post(`${API_BASE}/works`, () => {
        seen.push('prepare')
        return HttpResponse.json({
          data: {
            workId: '9002',
            status: 'UPLOAD_PENDING',
            upload: {
              method: 'PUT',
              url: 'http://storage.test/put/9002',
              expiresAt: new Date(Date.now() + 900000).toISOString(),
              requiredHeaders: { 'Content-Type': 'image/png' },
            },
          },
        })
      }),
      http.post(`${API_BASE}/works/:id/upload-url`, ({ params }) => {
        seen.push(`reissue:${String(params['id'])}`)
        return HttpResponse.json({
          data: {
            workId: String(params['id']),
            status: 'UPLOAD_PENDING',
            upload: {
              method: 'PUT',
              url: 'http://storage.test/put/9002',
              expiresAt: new Date(Date.now() + 900000).toISOString(),
              requiredHeaders: { 'Content-Type': 'image/png' },
            },
          },
        })
      }),
      // 첫 번째 PUT 만 깨뜨린다. URL 만료를 흉내낸 것이다
      http.put('http://storage.test/put/:id', () => {
        putAttempts += 1
        seen.push('put')
        return new HttpResponse(null, { status: putAttempts === 1 ? 403 : 200 })
      }),
      http.post(`${API_BASE}/works/:id/upload-complete`, ({ params }) => {
        seen.push(`complete:${String(params['id'])}`)
        return HttpResponse.json({
          data: {
            workId: String(params['id']),
            status: 'ACTIVE',
            mediumUrl: '/x.webp',
            width: 1280,
            height: 1024,
          },
        })
      }),
    )

    const { router } = renderWithProviders(<UploadReviewPage />, { route: '/upload/review' })
    await screen.findByLabelText('제목', {}, { timeout: 4000 })

    await user.type(screen.getByLabelText('제목'), '젖은 골목')
    await user.type(screen.getByLabelText('프롬프트'), 'wet alley at dusk')
    await user.type(screen.getByLabelText('모델'), 'FLUX.1 dev')

    await user.click(screen.getByRole('button', { name: '출품하기' }))
    await screen.findByRole('alert')

    await user.click(screen.getByRole('button', { name: '출품하기' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/me/works'))

    // 준비는 한 번뿐. 두 번째는 같은 작품의 URL 재발급으로 이어간다
    expect(seen).toEqual(['prepare', 'put', 'reissue:9002', 'put', 'complete:9002'])
    expect(seen.filter((x) => x === 'prepare')).toHaveLength(1)
  })

  /* 작품 상세가 모델과 프롬프트를 보여주는데(§8.2) 적어 넣을 칸이 없었다.
     파일로 올린 작품은 영영 빈칸이었다. SC-11 「자진 신고」 */
  it('모델과 프롬프트를 여기서 받는다', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })

    expect(screen.getByPlaceholderText('이 그림을 만든 프롬프트')).toBeInTheDocument()
    expect(screen.getByPlaceholderText('FLUX.1 dev')).toBeInTheDocument()

    // 칸만 두고 범위를 안 물으면 적는 순간 공개가 된다. 프롬프트는 팔 수도 있다
    for (const label of ['공개', '판매', '비공개']) {
      expect(screen.getByRole('button', { name: label })).toBeInTheDocument()
    }
  })

  it('판매를 고를 때만 가격을 묻는다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })

    expect(screen.queryByLabelText('프롬프트 판매 가격')).toBeNull()
    await user.click(screen.getByRole('button', { name: '판매' }))
    expect(screen.getByLabelText('프롬프트 판매 가격')).toBeInTheDocument()
  })

  /* **적은 것이 실제로 나가야 한다.** 전에는 workId 만 보내서 스타일도
     태그도 설명도 버려지고 있었다 — 화면만 있고 배선이 없었다 */
  /** 제목이 비어 있으면 잠근다. 무엇이 비었는지도 말한다 */
  it('스튜디오에서 올려도 제목이 없으면 출품할 수 없다', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })

    expect(screen.getByLabelText('제목')).toHaveValue('')
    expect(screen.getByRole('button', { name: '출품하기' })).toBeDisabled()
    expect(screen.getByText(/제목을\(를\) 채우면 올릴 수 있습니다/)).toBeInTheDocument()
  })

  it('출품하면 적은 것을 같이 보내고, 내 작품으로 보낸다', async () => {
    const user = userEvent.setup()
    let sent: Record<string, unknown> | null = null
    server.use(
      http.post(`${API_BASE}/studio/works/:id/submit`, async ({ request }) => {
        sent = (await request.json()) as Record<string, unknown>
        return HttpResponse.json({ workId: '1000', submitted: true })
      }),
    )

    const { router } = renderWithProviders(<UploadReviewPage />, {
      route: '/upload/review?work=1000',
    })
    await screen.findByText('대표 스타일', {}, { timeout: 4000 })

    /* **두 칸은 이미 채워져 있다.** 스튜디오에서 만든 그림의 프롬프트·모델을 서버가
       주고 화면이 미리 넣는다. 고치려면 지우고 쓴다 — 예전에는 빈 칸에서 시작했고
       이 시험도 그 시절 동작을 적고 있었다 */
    const promptBox = screen.getByLabelText('프롬프트')
    const modelBox = screen.getByLabelText('모델')
    expect(promptBox).not.toHaveValue('')
    expect(modelBox).not.toHaveValue('')

    await user.clear(promptBox)
    await user.type(promptBox, '젖은 골목')
    await user.clear(modelBox)
    await user.type(modelBox, 'SDXL 1.0')
    /* **제목도 여기서 받는다.** 전에는 스튜디오 경로에만 이 칸이 없어서 작품 제목이
       생성 프롬프트 그대로였다 — 갤러리 카드에 영어 프롬프트가 걸렸다 */
    await user.type(screen.getByLabelText('제목'), '비 온 뒤')
    await user.click(screen.getByRole('button', { name: '출품하기' }))

    await waitFor(() => expect(sent).not.toBeNull())
    expect(sent).toMatchObject({
      title: '비 온 뒤',
      prompt: '젖은 골목',
      model: 'SDXL 1.0',
      promptVisibility: 'public',
    })

    /* 작품 상세로 보내면 갤러리에서 남의 그림을 보는 자리에 떨어진다.
       방금 낸 것이 목록에 들어갔는지가 안 보인다 */
    await waitFor(() => expect(router.state.location.pathname).toBe('/me/works'))
  })
})

/** jsdom 에도 canvas 가 없다. 최소 PNG 를 손으로 만든다.
 *  IHDR 에 폭·높이가 들어 있어서 Image 가 크기를 읽을 수 있다. */
async function pngFile(w: number, h: number): Promise<File> {
  const crc = (bytes: Uint8Array) => {
    let c = ~0
    for (const b of bytes) {
      c ^= b
      for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1))
    }
    return ~c >>> 0
  }
  const chunk = (type: string, data: Uint8Array) => {
    const name = new TextEncoder().encode(type)
    const body = new Uint8Array(name.length + data.length)
    body.set(name)
    body.set(data, name.length)
    const out = new Uint8Array(8 + data.length + 4)
    new DataView(out.buffer).setUint32(0, data.length)
    out.set(body, 4)
    new DataView(out.buffer).setUint32(8 + data.length, crc(body))
    return out
  }

  const ihdr = new Uint8Array(13)
  const dv = new DataView(ihdr.buffer)
  dv.setUint32(0, w)
  dv.setUint32(4, h)
  ihdr[8] = 8
  ihdr[9] = 0

  const sig = new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10])
  const parts = [sig, chunk('IHDR', ihdr), chunk('IEND', new Uint8Array(0))]
  const total = parts.reduce((n, p) => n + p.length, 0)
  const bytes = new Uint8Array(total)
  let at = 0
  for (const p of parts) {
    bytes.set(p, at)
    at += p.length
  }

  return new File([bytes], `${w}x${h}.png`, { type: 'image/png' })
}

/* 2026-09-23 피드백. 「올리기」가 업로드 1단계(확인 화면)로 보냈는데, 거기는
   「이 그림 올릴 건가요」를 한 번 더 묻는 자리다 — 방금 올리기를 누른 사람에게는
   이미 답한 질문이다. 제목·설명·프롬프트를 적는 칸은 2단계에 있다.

   ⚠ `Canvas` 로는 못 본다. **그 컴포넌트는 아무 데서도 안 그려진다** — 실제
   화면은 `ChatStage`(대화형)와 이 결과 지면이다. */
describe('올리기가 가는 곳', () => {
  it('결과 화면의 올리기는 적는 칸으로 곧장 간다', async () => {
    // 목의 보관함에 미출품 건이 넷 있다. 그중 하나를 골라 연다
    const item = studioCreations.find((c) => !c.submitted)!
    renderWithProviders(<StudioResultPage />, {
      route: `/studio/result?work=${item.workId}`,
    })

    const link = await screen.findByRole('link', { name: '올리기' }, { timeout: 4000 })
    expect(link.getAttribute('href')).toMatch(/^\/upload\/review\?work=/)
  })
})
