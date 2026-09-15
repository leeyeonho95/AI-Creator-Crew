import { Link } from 'react-router'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Frame } from '@/shared/ui/Frame'
import { TierBadge } from '@/shared/ui/TierBadge'
import { to } from '@/shared/config/routes'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { MIN_RATIO } from '@/shared/lib/fitArea'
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
          <ol className="grid grid-cols-3 items-end gap-3">
            {podium.map((r) => (
              <li key={r.workId} className="flex flex-col items-center">
                {/* 액자와 벽 라벨이 같은 폭이어야 한다. 라벨을 칸 폭에 맞추면
                    레이팅 숫자가 옆 액자 아래로 밀려가 누구 것인지 안 보인다 */}
                <Link
                  to={to.work(r.workId)}
                  className="group block"
                  style={{ width: frameWidth(r, podium) }}
                >
                  {/* 액자 바깥은 셋이 같고 안쪽 작품은 제 비율을 지킨다.
                      전에는 1:1 로 잘라서 순위표가 작품을 훼손하고 있었다 */}
                  <Frame
                    size="exhibit"
                    className="w-full"
                    /* **액자가 작품 비율을 따른다.** 정사각으로 고정하면 세로 작품
                       둘레에 매트만 잔뜩 남아서, 1위 작품이 3위보다 작아 보였다.
                       비율은 투표와 같은 범위로 묶어 한 점이 줄을 다 먹지 않게 한다 */
                    style={{ aspectRatio: `${clampRatio(r.width, r.height)}` }}
                    /* 순위는 몰딩 위에 얹는다. 매트에 띄우면 작품 여백을
                       침범해서 액자가 아니라 배지 붙인 사진이 된다 */
                    corner={
                      <span className="absolute -left-1 -top-1 bg-oak px-2 py-0.5 font-mono text-xs text-light">
                        {r.rank}
                      </span>
                    }
                  >
                    <img
                      src={r.thumbUrl}
                      alt={`${r.rank}위 작품`}
                      width={r.width}
                      height={r.height}
                      className="size-full object-contain transition duration-200 group-hover:scale-[1.03]"
                    />
                  </Frame>
                  <div className="mt-2 flex w-full items-baseline gap-2">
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
            <Th className="w-16 pr-3 text-right">순위</Th>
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

/** 액자 비율. 투표와 같은 0.5~2.0 으로 묶는다 */
function clampRatio(w: number, h: number) {
  if (w <= 0 || h <= 0) return 1
  return Math.min(Math.max(w / h, MIN_RATIO), 1 / MIN_RATIO)
}

/* 상위 3작의 액자 크기.
 *
 * **비율은 각자 지키되 면적은 같게 한다.** 투표 화면이 쓰는 규칙과 같다.
 * 정사각으로 맞추면 세로 작품 둘레에 매트만 남고, 비율대로 두면 세로 작품이
 * 가로 작품의 네 배로 커져서 1·2위가 뒤집혀 보인다. 면적이 같아야 셋이
 * 같은 무게로 걸린다.
 *
 * 면적이 같으면 폭은 √비율에 비례한다. 가장 넓은 것이 칸을 꽉 채우도록
 * 맞추면 나머지는 저절로 그 안에 들어온다. */
function frameWidth(row: RankRow, podium: RankRow[]) {
  const r = clampRatio(row.width, row.height)
  const widest = Math.max(...podium.map((p) => clampRatio(p.width, p.height)))
  return `${(Math.sqrt(r / widest) * 100).toFixed(2)}%`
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
