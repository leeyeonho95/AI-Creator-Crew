import { TierBadge } from '@/shared/ui/TierBadge'
import { useStyles } from '@/features/gallery/api/queries'
import type { StyleStanding } from '@/shared/api/schema'

/* 스타일별 성적.
 *
 * **변화량을 등수보다 앞에 둔다.** 「84등」이 먼저 보이면 그날로 떠난다.
 * §7.4 초보 배려 규칙을 프로필에서 가장 강하게 적용한다.
 *
 * 내 프로필과 공개 프로필이 같은 표를 쓴다. 다만 공개 쪽에는 변화량을
 * 안 보여준다 — 남의 주간 등락은 포트폴리오에 필요 없는 정보다.
 */
export function StandingList({
  rows,
  showDelta = true,
}: {
  rows: StyleStanding[]
  showDelta?: boolean
}) {
  const styles = useStyles()
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  if (rows.length === 0) {
    return (
      <p className="text-sm text-ink-2">
        아직 순위에 오른 스타일이 없습니다 · 한 스타일에 3작을 채우면 올라옵니다
      </p>
    )
  }

  return (
    <ul
      aria-label="스타일별 성적"
      className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface"
    >
      {rows.map((s) => (
        <li key={s.styleId} className="flex items-center gap-3 px-3 py-2.5">
          <span className="w-24 shrink-0 truncate text-sm text-ink">{nameOf(s.styleId)}</span>
          <TierBadge tier={s.tier} />

          <span className="ml-auto flex shrink-0 items-baseline gap-3 font-mono text-xs tabular-nums">
            {/* 변화량이 먼저다 */}
            {showDelta && s.delta !== null && (
              <span className={s.delta > 0 ? 'text-ok' : s.delta < 0 ? 'text-accent' : 'text-mute'}>
                {s.delta > 0 ? '+' : ''}
                {s.delta}
              </span>
            )}
            <span className="text-ink-2">{s.score.toLocaleString()}</span>
            {s.rank !== null && (
              <span className="text-mute">
                {s.rank}위 / {s.total}
              </span>
            )}
          </span>
        </li>
      ))}
    </ul>
  )
}
