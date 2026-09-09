import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { useMyRank } from '../api/queries'

/* 내 위치.
 *
 * **절대 순위보다 변화량을 앞에 둔다.** 「전체 84등」이 먼저 보이면 그날로
 * 떠난다. 「지난주 대비 +23」이 먼저다. 명세 §7.4 초보 배려
 *
 * 랭킹에 오른 작품이 없으면 등수 대신 **얼마나 남았는지**를 말한다.
 * 빈 자리를 두면 자기가 왜 없는지 모른다.
 */

export function MyPosition({ styleId }: { styleId: string | null }) {
  const me = useMyRank(styleId)

  if (me.isPending) return <div className="h-16 animate-pulse rounded-sm bg-sunken" />
  if (!me.data) return null

  const { best, pending } = me.data

  if (!best) {
    if (pending.works === 0) {
      return (
        <Bar>
          <span className="text-ink-2">아직 이 스타일에 올린 작품이 없습니다</span>
        </Bar>
      )
    }
    return (
      <Bar>
        <span className="text-ink">작품 {pending.works}장이 순위를 기다리는 중입니다</span>
        <span className="text-ink-2">
          {RANKING_THRESHOLD}경기부터 순위에 오릅니다 · {pending.matchesNeeded}경기 남음
        </span>
      </Bar>
    )
  }

  return (
    <Bar>
      <Link to={to.work(best.workId)} className="flex items-center gap-3">
        <img
          src={best.thumbUrl}
          alt=""
          className="size-10 shrink-0 rounded-sm bg-sunken object-cover"
        />
        <span className="text-sm text-ink-2">내 작품 중 최고</span>
      </Link>

      <span className="ml-auto flex items-baseline gap-3">
        {/* 변화량이 먼저다. 등수는 그다음 */}
        {best.delta !== null && (
          <span
            className={`font-mono text-sm tabular-nums ${
              best.delta > 0 ? 'text-ok' : best.delta < 0 ? 'text-accent' : 'text-mute'
            }`}
          >
            지난주 대비 {best.delta > 0 ? '+' : ''}
            {best.delta}
          </span>
        )}
        <span className="font-mono text-sm tabular-nums text-ink">
          {best.rank}위<span className="text-mute"> / {best.total}</span>
        </span>
      </span>
    </Bar>
  )
}

function Bar({ children }: { children: React.ReactNode }) {
  return (
    <div className="sticky bottom-4 flex flex-wrap items-center gap-x-4 gap-y-1 rounded-sm border border-line-2 bg-surface px-4 py-3 shadow-sm">
      {children}
    </div>
  )
}
