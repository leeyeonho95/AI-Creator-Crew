/* 레이팅 추이.
 *
 * **차트 라이브러리를 넣지 않는다.** 선 하나 그리려고 수백 KB를 받을 이유가
 * 없다. 축도 눈금도 필요 없다 — 읽어야 하는 것은 「올랐나 내렸나」뿐이다.
 *
 * viewBox 로만 그리고 폭은 CSS 가 정한다. 부모 크기를 재지 않으므로
 * 리사이즈에 다시 그릴 일도 없다.
 */

interface Point {
  at: number
  rating: number
}

const W = 600
const H = 96
const PAD = 8

export function RatingTrend({ points }: { points: Point[] }) {
  if (points.length < 2) {
    return <p className="text-sm text-ink-2">추이를 그릴 만큼 경기가 쌓이지 않았습니다</p>
  }

  const values = points.map((p) => p.rating)
  const lo = Math.min(...values)
  const hi = Math.max(...values)
  // 값이 전부 같으면 0 으로 나눈다. 그때는 가운데 직선으로 둔다
  const span = hi - lo || 1

  const x = (i: number) => PAD + (i / (points.length - 1)) * (W - PAD * 2)
  const y = (v: number) => PAD + (1 - (v - lo) / span) * (H - PAD * 2)

  const line = points.map((p, i) => `${i === 0 ? 'M' : 'L'} ${x(i)} ${y(p.rating)}`).join(' ')
  const area = `${line} L ${x(points.length - 1)} ${H} L ${x(0)} ${H} Z`

  const first = values[0]!
  const last = values[values.length - 1]!
  const delta = last - first

  return (
    <div className="rounded-sm border border-line bg-surface p-2.5">
      <svg
        viewBox={`0 0 ${W} ${H}`}
        className="h-24 w-full"
        preserveAspectRatio="none"
        role="img"
        aria-label={`레이팅 추이 ${first} 에서 ${last}`}
      >
        <path d={area} fill="var(--color-sunken)" />
        <path
          d={line}
          fill="none"
          stroke="var(--color-accent)"
          strokeWidth={2}
          strokeLinejoin="round"
          // 폭이 늘어나도 선 두께는 그대로여야 한다
          vectorEffect="non-scaling-stroke"
        />
      </svg>

      <div className="mt-2 flex items-baseline justify-between font-mono text-xs">
        <span className="text-mute">{first.toLocaleString()}</span>
        <span className={delta > 0 ? 'text-ok' : delta < 0 ? 'text-accent' : 'text-mute'}>
          {delta > 0 ? '+' : ''}
          {delta.toLocaleString()}
        </span>
        <span className="text-ink">{last.toLocaleString()}</span>
      </div>
    </div>
  )
}
