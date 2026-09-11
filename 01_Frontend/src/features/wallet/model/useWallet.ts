import { useCallback, useEffect, useState } from 'react'

/* 지갑.
 *
 * **가입 단계에 넣지 않는다. 토큰을 실제로 쓰는 순간에만 부른다.**
 * 가입에서 지갑을 요구하면 거기서 전부 이탈한다. 갤러리·투표·잔액 보기는
 * 지갑 없이 다 된다 — 버는 쪽은 오라클이 대신 호출하므로 유저가 개입하지
 * 않는다. 블록체인 2차 회신 B-2·B-5
 *
 * **가스 대납은 없앴다 (2026-09-11 확정).**
 * 예전에는 서버가 릴레이로 가스를 내주고 유저는 EIP-712 서명만 만들었다.
 * 이제 유저가 컨트랙트를 직접 호출한다 — 지갑이 트랜잭션을 보내고, 화면은
 * 영수증을 기다린 뒤 서버에 알린다.
 *
 * **싸피 체인은 `gasPrice = 0` 이다.** 잔액이 0 인 계정에서도 트랜잭션이
 * 나간다(체인 파트가 실제로 확인). 그래서 잔액 확인도, 「가스 부족」 처리도,
 * faucet 안내도 필요 없다. 넣으면 없는 문제를 설명하는 UI 가 된다.
 *
 * wagmi 를 쓰지 않는다. 지원 지갑이 MetaMask 하나고 호출 지점이 서너 곳이라
 * 이 훅 하나로 충분하다. 지갑을 더 붙이기로 하면 그때 다시 본다.
 */

/** 싸피 체인. 지갑에는 **16진수 문자열**로 넘겨야 한다 — 31221 을 그대로 주면 안 된다 */
export const CHAIN_ID = 31221
export const CHAIN_ID_HEX = '0x79f5'

/* 허가형 Besu 라 가스값이 0 이다. 값을 넣으면 체인이 거부한다.
 * 03_Chain/README 와 hardhat.config.js 의 `gasPrice: 0` 과 같은 값이어야 한다. */
