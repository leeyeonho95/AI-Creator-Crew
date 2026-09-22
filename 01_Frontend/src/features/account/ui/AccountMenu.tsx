import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { useLogout } from '../api/auth'
import type { Me } from '@/shared/api/schema'
import { useTokenBalance } from '@/features/wallet/api/balance'

/* 계정 메뉴.
 *
 * 네브바에는 서비스 기능 6개만 두고 내 것은 전부 여기로 모은다.
 * 마이페이지까지 상단에 올리면 7개가 되어 무엇이 주인지 흐려진다. 명세 §7.3
 *
 * **관리자면 「운영 콘솔」이 여기에 생긴다.** 네브바에는 안 넣는다.
 * 서비스를 쓰다가 실수로 운영 화면에 들어가는 경로를 만들지 않기 위해서다.
 *
 * 로그아웃은 **맨 아래 따로** 둔다. 다른 항목 사이에 끼워 두면 잘못 누른다.
 */

interface AccountMenuProps {
  me: Me
  /** 답하지 않은 멘토링 요청 수. 유일하게 시간 제한이 있는 항목이라 뱃지를 단다 */
  pendingRequests?: number
}

export function AccountMenu({ me, pendingRequests = 0 }: AccountMenuProps) {
  const logout = useLogout()
  // 지갑이 없거나 조회가 실패하면 null 이다. 그때는 숫자 자리를 아예 접는다
  const balance = useTokenBalance().data?.balance ?? null
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return

    function onPointerDown(e: MouseEvent) {
      if (!ref.current?.contains(e.target as Node)) setOpen(false)
    }
    function onKeyDown(e: KeyboardEvent) {
      if (e.key === 'Escape') setOpen(false)
    }

    document.addEventListener('mousedown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [open])

  return (
    <div ref={ref} className="relative">
      <button
        onClick={() => setOpen((v) => !v)}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label="계정 메뉴"
        className="relative block size-8 rounded-full bg-sunken ring-2 ring-ink/0 transition hover:ring-ink/100"
      >
        {me.profileImage && (
          <img src={me.profileImage} alt="" className="size-full rounded-full object-cover" />
        )}
        {pendingRequests > 0 && (
          <span className="absolute -right-0.5 -top-0.5 size-2.5 rounded-full bg-accent" />
        )}
      </button>

      {open && (
        <div
          role="menu"
          className="absolute right-0 top-10 z-[var(--z-menu)] w-56 overflow-hidden border border-ink bg-surface"
        >
          <div className="border-b border-line px-4 py-3">
            <p className="text-ink">{me.nickname}</p>
            <p className="font-mono text-xs text-mute">@{me.handle}</p>
          </div>

          <Group>
            <Item to={PATH.ME}>내 프로필</Item>
            <Item to={PATH.ME_WORKS}>내 작품</Item>
          </Group>

          <Group>
            <Item to={PATH.MENTOR_INBOX} badge={pendingRequests}>
              받은 멘토링 요청
            </Item>
          </Group>

          <Group>
            <Item
              to={PATH.ME_WALLET}
              /* 네브바와 같은 이유로 전용 경로를 쓴다. `me.tokenBalance` 는
                 서버가 주지 않는 값이라 늘 undefined 였다 (TokenBadge 주석) */
              trailing={balance == null ? undefined : `${balance.toLocaleString()} T`}
            >
              토큰 내역
            </Item>
            {/* **「내 정보」가 아니다.** 바로 위 「내 프로필」과 뜻이 겹쳐서
                어느 쪽이 남에게 보이는 화면이고 어느 쪽이 고치는 곳인지
                이름만으로는 갈리지 않았다. 보는 곳은 프로필, 고치는 곳은 설정 */}
            <Item to={PATH.ME_SETTINGS}>설정</Item>
          </Group>

          {me.role === 'ADMIN' && (
            <Group>
              <Item to={PATH.ADMIN}>운영 콘솔</Item>
            </Group>
          )}

          {/* 메뉴의 맨 아래. 다른 항목과 붙여 두면 잘못 누른다 */}
          <Group>
            <button
              type="button"
              role="menuitem"
              onClick={() => {
                setOpen(false)
                logout.mutate()
              }}
              disabled={logout.isPending}
              className="block w-full px-4 py-2 text-left text-sm text-ink-2 transition hover:bg-sunken hover:text-ink disabled:opacity-50"
            >
              {logout.isPending ? '로그아웃 중' : '로그아웃'}
            </button>
          </Group>
        </div>
      )}
    </div>
  )
}

function Group({ children }: { children: React.ReactNode }) {
  return <div className="border-b border-line py-1 last:border-b-0">{children}</div>
}

function Item({
  to,
  children,
  badge,
  trailing,
}: {
  to: string
  children: React.ReactNode
  badge?: number
  trailing?: string
}) {
  return (
    <Link
      to={to}
      role="menuitem"
      className="flex items-center justify-between gap-2 px-4 py-2 text-sm text-ink-2 hover:bg-sunken hover:text-ink"
    >
      <span>{children}</span>
      {badge !== undefined && badge > 0 && (
        <span className="bg-accent px-1.5 py-0.5 font-mono text-[10px] leading-none text-accent-fg">
          {badge}
        </span>
      )}
      {trailing && <span className="font-mono text-xs text-mute">{trailing}</span>}
    </Link>
  )
}
