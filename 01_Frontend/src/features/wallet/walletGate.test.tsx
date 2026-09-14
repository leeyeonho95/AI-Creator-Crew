import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, act } from '@testing-library/react'
import { WalletRequired } from './ui/WalletRequired'

/* 가입·로그인 지갑 게이트 (B안, 2026-09-14 팀 결정).
 *
 * 배포 환경에서 실제로 문제가 되는 건 "설치했는데 안내가 뜬다"와 "폰에서 영영 못 뚫는다"
 * 두 가지다. 둘 다 여기서 잡는다. */

function installWallet() {
  ;(window as unknown as { ethereum: unknown }).ethereum = { request: vi.fn() }
}

function uninstallWallet() {
  delete (window as unknown as { ethereum?: unknown }).ethereum
}

describe('WalletRequired', () => {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
  })

  afterEach(() => {
    vi.useRealTimers()
    uninstallWallet()
  })

  it('지갑이 있으면 원래 화면을 그대로 보여준다', () => {
    installWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    expect(screen.getByText('계정 만들기')).toBeInTheDocument()
  })

  it('지갑이 없으면 원래 화면을 막고 설치 안내를 보여준다', () => {
    uninstallWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    act(() => void vi.advanceTimersByTime(300))

    expect(screen.queryByText('계정 만들기')).not.toBeInTheDocument()
    expect(screen.getByText('MetaMask가 필요합니다')).toBeInTheDocument()
  })

  /* 확장 프로그램 주입이 페이지 스크립트보다 늦는 경우가 있다. 바로 안내를 띄우면
     설치해 둔 사람에게 "설치하세요"가 번쩍이는데, 가입을 막는 화면이라 그게 곧 이탈이다. */
  it('판정이 끝나기 전에는 안내도 본문도 그리지 않는다', () => {
    uninstallWallet()
    const { container } = render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    expect(container).toBeEmptyDOMElement()
  })

  it('주입이 늦어도 ethereum#initialized가 오면 통과시킨다', () => {
    uninstallWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )

    act(() => {
      installWallet()
      window.dispatchEvent(new Event('ethereum#initialized'))
    })

    expect(screen.getByText('계정 만들기')).toBeInTheDocument()
    expect(screen.queryByText('MetaMask가 필요합니다')).not.toBeInTheDocument()
  })

  /* 유예를 넘겨 "없음"으로 확정한 뒤에 주입되는 경우. 구독을 끊어버리면 유저가
     직접 새로고침을 누르는 수밖에 없다 — 안내에 새로고침 버튼을 둔 이유이기도 하지만,
     자동으로 풀리는 쪽이 맞다. */
  it('미설치로 확정한 뒤에 주입돼도 자동으로 통과시킨다', () => {
    uninstallWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    act(() => void vi.advanceTimersByTime(300))
    expect(screen.getByText('MetaMask가 필요합니다')).toBeInTheDocument()

    act(() => {
      installWallet()
      window.dispatchEvent(new Event('ethereum#initialized'))
    })

    expect(screen.getByText('계정 만들기')).toBeInTheDocument()
  })

  it('데스크톱에는 설치 링크와 새로고침 버튼을 준다', () => {
    uninstallWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    act(() => void vi.advanceTimersByTime(300))

    expect(screen.getByRole('link', { name: 'MetaMask 설치하기' })).toHaveAttribute(
      'href',
      'https://metamask.io/download/',
    )
    // 설치해도 열려 있던 탭에는 주입되지 않는다. 새로고침 경로가 없으면 막힌 채로 끝난다.
    expect(screen.getByRole('button', { name: /새로고침/ })).toBeInTheDocument()
  })
})
