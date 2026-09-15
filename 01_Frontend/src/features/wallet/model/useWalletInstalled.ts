import { useEffect, useState } from 'react'
import { isWalletInstalled } from '@/shared/lib/wallet'

/* MetaMask 설치 여부 판정. 가입·로그인 게이트가 쓴다 (B안, 2026-09-14 팀 결정).
 *
 * 두 가지를 동시에 피해야 한다.
 *
 *   ① 설치한 사람에게 "설치하세요"가 번쩍이는 것
 *      확장 주입이 페이지 스크립트보다 늦는 경우가 있다. 가입을 막는 화면이라
 *      그 깜빡임이 그대로 이탈이 된다.
 *   ② 설치 안 한 사람이 백지를 보는 것
 *      ①을 피하려고 오래 기다리면 이쪽이 터진다. 실제로 3초를 기다려 봤더니
 *      가입 링크를 누른 사람이 3초 동안 빈 화면을 봤다 — 그게 더 나쁘다.
 *
 * 그래서 이렇게 나눈다.
 *   - 첫 렌더에 이미 주입돼 있으면(거의 전부) 기다리지 않고 바로 통과시킨다.
 *     MetaMask 는 document_start 에 주입하므로 React 가 그릴 땐 이미 있다.
 *   - 없으면 짧게만 기다렸다가 "없음"으로 확정한다.
 *   - 확정 뒤에도 ethereum#initialized 구독은 유지한다. 늦게 주입되면 그때
 *     자동으로 통과시킨다 — 유저가 새로고침을 안 눌러도 된다.
 *
 * null = 아직 판정 중. AdminOnly 가 isLoading 에 null 을 돌려주는 것과 같다.
 */

/** 미설치로 확정하기 전 유예. 눈에 띄지 않을 만큼 짧게 — 진짜 늦은 주입은 이벤트가 잡는다. */
const INJECTION_GRACE_MS = 300

export function useWalletInstalled(): boolean | null {
  const [installed, setInstalled] = useState<boolean | null>(() =>
    isWalletInstalled() ? true : null,
  )

  useEffect(() => {
    // 있다고 확정된 뒤에는 더 볼 것이 없다. 사라지는 경우는 다루지 않는다
    // (확장을 끄면 새로고침이 따라온다).
    if (installed === true) return

    const recheck = () => setInstalled(isWalletInstalled())

    // 확정 여부와 무관하게 계속 듣는다 — 늦은 주입을 놓치면 새로고침 말고는 길이 없다.
    window.addEventListener('ethereum#initialized', recheck)
    const timer = installed === null ? setTimeout(recheck, INJECTION_GRACE_MS) : undefined

    return () => {
      window.removeEventListener('ethereum#initialized', recheck)
      if (timer !== undefined) clearTimeout(timer)
    }
  }, [installed])

  return installed
}
