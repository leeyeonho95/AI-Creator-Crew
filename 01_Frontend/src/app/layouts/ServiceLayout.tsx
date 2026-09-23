import { useEffect, useState } from 'react'
import { NavLink, Outlet } from 'react-router'
import { useLocation } from 'react-router'
import { PATH, SERVICE_NAV } from '@/shared/config/routes'
import { useSession } from '@/features/account/model/session'
import { NotifyBell } from '@/features/account/ui/NotifyBell'
import { AccountMenu } from '@/features/account/ui/AccountMenu'
import { useLinkWallet } from '@/features/wallet/model/useLinkWallet'
import { WalletConnectNudge } from '@/features/wallet/ui/WalletConnectNudge'
import { TokenBadge } from '@/features/wallet/ui/TokenBadge'
import { ASSET } from '@/shared/config/asset'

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
 *  **글자는 본문보다 한 단 크다(21px).** 13px 로 깔았을 때는 작품을 방해하진
 *  않았지만 읽히지도 않았다 — 눈이 먼저 지나쳤다. 무게는 굵기가 아니라
 *  색으로 누른다. 고른 항목만 검정이고 나머지는 흐린 회색이다. */
export function ServiceLayout() {
  const { me } = useSession()

  /* 스크롤을 내렸는가. 네브바 그림자만 이걸로 켠다.
     `passive` 라 스크롤을 막지 않고, 값이 바뀔 때만 다시 그린다 */
  const [scrolled, setScrolled] = useState(false)
  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 0)
    onScroll()
    window.addEventListener('scroll', onScroll, { passive: true })
    return () => window.removeEventListener('scroll', onScroll)
  }, [])

  /* 로그인은 됐는데 계정에 지갑 주소가 없으면 조용히 붙인다 (B안, Jira -219).
     OAuth 는 리다이렉트라 요청 본문이 없어서 주소를 실어 보낼 수 없다 —
     복귀한 뒤 여기서 따로 보낸다. 팝업은 뜨지 않는다(eth_accounts).

     **실패를 여기서 말한다.** 전에는 반환값을 버리고 「지갑 상태 UI 는
     WalletStatus 쪽」이라고 미뤄 뒀는데, 그 화면은 사람이 찾아 들어가야 보인다.
     그동안 메타마스크는 붙었으니 네브바의 연결 권유가 사라지고 — 계정에는 주소가
     없어서 잔액도 안 뜨고 멘토링도 못 보낸다. **붙은 것처럼 보이는데 안 붙은
     상태**가 가장 나쁘다. 같은 지갑을 다른 계정이 이미 쓰고 있을 때 늘 이렇게 된다 */
  const link = useLinkWallet(me)

  return (
    <div className="min-h-full">
      {/* 높이를 토큰으로 못 박는다. 전시형 도구막대가 이 값만큼 띄워서 바로
          아래 맞물리므로, 여기서만 높이가 바뀌면 사이가 벌어지거나 겹친다 */}
      {/* **경계선을 뺐다 (2026-09-21 피드백).** 선 하나가 늘 그어져 있으면
          지면이 둘로 갈린다. 다만 `--color-bg` 와 `--color-surface` 가 둘 다
          흰색이라 선만 빼면 스크롤할 때 본문이 네브바 밑으로 그냥 스며든다 —
          **내려갔을 때만** 옅은 그림자로 갈라 둔다 */}
      <nav
        className={`sticky top-0 z-[var(--z-nav)] flex h-[var(--h-nav)] items-center gap-5 bg-surface px-6 transition-shadow duration-200 sm:gap-7 ${
          scrolled ? 'shadow-[0_1px_12px_rgba(46,37,33,0.10)]' : ''
        }`}
      >
        {/* 로고는 왼쪽 끝이다. 읽는 순서가 시작하는 자리라 브랜드가 거기 있어야
            한다 — 가운데로 옮겨봤더니 이름이 눈에 안 걸렸다.
            아치와 글자가 한 덩어리라 링크 이름은 alt 가 맡는다 */}
        <NavLink to={PATH.HOME} className="shrink-0">
          <img
            src={`${ASSET}brand/arkk-logo.webp`}
            alt="아크크"
            width={692}
            height={322}
            className="h-12 w-auto select-none"
          />
        </NavLink>

        <div className="flex flex-1 items-center gap-5 overflow-x-auto sm:gap-7">
          {SERVICE_NAV.map((item) => (
            <NavItem key={item.path} label={item.label} path={item.path} match={item.match} />
          ))}
        </div>

        {/* 계정은 이동 항목이 아니다. 사이에 선을 넣어 갈라 둔다.
            **스크롤 칸 밖에 둔다.** 안에 넣으면 계정 메뉴가 열려도
            높이 32px 짜리 스크롤 상자에 잘려서 안 보인다 */}
        <div className="flex shrink-0 items-center gap-3">
          <span className="hidden h-4 w-px bg-line-2 sm:block" aria-hidden="true" />

          {me ? (
            <>
              {/* 잔액은 `/api/users/me` 에 없다. **거기 얹으면 안 되는 값이다** —
                  모든 화면이 세션 판정에 쓰는 경로라 체인을 물리면 RPC 가 흔들릴 때
                  전원이 로그아웃된다(`features/wallet/api/balance` 주석).
                  그래서 전용 경로(`/api/tokens/balance`)로 따로 부른다.

                  `me.tokenBalance` 를 읽던 자리였는데 서버가 그 필드를 안 줘서
                  **잔액이 영영 안 보였다.** 지갑을 붙이기 전에는 여기도 비어 있는 게
                  맞다 - 그때는 서버가 balance 를 null 로 준다 */}
              <TokenBadge />
              {/* 소식이 오는 자리. 프로필 바로 왼쪽이다 — 설정 화면에
                  스위치만 있고 켠 것이 어디로 오는지가 없었다 */}
              <NotifyBell />
              <AccountMenu me={me} />

              {/* 지갑을 아직 안 붙인 사람에게만 나온다. 스튜디오에 들어가서야
                  막힌 걸 아는 것보다 여기서 한 번 누르는 게 낫다.

                  **맨 오른쪽 끝이다.** 잔액·알림·프로필은 늘 있는 것이고
                  이건 아직 안 한 일이라, 계정 묶음 뒤에 선을 하나 긋고 뗀다 —
                  앞에 두면 늘 있는 것들 사이에 끼어 같은 무게로 읽힌다 */}
              <span className="hidden h-4 w-px bg-line-2 sm:block" aria-hidden="true" />
              {link.state === 'failed' ? (
                <span
                  role="alert"
                  className="max-w-56 whitespace-normal text-left text-xs leading-snug text-alert"
                >
                  {link.error}
                </span>
              ) : (
                <WalletConnectNudge />
              )}
            </>
          ) : (
            <NavLink
              to={PATH.LOGIN}
              /* 이동 항목과 같은 크기로 둔다. 혼자 크면 그것만 눈에 걸린다 */
              className="whitespace-nowrap text-lg text-ink-2 hover:text-ink"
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

/* 한 항목.
 *
 * ⚠ 게임처럼 **주소가 둘인 항목**이 있다(`/game/rating`·`/game/prompt`).
 *   `NavLink` 는 `to` 를 기준으로만 보므로 프롬프트 게임에 들어가면 점이
 *   꺼졌다. 켜질 범위를 따로 받으면 그 아래 전부에서 켜진다 */
function NavItem({ label, path, match }: { label: string; path: string; match?: string }) {
  const { pathname } = useLocation()
  const inRange = match !== undefined && (pathname === match || pathname.startsWith(match + '/'))

  return (
    <NavLink
      to={path}
      end={path === PATH.HOME}
      className={({ isActive: exact }) =>
        ((isActive) =>
          /* 13px → 17px → 21px. 본문보다 한 단 크다.
           네브바는 읽는 글이 아니라 **누르는 것**이라 본문 크기로는 여전히
           눈에 안 걸렸다.

           **자간은 거의 없앴다.** 0.16em 은 13px 짜리 라틴 라벨에서 쓰던
           값이다. 한글을 21px 로 키운 채 그대로 두면 표지판처럼 벌어진다.

           ── 점을 빼고 색으로만 (2026-09-21 피드백) ──────────
           지금 보는 곳에 작은 점(●)을 찍어뒀었다. 지금은 **글자 색만**
           갈린다 — 지금 곳은 먹색, 나머지는 흐리게. 점이 자리를 늘
           차지하느라 라벨 사이가 떠 있던 것도 같이 없어졌다 */
          `shrink-0 whitespace-nowrap font-display text-lg tracking-[0.02em] transition-colors ${isActive ? 'text-ink' : 'text-mute hover:text-ink-2'}`)(
          exact || inRange,
        )
      }
    >
      {label}
    </NavLink>
  )
}
