import type { ReactNode } from 'react'
import { Button } from '@/shared/ui/Button'
import { METAMASK_DOWNLOAD_URL } from '@/shared/lib/wallet'
import { useWalletInstalled } from '../model/useWalletInstalled'
import { useWalletConnection } from '../model/useWalletConnection'

/* 지갑 없이는 가입·로그인을 진행시키지 않는다. (B안, 2026-09-14 팀 결정)
 *
 * 아크크에서 지갑 없이 되는 일은 둘러보기와 투표뿐이다. 작품 등록·스튜디오 생성·
 * 멘토링·프롬프트 거래는 전부 유저 본인 서명이 필요해서 기술적으로 불가능하다
 * (WorkRegistry 는 창작자 주소가 0 이면 등록 자체를 거부한다).
 *
 * 두 관문을 차례로 통과해야 한다.
 *   ① 설치        window.ethereum 이 있는가
 *   ② 연결        주소를 실제로 얻었는가 — 계정에 묶을 값이다 (Jira -219)
 *
 * ②를 여기서 끝내는 이유는 **지갑 없는 계정이 만들어지면 그 계정은 토큰을 한 개도
 * 받을 수 없기 때문**이다. `claimSessionReward(address voter, ...)` 처럼 컨트랙트가
 * 주소를 인자로 받아서, 주소가 없으면 호출 자체가 성립하지 않는다.
 *
 * ⚠ 2026-09-15 정정 (가상용님 지적). 예전 주석은 "나가기 전에 주소를 확보해두면
 *   OAuth 요청에 실어 보낼 수 있다" 고 적었는데 **틀렸다.** 실제 OAuth 는
 *   `GET /api/auth/{provider}/login` 으로 브라우저를 통째로 보내는 리다이렉트라
 *   요청 본문이 없다 — 실어 보낼 자리가 없다.
 *
 *   주소는 복귀한 뒤에 따로 보낸다. 리다이렉트로 돌아오면 페이지가 새로 뜨지만
 *   `eth_accounts` 가 팝업 없이 주소를 복원하므로(getConnectedAddress) 사용자를
 *   다시 귀찮게 하지 않는다.
 *
 * 데스크톱 웹만 대상으로 한다 (2026-09-14 결정).
 *
 * ⚠ 이건 안내일 뿐이다. 브라우저에서 우회할 수 있다. 진짜 보장은 BE 가
 *    walletAddress 를 받아 저장하는 것이다 — Jira -219.
 *    현재 `GET /api/users/me` 응답에 walletAddress 가 없어서(백엔드 계약 확인,
 *    2026-09-15) 게이트가 받아낸 주소를 보낼 곳이 아직 없다.
 */

export function WalletRequired({ children }: { children: ReactNode }) {
  const installed = useWalletInstalled()
  const wallet = useWalletConnection(installed === true)

  // 판정 전에 안내를 띄우면 이미 갖춘 사람에게 한 번 번쩍인다.
  if (installed === null) return null
  if (!installed) return <InstallGuide />
  if (wallet.restoring) return null
  if (!wallet.address) return <ConnectGuide wallet={wallet} />

  return <>{children}</>
}

function InstallGuide() {
  return (
    <Shell
      title="MetaMask가 필요합니다"
      lead="아크크는 작품 등록과 토큰을 블록체인에 기록합니다. 계정을 만들려면 지갑이 있어야 합니다."
    >
      <a href={METAMASK_DOWNLOAD_URL} target="_blank" rel="noreferrer noopener" className="block">
        <Button block>MetaMask 설치하기</Button>
      </a>
      {/* 확장 프로그램은 설치해도 열려 있던 탭에는 주입되지 않는다. */}
      <Button block variant="ghost" onClick={() => window.location.reload()}>
        설치했습니다 · 새로고침
      </Button>
      <p className="text-xs text-mute">설치 후 이 페이지를 새로고침하면 이어서 진행됩니다.</p>
    </Shell>
  )
}

function ConnectGuide({ wallet }: { wallet: ReturnType<typeof useWalletConnection> }) {
  return (
    <Shell
      title="지갑을 연결해주세요"
      lead="계정에 지갑 주소를 함께 저장합니다. 연결할 때 수수료는 들지 않습니다."
    >
      {/* 페이지 진입만으로 부르면 MetaMask 가 스팸으로 취급한다. 반드시 클릭으로. */}
      <Button block disabled={wallet.busy} onClick={() => void wallet.connect()}>
        {wallet.busy ? '연결하는 중' : '지갑 연결하기'}
      </Button>
      {wallet.error && <p className="text-sm text-accent">{wallet.error}</p>}
      <p className="text-xs text-mute">
        MetaMask 창이 뜨면 계정을 고르고 SSAFY 네트워크 추가를 허용해주세요.
      </p>
    </Shell>
  )
}

function Shell({ title, lead, children }: { title: string; lead: string; children: ReactNode }) {
  return (
    <div className="mx-auto max-w-sm text-center">
      <h1 className="mb-1 font-display text-3xl text-ink">{title}</h1>
      <p className="mb-8 text-sm text-ink-2">{lead}</p>
      <div className="space-y-3">{children}</div>
      <p className="mt-8 text-xs text-mute">
        지갑 없이도 갤러리 둘러보기와 투표는 로그인 없이 할 수 있습니다.
      </p>
    </div>
  )
}
