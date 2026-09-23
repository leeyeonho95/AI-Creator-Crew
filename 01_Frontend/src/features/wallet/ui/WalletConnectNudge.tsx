import { useWalletInstalled } from '../model/useWalletInstalled'
import { useWalletConnection } from '../model/useWalletConnection'
import { METAMASK_DOWNLOAD_URL } from '@/shared/lib/wallet'

/* 네브바에 서는 지갑 연결 버튼.
 *
 * **연결한 사람에게는 아무것도 안 보인다.** 다 된 일을 네브바에 계속 띄우면
 * 여섯 화면 내내 자리만 먹는다.
 *
 * ── 왜 버튼이 필요한가 ────────────────────────────────────
 *
 * 로그인 뒤에 계정으로 주소를 붙이는 일은 이미 자동이다(`useLinkWallet`, dev).
 * 그런데 그건 **이미 연결해 둔 지갑**만 조용히 읽는다(`eth_accounts`).
 * 한 번도 연결한 적이 없으면 읽을 게 없어서 아무 일도 안 일어나고,
 * 사용자는 스튜디오에 들어가서야 막힌 걸 안다.
 *
 * 그 자리를 여기서 메운다. **연결은 반드시 클릭으로만 시작한다** —
 * 페이지에 들어오자마자 부르면 MetaMask 가 스팸으로 보고 이후 요청까지
 * 무시한다(useWalletConnection 주석 참조).
 *
 * 판정 중(installed === null)에는 그리지 않는다. 설치한 사람에게
 * 「설치하세요」가 한 번 번쩍이는 게 제일 나쁘다.
 */
export function WalletConnectNudge() {
  const installed = useWalletInstalled()
  const wallet = useWalletConnection(installed === true)

  if (installed === null) return null

  if (installed === false) {
    return (
      <a
        href={METAMASK_DOWNLOAD_URL}
        target="_blank"
        rel="noreferrer"
        className="whitespace-nowrap text-sm text-accent underline underline-offset-4"
      >
        지갑 설치
      </a>
    )
  }

  // 복원이 끝나기 전에 띄우면 이미 연결한 사람에게 한 번 번쩍인다
  if (wallet.restoring || wallet.address) return null

  return (
    /* **실패를 말하지 않으면 「눌러도 아무것도 안 나온다」가 된다.**
     *
     * `connect()` 는 취소·전환 실패를 잡아서 `error` 에 담는데, 이 버튼은
     * 그걸 아무 데도 안 그렸다. 내 정보 화면(`WalletStatus`)에만 있었다.
     * 그래서 네브바에서 누른 사람은 팝업이 안 뜨면 — 이미 뜬 요청이 밀려
     * 있거나(MetaMask 가 -32002 로 거절한다) 창이 뒤에 가려졌거나 —
     * 눌리기는 했는지조차 알 수 없었다.
     *
     * 네브바라 자리가 없으므로 버튼 아래에 띄운다(`Hint` 와 같은 방식). */
    <div className="relative">
      <button
        type="button"
        onClick={() => void wallet.connect()}
        disabled={wallet.busy}
        className="whitespace-nowrap text-sm text-accent underline underline-offset-4 disabled:opacity-50"
      >
        {wallet.busy ? '지갑 창 확인' : '지갑 연결'}
      </button>

      {wallet.error && (
        <span
          role="alert"
          className="absolute right-0 top-full z-30 mt-2 w-64 rounded-sm border border-line-2 bg-surface px-3 py-2 text-left text-xs leading-snug text-alert shadow-[0_2px_10px_rgba(46,37,33,0.14)]"
        >
          {wallet.error}
        </span>
      )}
    </div>
  )
}
