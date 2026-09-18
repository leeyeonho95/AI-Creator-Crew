import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { Frame, FRAME_CHROME } from '@/shared/ui/Frame'
import { commonArea, fitToArea } from '@/shared/lib/fitArea'
import { to } from '@/shared/config/routes'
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
 * **벽 라벨을 안 단다.** 순위·창작자·레이팅을 액자 밑에 적었었는데, 랜딩에
 * 처음 온 사람에게 그 숫자들은 아직 뜻이 없다. 여기서 보여줄 것은
 * 「이런 그림들이 걸려 있다」 하나다 — 숫자는 순위표가 할 일이다.
 *
 * **머리 줄도 없앴다.** 「이번 주 전시」라는 제목과 「갤러리에서 다 보기」
 * 링크가 있었는데, 그림이 흐르는 줄 위에 글자 줄이 하나 더 있으면 그림이
 * 시작하는 자리가 내려간다. 그림만 둔다.
 * ⚠ 그 링크가 **지면에서 갤러리로 가는 유일한 길**이었다(네브바 말고는).
 *
 * ── 한 화면을 통째로 쓴다 ─────────────────────────────────
 *
 * 제호 아래에 남는 높이를 재서 액자를 맞췄었다. 그러면 **제호와 전시가
 * 한 화면을 나눠 가져서 둘 다 어중간했다** — 걸린 그림이 240px 로 쪼그라들고
 * 랜딩의 주인공이 로고도 그림도 아닌 것이 됐다.
 *
 * 이제 제 화면을 갖는다. 칸 높이를 CSS 가 정하고(`h-[calc(100dvh-…)]`)
 * 액자는 그 안에 맞춘다.
 *
 * ⚠ **칸 높이를 내용이 정하게 두면 안 된다.** 액자 크기를 「남은 높이」로
 *   재는데 그 높이가 액자 때문에 늘어나면 서로 물고 늘어진다. 칸은 CSS 로
 *   못박고 액자만 그 안에서 줄인다.
 *
 * ⚠ `vh` 가 아니라 `dvh` 다. 휴대폰 주소창이 접히고 펴질 때 `vh` 는
 *   안 따라와서 액자가 화면 밖으로 밀린다.
 *
 * ── 저 혼자 흐른다 ────────────────────────────────────────
 *
 * 목록을 두 벌 이어 붙이고 절반만큼 미는 방식이라 이음매가 없다.
 * 손이 올라가면 멈춘다 — 보고 싶은 것을 잡아둘 수 있어야 한다.
 * 움직임을 끈 사람에게는 아예 안 돌린다(index.css).
 */

/** 액자 바깥 치수의 최소·최대. 그 사이는 화면 높이가 정한다.
 *
 *  아래를 240 으로 잡은 이유 — 이보다 작으면 액자 테두리(52px)가 그림보다
 *  넓어 보인다. 위를 620 으로 막은 이유 — 세로로 아주 긴 화면에서 액자
 *  하나가 지면을 다 먹고 옆 작품이 안 보인다. 「줄」로 안 읽힌다 */
const BOX_MIN = 240
const BOX_MAX = 720
/** 액자 위아래로 남겨둘 자리. 액자가 칸에 꽉 차면 벽이 아니라 상자가 된다 */
const BOTTOM_ROOM = 96
/** 한 점이 지나가는 데 걸리는 시간. 작품이 늘면 그만큼 길어진다 */
const SECONDS_PER_WORK = 6

export function WorkStrip({ works }: { works: RankRow[] }) {
  const rail = useRef<HTMLDivElement>(null)
  const [box, setBox] = useState(BOX_MIN)

  /* 칸이 CSS 로 정해진 높이를 갖는다. 그 안에 액자를 맞춘다.
     전에는 줄이 시작하는 **문서 위치**를 재서 화면 아래까지를 썼는데,
     제호가 제 화면을 갖게 되면서 그 값이 음수가 됐다 — 액자가 최소값으로
     주저앉았다. 이제는 칸 자신의 높이만 본다 */
  useEffect(() => {
    const el = rail.current
    if (!el) return
    const measure = () => {
      const byHeight = (el.parentElement?.clientHeight ?? 0) - BOTTOM_ROOM
      /* **폭으로도 깎는다.** 높이만 보면 휴대폰에서 액자 하나가 화면보다
         넓어져서 가로로 잘린다 — 줄 전체가 `overflow-hidden` 이라 잘린 줄도
         모른다. 액자는 줄 폭을 넘지 않는다 */
      const byWidth = el.getBoundingClientRect().width
      setBox(Math.max(BOX_MIN, Math.min(BOX_MAX, byHeight, byWidth)))
    }
    measure()
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    if (el.parentElement) ro.observe(el.parentElement)
    /* 창을 세로로만 줄이면 ResizeObserver 가 안 깨어난다 — 줄의 폭은 그대로라서 */
    window.addEventListener('resize', measure)
    return () => {
      ro.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [works.length])

  if (works.length === 0) return null

  /* 모든 작품이 액자 **안쪽**에 들어가는 공통 면적.
     한 점씩 자기 자신과 견줘 최대 면적을 구하고 그중 가장 작은 것을 쓴다 —
     큰 쪽에 맞추면 극단 비율 한 장이 액자를 넘는다 */
  const chrome = FRAME_CHROME.exhibit.sm
  const inner = { width: box - chrome, height: box - chrome }
  const area = works.reduce((min, w) => Math.min(min, commonArea(w, w, inner)), Infinity)

  return (
    /* 제 화면을 갖는다. 6rem 은 네브바와 지면 위쪽 여백 몫이다 — 실측값이다 */
    <section className="flex h-[calc(100dvh-6rem)] items-center border-t border-line">
      {/* 넘치는 것은 숨긴다. 가로 스크롤 막대가 보이면 흐르는 게 아니라
          밀어야 하는 것으로 읽힌다 */}
      <div ref={rail} className="arc-marquee-hold w-full overflow-hidden">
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
            <Hung key={w.workId} work={w} area={area} box={box} />
          ))}
          {works.map((w) => (
            <Hung key={`echo-${w.workId}`} work={w} area={area} box={box} aria-hidden />
          ))}
        </ul>
      </div>
    </section>
  )
}

function Hung({
  work,
  area,
  box,
  'aria-hidden': hidden,
}: {
  work: RankRow
  area: number
  box: number
  'aria-hidden'?: boolean
}) {
  const fit = fitToArea(work, area)

  return (
    <li className="shrink-0" aria-hidden={hidden}>
      <Link
        to={to.work(work.workId)}
        className="group block"
        tabIndex={hidden ? -1 : undefined}
        style={{ width: box }}
      >
        <Frame size="exhibit" width={box} height={box}>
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
      </Link>
    </li>
  )
}
