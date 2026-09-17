import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { renderWithProviders } from '@/test/renderWithProviders'
import StudioCreatePage from '@/pages/StudioCreatePage'
import UploadPage from '@/pages/UploadPage'
import UploadReviewPage from '@/pages/UploadReviewPage'
import { Canvas } from '@/features/studio/ui/Canvas'
import { checkImage, MIN_SIDE } from '@/features/studio/model/imageCheck'

/* 스튜디오 통합 테스트.
 *
 * 브라우저로 끝까지 돌려보며 확인한 것을 고정한다.
 * 지갑이 없는 환경이므로 생성 흐름은 「지갑이 필요합니다」에서 멈추는 것까지 본다.
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

/* 작업실에는 문이 하나 있다 — 들어가기 전에 잔액·단가·지갑을 보여준다.
   지갑이 없는 환경이라 매번 열리므로, 안을 보는 테스트는 문을 지나서 시작한다 */
async function openStudio() {
  const user = userEvent.setup()
  renderWithProviders(<StudioCreatePage />, { route: '/studio' })
  await user.click(await screen.findByRole('button', { name: '들어가기' }, { timeout: 4000 }))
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

  it('막지는 않는다 — 들어가기는 늘 열려 있다', async () => {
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

  it('프롬프트가 비면 보낼 수 없다', async () => {
    const user = await openStudio()
    await screen.findByLabelText('생성 모델', {}, { timeout: 4000 })

    const send = screen.getByRole('button', { name: '생성하기' })
    expect(send).toBeDisabled()

    await user.type(screen.getByRole('textbox', { name: '' }), '골목')
    await waitFor(() => expect(send).toBeEnabled())
  })

  it('지갑이 없으면 설치 안내가 뜬다 — 둘러보기는 된다고 같이 말한다', async () => {
    await openStudio()
    expect(
      await screen.findByText(/MetaMask 가 필요합니다/, {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByText(/둘러보기와 투표는 지갑 없이 됩니다/)).toBeInTheDocument()
  })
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

describe('SC-14 분류 확인', () => {
  it('확신도가 낮으면 후보를 제시한다', async () => {
    // 픽스처에서 1003 은 확신도가 낮게 나오게 해뒀다
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1003' })
    expect(await screen.findByText(/확실하지 않습니다/, {}, { timeout: 4000 })).toBeInTheDocument()
  })

  it('차단이면 올릴 수 없다', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1019' })
    expect(
      await screen.findByText('올릴 수 없는 작품입니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '리그에 올리기' })).toBeDisabled()
  })

  it('경계면 사람이 본다고 알려주되 올리는 건 막지 않는다', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1007' })
    expect(
      await screen.findByText('사람이 한 번 더 봅니다', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '리그에 올리기' })).toBeEnabled()
  })

  it('AI 가 확신하면 스타일을 고를 수 없다 — 여기서 바꾸게 두면 분류가 장식이 된다', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    await screen.findByText(/확신도/, {}, { timeout: 4000 })

    // 판정 칩 하나만 있고 고를 수 있는 다른 스타일이 없다
    expect(screen.queryByText('다른 스타일로 바꾸기')).toBeNull()
    expect(screen.queryByRole('button', { name: '수채·회화' })).toBeNull()
  })

  it('나중에 고칠 수 있다는 것은 알려준다 — 여기서가 아니라 내 작품에서', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    expect(
      await screen.findByText(/내 작품에서 1번 고칠 수 있습니다/, {}, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  it('AI 가 판단하지 못하면 직접 고르고, 변경 횟수를 쓰지 않는다', async () => {
    // 픽스처에서 1005 는 분류 실패로 떨어진다
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1005' })
    expect(
      await screen.findByText('AI 가 판단하지 못했습니다. 직접 골라주세요', {}, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByText('직접 고른 것은 변경 횟수에 포함되지 않습니다')).toBeInTheDocument()
    // 여덟 개가 다 열린다
    expect(screen.getByRole('button', { name: '수채·회화' })).toBeInTheDocument()
  })

  it('해시태그가 쌍 뽑기에 영향을 주지 않는다고 적어둔다 — 도배 방지', async () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review?work=1000' })
    expect(
      await screen.findByText(/쌍 뽑기에는 영향이 없습니다/, {}, { timeout: 4000 }),
    ).toBeInTheDocument()
  })

  it('work 없이 들어오면 스튜디오로 안내한다', () => {
    renderWithProviders(<UploadReviewPage />, { route: '/upload/review' })
    expect(screen.getByText('확인할 작품이 없습니다')).toBeInTheDocument()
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
