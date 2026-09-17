import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, act } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { WalletRequired } from './ui/WalletRequired'
import { WalletConnectNudge } from './ui/WalletConnectNudge'

/* 가입·로그인 지갑 게이트 (B안, 2026-09-14 팀 결정).
 *
 * 배포 환경에서 실제로 문제가 되는 건 "설치했는데 안내가 뜬다"와 "폰에서 영영 못 뚫는다"
 * 두 가지다. 둘 다 여기서 잡는다. */

/** 설치만 된 상태 — 아직 승인한 계정이 없다(eth_accounts 가 빈 배열). */
function installWallet() {
  ;(window as unknown as { ethereum: unknown }).ethereum = {
    request: vi.fn().mockImplementation(({ method }: { method: string }) => {
      if (method === 'eth_accounts') return Promise.resolve([])
      if (method === 'eth_chainId') return Promise.resolve('0x79f5')
      return Promise.resolve(null)
    }),
    on: vi.fn(),
    removeListener: vi.fn(),
  }
}

/** 설치 + 이미 승인된 계정이 있는 상태. 새로고침 후 복원되는 경로다. */
function installConnectedWallet() {
  ;(window as unknown as { ethereum: unknown }).ethereum = {
    request: vi.fn().mockImplementation(({ method }: { method: string }) => {
      if (method === 'eth_accounts') return Promise.resolve([TEST_ADDRESS])
      if (method === 'eth_chainId') return Promise.resolve('0x79f5')
      return Promise.resolve(null)
    }),
    on: vi.fn(),
    removeListener: vi.fn(),
  }
}

const TEST_ADDRESS = '0xAbC0000000000000000000000000000000000001'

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

  it('이미 연결된 지갑이 있으면 원래 화면을 그대로 보여준다', async () => {
    installConnectedWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    expect(await screen.findByText('계정 만들기')).toBeInTheDocument()
  })

  /* 설치는 했지만 아직 계정을 승인하지 않은 상태. 여기서 통과시키면 주소 없이
     계정이 만들어져 B안이 무너진다. */
  it('설치만 되고 연결이 안 됐으면 연결 안내에서 막는다', async () => {
    installWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    expect(await screen.findByText('지갑을 연결해주세요')).toBeInTheDocument()
    expect(screen.queryByText('계정 만들기')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '지갑 연결하기' })).toBeInTheDocument()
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

  it('주입이 늦어도 ethereum#initialized가 오면 통과시킨다', async () => {
    uninstallWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )

    act(() => {
      installConnectedWallet()
      window.dispatchEvent(new Event('ethereum#initialized'))
    })

    expect(await screen.findByText('계정 만들기')).toBeInTheDocument()
    expect(screen.queryByText('MetaMask가 필요합니다')).not.toBeInTheDocument()
  })

  /* 유예를 넘겨 "없음"으로 확정한 뒤에 주입되는 경우. 구독을 끊어버리면 유저가
     직접 새로고침을 누르는 수밖에 없다 — 안내에 새로고침 버튼을 둔 이유이기도 하지만,
     자동으로 풀리는 쪽이 맞다. */
  it('미설치로 확정한 뒤에 주입돼도 자동으로 통과시킨다', async () => {
    uninstallWallet()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )
    act(() => void vi.advanceTimersByTime(300))
    expect(screen.getByText('MetaMask가 필요합니다')).toBeInTheDocument()

    act(() => {
      installConnectedWallet()
      window.dispatchEvent(new Event('ethereum#initialized'))
    })

    expect(await screen.findByText('계정 만들기')).toBeInTheDocument()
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

/* 연결 버튼을 눌렀을 때 실제로 무엇을 부르는지. 순서가 틀리면 다른 체인에서
   서명하거나, 토큰이 지갑에 안 보이거나, 취소를 오류로 표시하게 된다. */
describe('WalletRequired — 연결 동작', () => {
  function installWithCalls(overrides: Record<string, unknown> = {}) {
    const calls: string[] = []
    let approved = false
    ;(window as unknown as { ethereum: unknown }).ethereum = {
      request: vi.fn(async ({ method }: { method: string }) => {
        calls.push(method)
        if (method in overrides) {
          const v = overrides[method]
          if (v instanceof Error) throw v
          return v
        }
        if (method === 'eth_requestAccounts') {
          approved = true
          return [TEST_ADDRESS]
        }
        if (method === 'eth_accounts') return approved ? [TEST_ADDRESS] : []
        if (method === 'eth_chainId') return '0x79f5'
        return null
      }),
      on: vi.fn(),
      removeListener: vi.fn(),
    }
    return calls
  }

  afterEach(() => {
    delete (window as unknown as { ethereum?: unknown }).ethereum
  })

  it('연결하면 계정 승인 → 싸피 체인 전환 순서로 부르고 본문을 연다', async () => {
    const user = userEvent.setup()
    const calls = installWithCalls()
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )

    await user.click(await screen.findByRole('button', { name: '지갑 연결하기' }))

    expect(await screen.findByText('계정 만들기')).toBeInTheDocument()
    // 체인 전환이 계정 승인보다 먼저 가면 지갑이 아직 잠겨 있어 실패한다.
    expect(calls.indexOf('eth_requestAccounts')).toBeLessThan(
      calls.indexOf('wallet_switchEthereumChain'),
    )
  })

  /* 유저가 팝업에서 취소한 것은 장애가 아니다. 사과문 대신 다시 시도할 수 있게 둔다. */
  it('지갑에서 취소하면(4001) 안내만 띄우고 본문은 열지 않는다', async () => {
    const user = userEvent.setup()
    installWithCalls({ eth_requestAccounts: Object.assign(new Error('rejected'), { code: 4001 }) })
    render(
      <WalletRequired>
        <p>계정 만들기</p>
      </WalletRequired>,
    )

    await user.click(await screen.findByRole('button', { name: '지갑 연결하기' }))

    expect(await screen.findByText(/취소했습니다/)).toBeInTheDocument()
    expect(screen.queryByText('계정 만들기')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: '지갑 연결하기' })).toBeEnabled()
  })
})

