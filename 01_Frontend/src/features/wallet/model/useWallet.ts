import { useCallback, useEffect, useState } from 'react'

/* 지갑.
 *
 * **가입 단계에 넣지 않는다. 토큰을 실제로 쓰는 순간에만 부른다.**
 * 가입에서 지갑을 요구하면 거기서 전부 이탈한다. 갤러리·투표·잔액 보기는
 * 지갑 없이 다 된다 — 버는 쪽은 오라클이 대신 호출하므로 서명이 없다.
 * 블록체인 2차 회신 B-2·B-5
 *
 * **가스는 서버가 대납한다.** 유저 지갑에 ETH 가 0 이어도 된다. 서명만 만든다.
 *
 * wagmi 를 쓰지 않는다. 지원 지갑이 MetaMask 하나고 서명 지점이 서너 곳이라
 * 이 훅 하나로 충분하다. 지갑을 더 붙이기로 하면 그때 다시 본다.
 */

/** Sepolia. 지갑에는 **16진수 문자열**로 넘겨야 한다 — 11155111 을 그대로 주면 안 된다 */
export const CHAIN_ID = 11155111
export const CHAIN_ID_HEX = '0xaa36a7'

const CHAIN_PARAMS = {
  chainId: CHAIN_ID_HEX,
  chainName: 'Sepolia',
  nativeCurrency: { name: 'Sepolia Ether', symbol: 'ETH', decimals: 18 },
  rpcUrls: ['https://ethereum-sepolia-rpc.publicnode.com'],
  blockExplorerUrls: ['https://sepolia.etherscan.io'],
}

/** 지갑이 거절했을 때 오는 코드. 실패로 다루되 화면에 사과문을 띄우지 않는다 */
const USER_REJECTED = 4001
/** 지갑에 그 체인이 등록돼 있지 않다 */
const CHAIN_NOT_ADDED = 4902

interface Eip1193 {
  request: (args: { method: string; params?: unknown[] }) => Promise<unknown>
  on?: (event: string, handler: (...args: never[]) => void) => void
  removeListener?: (event: string, handler: (...args: never[]) => void) => void
}

function provider(): Eip1193 | null {
  const w = window as unknown as { ethereum?: Eip1193 }
  return w.ethereum ?? null
}

function codeOf(e: unknown): number | null {
  if (typeof e === 'object' && e !== null && 'code' in e) {
    const c = (e as { code: unknown }).code
    if (typeof c === 'number') return c
  }
  return null
}

export class WalletRejected extends Error {
  constructor() {
    super('지갑에서 취소했습니다')
    this.name = 'WalletRejected'
  }
}

export interface Wallet {
  /** 지갑 확장이 아예 없는 경우. 설치 안내를 띄운다 */
  installed: boolean
  address: string | null
  chainId: number | null
  onSepolia: boolean
  busy: boolean
  connect: () => Promise<string>
  ensureSepolia: () => Promise<void>
  signTypedData: (payload: {
    domain: unknown
    types: unknown
    primaryType: string
    message: unknown
  }) => Promise<string>
}

export function useWallet(): Wallet {
  const [address, setAddress] = useState<string | null>(null)
  const [chainId, setChainId] = useState<number | null>(null)
  const [busy, setBusy] = useState(false)

  const installed = provider() !== null

  /* 유저가 지갑에서 직접 계정이나 체인을 바꾸는 경우가 있다.
     구독하지 않으면 화면이 옛날 주소로 서명을 만들고 검증이 실패한다. */
  useEffect(() => {
    const p = provider()
    if (!p?.on) return

    const onAccounts = (...args: never[]) => {
      const list = args[0] as unknown as string[]
      setAddress(list?.[0] ?? null)
    }
    const onChain = (...args: never[]) => {
      const hex = args[0] as unknown as string
      setChainId(Number.parseInt(hex, 16))
    }

    p.on('accountsChanged', onAccounts)
    p.on('chainChanged', onChain)

    // 이미 연결돼 있으면 조용히 되살린다. 팝업을 띄우지 않는 eth_accounts 를 쓴다
    void p
      .request({ method: 'eth_accounts' })
      .then((r) => setAddress((r as string[])[0] ?? null))
      .catch(() => {})
    void p
      .request({ method: 'eth_chainId' })
      .then((r) => setChainId(Number.parseInt(r as string, 16)))
      .catch(() => {})

    return () => {
      p.removeListener?.('accountsChanged', onAccounts)
      p.removeListener?.('chainChanged', onChain)
    }
  }, [])

  const connect = useCallback(async () => {
    const p = provider()
    if (!p) throw new Error('지갑을 찾을 수 없습니다')
    setBusy(true)
    try {
      const list = (await p.request({ method: 'eth_requestAccounts' })) as string[]
      const next = list[0]
      if (!next) throw new WalletRejected()
      setAddress(next)
      return next
    } catch (e) {
      if (codeOf(e) === USER_REJECTED) throw new WalletRejected()
      throw e
    } finally {
      setBusy(false)
    }
  }, [])

  const ensureSepolia = useCallback(async () => {
    const p = provider()
    if (!p) throw new Error('지갑을 찾을 수 없습니다')
    try {
      await p.request({
        method: 'wallet_switchEthereumChain',
        params: [{ chainId: CHAIN_ID_HEX }],
      })
    } catch (e) {
      if (codeOf(e) === CHAIN_NOT_ADDED) {
        // 지갑에 Sepolia 가 없으면 추가까지 제안한다
        await p.request({ method: 'wallet_addEthereumChain', params: [CHAIN_PARAMS] })
        return
      }
      if (codeOf(e) === USER_REJECTED) throw new WalletRejected()
      throw e
    }
  }, [])

  const signTypedData = useCallback<Wallet['signTypedData']>(
    async (payload) => {
      const p = provider()
      if (!p) throw new Error('지갑을 찾을 수 없습니다')
      const from = address ?? (await connect())

      setBusy(true)
      try {
        // 서버가 준 payload 를 손대지 않고 그대로 넘긴다.
        // 필드 하나만 바꿔도 서버 검증이 실패한다
        const sig = await p.request({
          method: 'eth_signTypedData_v4',
          params: [from, JSON.stringify(payload)],
        })
        return sig as string
      } catch (e) {
        if (codeOf(e) === USER_REJECTED) throw new WalletRejected()
        throw e
      } finally {
        setBusy(false)
      }
    },
    [address, connect],
  )

  return {
    installed,
    address,
    chainId,
    onSepolia: chainId === CHAIN_ID,
    busy,
    connect,
    ensureSepolia,
    signTypedData,
  }
}
