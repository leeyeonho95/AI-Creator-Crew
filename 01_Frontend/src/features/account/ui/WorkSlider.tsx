import { Link } from 'react-router'
import { Frame } from '@/shared/ui/Frame'
import { Carousel } from '@/shared/ui/Carousel'
import { to } from '@/shared/config/routes'

/* 작품을 한 점씩 건다. 내 프로필 · 공개 프로필 · 멘토 프로필이 같이 쓴다.
 *
 * **격자였다.** 정사각 96~120px 칸에 여섯 장을 깔았다. 이미지가 주인공인
 * 서비스인데 프로필에서 작품이 제일 작았다.
 *
 * 미술관과 같은 규칙이다 — **한 점 앞에 서게 한다.** 액자 바깥 치수는
 * 고정이고 안쪽에서 제 비율대로 담긴다. 자르지 않는다. SC-04
 *
 * 넘기는 것은 보는 사람이 정한다(`Carousel`). 저절로 넘어가던 것을 뺐다.
 */

export interface SlideWork {
  workId: string
  /** 작품 제목. 「작품 407」 같은 번호는 아무 말도 안 한다 (2026-09-23 피드백) */
  title: string
  thumbUrl: string
  styleId: string
  /** 있으면 벽 라벨에 같이 적는다. 멘토 대표작이 레이팅을 넘긴다 */
  rating?: number
}

export function WorkSlider({
  works,
  styleName,
  label = '작품',
}: {
  works: SlideWork[]
  /** 스타일 id 를 이름으로. 부르는 쪽이 목록을 들고 있다 */
  styleName: (id: string) => string
  label?: string
}) {
  if (works.length === 0) return null

  /* 프로필은 스크롤하며 읽는 지면이다. 한 점이 화면 절반을 넘기면 밑에
     성적이 있다는 것 자체가 안 보인다. 옆을 더 보여줘서 액자를 줄인다 */
  return (
    <Carousel label={label} peek={20}>
      {works.map((w) => (
        <Link key={w.workId} to={to.work(w.workId)} className="group block">
          {/* ⚠ **`aspect` 와 `max-h` 를 같이 걸면 안 된다.** 높이가 먼저 잘리는데
              폭은 안 줄어서 액자가 1.8:1 로 **가로로 길쭉해졌다**. 실측 784×432.
              비율은 칸 폭이 정하게 두고, 크기는 엿보기 폭(`PEEK`)으로 조절한다 */}
          {/* ⚠ **`max-h` 를 걸지 않는다.** 높이만 잘리고 폭은 안 줄어 액자가
              가로로 길쭉해진다. 크기는 칸 폭(`peek`)으로 줄인다 */}
          <Frame size="wall" className="aspect-[3/2] w-full">
            <img
              src={w.thumbUrl}
              alt={w.title}
              className="size-full object-contain p-2 transition duration-300 group-hover:scale-[1.02]"
            />
          </Frame>

          {/* 벽 라벨. 액자 밖에 둬야 그림을 안 가린다 */}
          <div className="mt-2 flex items-baseline gap-3">
            <span className="truncate font-display text-base text-ink" title={w.title}>
              {w.title}
            </span>
            <span className="text-sm text-ink-2">{styleName(w.styleId)}</span>
            {w.rating !== undefined && (
              <span className="ml-auto font-mono text-sm tabular-nums text-ink-2">
                {w.rating.toLocaleString()}
              </span>
            )}
          </div>
        </Link>
      ))}
    </Carousel>
  )
}
