import { NavLink, Outlet } from 'react-router'
import { PATH, SERVICE_NAV } from '@/shared/config/routes'
import { useSession } from '@/features/account/model/session'
import { AccountMenu } from '@/features/account/ui/AccountMenu'
import { useLinkWallet } from '@/features/wallet/model/useLinkWallet'

/** 서비스 레이아웃.
 *
 *  네브바는 전역이다. 어느 화면에서든 같다.
 *  뒤로가기는 여기 넣지 않는다. 그건 화면에 속한 것이라 본문 최상단에 둔다. 명세 §7.3
 *
 *  **네브바는 상단에 고정한다.** 갤러리·랭킹·성적 리포트처럼 긴 화면에서
 *  스크롤을 내리면 이동 수단이 사라져서, 다른 곳으로 가려면 맨 위까지
 *  되돌아가야 했다. MR 리뷰 반영 (2026-09-11)
 *
 *  고정하는 순간 **배경이 불투명해야 한다.** 반투명이면 아래 내용이 비쳐서
 *  글자가 읽히지 않는다. `bg-surface` 가 이미 불투명이라 그대로 둔다. */
export function ServiceLayout() {
  const { me } = useSession()

  /* 로그인은 됐는데 계정에 지갑 주소가 없으면 조용히 붙인다 (B안, Jira -219).
     OAuth 는 리다이렉트라 요청 본문이 없어서 주소를 실어 보낼 수 없다 —
     복귀한 뒤 여기서 따로 보낸다. 팝업은 뜨지 않는다(eth_accounts).

     반환값의 error 를 아직 화면에 안 그린다. 지갑 상태 UI 는
     features/wallet/ui/WalletStatus.tsx 쪽이라 거기서 받는 게 맞다. */
  useLinkWallet(me)

  return (
    <div className="min-h-full">
      <nav className="sticky top-0 z-30 flex items-center gap-6 border-b border-line bg-surface px-6 py-3">
        <NavLink to="/" className="text-xl tracking-tight text-ink">
          아<span className="text-accent">크크</span>
        </NavLink>

        <div className="flex items-center gap-5">
          {SERVICE_NAV.map((item) => (
            <NavLink
              key={item.path}
              to={item.path}
              end={item.path === '/'}
              className={({ isActive }) =>
                `text-base ${isActive ? 'text-ink' : 'text-ink-2 hover:text-ink'}`
              }
            >
              {item.label}
            </NavLink>
          ))}
        </div>

        <div className="ml-auto flex items-center gap-3">
          {me ? (
            <>
              <span className="font-mono text-sm text-ink-2">
                {me.tokenBalance.toLocaleString()} T
              </span>
              <AccountMenu me={me} />
            </>
          ) : (
            <NavLink to={PATH.LOGIN} className="text-base text-ink-2 hover:text-ink">
              로그인
            </NavLink>
          )}
        </div>
      </nav>

      {/* 폭은 화면이 스스로 정한다. 투표는 넓게 써야 이미지가 커진다 */}
      <main className="mx-auto max-w-[1440px] px-6 py-8">
        <Outlet />
      </main>
    </div>
  )
}
