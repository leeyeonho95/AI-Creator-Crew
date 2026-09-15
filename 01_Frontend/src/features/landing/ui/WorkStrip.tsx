import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { PATH, to } from '@/shared/config/routes'
import type { RankRow } from '@/shared/api/schema'

/* 이번 주 전시 — 걸린 줄.
 *
 * **자르지 않는다.** 정사각 격자에 넣으면 세로 작품이 잘리는데, 작품을 다루는
 * 제품에서 그건 그냥 훼손이다. 그래서 가로비를 그대로 두고 높이만 맞춘다.
 *
 * **높이도 한 값으로 고정하지 않는다.** 전부 같은 높이로 세우면 목록으로 읽힌다.
 * 실제 전시장 벽처럼 크기가 들쭉날쭉해야 「걸려 있다」로 읽힌다. 다만 무작위로
 * 흔들면 지저분해지므로 정해둔 눈금을 돌려 쓴다.
 *
 * 순위는 **숫자를 크게 적지 않는다.** 1위라고 써 붙이면 그림보다 숫자를 먼저 본다.
 * 벽 라벨처럼 작게, 작품 아래에 둔다.
 */

/** 높이 눈금. 이 배열을 돌려 쓴다 — 무작위가 아니라 반복되는 리듬이다 */
const HEIGHTS = [0.78, 1, 0.66, 0.9, 0.72] as const

/** 가장 큰 작품의 높이(px). 나머지는 이 값에 눈금을 곱한다 */
const TALLEST = 380

export function WorkStrip({ works }: { works: RankRow[] }) {
  if (works.length === 0) return null

  return (
    <section className="border-t border-line">
      <div className="flex items-baseline justify-between py-4">
        <h2 className="text-xs uppercase text-ink-2">이번 주 전시</h2>
        <Link to={PATH.RANK} className="text-xs tracking-wide text-ink-2 hover:text-ink">
          전체 순위 →
        </Link>
      </div>

      {/* 좁은 화면에서는 줄이 넘치는 게 정상이다. 옆으로 밀어서 본다 */}
      <div className="-mx-6 overflow-x-auto px-6 pb-10">
        <ul className="flex items-end gap-6" style={{ minHeight: TALLEST }}>
          {works.map((w, i) => (
            <Hung key={w.workId} work={w} scale={HEIGHTS[i % HEIGHTS.length]!} delay={i * 90} />
          ))}
        </ul>
      </div>
    </section>
  )
}

function Hung({ work, scale, delay }: { work: RankRow; scale: number; delay: number }) {
  const ref = useRef<HTMLLIElement>(null)
  // 관찰자를 못 쓰는 환경(테스트 jsdom 등)에서는 처음부터 보여준다.
  // 효과에서 켜면 한 번 안 보이는 프레임이 생기고 렌더가 한 번 더 돈다
  const [shown, setShown] = useState(() => typeof IntersectionObserver === 'undefined')

  /* 스크롤로 들어올 때 떠오른다. 한 번 뜨면 다시 숨기지 않는다 —
     오르내릴 때마다 깜빡이면 멀미가 난다 */
  useEffect(() => {
    const el = ref.current
    if (!el || typeof IntersectionObserver === 'undefined') return

    const io = new IntersectionObserver(
      ([e]) => {
        if (e?.isIntersecting) {
          setShown(true)
          io.disconnect()
        }
      },
      { rootMargin: '0px 0px -10% 0px' },
    )
    io.observe(el)
    return () => io.disconnect()
  }, [])

  const height = Math.round(TALLEST * scale)
  const ratio = work.height > 0 ? work.width / work.height : 1

  return (
    <li
      ref={ref}
      className={[
        'shrink-0 transition-all duration-700 ease-out motion-reduce:transition-none',
        shown ? 'translate-y-0 opacity-100' : 'translate-y-4 opacity-0',
      ].join(' ')}
      style={{ transitionDelay: `${delay}ms` }}
    >
      <Link to={to.work(work.workId)} className="group block">
        <img
          src={work.thumbUrl}
          alt=""
          width={work.width}
          height={work.height}
          loading="lazy"
          decoding="async"
          className="block bg-sunken object-contain transition group-hover:opacity-90"
          style={{ height, width: Math.round(height * ratio) }}
        />

        {/* 벽 라벨. 제목 대신 순위와 창작자, 그리고 그 숫자가 몇 판에서 나왔는지 */}
        <p className="mt-3 font-display text-xs tracking-wide text-ink">
          <span className="text-ink-2">{work.rank}</span> {work.creatorNickname}
        </p>
        <p className="font-mono text-xs text-mute">
          {work.rating.toLocaleString()} · {work.matchCount.toLocaleString()}판
        </p>
      </Link>
    </li>
  )
}
