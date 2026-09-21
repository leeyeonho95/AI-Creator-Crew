import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { INTRO_SEEN_KEY, Intro } from './Intro'
import { INTRO_DONE_AT, INTRO_ENTER_AT, INTRO_REVEAL_AT } from './introTimeline'

function setReducedMotion(matches: boolean) {
  vi.stubGlobal(
    'matchMedia',
    vi.fn().mockReturnValue({
      matches,
      media: '(prefers-reduced-motion: reduce)',
      onchange: null,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      addListener: vi.fn(),
      removeListener: vi.fn(),
      dispatchEvent: vi.fn(),
    }),
  )
}

function openIntro() {
  return render(
    <Intro>
      <a href="/inside">전시장 보기</a>
    </Intro>,
  )
}

const curtain = () => screen.getByTestId('intro-curtain')
const cta = () => screen.getByTestId('intro-cta')

describe('아크크 입장 화면', () => {
  beforeEach(() => {
    sessionStorage.clear()
    setReducedMotion(false)
    vi.useFakeTimers()
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('문 앞에 서서 기다린다 — 누르기 전에는 아무것도 안 돈다', () => {
    openIntro()

    expect(curtain()).toHaveAttribute('data-phase', 'idle')
    expect(curtain().parentElement).toBe(document.body)
    expect(screen.getByTestId('intro-content')).toHaveAttribute('inert')
    expect(screen.getByTestId('intro-content')).toHaveAttribute('aria-hidden', 'true')
    expect(screen.getByRole('button', { name: '건너뛰기' })).toBeVisible()
  })

  // 들어가는 문이 둘이다. 손이 먼저 가는 쪽이 어느 쪽이든 열려야 한다
  it.each([
    ['마스코트', 'intro-mascot'],
    ['입장 버튼', 'intro-cta'],
  ])('%s 를 누르면 걷기 시작한다', (_name, testId) => {
    openIntro()

    fireEvent.click(screen.getByTestId(testId))

    expect(curtain()).toHaveAttribute('data-phase', 'walking')
    expect(screen.getByTestId('intro-content')).not.toHaveClass('intro-content--visible')
  })

  it('걷기 → 문 통과 → 빛 → 끝 순서로 넘어간다', () => {
    openIntro()
    fireEvent.click(cta())

    act(() => vi.advanceTimersByTime(INTRO_ENTER_AT - 1))
    expect(curtain()).toHaveAttribute('data-phase', 'walking')

    act(() => vi.advanceTimersByTime(1))
    expect(curtain()).toHaveAttribute('data-phase', 'entering')

    act(() => vi.advanceTimersByTime(INTRO_REVEAL_AT - INTRO_ENTER_AT))
    expect(curtain()).toHaveAttribute('data-phase', 'revealing')

    /* 커튼이 아직 있는데 홈이 먼저 뜬다. 뒤에서 같이 떠오르는 구간이다 */
    expect(screen.getByTestId('intro-content')).toHaveClass('intro-content--visible')
    expect(screen.getByTestId('intro-content')).toHaveAttribute('inert')
  })

  it('연출이 끝나면 커튼이 사라지고 이 탭에서 들어왔다고 기록한다', () => {
    openIntro()
    fireEvent.click(cta())

    act(() => vi.advanceTimersByTime(INTRO_DONE_AT))

    expect(screen.queryByTestId('intro-curtain')).not.toBeInTheDocument()
    expect(screen.getByTestId('intro-content')).not.toHaveAttribute('inert')
    expect(screen.getByTestId('intro-content')).not.toHaveAttribute('aria-hidden')
    expect(sessionStorage.getItem(INTRO_SEEN_KEY)).toBe('1')
  })

  it('두 번 눌러도 한 번만 간다', () => {
    openIntro()

    fireEvent.click(screen.getByTestId('intro-mascot'))
    fireEvent.click(screen.getByTestId('intro-cta'))

    // 두 벌이 걸렸다면 뒤늦은 setPhase 가 커튼을 다시 세운다
    act(() => vi.advanceTimersByTime(INTRO_DONE_AT * 2))
    expect(screen.queryByTestId('intro-curtain')).not.toBeInTheDocument()
  })

  it('앱 전체와 스크롤을 잠갔다가 건너뛰면 둘 다 되돌린다', () => {
    const appRoot = document.createElement('div')
    appRoot.id = 'root'
    document.body.append(appRoot)
    document.body.style.overflow = 'auto'
    const view = render(<Intro>전시장</Intro>, { container: appRoot })

    expect(appRoot.inert).toBe(true)
    expect(document.body.style.overflow).toBe('hidden')
    fireEvent.click(screen.getByRole('button', { name: '건너뛰기' }))
    expect(appRoot.inert).toBe(false)
    expect(document.body.style.overflow).toBe('auto')
    view.unmount()
    appRoot.remove()
    document.body.style.overflow = ''
  })

  it('걷는 도중에 건너뛰면 남은 타이머가 안 돈다', () => {
    openIntro()
    fireEvent.click(cta())
    act(() => vi.advanceTimersByTime(INTRO_ENTER_AT))

    fireEvent.click(screen.getByRole('button', { name: '건너뛰기' }))
    expect(screen.queryByTestId('intro-curtain')).not.toBeInTheDocument()

    /* 남은 타이머를 안 껐다면 뒤늦은 `setPhase('entering')` 가 도착해서
       이미 걷힌 커튼이 다시 선다. 실제로 이게 이 테스트의 전부다 */
    act(() => vi.advanceTimersByTime(INTRO_DONE_AT))
    expect(screen.queryByTestId('intro-curtain')).not.toBeInTheDocument()
    expect(sessionStorage.getItem(INTRO_SEEN_KEY)).toBe('1')
  })

  it('이 탭에서 이미 들어왔으면 다시 안 세운다', () => {
    sessionStorage.setItem(INTRO_SEEN_KEY, '1')
    openIntro()

    expect(screen.queryByTestId('intro-curtain')).not.toBeInTheDocument()
    expect(screen.getByTestId('intro-content')).not.toHaveAttribute('inert')
  })

  it('움직임을 끈 사람에게는 문을 안 세운다', () => {
    setReducedMotion(true)
    openIntro()

    expect(screen.queryByTestId('intro-curtain')).not.toBeInTheDocument()
    expect(screen.getByTestId('intro-content')).not.toHaveAttribute('inert')
  })

  it('미리보기는 실제 방문 기록을 안 건드린다', () => {
    sessionStorage.setItem(INTRO_SEEN_KEY, '0')
    const view = render(<Intro preview>미리보기</Intro>)
    expect(screen.getByTestId('intro-curtain')).toBeInTheDocument()
    fireEvent.click(cta())
    act(() => vi.advanceTimersByTime(INTRO_DONE_AT))
    expect(sessionStorage.getItem(INTRO_SEEN_KEY)).toBe('0')
    view.unmount()

    sessionStorage.setItem(INTRO_SEEN_KEY, '1')
    render(<Intro preview>미리보기</Intro>)
    expect(screen.getByTestId('intro-curtain')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '건너뛰기' }))
    expect(sessionStorage.getItem(INTRO_SEEN_KEY)).toBe('1')
  })
})
