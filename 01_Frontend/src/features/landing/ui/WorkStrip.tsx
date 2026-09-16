import { Link } from 'react-router'
import { Frame, FRAME_CHROME } from '@/shared/ui/Frame'
import { commonArea, fitToArea } from '@/shared/lib/fitArea'
import { PATH, to } from '@/shared/config/routes'
import type { RankRow } from '@/shared/api/schema'

/* 이번 주 전시 — 걸린 줄.
 *
 * **투표와 같은 규칙으로 건다.** 액자 바깥 치수는 전부 같고, 안쪽 작품만
 * 면적을 맞춘 채 제 비율을 지킨다. 미술관이 크기 다른 그림을 같은 액자에
 * 걸고 매트로 차이를 먹는 것과 같다.
 *
 * 전에는 높이를 0.66~1.0 으로 흔들고 폭까지 작품 비율을 따라가서 한 줄에
 * 크기가 다섯 가지였다. 리듬이 아니라 들쭉날쭉으로 읽혔다.
 *
 * **자르지 않는다.** 비율이 다르면 매트가 넓어질 뿐이다. SC-04
 *
 * ── 저 혼자 흐른다 ────────────────────────────────────────
 *
 * 목록을 두 벌 이어 붙이고 절반만큼 미는 방식이라 이음매가 없다.
 * 손이 올라가면 멈춘다 — 보고 싶은 것을 잡아둘 수 있어야 한다.
 * 움직임을 끈 사람에게는 아예 안 돌린다(index.css).
 */

/** 액자 바깥 치수. 전부 같다 */
const BOX = 300
/** 한 점이 지나가는 데 걸리는 시간. 작품이 늘면 그만큼 길어진다 */
const SECONDS_PER_WORK = 6

export function WorkStrip({ works }: { works: RankRow[] }) {
  if (works.length === 0) return null

  /* 모든 작품이 액자 **안쪽**에 들어가는 공통 면적.
     한 점씩 자기 자신과 견줘 최대 면적을 구하고 그중 가장 작은 것을 쓴다 —
     큰 쪽에 맞추면 극단 비율 한 장이 액자를 넘는다 */
  const chrome = FRAME_CHROME.exhibit.sm
  const inner = { width: BOX - chrome, height: BOX - chrome }
  const area = works.reduce((min, w) => Math.min(min, commonArea(w, w, inner)), Infinity)

  return (
    <section className="border-t border-line">
      <div className="flex items-baseline justify-between py-4">
        <h2 className="text-xs uppercase text-ink-2">이번 주 전시</h2>
        {/* **누적으로 보낸다.** 여기 벽 라벨에 적힌 숫자가 누적 레이팅이라
            기본 화면(월별, 표 수)으로 보내면 방금 본 숫자가 사라진다 */}
        <Link to={PATH.RANK_TOTAL} className="text-xs tracking-wide text-ink-2 hover:text-ink">
          전체 순위 →
        </Link>
      </div>

      {/* 넘치는 것은 숨긴다. 가로 스크롤 막대가 보이면 흐르는 게 아니라
          밀어야 하는 것으로 읽힌다 */}
      <div className="arc-marquee-hold overflow-hidden pb-10">
        <ul
          className="arc-marquee flex w-max items-start gap-6"
          style={
            {
              '--arc-marquee-duration': `${works.length * SECONDS_PER_WORK}s`,
            } as React.CSSProperties
          }
        >
          {/* 두 벌이다. 뒤 한 벌은 이음매를 메우는 그림자라 읽어주지 않는다 */}
          {works.map((w) => (
            <Hung key={w.workId} work={w} area={area} />
          ))}
          {works.map((w) => (
            <Hung key={`echo-${w.workId}`} work={w} area={area} aria-hidden />
          ))}
        </ul>
      </div>
    </section>
  )
}

function Hung({
  work,
  area,
  'aria-hidden': hidden,
}: {
  work: RankRow
  area: number
  'aria-hidden'?: boolean
}) {
  const fit = fitToArea(work, area)

  return (
    <li className="shrink-0" aria-hidden={hidden}>
      <Link
        to={to.work(work.workId)}
        className="group block"
        tabIndex={hidden ? -1 : undefined}
        style={{ width: BOX }}
      >
        <Frame size="exhibit" width={BOX} height={BOX}>
          <img
            src={work.thumbUrl}
            alt=""
            width={work.width}
            height={work.height}
            loading="lazy"
            decoding="async"
            className="object-contain transition group-hover:opacity-90"
            style={{ width: fit.width, height: fit.height }}
          />
        </Frame>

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
