import { useEffect, useRef } from 'react'
import { useNavigate } from 'react-router'
import { WorkCard } from '@/shared/ui/WorkCard'
import { to } from '@/shared/config/routes'
import type { WorkCard as WorkCardData } from '@/shared/api/schema'

/* 작품 격자.
 *
 * 원본 비율을 살려 세로로 흐르게 배치한다. 잘라서 정사각에 맞추면 작품이 상한다.
 * CSS columns 를 쓴다 — 이미지 높이를 미리 몰라도 되고, 카드에 aspect-ratio 가
 * 박혀 있어서 로드 전에도 자리가 잡힌다.
 *
 * 컬럼 수  데스크톱 4 · 태블릿 3 · 모바일 2   SC-04
 */

interface WorkGridProps {
  works: WorkCardData[]
  hasNext: boolean
  isFetchingNext: boolean
  onLoadMore: () => void
}

export function WorkGrid({ works, hasNext, isFetchingNext, onLoadMore }: WorkGridProps) {
  const navigate = useNavigate()
  const sentinel = useRef<HTMLDivElement>(null)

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
      <div className="columns-2 gap-[13px] sm:columns-3 lg:columns-4">
        {works.map((w) => (
          <WorkCard
            key={w.workId}
            thumbUrl={w.thumbUrl}
            width={w.width}
            height={w.height}
            // 카드에 글자를 안 넣기로 했으므로 이름은 alt 로만 남는다.
            // 제목 데이터가 없어서 번호를 쓴다
            alt={`작품 ${w.workId}`}
            onClick={() => navigate(to.work(w.workId))}
          />
        ))}
      </div>

      {hasNext && (
        <div ref={sentinel} className="py-10 text-center">
          {isFetchingNext && <span className="font-mono text-xs text-mute">불러오는 중</span>}
        </div>
      )}
    </>
  )
}
