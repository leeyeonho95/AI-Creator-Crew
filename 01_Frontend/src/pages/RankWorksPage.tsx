import { Link } from 'react-router'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Frame } from '@/shared/ui/Frame'
import { TierBadge } from '@/shared/ui/TierBadge'
import { to } from '@/shared/config/routes'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { useWorkRank } from '@/features/rank/api/queries'
import { useRankStyle } from '@/features/rank/model/useRankStyle'
import { RankShell } from '@/features/rank/ui/RankShell'
import type { RankRow } from '@/shared/api/schema'

/* SC-17 랭킹 · 작품.
 *
 * **기본 단위는 작품이다.** 레이팅이 작품마다 쌓이므로 순위도 작품으로 나온다.
 *
 * **승률로 정렬하지 않는다.** 3전 3승이 100% 로 1등이 되면 안 된다.
 * 정렬은 레이팅, 승률은 참고용으로만 보여준다.
 */

export default function RankWorksPage() {
  const { styleId, setStyle } = useRankStyle()
  const rank = useWorkRank(styleId)

  const rows = rank.data?.pages.flatMap((p) => p.items) ?? []
  const podium = rows.slice(0, 3)
  const rest = rows.slice(3)

  return (
    <RankShell styleId={styleId} onStyle={setStyle}>
      {rank.isPending ? (
        <Skeleton />
      ) : rows.length === 0 ? (
        <EmptyState
          title="아직 순위에 오른 작품이 없습니다"
          hint={`${RANKING_THRESHOLD}경기를 채운 작품부터 올라옵니다`}
        />
      ) : (
        <>
          {/* 상위 3작만 액자로 크게. 나머지는 표다 —
              전부 크게 두면 스크롤만 길어지고 순위가 안 읽힌다 */}
          <ol className="grid grid-cols-3 gap-3">
            {podium.map((r) => (
              <li key={r.workId}>
                <Link to={to.work(r.workId)} className="group block">
                  {/* 액자 바깥은 셋이 같고 안쪽 작품은 제 비율을 지킨다.
                      전에는 1:1 로 잘라서 순위표가 작품을 훼손하고 있었다 */}
                  <Frame size="exhibit" className="aspect-square w-full">
                    <img
                      src={r.thumbUrl}
                      alt={`${r.rank}위 작품`}
                      width={r.width}
                      height={r.height}
                      className="size-full object-contain transition duration-200 group-hover:scale-[1.03]"
                    />
                    <span className="absolute left-2 top-2 rounded-sm bg-ink/80 px-2 py-0.5 font-mono text-xs text-white">
                      {r.rank}
                    </span>
                  </Frame>
                  <div className="mt-2 flex items-baseline gap-2">
                    <span className="truncate text-sm text-ink-2">{r.creatorNickname}</span>
                    <span className="ml-auto font-mono text-sm tabular-nums text-ink">
                      {r.rating.toLocaleString()}
                    </span>
                  </div>
                </Link>
              </li>
            ))}
          </ol>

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

function Table({ rows }: { rows: RankRow[] }) {
  if (rows.length === 0) return null

  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[34rem] border-collapse text-sm">
        <thead>
          <tr className="border-b border-line text-left">
            <Th className="w-12 text-right">순위</Th>
            <Th colSpan={2}>작품</Th>
            <Th className="text-right">레이팅</Th>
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
                <span className="flex items-center gap-1.5 text-xs text-mute">
                  {r.creatorNickname}
                  <TierBadge tier={r.tier} />
                </span>
              </td>
              <td className="py-2.5 text-right font-mono tabular-nums text-ink">
                {r.rating.toLocaleString()}
              </td>
              <td className="py-2.5 text-right font-mono tabular-nums text-ink-2">
                {r.matchCount}
              </td>
              <td className="py-2.5 text-right font-mono tabular-nums text-mute">
                {r.winRate === null ? '—' : `${Math.round(r.winRate * 100)}%`}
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
    <th
      colSpan={colSpan}
      className={`pb-2 font-mono text-[11px] font-normal tracking-widest text-mute ${className}`}
    >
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
