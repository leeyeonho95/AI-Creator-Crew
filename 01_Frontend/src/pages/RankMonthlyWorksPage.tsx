import { Link } from 'react-router'
import { EmptyState } from '@/shared/ui/EmptyState'
import { to } from '@/shared/config/routes'
import { useMonthlyWorkRank } from '@/features/rank/api/queries'
import { useRankStyle } from '@/features/rank/model/useRankStyle'
import { RankShell } from '@/features/rank/ui/RankShell'
import { RankPodium } from '@/features/rank/ui/RankPodium'
import { MonthLead, winRateOf } from '@/features/rank/ui/monthly'
import type { MonthlyRankRow } from '@/shared/api/schema'

/* 랭킹 · 작품 · 월별.
 *
 * 실시간과 **세는 값이 다르다.** 누적 레이팅이 아니라 그 달에 받은 표다.
 * 달이 바뀌면 0부터 다시 센다.
 *
 * **레이팅을 같이 보여주지 않는다.** 한 줄에 두 숫자가 있으면 어느 쪽으로
 * 줄이 세워진 건지 모른다. 누적이 궁금하면 실시간 탭이 바로 위에 있다.
 *
 * 누적 20경기 문턱도 안 건다. 「이번 달에 잘한 사람」을 뽑는 자리라
 * 누적 조건을 그대로 가져오면 실시간 랭킹을 한 번 더 그리는 것밖에 안 된다.
 */

export default function RankMonthlyWorksPage() {
  const { styleId, setStyle } = useRankStyle()
  const rank = useMonthlyWorkRank(styleId)

  const first = rank.data?.pages[0]
  const rows = rank.data?.pages.flatMap((p) => p.items) ?? []
  const podium = rows.slice(0, 3)
  const rest = rows.slice(3)

  return (
    <RankShell
      styleId={styleId}
      onStyle={setStyle}
      lead={first && <MonthLead month={first.month} ongoing={first.ongoing} />}
    >
      {rank.isPending ? (
        <Skeleton />
      ) : rows.length === 0 ? (
        <EmptyState
          title="이번 달에 겨룬 작품이 아직 없습니다"
          hint="투표가 한 번이라도 돌면 여기에 올라옵니다"
        />
      ) : (
        <>
          <RankPodium
            items={podium.map((r) => ({ ...r, value: `${r.votes.toLocaleString()}표` }))}
          />

          <Table rows={rest} />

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
        </>
      )}
    </RankShell>
  )
}

function Table({ rows }: { rows: MonthlyRankRow[] }) {
  if (rows.length === 0) return null

  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[30rem] border-collapse text-sm">
        <thead>
          <tr className="border-b border-line text-left">
            <Th className="w-16 pr-3 text-right">순위</Th>
            <Th colSpan={2}>작품</Th>
            <Th className="text-right">표</Th>
            <Th className="w-16 text-right">경기</Th>
            <Th className="w-16 text-right">승률</Th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.workId} className="border-b border-line last:border-0 hover:bg-sunken/60">
              <td className="py-2.5 pr-3 text-right font-mono tabular-nums text-mute">{r.rank}</td>
              <td className="w-12 py-2.5">
                <Link to={to.work(r.workId)}>
                  <img
                    src={r.thumbUrl}
                    alt=""
                    className="size-[--size-plate] shrink-0 rounded-sm bg-sunken object-cover"
                    loading="lazy"
                  />
                </Link>
              </td>
              <td className="py-2.5 pl-3">
                {/* 창작자는 작게. 부차적이다 — 이 표의 주인공은 작품이다 */}
                <Link to={to.work(r.workId)} className="block truncate text-ink">
                  작품 {r.workId}
                </Link>
                <span className="block text-xs text-mute">{r.creatorNickname}</span>
              </td>
              <td className="py-2.5 text-right font-mono tabular-nums text-ink">
                {r.votes.toLocaleString()}
              </td>
              <td className="py-2.5 text-right font-mono tabular-nums text-ink-2">{r.matches}</td>
              <td className="py-2.5 text-right font-mono tabular-nums text-mute">
                {winRateOf(r.votes, r.matches)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function Th({
  children,
  className = '',
  colSpan,
}: {
  children: React.ReactNode
  className?: string
  colSpan?: number
}) {
  return (
    <th colSpan={colSpan} className={`pb-2 font-mono text-xs font-normal text-mute ${className}`}>
      {children}
    </th>
  )
}

function Skeleton() {
  return (
    <div className="space-y-3">
      <div className="grid grid-cols-3 gap-3">
        {[0, 1, 2].map((i) => (
          <div key={i} className="aspect-square animate-pulse rounded-sm bg-sunken" />
        ))}
      </div>
      <div className="h-64 animate-pulse rounded-sm bg-sunken" />
    </div>
  )
}
