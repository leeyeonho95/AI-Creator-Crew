import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { useMyMentorings, type MyMentoring } from '../api/queries'

/* 내가 보낸 요청.
 *
 * **멘토 찾기에서 옮겨 왔다.** 거기 왼쪽에 붙여 두었는데, 찾는 화면과
 * 내 것을 보는 화면은 하는 일이 다르다. 받은 요청과 나란히 두는 게 맞다 —
 * 둘 다 「내 멘토링」이고, 하나는 파는 쪽 하나는 사는 쪽일 뿐이다.
 *
 * **예치한 토큰이 어디 있는지가 이 블록의 존재 이유다.** 보낸 뒤로 화면
 * 어디에도 안 보이면 「돈이 어디 갔지」가 된다.
 */

const STATUS_LABEL: Record<MyMentoring['status'], string> = {
  PENDING: '답변 대기',
  ACCEPTED: '작성 중',
  ANSWERED: '답변 도착',
  DECLINED: '거절 · 반환됨',
  EXPIRED: '시간 초과 · 반환됨',
}

export function SentRequests() {
  const mine = useMyMentorings()
  const items = mine.data?.items ?? []

  if (items.length === 0) return null

  // 예치가 살아 있는 것만 센다. 돌아온 건 이미 내 잔액이다
  const held = items.filter((m) => m.status === 'PENDING' || m.status === 'ACCEPTED')
  const escrowed = held.reduce((sum, m) => sum + m.price, 0)

  return (
    <section className="space-y-2">
      <h2 className="text-xs uppercase text-ink-2">보낸 요청</h2>

      {escrowed > 0 && (
        <p className="text-xs text-ink-2">
          <span className="font-mono tabular-nums text-ink">{escrowed} T</span> 가 예치되어
          있습니다. 거절되거나 72시간이 지나면 돌아옵니다
        </p>
      )}

      <ul className="divide-y divide-line border border-line bg-surface">
        {items.map((m) => (
          <li key={m.threadId}>
            <Link
              to={to.mentorThread(m.threadId)}
              className="flex items-baseline justify-between gap-2 px-4 py-2.5 text-sm hover:bg-sunken"
            >
              <span className="truncate text-ink">{m.mentorNickname}</span>
              <span
                className={`shrink-0 font-mono text-xs ${
                  m.status === 'ANSWERED' ? 'text-ok' : 'text-mute'
                }`}
              >
                {STATUS_LABEL[m.status]}
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </section>
  )
}
