import { act, render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { ScrollCue } from './ScrollCue'

/* 2026-09-23 피드백. 마스코트가 아래로 사라지고 나면 화면이 멈춘 것처럼 보여서,
   스크롤을 내려볼 이유를 주지 못했다. */

function scrollTo(y: number) {
  act(() => {
    Object.defineProperty(window, 'scrollY', { value: y, writable: true, configurable: true })
    window.dispatchEvent(new Event('scroll'))
  })
}

describe('랜딩 아래쪽 화살표', () => {
  it('마스코트가 나가기 전에는 안 보인다', () => {
    render(<ScrollCue show={false} />)
    expect(screen.getByRole('button', { hidden: true })).toHaveAttribute('aria-hidden', 'true')
  })

  it('마스코트가 나가면 보인다', () => {
    scrollTo(0)
    render(<ScrollCue show />)
    expect(screen.getByRole('button', { name: '아래로 내려 더 보기' })).toBeInTheDocument()
  })

  /* **한 번 내리면 끝이다.** 할 일을 이미 알아낸 사람에게 계속 가리키는 것은 잔소리다 */
  it('한 번 내리면 사라지고, 다시 올라와도 되살아나지 않는다', () => {
    scrollTo(0)
    render(<ScrollCue show />)

    scrollTo(200)
    expect(screen.getByRole('button', { hidden: true })).toHaveAttribute('aria-hidden', 'true')

    scrollTo(0)
    expect(screen.getByRole('button', { hidden: true })).toHaveAttribute('aria-hidden', 'true')
  })

  /* 몇 픽셀 흔들린 것으로 지우면, 관성 스크롤이 있는 기기에서 뜨자마자 사라진다 */
  it('몇 픽셀로는 안 지운다', () => {
    scrollTo(0)
    render(<ScrollCue show />)
    scrollTo(10)
    expect(screen.getByRole('button', { name: '아래로 내려 더 보기' })).toBeInTheDocument()
  })
})
