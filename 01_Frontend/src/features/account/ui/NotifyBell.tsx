import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { PATH, to } from '@/shared/config/routes'
import { useMyMentorings } from '@/features/mentor/api/queries'
import { useMentorInbox } from '@/features/mentor/api/queries'

/* 알림 종. 프로필 왼쪽에 앉는다.
 *
 * ── 왜 필요했나 ──────────────────────────────────────────
 *
 * 「알림」이라고 부르던 것이 **설정 화면의 켬·끔 스위치뿐**이었다.
 * 무엇을 켤지는 고를 수 있는데 켠 것이 어디로 오는지가 없었다.
 *
 * 그래서 소식이 화면 구석구석에 흩어졌다 — 멘토 답변은 `/mentor/sent`,
 * 받은 요청은 `/mentor/inbox`. 둘 다 눌러서 들어가야 알 수 있으니
 * 답이 와도 모르고 요청은 72시간 뒤에 저절로 반환됐다.
 *
 * 한 자리로 모은다. 소식이 있으면 종 위에 점이 찍힌다.
 *
 * ⚠ **서버에 `/notifications` 가 아직 없다.** 지금은 이미 부르고 있는
 *   두 질의에서 알림이 될 만한 것을 골라 만든다 — 답변이 도착한 요청과,
 *   아직 답 안 한 받은 요청이다. 티어 변동·주간 요약은 설정에 스위치는
 *   있는데 받아올 데가 없어서 빠져 있다. BE 에 요청해 둔 건이다.
 */

interface Notice {
  key: string
  text: string
  to: string
}

export function NotifyBell() {
  const [open, setOpen] = useState(false)
  const box = useRef<HTMLDivElement>(null)

  const mine = useMyMentorings()
  const inbox = useMentorInbox()

  const notices: Notice[] = [
    ...(mine.data?.items ?? [])
      .filter((m) => m.status === 'ANSWERED')
      .map((m) => ({
        key: `answer-${m.threadId}`,
        text: `${m.mentorNickname} 님이 답변했습니다`,
        to: to.mentorThread(m.threadId),
      })),
    ...(inbox.data?.items ?? [])
      .filter((r) => r.status === 'PENDING')
      .map((r) => ({
        key: `ask-${r.threadId}`,
        text: `${r.asker.nickname} 님의 멘토링 요청`,
        to: PATH.MENTOR_INBOX,
      })),
  ]

  /* 바깥을 누르면 닫는다. 안 닫으면 다른 걸 누르려다 종부터 닫게 된다 */
  useEffect(() => {
    if (!open) return
    function onDown(e: MouseEvent) {
      if (!box.current?.contains(e.target as Node)) setOpen(false)
    }
    function onKey(e: KeyboardEvent) {
      if (e.key === 'Escape') setOpen(false)
    }
    document.addEventListener('mousedown', onDown)
    window.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDown)
      window.removeEventListener('keydown', onKey)
    }
  }, [open])

  return (
    <div ref={box} className="relative">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-label={notices.length > 0 ? `알림 ${notices.length}건` : '알림'}
        aria-expanded={open}
        className="relative flex size-8 items-center justify-center text-ink-2 transition hover:text-ink"
      >
        <svg width="18" height="18" viewBox="0 0 20 20" fill="none" aria-hidden="true">
          <path
            d="M10 2.5a4.5 4.5 0 0 0-4.5 4.5c0 3.5-1.5 4.5-1.5 5.5h12c0-1-1.5-2-1.5-5.5A4.5 4.5 0 0 0 10 2.5Z"
            stroke="currentColor"
            strokeWidth="1.4"
            strokeLinejoin="round"
          />
          <path d="M8 15a2 2 0 0 0 4 0" stroke="currentColor" strokeWidth="1.4" />
        </svg>

        {/* **숫자가 아니라 점이다.** 「3」이 붙어 있으면 세 개를 다 처리해
            0을 만들어야 할 것 같아진다. 새 소식이 있다는 것만 말한다 */}
        {notices.length > 0 && (
          <span
            aria-hidden="true"
            className="absolute right-1 top-1 size-1.5 rounded-full bg-accent"
          />
        )}
      </button>

      {open && (
        <div className="absolute right-0 top-full z-50 mt-2 w-72 border border-line-2 bg-surface shadow-[0_10px_30px_rgba(46,37,33,0.2)]">
          {notices.length === 0 ? (
            <p className="px-4 py-4 text-sm text-mute">새 소식이 없습니다</p>
          ) : (
            <ul className="divide-y divide-line">
              {notices.map((n) => (
                <li key={n.key}>
                  <Link
                    to={n.to}
                    onClick={() => setOpen(false)}
                    className="block px-4 py-2.5 text-sm text-ink transition hover:bg-sunken"
                  >
                    {n.text}
                  </Link>
                </li>
              ))}
            </ul>
          )}

          {/* 무엇을 받을지는 설정에서 고른다. 여기서 바로 가게 둔다 */}
          <Link
            to={PATH.ME_SETTINGS}
            onClick={() => setOpen(false)}
            className="block border-t border-line px-4 py-2 text-xs text-mute transition hover:text-ink"
          >
            알림 설정
          </Link>
        </div>
      )}
    </div>
  )
}
