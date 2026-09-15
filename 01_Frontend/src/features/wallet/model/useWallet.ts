import { useCallback, useEffect, useState } from 'react'
import type { Address, Hex } from 'viem'
import { CHAIN_RPC_URL, CREW_TOKEN_ADDRESS } from '@/shared/config/chain'
import {
  SSAFY_CHAIN_ID_DECIMAL,
  WalletRejectedError,
  buildSpendTransaction,
  findProvider,
  getConnectedAddress,
  getCurrentChainId,
  isUserRejectedError,
  isWalletInstalled,
  requestAccounts,
  subscribeToAccountsChanged,
  subscribeToChainChanged,
  switchToSsafyChain,
} from '@/shared/lib/wallet'

/* 지갑.
 *
 * **싸피 체인(31221) 을 쓴다.** 2026-09-10 에 Sepolia 에서 이전했다. 가스가 0 이라
 * faucet 이 필요 없고, 그래서 사용자가 컨트랙트를 직접 호출하는 구조가 성립한다.
 *
 * **가스 대납을 하지 않는다(2026-09-10).** 예전에는 서버가 EIP-712 서명을 받아
 * 대신 보냈는데(`/chain/sign-payload` → `/chain/relay`), 그 경로는 삭제됐다.
 * 쓰는 행위는 사용자가 자기 지갑으로 직접 컨트랙트를 호출한다.
 *
 * wagmi 를 쓰지 않는다. 지원 지갑이 MetaMask 하나고 서명 지점이 서너 곳이라
 * 이 훅 하나로 충분하다. 지갑을 더 붙이기로 하면 그때 다시 본다.
 *
 * 저수준 동작은 shared/lib/wallet.ts 에 있다. 여기는 React 상태만 얹는다.
 */

export const CHAIN_ID = SSAFY_CHAIN_ID_DECIMAL

/** 토큰 주소가 빌드에 안 들어온 경우. 배포 설정 문제라 사용자가 할 수 있는 일이 없다 */
export class TokenAddressMissingError extends Error {
  constructor() {
    super('토큰 주소가 설정되지 않았습니다')
    this.name = 'TokenAddressMissingError'
  }
}

/** 예전 이름을 쓰던 곳이 있어 남겨 둔다. 실체는 shared/lib 의 것 하나뿐이다 */
export { WalletRejectedError as WalletRejected }

export interface Wallet {
  /** 지갑 확장이 아예 없는 경우. 설치 안내를 띄운다 */
  installed: boolean
  address: Address | null
  chainId: number | null
  onSsafyChain: boolean
  busy: boolean
  connect: () => Promise<Address>
  ensureSsafyChain: () => Promise<void>
  /** `CrewToken.spend(amount, AI_STUDIO_GENERATE)` 를 사용자 지갑으로 보낸다.
   *
   *  **소각이다.** 운영자에게 가는 게 아니라 총발행량에서 빠진다 — 스튜디오 생성은
   *  받는 사람이 없는 소비라서 그렇다(기술 스펙 2-4).
   *
   *  반환값은 트랜잭션 해시다. 확정을 기다리지 않는다 — 블록이 10초라
   *  화면을 세워둘 이유가 없고, 확정 확인은 서버가 이벤트로 한다. */
  spend: (amount: number) => Promise<Hex>
}

export function useWallet(): Wallet {
  const [address, setAddress] = useState<Address | null>(null)
  const [chainId, setChainId] = useState<number | null>(null)
  const [busy, setBusy] = useState(false)

  const installed = isWalletInstalled()

  /* 유저가 지갑에서 직접 계정이나 체인을 바꾸는 경우가 있다.
     구독하지 않으면 화면이 옛날 주소를 들고 트랜잭션을 만든다. */
  useEffect(() => {
    // 지갑이 없으면 구독할 대상이 없을 뿐 오류가 아니다. 던지면 안내 화면도 못 그린다
    if (!findProvider()) return

    const offAccounts = subscribeToAccountsChanged(setAddress)
    const offChain = subscribeToChainChanged((hex) => setChainId(Number.parseInt(hex, 16)))

    // 이미 연결돼 있으면 조용히 되살린다. 팝업을 띄우지 않는 eth_accounts 를 쓴다
    void getConnectedAddress()
      .then(setAddress)
      .catch(() => {})
    void getCurrentChainId()
      .then(setChainId)
      .catch(() => {})

    return () => {
      offAccounts()
      offChain()
    }
  }, [])

  const connect = useCallback(async () => {
    setBusy(true)
    try {
      const next = await requestAccounts()
      setAddress(next)
      return next
    } finally {
      setBusy(false)
    }
  }, [])

  const ensureSsafyChain = useCallback(async () => {
    // 지갑에 싸피 체인이 없으면 추가까지 제안한다(내부에서 4902 를 처리한다)
    await switchToSsafyChain(CHAIN_RPC_URL)
  }, [])

  const spend = useCallback<Wallet['spend']>(
    async (amount) => {
      const provider = findProvider()
      if (!provider) throw new WalletRejectedError()
      if (!CREW_TOKEN_ADDRESS) throw new TokenAddressMissingError()

      const from = address ?? (await connect())

      setBusy(true)
      try {
        const tx = buildSpendTransaction(CREW_TOKEN_ADDRESS, from, amount)
        const hash = await provider.request({ method: 'eth_sendTransaction', params: [tx] })
        return hash as Hex
      } catch (e) {
        if (isUserRejectedError(e)) throw new WalletRejectedError()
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
    onSsafyChain: chainId === CHAIN_ID,
    busy,
    connect,
    ensureSsafyChain,
    spend,
  }
}