const CHAIN_PARAMS = {
  chainId: CHAIN_ID_HEX,
  chainName: 'SSAFY',
  nativeCurrency: { name: 'Ether', symbol: 'ETH', decimals: 18 },
  rpcUrls: ['https://rpc.ssafy-blockchain.com'],
  // **`blockExplorerUrls` 를 아예 넣지 않는다.** 탐색기가 없다. 빈 배열을
  // 넣으면 지갑에 따라 「탐색기에서 보기」가 뜨고 눌렀을 때 죽은 링크가 된다.
  // 체인 파트 안내 그대로다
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

/** 체인이 트랜잭션을 되돌렸다. 지갑 문제가 아니라 컨트랙트 조건이 안 맞은 것 */
export class TxReverted extends Error {
  readonly hash: string
  constructor(hash: string) {
    super('거래가 처리되지 않았습니다')
    this.name = 'TxReverted'
    this.hash = hash
  }
}

/** 서버가 만들어 주는 호출 데이터. 프론트가 ABI 를 들고 인코딩하지 않는다.
 *
 *  인코딩을 양쪽에서 하면 인자 순서 하나만 달라져도 조용히 다른 함수를
 *  부르게 된다. 서버가 `to` 와 `data` 를 주고 우리는 그대로 보낸다. */
export interface TxRequest {
  to: string
  data: string
  /** 값을 보내는 호출이 아니면 없다 */
  value?: string
}

export interface Wallet {
  /** 지갑 확장이 아예 없는 경우. 설치 안내를 띄운다 */
  installed: boolean
  address: string | null
  chainId: number | null
  onChain: boolean
  busy: boolean
  connect: () => Promise<string>
  ensureChain: () => Promise<void>
  /** 트랜잭션을 보내고 **영수증까지 기다린 뒤** 해시를 준다 */
  sendTx: (tx: TxRequest) => Promise<string>
}

/** 영수증을 기다리는 간격과 한도.
 *
 *  허가형 체인이라 블록이 빨리 나오지만, 안 나올 때 영원히 기다리면 화면이
 *  「보내는 중」에서 멈춘다. 한도를 넘기면 해시를 들고 실패로 넘긴다. */
const POLL_MS = 1200
const POLL_LIMIT_MS = 90_000

/** 지갑에 CREW 토큰을 등록한다.
 *
 *  **MetaMask 는 모르는 ERC-20 을 자동으로 안 보여준다.** 이게 없으면 유저가
 *  보상을 받아도 지갑에 안 떠서 「안 들어왔다」고 생각한다. 체인 파트 권고.
 *
 *  🟡 CrewToken 주소는 배포 후에 온다. 오면 여기에 채우고 지갑 연결 직후
 *     한 번 부른다. 실패해도 흐름을 막지 않는다 — 등록은 편의 기능이다. */
export async function watchCrewAsset(address: string) {
  const p = provider()
  if (!p) return
  try {
    await p.request({
      method: 'wallet_watchAsset',
      params: [{ type: 'ERC20', options: { address, symbol: 'CREW', decimals: 18 } }],
    })
  } catch {
    // 거절해도 그만이다. 토큰은 이미 지갑에 있고 안 보일 뿐이다
  }
}

export function useWallet(): Wallet {
  const [address, setAddress] = useState<string | null>(null)
  const [chainId, setChainId] = useState<number | null>(null)
  const [busy, setBusy] = useState(false)

  const installed = provider() !== null

  /* 유저가 지갑에서 직접 계정이나 체인을 바꾸는 경우가 있다.
     구독하지 않으면 화면이 옛날 주소로 거래를 만들고 엉뚱한 계정에서 빠진다. */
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

  const ensureChain = useCallback(async () => {
    const p = provider()
    if (!p) throw new Error('지갑을 찾을 수 없습니다')
    try {
      await p.request({
        method: 'wallet_switchEthereumChain',
        params: [{ chainId: CHAIN_ID_HEX }],
      })
    } catch (e) {
      if (codeOf(e) === CHAIN_NOT_ADDED) {
        // 사내 체인이라 지갑에 등록돼 있을 리가 없다. 추가까지 제안한다
        await p.request({ method: 'wallet_addEthereumChain', params: [CHAIN_PARAMS] })
        return
      }
      if (codeOf(e) === USER_REJECTED) throw new WalletRejected()
      throw e
    }
  }, [])

  const sendTx = useCallback<Wallet['sendTx']>(
    async (tx) => {
      const p = provider()
      if (!p) throw new Error('지갑을 찾을 수 없습니다')
      const from = address ?? (await connect())

      setBusy(true)
      try {
        const hash = (await p.request({
          method: 'eth_sendTransaction',
          // gasPrice 를 넣지 않는다. 체인이 0 을 요구하고, 값을 주면 거부한다
          params: [{ from, to: tx.to, data: tx.data, ...(tx.value ? { value: tx.value } : {}) }],
        })) as string

        /* **영수증을 기다린다.** 해시만 받고 성공으로 처리하면, 되돌려진
           거래를 성공으로 알려 서버가 없는 결제를 기록한다. */
        const until = Date.now() + POLL_LIMIT_MS
        for (;;) {
          const r = (await p.request({
            method: 'eth_getTransactionReceipt',
            params: [hash],
          })) as { status?: string } | null

          if (r) {
            // status 는 16진수 문자열이다. '0x0' 이 실패다
            if (r.status === '0x0') throw new TxReverted(hash)
            return hash
          }
          if (Date.now() > until) throw new TxReverted(hash)
          await new Promise((res) => setTimeout(res, POLL_MS))
        }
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
    onChain: chainId === CHAIN_ID,
    busy,
    connect,
    ensureChain,
    sendTx,
  }
}
