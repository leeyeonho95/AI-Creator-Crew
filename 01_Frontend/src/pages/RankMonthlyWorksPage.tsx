import { EmptyState } from '@/shared/ui/EmptyState'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { ErrorState } from '@/shared/ui/ErrorState'
import { useMonthlyWorkRank } from '@/features/rank/api/queries'
import { useRankStyle } from '@/features/rank/model/useRankStyle'
import { RankShell } from '@/features/rank/ui/RankShell'
import { RankGrid } from '@/features/rank/ui/RankGrid'
import { MonthLead } from '@/features/rank/ui/monthly'

/* 랭킹 · 작품 · 월별.
 *
 * 누적과 **세는 값이 다르다.** 누적 레이팅이 아니라 그 달에 받은 표다.
 * 달이 바뀌면 0부터 다시 센다.
 *
 * **화면에는 작품과 등수만 남긴다.** 누적과 나란히 같은 모양이다 —
 * 세는 값이 다를 뿐 「이 스타일에서 몇 등인가」를 보는 자리는 같다.
 * ⚠ 그 달 표 수가 화면에서 사라졌다. 되살릴 자리는 시상대 액자 밑이다.
 *
 * 누적 20경기 문턱도 안 건다. 「이번 달에 잘한 사람」을 뽑는 자리라
 * 누적 조건을 그대로 가져오면 누적 랭킹을 한 번 더 그리는 것밖에 안 된다.
 */

export default function RankMonthlyWorksPage() {
  const { styleId, setStyle } = useRankStyle()
  const rank = useMonthlyWorkRank(styleId)

  const first = rank.data?.pages[0]
  const rows = rank.data?.pages.flatMap((p) => p.items) ?? []

  return (
    <RankShell
      styleId={styleId}
      onStyle={setStyle}
      lead={first && <MonthLead month={first.month} />}
    >
      {rank.isPending ? (
        <Skeleton />
      ) : rank.isError ? (
        <ErrorState
          title="순위를 불러오지 못했습니다"
          hint="잠시 뒤에 다시 시도해주세요"
          onRetry={() => void rank.refetch()}
        />
      ) : rows.length === 0 ? (
        /* **「겨룬 적이 없다」와 「20경기를 못 채웠다」는 다른 말이다.**
           달 초에는 늘 뒤엣것이다 — 그때 「겨룬 작품이 없습니다」라고 하면
           투표가 안 돈 줄로 읽힌다. 서버가 주는 `entered` 로 가른다 */
        <EmptyState
          title={
            (first?.entered ?? 0) > 0
              ? `아직 ${RANKING_THRESHOLD}경기를 채운 작품이 없습니다`
              : '이번 달에 겨룬 작품이 아직 없습니다'
          }
          hint={
            (first?.entered ?? 0) > 0
              ? `${first?.entered}작이 겨루는 중입니다. ${RANKING_THRESHOLD}경기를 채우면 순위에 오릅니다`
              : '투표가 한 번이라도 돌면 여기에 올라옵니다'
          }
        />
      ) : (
        <>
          {/* **그 달 Elo 로 줄을 세운다.** 표 수가 아니다.
              칸 이름을 「이달 레이팅」으로 둬서 누적과 구분한다 — 누적은 평생
              레이팅이고 이건 그 달 경기만으로 1000 부터 다시 센 값이라 다른
              숫자다. 표·경기는 정렬에 안 쓰지만 근거로 같이 보여준다 */}
          <RankGrid
            items={rows.map((r) => ({
              ...r,
              stats: [
                { label: '이달 레이팅', value: r.rating.toLocaleString() },
                { label: '표', value: r.votes.toLocaleString() },
                { label: '경기', value: `${r.matches}` },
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
