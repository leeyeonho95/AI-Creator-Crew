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
 *  글자가 읽히지 않는다. `bg-surface` 가 이미 불투명이라 그대로 둔다.
 *
 *  ── 생김새 ────────────────────────────────────────────
 *
 *  **로고가 왼쪽 끝, 항목이 그 옆, 계정이 오른쪽 끝이다.** 마크를 한가운데
 *  세워도 봤는데 이름이 눈에 안 걸렸다 — 읽는 순서가 시작하는 자리에
 *  브랜드가 있어야 한다.
 *
 *  **현재 위치는 색이 아니라 점으로 말한다.** 색으로 칠하면 팔레트에 색이
 *  하나 더 필요해지고, 그 색이 작품과 경쟁한다. 벽 라벨에 붙는 점 하나면 된다.
 *
 *  글자는 작고 자간이 넓은 명조다. 크게 쓰면 네브바가 주인공이 된다 —
 *  작품이 주인공이어야 한다. */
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
      <nav className="sticky top-0 z-[var(--z-nav)] flex items-center gap-4 border-b border-line bg-surface px-6 py-3">
        {/* 로고는 왼쪽 끝이다. 읽는 순서가 시작하는 자리라 브랜드가 거기 있어야
            한다 — 가운데로 옮겨봤더니 이름이 눈에 안 걸렸다.
            아치와 글자가 한 덩어리라 링크 이름은 alt 가 맡는다 */}
        <NavLink to={PATH.HOME} className="shrink-0">
          <img
            src="/brand/arkk-logo.png"
            alt="아크크"
            width={1324}
            height={623}
            className="h-8 w-auto select-none"
          />
        </NavLink>

        <div className="flex flex-1 items-center gap-5 overflow-x-auto sm:gap-7">
          {SERVICE_NAV.map((item) => (
            <NavItem key={item.path} {...item} />
          ))}
        </div>

        {/* 계정은 이동 항목이 아니다. 사이에 선을 넣어 갈라 둔다.
            **스크롤 칸 밖에 둔다.** 안에 넣으면 계정 메뉴가 열려도
            높이 32px 짜리 스크롤 상자에 잘려서 안 보인다 */}
        <div className="flex shrink-0 items-center gap-3">
          <span className="hidden h-4 w-px bg-line-2 sm:block" aria-hidden="true" />

          {me ? (
            <>
              {/* 잔액은 서버가 아직 안 내려줄 수 있다. 그럼 자리만 접는다 —
                  0 을 그리면 없는 것과 빈 것이 구분되지 않는다 */}
              {me.tokenBalance !== undefined && (
                <span className="font-mono text-sm text-ink-2">
                  {me.tokenBalance.toLocaleString()} T
                </span>
              )}
              <AccountMenu me={me} />
            </>
          ) : (
            <NavLink
              to={PATH.LOGIN}
              className="whitespace-nowrap text-base text-ink-2 hover:text-ink sm:text-xl"
            >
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

function NavItem({ label, path }: { label: string; path: string }) {
  return (
    <NavLink
      to={path}
      end={path === PATH.HOME}
      className={({ isActive }) =>
        `shrink-0 whitespace-nowrap font-display text-xs tracking-[0.16em] ${isActive ? 'text-ink' : 'text-ink-2 hover:text-ink'}`
      }
    >
      {({ isActive }) => (
        <>
          {/* 점은 자리를 늘 차지한다. 있을 때만 그리면 글자가 옆으로 밀린다 */}
          <span className={isActive ? '' : 'invisible'} aria-hidden="true">
            •{' '}
          </span>
          {label}
        </>
      )}
    </NavLink>
  )
}
