import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ENTRANCE_SEEN_KEY, Entrance } from './Entrance'
import { useEffect } from 'react'

vi.mock('./EntranceStage', () => ({
  EntranceStage: ({ onReady }: { onReady: () => void }) => {
    useEffect(onReady, [onReady])
    return <div data-testid="entrance-3d-stage" />
  },
}))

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

function openEntrance() {
  return render(
    <Entrance>
      <a href="/inside">전시장 보기</a>
    </Entrance>,
  )
}

describe('Acrew entrance animation', () => {
  beforeEach(() => {
    sessionStorage.clear()
    setReducedMotion(false)
    vi.useFakeTimers()
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('locks the landing content while the first-visit curtain is playing', () => {
    openEntrance()

    expect(screen.getByTestId('entrance-curtain')).toHaveAttribute('data-phase', 'approach')
    expect(screen.getByTestId('entrance-curtain').parentElement).toBe(document.body)
    expect(screen.getByTestId('entrance-content')).toHaveAttribute('inert')
    expect(screen.getByTestId('entrance-content')).toHaveAttribute('aria-hidden', 'true')
    expect(screen.getByRole('button', { name: '건너뛰기' })).toBeVisible()
  })

  it('holds the completed logo, then reveals the landing while keeping it inert', () => {
    openEntrance()

    act(() => vi.advanceTimersByTime(8900))
    expect(screen.getByTestId('entrance-curtain')).toHaveAttribute('data-phase', 'approach')
    act(() => vi.advanceTimersByTime(100))

    expect(screen.getByTestId('entrance-curtain')).toHaveAttribute('data-phase', 'reveal')
    expect(screen.getByTestId('entrance-content')).toHaveClass('entrance-content--visible')
    expect(screen.getByTestId('entrance-content')).toHaveAttribute('inert')
    expect(screen.getByTestId('entrance-content')).toHaveAttribute('aria-hidden', 'true')
  })

  it('locks the entire app and scrolling, then restores both when skipped', () => {
    const appRoot = document.createElement('div')
    appRoot.id = 'root'
    document.body.append(appRoot)
    document.body.style.overflow = 'auto'
    const view = render(<Entrance>전시장</Entrance>, { container: appRoot })

    expect(appRoot.inert).toBe(true)
    expect(document.body.style.overflow).toBe('hidden')
    fireEvent.click(screen.getByRole('button', { name: '건너뛰기' }))
    expect(appRoot.inert).toBe(false)
    expect(document.body.style.overflow).toBe('auto')
    view.unmount()
    appRoot.remove()
    document.body.style.overflow = ''
  })

  it('unlocks after the logo hold and records the session entrance', () => {
    openEntrance()

    act(() => vi.advanceTimersByTime(9850))

    expect(screen.queryByTestId('entrance-curtain')).not.toBeInTheDocument()
    expect(screen.getByTestId('entrance-content')).not.toHaveAttribute('inert')
    expect(screen.getByTestId('entrance-content')).not.toHaveAttribute('aria-hidden')
    expect(sessionStorage.getItem(ENTRANCE_SEEN_KEY)).toBe('1')
  })

  it('skips immediately and unlocks the landing', () => {
    openEntrance()

    fireEvent.click(screen.getByRole('button', { name: '건너뛰기' }))

    expect(screen.queryByTestId('entrance-curtain')).not.toBeInTheDocument()
    expect(screen.getByTestId('entrance-content')).not.toHaveAttribute('inert')
    expect(sessionStorage.getItem(ENTRANCE_SEEN_KEY)).toBe('1')
  })

  it('does not replay after the entrance was seen in this session', () => {
    sessionStorage.setItem(ENTRANCE_SEEN_KEY, '1')
    openEntrance()

    expect(screen.queryByTestId('entrance-curtain')).not.toBeInTheDocument()
    expect(screen.getByTestId('entrance-content')).not.toHaveAttribute('inert')
  })

  it('does not animate for people who prefer reduced motion', () => {
    setReducedMotion(true)
    openEntrance()

    expect(screen.queryByTestId('entrance-curtain')).not.toBeInTheDocument()
    expect(screen.getByTestId('entrance-content')).not.toHaveAttribute('inert')
  })

  it('replays in preview mode without changing the normal site session', () => {
    sessionStorage.setItem(ENTRANCE_SEEN_KEY, '0')
    const view = render(<Entrance preview>미리보기</Entrance>)
    expect(screen.getByTestId('entrance-curtain')).toBeInTheDocument()
    act(() => vi.advanceTimersByTime(9850))
    expect(sessionStorage.getItem(ENTRANCE_SEEN_KEY)).toBe('0')
    view.unmount()
    sessionStorage.setItem(ENTRANCE_SEEN_KEY, '1')
    render(<Entrance preview>미리보기</Entrance>)
    expect(screen.getByTestId('entrance-curtain')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '건너뛰기' }))
    expect(sessionStorage.getItem(ENTRANCE_SEEN_KEY)).toBe('1')
  })

  it('mounts the 3D stage instead of the old flat painter', () => {
    openEntrance()

    expect(screen.getByTestId('entrance-3d-stage')).toBeInTheDocument()
    expect(document.querySelector('.entrance-painter')).toBeNull()
  })
})
