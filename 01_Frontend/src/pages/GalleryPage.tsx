import { useCallback } from 'react'
import { Link } from 'react-router'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Band, PageMast } from '@/shared/ui/PageMast'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useGalleryParams } from '@/features/gallery/model/useGalleryParams'
import { useStyles, useTagSuggestions, useWorks } from '@/features/gallery/api/queries'
import { SearchBar } from '@/features/gallery/ui/SearchBar'
import { WorkGrid } from '@/features/gallery/ui/WorkGrid'

/* SC-04 갤러리.
 *
 * 메인이다. 들어오면 먼저 둘러본다.
 * **카드에는 사진만 있다.** 창작자도 레이팅도 티어도 없다.
 * 숫자가 붙는 순간 그림이 아니라 순위를 보게 된다. 정보는 눌렀을 때 나온다.
 */

export default function GalleryPage() {
  const { styleId, tags, sort, setStyle, setSort, addTag, removeTag } = useGalleryParams()

  const styles = useStyles()
  const suggestions = useTagSuggestions(tags)
  const works = useWorks({ styleId, tags, sort })

  const items = works.data?.pages.flatMap((p) => p.items) ?? []
  const total = works.data?.pages[0]?.total

  const loadMore = useCallback(() => {
    if (!works.isFetchingNextPage && works.hasNextPage) works.fetchNextPage()
  }, [works])

  return (
    <div>
      {/* 전시실에 들어서면 먼저 이름과 규모가 있다. 도구는 그 아래 띠로 내린다 */}
      <PageMast
        eyebrow="상설 전시"
        title="지금 걸려 있는 것"
        aside={
          total !== undefined && (
            <span className="font-mono text-sm tabular-nums text-ink-2">
              {total.toLocaleString()}점
            </span>
          )
        }
      />

      <Band label="찾기">
        <SearchBar tags={tags} onAdd={addTag} onRemove={removeTag} />

        {/* 함께 쓰인 태그. 사용자가 태그를 외우고 있지 않아도 좁혀갈 수 있게 한다 */}
        {(suggestions.data?.length ?? 0) > 0 && (
          <div className="mt-3 flex flex-wrap items-center gap-2">
            <span className="font-mono text-xs text-mute">함께 쓰인</span>
            {suggestions.data?.map((s) => (
              <Chip key={s.tag} count={s.count} onClick={() => addTag(s.tag)}>
                #{s.tag}
              </Chip>
            ))}
          </div>
        )}
      </Band>

      <Band
        label="분류"
        aside={
          <div className="flex items-center gap-1">
            <SortButton active={sort === 'recent'} onClick={() => setSort('recent')}>
              최신순
            </SortButton>
            <span className="text-line-2">·</span>
            <SortButton active={sort === 'rating'} onClick={() => setSort('rating')}>
              레이팅순
            </SortButton>
          </div>
        }
      >
        <div className="flex flex-wrap items-center gap-2">
          <Chip selected={styleId === null} onClick={() => setStyle(null)}>
            전체
          </Chip>
          {styles.data?.map((s) => (
            <Chip
              key={s.id}
              selected={styleId === s.id}
              count={s.workCount}
              onClick={() => setStyle(styleId === s.id ? null : s.id)}
            >
              {s.name}
            </Chip>
          ))}
        </div>
      </Band>

      <div className="pt-8">
        {works.isPending ? (
          <GridSkeleton />
        ) : items.length === 0 ? (
          <EmptyResult hasFilter={tags.length > 0 || styleId !== null} />
        ) : (
          <WorkGrid
            works={items}
            hasNext={works.hasNextPage}
            isFetchingNext={works.isFetchingNextPage}
            onLoadMore={loadMore}
          />
        )}
      </div>
    </div>
  )
}

function SortButton({
  active,
  onClick,
  children,
}: {
  active: boolean
  onClick: () => void
  children: React.ReactNode
}) {
  return (
    <button
      onClick={onClick}
      aria-pressed={active}
      className={`px-1 text-sm ${active ? 'text-ink' : 'text-mute hover:text-ink-2'}`}
    >
      {children}
    </button>
  )
}

function EmptyResult({ hasFilter }: { hasFilter: boolean }) {
  if (hasFilter) {
    return (
      <EmptyState
        title="조건에 맞는 작품이 없습니다"
        hint="태그를 하나 줄이거나 스타일 필터를 풀어보세요"
      />
    )
  }
  return (
    <EmptyState
      title="아직 걸린 작품이 없습니다"
      hint="첫 작품을 올리면 여기에 걸립니다"
      action={
        <Link to={PATH.STUDIO}>
          <Button size="sm">스튜디오로</Button>
        </Link>
      }
    />
  )
}

/** 로딩 중에도 격자 모양을 유지한다. 빈 화면이 번쩍이면 배치가 흔들려 보인다.
 *  넓은 칸을 섞어두는 것도 진짜 격자와 같은 이유다 */
function GridSkeleton() {
  const cells: Array<[number, number]> = [
    [220, 1],
    [300, 1],
    [180, 2],
    [260, 1],
    [340, 1],
    [200, 1],
    [280, 2],
    [240, 1],
    [190, 1],
    [320, 1],
    [210, 1],
    [270, 1],
  ]
  return (
    <div className="grid grid-cols-2 gap-[13px] sm:grid-cols-3 lg:grid-cols-4">
      {cells.map(([h, span], i) => (
        <div
          key={i}
          className={`animate-pulse rounded-sm bg-sunken ${span === 2 ? 'sm:col-span-2' : ''}`}
          style={{ height: h }}
        />
      ))}
    </div>
  )
}
