import { useCallback, useEffect, useState } from 'react'
import type { Address } from 'viem'
import {
  SSAFY_CHAIN_ID_DECIMAL,
  WalletRejectedError,
  WalletRequestPendingError,
  getConnectedAddress,
  getCurrentChainId,
  requestAccounts,
  revokeWalletPermissions,
  subscribeToAccountsChanged,
  subscribeToChainChanged,
  switchToSsafyChain,
  watchCrewAsset,
} from '@/shared/lib/wallet'
import { CHAIN_RPC_URL, CREW_TOKEN_ADDRESS } from '@/shared/config/chain'

/* 지갑 연결 상태. 가입·로그인 게이트가 쓴다 (B안, 2026-09-14 팀 결정).
 *
 * 설치 여부는 useWalletInstalled 가 본다. 이 훅은 그 다음 — **실제로 주소를 얻는
 * 단계**를 맡는다. 계정이 만들어지려면 주소가 있어야 하기 때문이다
 * (users.wallet_address 가 NOT NULL, Jira -219).
 *
 * **연결은 반드시 버튼 클릭으로만 시작한다.** 페이지에 들어오자마자 부르면
 * MetaMask 가 스팸으로 보고 이후 요청까지 무시한다. 대신 마운트 시점에는
 * 팝업이 없는 eth_accounts 로 조용히 확인만 해서, 이미 승인해 둔 사람은
 * 버튼을 다시 누르지 않게 한다.
 */

export interface WalletConnection {
  address: Address | null
  chainId: number | null
  onSsafyChain: boolean
  /** 조용한 복원이 끝나기 전. 이 동안 "연결하세요"를 띄우면 잠깐 번쩍인다. */
  restoring: boolean
  busy: boolean
  /** 사용자에게 보여줄 메시지. 취소(4001)는 오류가 아니라 안내로 다룬다. */
  error: string | null
  connect: () => Promise<void>
  /** 화면에서 잊는다. 지갑 쪽 권한 철회는 되면 하고, 안 되면 넘어간다 */
  disconnect: () => Promise<void>
}

/**
 * @param enabled 지갑이 설치돼 있다고 판정된 뒤에만 true. 확장 주입이 늦는 경우가
 *   있어서, 설치 판정이 false→true 로 바뀌는 순간 조용한 복원을 다시 돌려야
 *   이미 승인해 둔 계정을 놓치지 않는다.
 */
export function useWalletConnection(enabled: boolean): WalletConnection {
  const [address, setAddress] = useState<Address | null>(null)
  const [chainId, setChainId] = useState<number | null>(null)
  const [restoring, setRestoring] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  // 새로고침 후 복원. 팝업 없는 조회만 쓴다.
  useEffect(() => {
    if (!enabled) return
    let alive = true
    void Promise.all([getConnectedAddress(), getCurrentChainId()])
      .then(([addr, chain]) => {
        if (!alive) return
        setAddress(addr)
        setChainId(chain)
      })
      .catch(() => {})
      .finally(() => {
        if (alive) setRestoring(false)
      })
    return () => {
      alive = false
    }
  }, [enabled])

  /* 유저가 지갑에서 직접 계정이나 네트워크를 바꾸는 경우. 구독하지 않으면 화면이
     옛 주소를 들고 있다가 엉뚱한 주소로 가입시킨다. */
  useEffect(() => {
    if (!enabled) return
    const offAccounts = subscribeToAccountsChanged((next) => {
      setAddress(next)
      if (!next) setError(null)
    })
    const offChain = subscribeToChainChanged((hex) => setChainId(Number.parseInt(hex, 16)))
    return () => {
      offAccounts()
      offChain()
    }
  }, [enabled])

  const connect = useCallback(async () => {
    setBusy(true)
    setError(null)
    try {
      const next = await requestAccounts()
      setAddress(next)

      // 다른 네트워크에 붙어 있으면 우리 컨트랙트가 아예 안 보인다.
      // 지갑에 싸피 체인이 없으면 switchToSsafyChain 이 추가 흐름으로 폴백한다.
      await switchToSsafyChain(CHAIN_RPC_URL)
      setChainId(await getCurrentChainId())

      // 안 하면 토큰을 받아도 MetaMask 에 안 보여서 "안 들어왔다"고 오해한다.
      // 유저가 거절해도 연결 자체는 성립하므로 실패를 삼킨다.
      if (CREW_TOKEN_ADDRESS) {
        await watchCrewAsset(CREW_TOKEN_ADDRESS).catch(() => false)
      }
    } catch (e) {
      if (e instanceof WalletRejectedError) {
        setError('지갑 연결을 취소했습니다. 계정을 만들려면 연결이 필요합니다.')
      } else if (e instanceof WalletRequestPendingError) {
        /* 실패가 아니라 **대기**다. 「다시 시도」라고 하면 안 된다 — 다시 눌러도
           같은 코드로 튕긴다. 그 창을 처리해야만 풀린다 */
        setError('MetaMask에 연결 요청이 이미 떠 있습니다. 확장 아이콘을 눌러 마저 진행해주세요.')
      } else {
        setError('지갑 연결에 실패했습니다. MetaMask를 확인하고 다시 시도해주세요.')
      }
    } finally {
      setBusy(false)
    }
  }, [])

  /* 연결 해제.
   *
   * **지갑을 끊는 API 는 없다.** 권한 철회를 시도하고, 지원하지 않는 지갑이면
   * 화면 상태만 비운다. 어느 쪽이든 이 사이트는 주소를 잊는다.
   *
   * 조용한 복원(eth_accounts)이 다음 마운트에서 다시 주소를 주워 올 수 있는데,
   * 철회가 성공하면 그 조회도 빈 배열을 돌려주므로 되살아나지 않는다. */
  const disconnect = useCallback(async () => {
    setBusy(true)
    try {
      await revokeWalletPermissions()
    } finally {
      setAddress(null)
      setChainId(null)
      setError(null)
      setBusy(false)
    }
  }, [])

  return {
    address,
    chainId,
    onSsafyChain: chainId === SSAFY_CHAIN_ID_DECIMAL,
    restoring,
    busy,
    error,
    connect,
    disconnect,
  }
}