/* 네브바 지갑 버튼.
 *
 * **왜 있어야 하나** — 로그인 뒤 계정에 주소를 붙이는 일은 자동이지만
 * (`useLinkWallet`), 그건 **이미 연결해 둔** 지갑만 조용히 읽는다.
 * 한 번도 연결한 적 없으면 아무 일도 안 일어나고, 사용자는 스튜디오에
 * 들어가서야 막힌 걸 안다. 그 자리를 이 버튼이 메운다.
 */
describe('네브바 지갑 버튼', () => {
  beforeEach(() => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
  })
  afterEach(() => {
    vi.useRealTimers()
    uninstallWallet()
  })

  it('지갑이 없으면 설치로 보낸다', async () => {
    uninstallWallet()
    render(<WalletConnectNudge />)

    const link = await screen.findByRole('link', { name: '지갑 설치' })
    expect(link).toHaveAttribute('href', expect.stringContaining('metamask.io'))
  })

  it('설치만 돼 있으면 연결 버튼이 선다', async () => {
    installWallet()
    render(<WalletConnectNudge />)
    expect(await screen.findByRole('button', { name: '지갑 연결' })).toBeInTheDocument()
  })

  /* **이미 연결한 사람에게는 아무것도 안 보인다.** 다 된 일을 네브바에 계속
     띄우면 여섯 화면 내내 자리만 먹는다 */
  it('이미 연결돼 있으면 아무것도 안 그린다', async () => {
    installConnectedWallet()
    const { container } = render(<WalletConnectNudge />)

    await act(async () => {
      await Promise.resolve()
    })
    expect(screen.queryByRole('button', { name: '지갑 연결' })).toBeNull()
    expect(container.textContent).toBe('')
  })
})
