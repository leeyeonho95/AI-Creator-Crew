import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { PATH } from '@/shared/config/routes'
import type { Me } from '@/shared/api/schema'

/* 계정 메뉴.
 *
 * 네브바에는 서비스 기능 6개만 두고 내 것은 전부 여기로 모은다.
 * 마이페이지까지 상단에 올리면 7개가 되어 무엇이 주인지 흐려진다. 명세 §7.3
 *
 * **관리자면 「운영 콘솔」이 여기에 생긴다.** 네브바에는 안 넣는다.
 * 서비스를 쓰다가 실수로 운영 화면에 들어가는 경로를 만들지 않기 위해서다.
 */

interface AccountMenuProps {
  me: Me
  /** 답하지 않은 멘토링 요청 수. 유일하게 시간 제한이 있는 항목이라 뱃지를 단다 */
  pendingRequests?: number
}

export function AccountMenu({ me, pendingRequests = 0 }: AccountMenuProps) {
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
        className="relative block size-8 rounded-full bg-sand ring-2 ring-ink/0 transition hover:ring-ink/100"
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
          className="absolute right-0 top-10 z-20 w-56 overflow-hidden rounded-sm border border-line-2 bg-surface shadow-lg"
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
            <Item to={PATH.ME_WALLET} trailing={`${me.tokenBalance.toLocaleString()} T`}>
              토큰 내역
            </Item>
            <Item to={PATH.ME_SETTINGS}>내 정보</Item>
          </Group>

          {me.role === 'ADMIN' && (
            <Group>
              <Item to={PATH.ADMIN}>운영 콘솔</Item>
            </Group>
          )}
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
        <span className="rounded-full bg-accent px-1.5 py-0.5 font-mono text-[10px] leading-none text-accent-fg">
          {badge}
        </span>
      )}
      {trailing && <span className="font-mono text-xs text-mute">{trailing}</span>}
    </Link>
  )
}
