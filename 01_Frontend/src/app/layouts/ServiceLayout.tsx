import { NavLink, Outlet } from 'react-router'
import { PATH, SERVICE_NAV } from '@/shared/config/routes'
import { useSession } from '@/features/account/model/session'
import { AccountMenu } from '@/features/account/ui/AccountMenu'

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
 *  **항목을 왼쪽에 몰지 않고 폭 전체에 편다.** 로고 마크가 한가운데 서고
 *  좌우로 항목이 갈린다. 미술관 안내판의 짜임이고, 덕분에 네브바 자체가
 *  지면을 나누는 가로줄 하나로 읽힌다.
 *
 *  **현재 위치는 색이 아니라 점으로 말한다.** 색으로 칠하면 팔레트에 색이
 *  하나 더 필요해지고, 그 색이 작품과 경쟁한다. 벽 라벨에 붙는 점 하나면 된다.
 *
 *  글자는 작고 자간이 넓은 명조다. 크게 쓰면 네브바가 주인공이 된다 —
 *  작품이 주인공이어야 한다. */
export function ServiceLayout() {
  const { me } = useSession()

  // 마크를 가운데 세우려고 좌우로 가른다. 홀수면 왼쪽이 하나 더 갖는다
  const half = Math.ceil(SERVICE_NAV.length / 2)
  const left = SERVICE_NAV.slice(0, half)
  const right = SERVICE_NAV.slice(half)

  return (
    <div className="min-h-full">
      <nav className="sticky top-0 z-[var(--z-nav)] flex items-center gap-4 border-b border-line bg-surface px-6 py-3.5">
        {/* 마크는 넓은 화면에서만 한가운데다. 좁으면 왼쪽으로 와서 자리를 아낀다 */}
        <NavLink
          to={PATH.HOME}
          className="order-1 shrink-0 sm:order-2 sm:px-6"
          aria-label="아크크 홈"
        >
          <img src="/brand/arkk-mark.png" alt="" className="h-9 w-9 select-none" />
        </NavLink>

        <div className="order-2 flex flex-1 items-center gap-5 overflow-x-auto sm:order-1 sm:gap-7">
          {left.map((item) => (
            <NavItem key={item.path} {...item} />
          ))}
        </div>

        <div className="order-3 flex flex-1 items-center justify-end gap-5 overflow-x-auto sm:gap-7">
          {right.map((item) => (
            <NavItem key={item.path} {...item} />
          ))}
        </div>

        {/* 계정은 이동 항목이 아니다. 사이에 선을 넣어 갈라 둔다.
            **스크롤 칸 밖에 둔다.** 안에 넣으면 계정 메뉴가 열려도
            높이 32px 짜리 스크롤 상자에 잘려서 안 보인다 */}
        <div className="order-4 flex shrink-0 items-center gap-3">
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
