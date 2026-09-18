import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { WorkCard } from '@/shared/ui/WorkCard'
import { to } from '@/shared/config/routes'
import type { WorkCard as WorkCardData } from '@/shared/api/schema'

/* 작품 격자.
 *
 * 원본 비율을 살려 배치한다. 잘라서 정사각에 맞추면 작품이 상한다. SC-04
 *
 * **CSS 다단(columns)을 쓰지 않는다.** 다단은 모든 카드가 컬럼 폭으로 고정돼서
 * 가로로 긴 작품이 좁은 칸에 갇힌다 — 같은 그림인데 세로 작품보다 작게 보인다.
 * 게다가 다단은 항목이 늘 때마다 전체를 다시 균등 분배해서, 무한 스크롤로
 * 다음 장이 붙으면 보고 있던 카드가 다른 칸으로 튄다.
 *
 * 그래서 grid 에 잘게 썬 행(ROW)을 깔고 카드마다 몇 행을 쓸지 계산해 넣는다.
 * 가로로 긴 작품은 두 칸을 쓴다. grid 자동 배치는 문서 순서대로 진행하므로
 * 뒤에 붙는다고 앞 카드가 움직이지 않는다.
 */

/** 행 단위. 작을수록 높이가 정확해지고 그만큼 행이 많아진다 */
const ROW = 4
const GAP = 13
/** 이 비율보다 가로로 길면 두 칸을 쓴다. 1536:1024 = 1.5 가 경계 안쪽이다 */
const WIDE = 1.5

/* 넓은 화면에서 노리는 한 칸 폭.
 *
 * 넷으로 고정돼 있던 것을 220 으로 내렸다가 **다시 올렸다.** 한 화면에
 * 더 많이 담으려고 줄였는데, 이 서비스에서 제일 중요한 것이 그림이라
 * 갤러리가 섬네일 판이 돼버렸다. 많이 보여주는 것보다 크게 보여주는 쪽이다.
 *
 * 300 이면 1440 화면에서 네 칸(338px), 1920 에서 다섯 칸이다.
 *
 * 좁은 쪽은 건드리지 않는다. 900 미만에서 칸이 더 늘면 휴대폰에서
 * 그림이 우표만 해진다. 넓어질 때만 칸이 늘어난다. */
const TARGET_CELL = 300

function columnsFor(width: number) {
  if (width < 520) return 2
  if (width < 900) return 3
  return Math.min(5, Math.max(3, Math.round((width + GAP) / (TARGET_CELL + GAP))))
}

interface WorkGridProps {
  works: WorkCardData[]
  hasNext: boolean
  isFetchingNext: boolean
  onLoadMore: () => void
}

export function WorkGrid({ works, hasNext, isFetchingNext, onLoadMore }: WorkGridProps) {
  const navigate = useNavigate()
  const sentinel = useRef<HTMLDivElement>(null)
  const grid = useRef<HTMLDivElement>(null)
  const cols = useColumns(grid)

  useEffect(() => {
    const el = sentinel.current
    if (!el || !hasNext) return

    const io = new IntersectionObserver(
      ([entry]) => {
        if (entry?.isIntersecting) onLoadMore()
      },
      // 바닥에 닿기 전에 미리 부른다. 스크롤이 멈추면 끊긴 느낌이 난다
      { rootMargin: '600px' },
    )
    io.observe(el)
    return () => io.disconnect()
  }, [hasNext, onLoadMore])

  return (
    <>
      <div
        ref={grid}
        style={{
          display: 'grid',
          gridTemplateColumns: `repeat(${cols.count}, minmax(0, 1fr))`,
          gridAutoRows: `${ROW}px`,
          // 세로 간격은 행 수 계산에 넣는다. row-gap 을 주면 두 번 벌어진다
          columnGap: GAP,
          // 넓은 카드가 남긴 빈칸을 뒤 카드가 채운다
          gridAutoFlow: 'row dense',
        }}
      >
        {works.map((w) => {
          const ratio = w.width / w.height
          const span = cols.count >= 3 && ratio >= WIDE ? 2 : 1
          const cardWidth = cols.width * span + GAP * (span - 1)
          const rows = Math.max(1, Math.ceil((cardWidth / ratio + GAP) / ROW))

          return (
            <div key={w.workId} style={{ gridColumn: `span ${span}`, gridRow: `span ${rows}` }}>
              <WorkCard
                thumbUrl={w.thumbUrl}
                width={w.width}
                height={w.height}
                // 카드에 글자를 안 넣기로 했으므로 이름은 alt 로만 남는다.
                // 번호를 쓰고 있었다 — 서버는 처음부터 제목을 주고 있었다
                alt={w.title}
                onClick={() => navigate(to.work(w.workId))}
              />
            </div>
          )
        })}
      </div>

      {hasNext && (
        <div ref={sentinel} className="py-10 text-center">
          {isFetchingNext && <span className="font-mono text-xs text-mute">불러오는 중</span>}
        </div>
      )}
    </>
  )
}

/** 컬럼 수와 한 칸의 실제 폭.
 *
 *  창 크기로 추정하지 않고 컨테이너를 잰다. 갤러리가 어느 폭에 놓이든
 *  맞아야 하고, 행 수 계산이 한 픽셀만 어긋나도 카드 사이가 벌어진다. */
function useColumns(ref: React.RefObject<HTMLDivElement | null>) {
  const [box, setBox] = useState({ count: 4, width: 278 })

  useLayoutEffect(() => {
    const el = ref.current
    if (!el) return

    function measure() {
      const total = el!.getBoundingClientRect().width
      if (total === 0) return
      const count = columnsFor(total)
      const width = (total - GAP * (count - 1)) / count
      setBox((prev) => (prev.count === count && prev.width === width ? prev : { count, width }))
    }

    measure()
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    return () => ro.disconnect()
  }, [ref])

  return box
}
