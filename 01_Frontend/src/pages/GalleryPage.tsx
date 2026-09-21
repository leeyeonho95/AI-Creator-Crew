import { useCallback } from 'react'
import { Link } from 'react-router'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { ExhibitBar, ExhibitNote } from '@/shared/ui/Exhibit'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { RATING_SORT_READY, useGalleryParams } from '@/features/gallery/model/useGalleryParams'
import { useStyles, useTagSuggestions, useWorks } from '@/features/gallery/api/queries'
import { SearchBar } from '@/features/gallery/ui/SearchBar'
import { WorkGrid } from '@/features/gallery/ui/WorkGrid'

/* SC-04 갤러리.
 *
 * 메인이다. 들어오면 먼저 둘러본다.
 * **카드에는 사진만 있다.** 창작자도 레이팅도 티어도 없다.
 * 숫자가 붙는 순간 그림이 아니라 순위를 보게 된다. 정보는 눌렀을 때 나온다.
 *
 * ── 지면 ──────────────────────────────────────────────────
 *
 * 전에는 제호 · 찾기 띠 · 분류 띠로 상단 440px 을 쓰고 작품이 첫 화면
 * 밖으로 밀려 있었다. 도구가 작품보다 무거웠다.
 *
 * 지금은 제목 줄을 아예 없앴다. 찾기·분류·정렬이 **따라오는 한 줄**에
 * 다 들어간다. 고른 태그와 제안은 있을 때만 한 줄 더 나온다.
 * 도구가 48px, 작품이 그 아래 전부다.
 */

export default function GalleryPage() {
  const { styleId, tags, sort, setStyle, setSort, addTag, removeTag } = useGalleryParams()

  const styles = useStyles()
  const suggestions = useTagSuggestions(tags)
  const works = useWorks({ styleId, tags, sort })

  const items = works.data?.pages.flatMap((p) => p.items) ?? []

  const loadMore = useCallback(() => {
    if (!works.isFetchingNextPage && works.hasNextPage) works.fetchNextPage()
  }, [works])

  return (
    <div>
      {/* 제호를 안 단다.
          「지금 걸려 있는 것 240점」이 한 줄을 통째로 먹었는데, **갤러리에
          들어온 사람은 여기가 갤러리인 줄 이미 안다** — 네브바에 「갤러리」가
          켜져 있다. 개수도 고르는 데 안 쓰인다. 그만큼 작품이 올라온다.

          그래서 도구막대가 첫 줄이 되고, 찾기도 같은 줄로 들어왔다 */}
      <ExhibitBar
        /* 분류가 왼쪽, 찾기와 정렬이 오른쪽이다.
           **먼저 고르는 것이 왼쪽이다** — 일곱 칩은 눈으로 훑어 고르고,
           찾기는 찾을 말이 떠올랐을 때 가는 자리다. 둘 다 오른쪽 `aside` 라
           칩이 넘쳐도 안 밀린다 */
        aside={
          <>
            <SearchBar tags={tags} onAdd={addTag} onRemove={removeTag} className="w-40 sm:w-56" />
            <span className="h-4 w-px bg-line-2" aria-hidden="true" />
            <div className="flex items-center gap-1">
              <SortButton active={sort === 'recent'} onClick={() => setSort('recent')}>
                최신순
              </SortButton>
              <span className="text-line-2">·</span>
              {/* 🟡 레이팅이 아직 없어서 서버가 이 정렬을 400 으로 막는다.
                  누를 수 있게 두면 갤러리가 통째로 빈다 — 왜 못 쓰는지만 말한다 */}
              <SortButton
                active={sort === 'rating'}
                disabled={!RATING_SORT_READY}
                title={RATING_SORT_READY ? undefined : '레이팅이 쌓이면 열립니다'}
                onClick={() => setSort('rating')}
              >
                레이팅순
              </SortButton>
            </div>
          </>
        }
      >
        <Chip selected={styleId === null} onClick={() => setStyle(null)}>
          전체
        </Chip>
        {styles.data?.map((s) => (
          <Chip
            key={s.id}
            selected={styleId === s.id}
            onClick={() => setStyle(styleId === s.id ? null : s.id)}
          >
            {s.name}
          </Chip>
        ))}
      </ExhibitBar>

      {/* **태그를 하나라도 골랐을 때만** 나온다. 아무것도 안 골랐을 때
          인기 태그를 늘 펼쳐두면 그 줄만큼 작품이 영영 내려간다.
          좁혀가는 건 첫 태그를 넣은 다음부터 필요해지는 일이다 */}
      {tags.length > 0 && (
        <ExhibitNote>
          {tags.map((t) => (
            <Chip key={t} selected onRemove={() => removeTag(t)}>
              #{t}
            </Chip>
          ))}

          {(suggestions.data?.length ?? 0) > 0 && (
            <>
              <span className="ml-2 font-mono text-xs text-mute">함께 쓰인</span>
              {suggestions.data?.map((s) => (
                <Chip key={s.tag} count={s.count} onClick={() => addTag(s.tag)}>
                  #{s.tag}
                </Chip>
              ))}
            </>
          )}
        </ExhibitNote>
      )}

      <div className="pt-6">
        {works.isPending ? (
          <GridSkeleton />
        ) : works.isError ? (
          <ErrorState
            title="작품을 불러오지 못했습니다"
            hint="갤러리를 가져오는 중에 끊겼습니다"
            onRetry={() => void works.refetch()}
          />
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
  disabled,
  title,
  onClick,
  children,
}: {
  active: boolean
  disabled?: boolean
  title?: string
  onClick: () => void
  children: React.ReactNode
}) {
  return (
    <button
      onClick={onClick}
      disabled={disabled}
      title={title}
      aria-pressed={active}
      className={[
        'whitespace-nowrap px-1 text-sm',
        disabled
          ? 'cursor-not-allowed text-line-2'
          : active
            ? 'text-ink'
            : 'text-mute hover:text-ink-2',
      ].join(' ')}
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
