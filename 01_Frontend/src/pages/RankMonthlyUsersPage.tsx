import { Link } from 'react-router'
import { EmptyState } from '@/shared/ui/EmptyState'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { ErrorState } from '@/shared/ui/ErrorState'
import { to } from '@/shared/config/routes'
import { Avatar } from '@/features/account/ui/Avatar'
import { useMonthlyCreatorRank } from '@/features/rank/api/queries'
import { useRankStyle } from '@/features/rank/model/useRankStyle'
import { RankShell } from '@/features/rank/ui/RankShell'
import { MonthLead, winRateOf } from '@/features/rank/ui/monthly'

/* 랭킹 · 창작자 · 월별.
 *
 * 그 사람 작품들이 **이 달에 받은 표의 합**이다. 누적 창작자 랭킹의
 * 「상위 3작 평균 레이팅」(§6.4)과는 다른 값이다.
 *
 * 평균이 아니라 합인 이유 — 평균으로 세면 한 장만 올리고 잘 나온 사람이
 * 위로 온다. 월별은 그 달에 **얼마나 걸었고 얼마나 골라졌는지**를 본다.
 *
 * ⚠ 이 순위가 멘토 자격과 어떻게 이어지는지는 아직 안 정해졌다.
 *   지금 멘토 자격은 §6.4 그대로다. docs/design/FE-협의사항.md
 */

export default function RankMonthlyUsersPage() {
  const { styleId, setStyle } = useRankStyle()
  const rank = useMonthlyCreatorRank(styleId)

  const first = rank.data?.pages[0]
  const rows = rank.data?.pages.flatMap((p) => p.items) ?? []

  return (
    <RankShell
      styleId={styleId}
      onStyle={setStyle}
      lead={first && <MonthLead month={first.month} />}
    >
      {rank.isPending ? (
        <div className="h-80 animate-pulse rounded-sm bg-sunken" />
      ) : rank.isError ? (
        <ErrorState
          title="순위를 불러오지 못했습니다"
          hint="잠시 뒤에 다시 시도해주세요"
          onRetry={() => void rank.refetch()}
        />
      ) : rows.length === 0 ? (
        <EmptyState
          title={
            (first?.entered ?? 0) > 0
              ? `아직 ${RANKING_THRESHOLD}경기를 채운 작품이 없습니다`
              : '이번 달에 겨룬 창작자가 아직 없습니다'
          }
          hint={
            (first?.entered ?? 0) > 0
              ? `${first?.entered}작이 겨루는 중입니다. 한 장이라도 ${RANKING_THRESHOLD}경기를 채우면 올라옵니다`
              : '투표가 한 번이라도 돌면 여기에 올라옵니다'
          }
        />
      ) : (
        <ol className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
          {rows.map((c) => (
            <li key={c.creator.userId}>
              <Link
                to={to.publicProfile(c.creator.userId)}
                className="flex items-center gap-3 px-4 py-3 transition hover:bg-sunken/60"
              >
                <span className="w-6 shrink-0 text-right font-mono text-sm tabular-nums text-mute">
                  {c.rank}
                </span>

                <Avatar src={c.profileImage ?? null} name={c.creator.nickname} size="sm" />

                <span className="min-w-0 flex-1">
                  <span className="block truncate text-ink">{c.creator.nickname}</span>
                  {/* 표 수가 아니라 점수로 줄을 세운다. 몇 장으로 받은 점수인지를
                      같이 보여준다 — 한 장으로 받은 것과 세 장으로 받은 것은 다르다 */}
                  <span className="block font-mono text-xs text-mute">
                    {c.works}장 · {c.votes.toLocaleString()}표 · {winRateOf(c.votes, c.matches)}
                  </span>
                </span>

                <span className="shrink-0 text-right">
                  <span className="block font-mono text-sm tabular-nums text-ink">
                    {c.score.toLocaleString()}
                  </span>
                  <span className="block text-xs text-mute">이달 점수</span>
                </span>
              </Link>
            </li>
          ))}
        </ol>
      )}

      {rank.hasNextPage && (
        <button
          type="button"
          onClick={() => void rank.fetchNextPage()}
          disabled={rank.isFetchingNextPage}
          className="w-full rounded-sm border border-line-2 bg-surface py-2.5 text-sm text-ink-2 transition hover:border-ink-2 hover:text-ink disabled:opacity-50"
        >
          {rank.isFetchingNextPage ? '불러오는 중' : '더 보기'}
        </button>
      )}
    </RankShell>
  )
}
