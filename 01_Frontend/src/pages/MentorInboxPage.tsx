import { useState } from 'react'
import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMentorInbox, useRespondToRequest } from '@/features/mentor/api/queries'
import { SentRequests } from '@/features/mentor/ui/SentRequests'
import type { MentoringRequest } from '@/shared/api/schema'

/* SC-21 받은 요청함. 멘토 입장이다.
 *
 * **남은 시간이 이 화면의 축이다.** 72시간이 지나면 예치가 자동 반환된다 —
 * 멘토는 놓친 줄도 모르고 요청자는 기다리다 떠난다. 그래서 정렬을 시간순이
 * 아니라 **남은 시간순**으로 둔다. 곧 사라지는 것이 위다.
 *
 * **거절이 응답률을 깎지 않는다.** 깎으면 멘토가 거절 대신 방치하게 되고,
 * 그게 요청자에게 더 나쁘다. 화면에도 그렇게 적어서 망설이지 않게 한다.
 *
 *   왼쪽   목록 — 남은 시간이 앞
 *   오른쪽 고른 요청 — 질문 전문과 수락·거절
 */

export default function MentorInboxPage() {
  const inbox = useMentorInbox()
  const styles = useStyles()
  const [picked, setPicked] = useState<string | null>(null)

  const items = inbox.data?.items ?? []
  const current = items.find((i) => i.threadId === picked) ?? items[0]

  const styleName = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  if (inbox.isPending) {
    return (
      <Shell>
        <div className="h-96 animate-pulse rounded-sm bg-sunken" />
      </Shell>
    )
  }

  if (items.length === 0) {
    return (
      <Shell>
        <h1 className="font-display text-2xl text-ink">받은 요청</h1>
        <EmptyState
          title="아직 받은 요청이 없습니다"
          action={
            <Link to={PATH.ME_SETTINGS}>
              <Button size="sm">멘토 설정</Button>
            </Link>
          }
        />
      </Shell>
    )
  }

  return (
    <Shell>
      <div className="flex flex-wrap items-baseline gap-3">
        <h1 className="font-display text-2xl text-ink">받은 요청</h1>
        <p className="font-mono text-sm tabular-nums text-mute">
          오늘 {inbox.data!.todayCount} / {inbox.data!.dailyLimit}
        </p>
        <p className="font-mono text-sm tabular-nums text-mute">
          응답률 {Math.round(inbox.data!.responseRate * 100)}%
        </p>
      </div>

      <div className="grid gap-x-6 gap-y-4 lg:grid-cols-[20rem_1fr]">
        <ul className="space-y-1.5">
          {items.map((r) => (
            <li key={r.threadId}>
              <button
                type="button"
                onClick={() => setPicked(r.threadId)}
                className={`w-full rounded-sm border px-3 py-2 text-left transition ${
                  current?.threadId === r.threadId
                    ? 'border-ink-2 bg-surface'
                    : 'border-line-2 hover:border-ink-2'
                }`}
              >
                <div className="flex items-baseline justify-between gap-2">
                  <span className="truncate text-sm text-ink">{r.asker.nickname}</span>
                  <Remaining minutes={r.minutesLeft} status={r.status} />
                </div>
                <p className="mt-0.5 truncate text-xs text-ink-2">{r.question}</p>
                <p className="mt-0.5 font-mono text-xs text-mute">
                  {styleName(r.styleId)} · {r.price} T
                </p>
              </button>
            </li>
          ))}
        </ul>

        {current && (
          <Detail key={current.threadId} req={current} styleName={styleName(current.styleId)} />
        )}
      </div>
    </Shell>
  )
}

/** 남은 시간. **한 시간 밑으로 떨어지면 색을 바꾼다** — 숫자만으로는 안 보인다 */
function Remaining({ minutes, status }: { minutes: number; status: MentoringRequest['status'] }) {
  if (status !== 'PENDING') {
    return <span className="shrink-0 font-mono text-xs text-ok">수락함</span>
  }

  const h = Math.floor(minutes / 60)
  const urgent = minutes < 60

  return (
    <span
      className={`shrink-0 font-mono text-xs tabular-nums ${urgent ? 'text-accent' : 'text-mute'}`}
    >
      {h > 0 ? `${h}시간 남음` : `${minutes}분 남음`}
    </span>
  )
}

function Detail({ req, styleName }: { req: MentoringRequest; styleName: string }) {
  const respond = useRespondToRequest(req.threadId)

  return (
    <div className="space-y-4 rounded-sm border border-line-2 bg-surface px-5 py-4">
      <div className="flex flex-wrap items-baseline gap-3">
        <p className="text-ink">{req.asker.nickname}</p>
        <p className="font-mono text-xs text-mute">{styleName}</p>
        <p className="ml-auto font-mono text-sm tabular-nums text-ink">{req.price} T</p>
      </div>

      <div className="flex gap-4">
        {req.work && (
          <Link to={to.work(req.work.workId)} className="shrink-0">
            <img
              src={req.work.thumbUrl}
              alt={`작품 ${req.work.workId}`}
              className="size-32 rounded-sm bg-sunken object-cover transition hover:opacity-90"
            />
          </Link>
        )}
        <p className="whitespace-pre-wrap text-sm leading-relaxed text-ink">{req.question}</p>
      </div>

      {req.status === 'PENDING' ? (
        <div className="flex flex-wrap items-center gap-3 border-t border-line-2 pt-3">
          <Button onClick={() => respond.mutate(true)} disabled={respond.isPending}>
            수락
          </Button>
          <Button
            variant="ghost"
            onClick={() => respond.mutate(false)}
            disabled={respond.isPending}
          >
            거절
          </Button>
          {/* 망설이면 방치가 된다. 거절이 안전하다는 걸 버튼 옆에서 말한다 */}
          <p className="text-xs text-mute">
            거절해도 응답률은 깎이지 않습니다. 예치한 토큰은 바로 돌아갑니다
          </p>
          {respond.isError && <p className="text-sm text-accent">이미 처리된 요청입니다</p>}
        </div>
      ) : (
        <div className="flex items-center gap-3 border-t border-line-2 pt-3">
          <Link to={to.mentorThread(req.threadId)}>
            <Button size="sm">답변 쓰기</Button>
          </Link>
          <p className="text-xs text-mute">답변이 올라가면 예치된 {req.price} T 가 넘어옵니다</p>
        </div>
      )}
    </div>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return (
    <div className="mx-auto max-w-5xl space-y-6">
      {children}

      {/* 보낸 것은 받은 것 아래에 둔다. 받은 요청은 72시간 시계가 돌아서
          먼저 봐야 하고, 보낸 것은 기다리는 쪽이라 급하지 않다.
          요청이 없으면 이 블록은 아예 안 나온다 */}
      <SentRequests />
    </div>
  )
}
