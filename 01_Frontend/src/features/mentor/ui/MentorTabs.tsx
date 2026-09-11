import { NavLink } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { useMentorInbox } from '../api/queries'

/* 멘토링 세 화면을 오가는 탭.
 *
 * 네브바에는 「멘토」 항목이 하나뿐이라 받은 요청함에 닿을 길이 없다.
 * **사는 쪽과 파는 쪽이 같은 메뉴 아래 있다** — 대부분의 사람이 둘 다 한다.
 *
 * 받은 요청 수를 배지로 붙인다. 72시간이 지나면 자동 반환이라 **안 보면
 * 놓친다.** 숫자가 없으면 탭을 누를 이유가 없다.
 */

export function MentorTabs() {
  const inbox = useMentorInbox()
  const waiting = inbox.data?.items.filter((i) => i.status === 'PENDING').length ?? 0
  // 한 시간 밑으로 떨어진 것이 있으면 색으로 말한다
  const urgent = inbox.data?.items.some((i) => i.status === 'PENDING' && i.minutesLeft < 60)

  const tab = ({ isActive }: { isActive: boolean }) =>
    `flex items-center gap-1.5 rounded-sm px-3 py-1.5 text-sm transition ${
      isActive ? 'bg-sunken text-ink' : 'text-mute hover:text-ink-2'
    }`

  return (
    <nav className="flex gap-1">
      <NavLink to={PATH.MENTOR} end className={tab}>
        멘토 찾기
      </NavLink>

      <NavLink to={PATH.MENTOR_INBOX} className={tab}>
        받은 요청
        {waiting > 0 && (
          <span
            className={`rounded-full px-1.5 font-mono text-[11px] tabular-nums ${
              urgent ? 'bg-accent text-accent-fg' : 'bg-line-2 text-ink-2'
            }`}
          >
            {waiting}
          </span>
        )}
      </NavLink>

      <NavLink to={PATH.MENTOR_AI} className={tab}>
        AI 멘토링
      </NavLink>
    </nav>
  )
}
