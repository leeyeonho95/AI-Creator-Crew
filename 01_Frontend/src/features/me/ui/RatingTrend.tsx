/* 레이팅 추이.
 *
 * **차트 라이브러리를 넣지 않는다.** 선 하나 그리려고 수백 KB를 받을 이유가
 * 없다. viewBox 로만 그리고 폭은 CSS 가 정한다.
 *
 * ── 가로는 시간이다 ───────────────────────────────────────
 *
 * 전에는 점을 **순서대로 등간격**으로 찍고 축도 눈금도 두지 않았다. 읽을 것이
 * 「올랐나 내렸나」뿐이라고 봤기 때문인데, 그러면 **하루에 몰아서 치른
 * 20경기와 두 달에 걸친 20경기가 똑같은 그림**이 된다. 언제 움직였는지가
 * 빠지면 무엇을 바꿔서 그렇게 됐는지 짚을 수가 없다.
 *
 *   가로  경기 시각. 눈금은 5일마다 — 길어지면 10·20·30일로 벌린다
 *   세로  레이팅. 25 단위로 끊어 위아래를 넓히고 눈금 셋을 단다
 *
 * 그래프 밑에 `처음 / 증감 / 지금` 세 숫자를 한 줄 더 달았었다. 선이 이미
 * 하는 말이라 **같은 것을 두 번** 적은 셈이었고, 지금 레이팅은 바로 위
 * 성적 칸에도 또 있었다. 지웠다.
 *
 * ── 글자는 SVG 밖에 둔다 ──────────────────────────────────
 *
 * 선을 폭에 맞춰 늘이려고 `preserveAspectRatio="none"` 을 쓰는데, 그 안에
 * `<text>` 를 넣으면 **글자까지 같이 늘어난다.** 눈금 글자는 HTML 로 얹고
 * 위치만 퍼센트로 맞춘다.
 */

interface Point {
  /** 그 경기를 치른 시각 (ISO) */
  at: string
  rating: number
}

const W = 600
const H = 120
const PAD_T = 10
const PAD_B = 10

const HOUR = 3_600_000
const DAY = 86_400_000
/**
 * 눈금 간격 후보. 라벨이 여섯을 넘지 않는 첫 칸을 고른다.
 *
 * **한 시간부터 시작한다.** 전에는 5일이 제일 좁은 칸이라, 하루 안에 다 치른 작품에는
 * 눈금이 **하나도 안 잡혔다.** 라벨이 없으면 가로가 시간이라는 것 자체가 안 보이고,
 * 선이 왼쪽에 뭉쳐 보이는 이유도 설명되지 않는다 — 몰아서 친 경기라 실제로 그렇게
 * 생긴 것인데 고장으로 읽힌다. 씨드 데이터가 전부 하루 안에 있어 늘 이 경우다.
 */
const TICK_STEPS = [
  HOUR,
  2 * HOUR,
  3 * HOUR,
  6 * HOUR,
  12 * HOUR,
  DAY,
  2 * DAY,
  5 * DAY,
  10 * DAY,
  20 * DAY,
  30 * DAY,
  60 * DAY,
]
const MAX_TICKS = 6
/** 세로 눈금 단위. 레이팅은 한 경기에 20~30 씩 움직인다 */
const STEP = 25

