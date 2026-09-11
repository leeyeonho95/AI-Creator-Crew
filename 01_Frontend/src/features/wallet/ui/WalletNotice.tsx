import type { Wallet } from '../model/useWallet'

/* 지갑 상태 한 줄.
 *
 * **막을 때가 아니라 알려줄 때만 보인다.** 연결이 정상이면 아무것도 안 뜬다 —
 * 잘 되고 있다는 메시지는 화면만 어지럽힌다.
 *
 * 지갑이 없어도 갤러리·투표·잔액 보기는 다 된다. 여기서만 필요하다.
 * 블록체인 2차 회신 B-5
 */

export function WalletNotice({ wallet }: { wallet: Wallet }) {
  if (!wallet.installed) {
    return (
      <Bar>
        만들려면 MetaMask 가 필요합니다.{' '}
        <a
          href="https://metamask.io/download/"
          target="_blank"
          rel="noreferrer noopener"
          className="text-accent underline underline-offset-4"
        >
          설치하기
        </a>
        <span className="text-mute"> · 둘러보기와 투표는 지갑 없이 됩니다</span>
      </Bar>
    )
  }

  if (wallet.address && !wallet.onChain) {
    // 사내 체인이라 지갑에 등록돼 있을 리가 없다. 추가까지 제안한다고 말해둔다
    return <Bar>다른 네트워크에 연결돼 있습니다. 만들 때 싸피 체인으로 전환을 요청합니다</Bar>
  }

  if (!wallet.address) {
    /* 가스비 얘기를 먼저 한다. 「지갑 연결」이라고만 하면 돈이 든다고 생각한다.
       대납은 없어졌지만 싸피 체인은 gasPrice 가 0 이라 결과는 같다 —
       유저가 내는 돈은 없다. 다만 이제 서명이 아니라 거래 승인이다 */
    return <Bar>만들 때 지갑에서 거래를 한 번 승인합니다. 수수료는 들지 않습니다</Bar>
  }

  return null
}

function Bar({ children }: { children: React.ReactNode }) {
  return <p className="rounded-sm bg-sunken px-3 py-2 text-center text-xs text-ink-2">{children}</p>
}
