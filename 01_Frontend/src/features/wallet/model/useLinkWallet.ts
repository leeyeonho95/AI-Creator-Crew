import { useEffect, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { ApiError } from '@/shared/api/client'
import { meQueryKey } from '@/features/account/model/session'
import type { Me } from '@/shared/api/schema'
import { getConnectedAddress, subscribeToAccountsChanged } from '@/shared/lib/wallet'
import { linkWallet } from '../api/linkWallet'
import { balanceQueryKey } from '../api/balance'

/* 로그인은 됐는데 계정에 지갑 주소가 아직 없는 상태를 메운다.
 *
 * **자동으로 한 번만 부른다.** 사용자에게 버튼을 누르게 하지 않는다 — 이미
 * 연결해 둔 지갑이 있으면 주소를 계정에 붙이는 건 의식할 일이 아니다.
 * 팝업도 뜨지 않는다(eth_accounts 는 조용하다).
 *
 * **연결된 지갑이 없으면 아무 일도 안 한다.** 가입 앞을 막던 게이트를 걷어내서
 * (2026-09-18) 지갑 없는 계정이 정상 상태가 됐다. 연결은 네브바의
 * `WalletConnectNudge` 가 권하고, 붙는 순간 여기가 알아서 보낸다.
 *
 * 실패해도 **화면을 막지 않는다.** 주소가 없으면 토큰을 못 받을 뿐이고,
 * 갤러리·투표는 그대로 된다. 다음 로그인 때 다시 시도된다.
 */

type LinkState = 'idle' | 'linking' | 'linked' | 'failed'

/* 이 페이지 세션에서 이미 보낸 주소. **컴포넌트 밖에 둔다.**
 *
 * useRef 로 막으면 훅 인스턴스마다 따로 세어서 뚫린다 — StrictMode 는 개발에서
 * 이펙트를 두 번 돌리고, 레이아웃이 두 번 마운트되는 경우도 있다. 같은 주소로
 * 두 번 보내면 서버 계약상 멱등(204)이라 사고는 아니지만 보낼 이유가 없다.
 *
 * "이 주소는 이미 제출했다"는 컴포넌트가 아니라 페이지에 속한 사실이다. */
const submitted = new Set<string>()

export interface LinkWalletResult {
  state: LinkState
  /** 사용자에게 보여줄 문장. 실패했을 때만 값이 있다 */
  error: string | null
}

export function useLinkWallet(me: Me | null): LinkWalletResult {
  const qc = useQueryClient()
  const [state, setState] = useState<LinkState>('idle')
  const [error, setError] = useState<string | null>(null)
  const [address, setAddress] = useState<string | null>(null)

  const needsLink = me != null && me.walletAddress == null

  /* 주소를 **구독한다.** 한 번만 읽으면 페이지가 뜬 뒤에 지갑을 연결한 경우를
     놓친다 — 잠금 해제나 계정 전환도 마찬가지다. 그러면 주소가 영영 안 붙는다. */
  useEffect(() => {
    let alive = true

    // 팝업 없이 조용히 읽는다. 지갑이 없거나 잠겨 있으면 null 이고, 그건 오류가 아니다
    void getConnectedAddress()
      .then((a) => {
        if (alive) setAddress(a)
      })
      .catch(() => {})

    // 지갑이 없으면 구독할 대상이 없을 뿐이다. 던지지 않는다
    const off = subscribeToAccountsChanged((a) => setAddress(a))

    return () => {
      alive = false
      off()
    }
  }, [])

  useEffect(() => {
    if (!needsLink || !address) return
    if (submitted.has(address)) return

    submitted.add(address)
    setState('linking')
    setError(null)

    let alive = true
    void (async () => {
      try {
        await linkWallet(address)
        if (!alive) return
        setState('linked')
        // 서버가 저장한 값을 다시 읽는다 — 정규화 결과가 정본이다
        void qc.invalidateQueries({ queryKey: meQueryKey })
        /* **잔액도 다시 묻는다.** 주소가 붙기 전에는 서버가 「모른다」를 줬고
           (`ChainTokenBalanceAdapter` 가 `users.wallet_address` 를 본다), 그 값이
           캐시에 남아 있으면 지갑을 연결해도 잔액이 계속 「—」다. 스튜디오는 그 값으로
           비용을 그리므로 사용자는 연결이 안 된 줄 안다 */
        void qc.invalidateQueries({ queryKey: balanceQueryKey })
      } catch (e) {
        /* **실패한 주소는 다시 보낼 수 있게 둔다.** 한 번 넣고 안 빼면 잠깐
           끊긴 것만으로 이 페이지에서는 영영 안 붙는다 — 지갑을 다시 연결해도
           아무 일이 안 일어난다 */
        submitted.delete(address)
        if (!alive) return
        setState('failed')
        setError(messageOf(e))
      }
    })()

    return () => {
      alive = false
    }
  }, [needsLink, address, qc])

  return { state, error }
}

/** 서버 코드를 사용자 말로 옮긴다. 모르는 코드는 조용히 넘긴다 —
 *  지갑 연결 실패로 화면에 영어 예외를 띄울 이유가 없다 */
function messageOf(e: unknown): string | null {
  if (!(e instanceof ApiError)) return null

  switch (e.code) {
    case 'WALLET_ALREADY_LINKED':
      return '이 지갑은 다른 계정에 연결돼 있습니다. 다른 지갑을 쓰거나 원래 계정으로 로그인해주세요'
    case 'WALLET_MISMATCH':
      // 지갑을 바꾸는 건 데모 범위 밖이다. 왜 막히는지는 알려준다
      return '이 계정에는 이미 다른 지갑이 연결돼 있습니다'
    case 'VALIDATION_ERROR':
      return '지갑 주소 형식이 올바르지 않습니다'
    default:
      /* **모르는 코드도 말은 한다.** null 로 두면 화면이 그릴 것이 없어 실패가
         통째로 조용해진다 — 지갑은 붙은 것처럼 보이고 계정에는 주소가 없다 */
      return '지갑을 계정에 연결하지 못했습니다. 잠시 뒤 새로고침해주세요'
  }
}
