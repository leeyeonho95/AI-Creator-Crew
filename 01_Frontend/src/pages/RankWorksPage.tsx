import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { useWorkRank } from '@/features/rank/api/queries'
import { useRankStyle } from '@/features/rank/model/useRankStyle'
import { RankShell } from '@/features/rank/ui/RankShell'
import { RankGrid } from '@/features/rank/ui/RankGrid'
import { NO_VALUE } from '@/shared/lib/glyph'

/* SC-17 랭킹 · 작품 · 누적.
 *
 * **기본 단위는 작품이다.** 레이팅이 작품마다 쌓이므로 순위도 작품으로 나온다.
 *
 * **승률로 정렬하지 않는다.** 3전 3승이 100% 로 1등이 되면 안 된다.
 * 정렬은 레이팅, 승률은 참고용으로만 보여준다.
 *
 * 값은 **누적**이다. 그 달 성적은 월별 랭킹(/rank)이 따로 센다 — 그쪽이 기본 화면이다.
 *
 * **화면에는 작품과 등수만 남긴다.** 레이팅·경기·승률은 정렬을 정한 값이지
 * 스무 줄씩 읽을 값이 아니다 — 작품 상세에 성적표가 따로 있다.
 */

export default function RankWorksPage() {
  const { styleId, setStyle } = useRankStyle()
  const rank = useWorkRank(styleId)

  const rows = rank.data?.pages.flatMap((p) => p.items) ?? []

  return (
    <RankShell styleId={styleId} onStyle={setStyle}>
      {rank.isPending ? (
        <Skeleton />
      ) : rank.isError ? (
        <ErrorState
          title="순위를 불러오지 못했습니다"
          hint="잠시 뒤에 다시 시도해주세요"
          onRetry={() => void rank.refetch()}
        />
      ) : rows.length === 0 ? (
        <EmptyState
          title="아직 순위에 오른 작품이 없습니다"
          hint={`${RANKING_THRESHOLD}경기를 채운 작품부터 올라옵니다`}
        />
      ) : (
        <>
          {/* **세는 값은 화면이 정한다.** 누적은 레이팅으로 줄을 세우므로
              레이팅이 첫 칸이고, 경기와 승률이 그 근거다 */}
          <RankGrid
            items={rows.map((r) => ({
              ...r,
              stats: [
                { label: '레이팅', value: r.rating.toLocaleString() },
                { label: '경기', value: `${r.matchCount}` },
                {
                  label: '승률',
                  value: r.winRate === null ? NO_VALUE : `${Math.round(r.winRate * 100)}%`,
                  // 반을 넘겼는지가 한눈에 보여야 한다. 작품 상세와 같은 규칙
                  ...(r.winRate === null
                    ? {}
                    : { tone: r.winRate >= 0.5 ? ('ok' as const) : ('alert' as const) }),
                },
              ],
            }))}
          />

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