export function RatingTrend({ points }: { points: Point[] }) {
  if (points.length < 2) {
    return <p className="text-sm text-ink-2">추이를 그릴 만큼 경기가 쌓이지 않았습니다</p>
  }

  const times = points.map((p) => Date.parse(p.at))
  const t0 = times[0]!
  const t1 = times[times.length - 1]!
  // 하루 안에 다 치른 작품이면 0 으로 나눈다. 그때는 선이 한 칸에 선다
  const tSpan = t1 - t0 || 1

  const values = points.map((p) => p.rating)
  /* **값에 딱 붙이지 않는다.** lo·hi 를 그대로 쓰면 최고점과 최저점이 늘
     테두리에 닿아서, 눈금을 달아도 어디까지 오른 건지 읽히지 않는다 */
  const lo = Math.floor(Math.min(...values) / STEP) * STEP
  const hi = Math.ceil(Math.max(...values) / STEP) * STEP
  const span = hi - lo || STEP

  const px = (t: number) => ((t - t0) / tSpan) * W
  const py = (v: number) => PAD_T + (1 - (v - lo) / span) * (H - PAD_T - PAD_B)
  /** 세로 위치를 컨테이너 퍼센트로. HTML 눈금 글자가 같은 선에 서야 한다 */
  const pct = (v: number) => (py(v) / H) * 100

  const line = points.map((p, i) => `${i === 0 ? 'M' : 'L'} ${px(times[i]!)} ${py(p.rating)}`)
  const path = line.join(' ')
  const area = `${path} L ${px(t1)} ${H} L ${px(t0)} ${H} Z`

  const first = values[0]!
  const last = values[values.length - 1]!

  /* 눈금은 경기 시각이 아니라 **칸 경계**에서 출발한다. 경기 시각에 맞추면
     「3시 07분」처럼 안 떨어지는 수가 찍힌다 */
  const step = TICK_STEPS.find((s) => tSpan / s <= MAX_TICKS) ?? TICK_STEPS.at(-1)!
  const anchor = new Date(t0)
  if (step >= DAY) {
    anchor.setHours(0, 0, 0, 0)
  } else {
    anchor.setMinutes(0, 0, 0)
  }
  const ticks: number[] = []
  for (let t = anchor.getTime(); t <= t1; t += step) {
    if (t >= t0) ticks.push(t)
  }
  /* 한 칸도 안 떨어질 만큼 짧으면(몇 분 안에 몰아서 친 경우) 양 끝을 찍는다.
     눈금이 없는 그래프는 「그리다 만 것」으로 보인다 */
  if (ticks.length < 2) {
    ticks.splice(0, ticks.length, t0, t1)
  }

  /* 가운데 눈금도 **25 단위로 떨군다.** 그냥 반으로 자르면 「1,087.5」 처럼
     소수가 찍히고, 40px 짜리 눈금 칸에서 두 줄로 접힌다.
     위아래와 겹칠 만큼 폭이 좁으면 아예 안 단다 */
  const mid = Math.round((lo + hi) / 2 / STEP) * STEP
  const yTicks = mid > lo && mid < hi ? [hi, mid, lo] : [hi, lo]

  return (
    <div className="rounded-sm border border-line bg-surface p-2.5">
      <div className="flex gap-2">
        {/* 세로 눈금. 그래프와 같은 높이에서 퍼센트로 자리를 잡는다 */}
        <div className="relative h-24 w-10 shrink-0">
          {yTicks.map((v) => (
            <span
              key={v}
              className="absolute right-0 -translate-y-1/2 font-mono text-[10px] tabular-nums text-mute"
              style={{ top: `${pct(v)}%` }}
            >
              {v.toLocaleString()}
            </span>
          ))}
        </div>

        <svg
          viewBox={`0 0 ${W} ${H}`}
          className="h-24 w-full"
          preserveAspectRatio="none"
          role="img"
          aria-label={`레이팅 추이 ${first} 에서 ${last}`}
        >
          {/* 가로 눈금선. 선보다 뒤에 깔린다 */}
          {yTicks.map((v) => (
            <line
              key={v}
              x1={0}
              x2={W}
              y1={py(v)}
              y2={py(v)}
              stroke="var(--color-line)"
              vectorEffect="non-scaling-stroke"
            />
          ))}
          {/* 날짜 눈금. 어느 날 움직였는지를 짚는 선이다 */}
          {ticks.map((t) => (
            <line
              key={t}
              x1={px(t)}
              x2={px(t)}
              y1={PAD_T}
              y2={H - PAD_B}
              stroke="var(--color-line)"
              strokeDasharray="2 4"
              vectorEffect="non-scaling-stroke"
            />
          ))}

          <path d={area} fill="var(--color-sunken)" />
          <path
            d={path}
            fill="none"
            stroke="var(--color-accent)"
            strokeWidth={2}
            strokeLinejoin="round"
            // 폭이 늘어나도 선 두께는 그대로여야 한다
            vectorEffect="non-scaling-stroke"
          />
        </svg>
      </div>

      {/* 날짜 라벨. 세로 눈금 칸(w-10 + gap-2)만큼 밀어서 그래프와 줄을 맞춘다 */}
      <div className="relative ml-12 h-4">
        {ticks.map((t, i) => (
          <span
            key={t}
            className="absolute top-0 font-mono text-[10px] tabular-nums text-mute"
            style={{
              left: `${(px(t) / W) * 100}%`,
              // 끝 눈금이 칸 밖으로 나가지 않게 마지막 것만 오른쪽으로 붙인다
              transform: i === ticks.length - 1 && px(t) > W * 0.9 ? 'translateX(-100%)' : 'none',
            }}
          >
            {tickLabel(t, step, i === 0)}
          </span>
        ))}
      </div>
    </div>
  )
}

/**
 * 9/2 · 14시. 연도는 안 쓴다 — 한 작품의 경기 기록이 해를 넘기는 일은 드물다.
 *
 * 칸이 하루보다 짧으면 시각을 쓴다. 다만 **맨 앞과 날이 바뀌는 자리에는 날짜**를 둔다 —
 * 시각만 죽 늘어놓으면 언제 이야기인지가 빠진다.
 */
function tickLabel(t: number, step: number, isFirst: boolean) {
  const d = new Date(t)
  const date = `${d.getMonth() + 1}/${d.getDate()}`
  if (step >= DAY) return date
  if (isFirst || (d.getHours() === 0 && d.getMinutes() === 0)) return date
  return `${d.getHours()}시`
}
