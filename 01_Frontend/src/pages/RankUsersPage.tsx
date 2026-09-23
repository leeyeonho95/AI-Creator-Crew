import { Link } from 'react-router'
import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { TierBadge } from '@/shared/ui/TierBadge'
import { to } from '@/shared/config/routes'
import { Avatar } from '@/features/account/ui/Avatar'
import { useCreatorRank } from '@/features/rank/api/queries'
import { useRankStyle } from '@/features/rank/model/useRankStyle'
import { RankShell } from '@/features/rank/ui/RankShell'

/* SC-17 랭킹 · 창작자 · 누적.
 *
 * 점수는 **상위 3개 작품 레이팅의 평균**이다. §6.4
 *
 * 전체 평균을 쓰지 않는 이유 — 실험작을 올리면 평균이 깎이니 아무도 안 올린다.
 * 최고 1개를 쓰지 않는 이유 — 운으로 하나 잘 나온 사람이 상위에 온다.
 * 그 규칙을 화면에도 적어둔다. 안 적으면 왜 내가 낮은지 오해한다.
 *
 * **얼굴은 프로필 사진이다.** 대표작 썸네일을 걸고 있었는데, 창작자 랭킹에서
 * 한 장짜리 작품을 내걸면 그 사람을 그 한 장으로 읽게 된다 — 여기 점수는
 * 세 장의 평균이다. 작품이 보고 싶으면 작품 랭킹이 옆 탭이다.
 */

export default function RankUsersPage() {
  const { styleId, setStyle } = useRankStyle()
  const rank = useCreatorRank(styleId)
  const rows = rank.data?.pages.flatMap((p) => p.items) ?? []

  return (
    <RankShell styleId={styleId} onStyle={setStyle}>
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
          title="아직 순위에 오른 창작자가 없습니다"
          hint="20경기를 채운 작품이 3장 이상이어야 합니다"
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
                  <span className="flex items-center gap-2">
                    <span className="truncate text-ink">{c.creator.nickname}</span>
                    <TierBadge tier={c.tier} />
                  </span>
                </span>

                <span className="shrink-0 text-right">
                  <span className="block font-mono text-sm tabular-nums text-ink">
                    {c.score.toLocaleString()}
                  </span>
                  {/* 몇 장이 집계됐는지 보여준다. 3장 규칙이 눈에 보여야 한다 */}
                  <span className="block font-mono text-xs text-mute">{c.countedWorks}장</span>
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
