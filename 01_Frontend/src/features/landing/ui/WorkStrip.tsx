import { useCallback, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { ErrorState } from '@/shared/ui/ErrorState'
import { Frame, FRAME_CHROME } from '@/shared/ui/Frame'
import { commonArea, fitToArea } from '@/shared/lib/fitArea'
import { to } from '@/shared/config/routes'
import type { WorkCard } from '@/shared/api/schema'
import { LandingMascot } from './LandingMascot'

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
const FRAME_ROOM = 210
/** 한 점이 지나가는 데 걸리는 시간. 작품이 늘면 그만큼 길어진다 */
const SECONDS_PER_WORK = 6

/* ⛔ **액자에 색을 넣지 않는다** (2026-09-21 되돌림).
 *
 * 로고의 분홍 ㅋ · 세이지 ㅋ 을 줄에 이어받아 바깥 테 10px 을 번갈아
 * 칠했었다(`frameTintAt`). 「랜딩에서 제일 눈에 띄어야 하는 줄이 지면에서
 * 제일 어두운 덩어리」라는 것이 이유였다.
 *
 * **그런데 색이 들어간 액자는 걸린 그림과 겨룬다.** 이 줄의 일은
 * 「이런 것이 걸려 있다」 하나뿐이고, 그림마다 색이 다른데 테두리까지
 * 두 색으로 갈리면 눈이 그림이 아니라 테를 따라간다. 갤러리·랭킹에서
 * 액자에 색을 안 주는 규칙(`Frame` 주석)을 여기만 예외로 둘 근거가
 * 약했다.
 *
 * 이제 줄 전체가 기본 참나무다. 어둡다는 원래 지적은 액자 **색**이 아니라
 * 크기·간격으로 풀 문제다.
 *
 * ⚠ `frameTintAt` 과 `FrameTint` 는 `Frame` 에 그대로 남아 있다. 체험판
 *   「내가 고른 것」이 아직 쓴다 — 지우지 않았다. */

export function WorkStrip({
  works,
  mascotArrived,
  failed,
  onRetry,
}: {
  works: WorkCard[]
  mascotArrived: boolean
  /** 목록을 못 가져왔다. **빈 것과 다르다** — 아래 주석 참조 */
  failed?: boolean
  onRetry?: () => void
}) {
  const rail = useRef<HTMLDivElement>(null)
  const strip = useRef<HTMLUListElement>(null)
  const traveler = useRef<HTMLDivElement>(null)
  const clickPaused = useRef(false)
  const hoverPaused = useRef(false)
  const [box, setBox] = useState(BOX_MIN)
  const [hoverPose, setHoverPose] = useState<number | null>(null)
  const [clickedReaction, setClickedReaction] = useState(false)

  const holdForClick = useCallback((active: boolean) => {
    clickPaused.current = active
    setClickedReaction(active)
  }, [])

  const holdForWork = () => {
    hoverPaused.current = true
    /* 작품을 보고 멈췄을 때는 첫 번째 반응 이미지인 손 흔들기 포즈로
       고정한다. 클릭 반응은 별도로 세 포즈를 계속 순환한다. */
    setHoverPose(0)
  }

  const releaseWork = () => {
    hoverPaused.current = false
    setHoverPose(null)
  }

  /* 칸이 CSS 로 정해진 높이를 갖는다. 그 안에 액자를 맞춘다.
     전에는 줄이 시작하는 **문서 위치**를 재서 화면 아래까지를 썼는데,
     제호가 제 화면을 갖게 되면서 그 값이 음수가 됐다 — 액자가 최소값으로
     주저앉았다. 이제는 칸 자신의 높이만 본다 */
  useEffect(() => {
    const el = rail.current
    if (!el) return
    const measure = () => {
      const byHeight = (el.parentElement?.clientHeight ?? 0) - FRAME_ROOM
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

  /* 액자 줄과 별도로 화면을 가로지르되, 액자 한 칸을 지날 때마다 한 번
     점프한다. React state 를 매 프레임 바꾸지 않고 DOM transform 만 갱신해
     흐르는 작품과 캐릭터가 함께 있어도 다시 렌더하지 않는다. */
  useEffect(() => {
    const host = rail.current
    const actor = traveler.current
    const row = strip.current
    if (
      !host ||
      !actor ||
      !row ||
      !mascotArrived ||
      globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches
    )
      return

    let frame = 0
    const started = performance.now()
    const speed = 18
    const stride = box + 24
    let traveled = host.clientWidth * 0.72 + (actor.offsetWidth || 96)
    let last = started
    const draw = (now: number) => {
      const elapsed = Math.min(64, now - last)
      last = now
      if (!clickPaused.current && !hoverPaused.current) traveled += elapsed * speed * 0.001
      const actorWidth = actor.offsetWidth || 96
      /* 오른쪽에서 완전히 사라진 바로 그 프레임에 왼쪽 바깥으로 돌아온다.
         actorWidth 를 두 번 더하면 보이지 않는 거리만큼 긴 공백이 생긴다. */
      const distance = host.clientWidth + actorWidth
      const x = (traveled % distance) - actorWidth
      const first = row.firstElementChild?.getBoundingClientRect()
      const hostLeft = host.getBoundingClientRect().left
      const frameLeft = first ? first.left - hostLeft : 0
      const center = x + actorWidth / 2
      const phase = ((((center - frameLeft) % stride) + stride) % stride) / stride
      /* 액자 테두리와 24px 간격을 넘는 마지막 구간에서만 점프한다. */
      const jumpPhase = Math.max(0, Math.min(1, (phase - 0.76) / 0.24))
      const jump = Math.sin(jumpPhase * Math.PI) * Math.min(24, box * 0.055)
      const tilt = jump > 1 ? -4 + jumpPhase * 8 : 0
      actor.style.transform = `translate3d(${x}px, ${-jump}px, 0) rotate(${tilt}deg)`
      frame = requestAnimationFrame(draw)
    }
    frame = requestAnimationFrame(draw)
    return () => cancelAnimationFrame(frame)
  }, [box, mascotArrived, works.length])

  /* **못 가져온 것과 진짜로 빈 것을 가른다.**
   *
   * 전에는 둘 다 `return null` 이었다. 그래서 `/rankings/works` 가 실패하면
   * 랜딩의 주인공인 전시 줄이 **통째로 사라졌다** — 오류도 안 뜨고 그냥
   * 없어져서, 「사진이 안 보인다. 새로고침하면 뜬다」로 보였다.
   *
   * 진짜로 걸 작품이 없을 때는 그대로 아무것도 안 건다. 빈 벽이 맞다. */
  if (works.length === 0) {
    if (!failed) return null
    return (
      <section className="flex h-[calc(100dvh-6rem)] items-center px-6">
        <div className="mx-auto w-full max-w-md">
          <ErrorState
            title="전시를 불러오지 못했습니다"
            hint="이번 주 걸린 작품을 가져오는 중에 끊겼습니다"
            onRetry={onRetry}
          />
        </div>
      </section>
    )
  }

  /* 모든 작품이 액자 **안쪽**에 들어가는 공통 면적.
     한 점씩 자기 자신과 견줘 최대 면적을 구하고 그중 가장 작은 것을 쓴다 —
     큰 쪽에 맞추면 극단 비율 한 장이 액자를 넘는다 */
  const chrome = FRAME_CHROME.exhibit.sm
  const inner = { width: box - chrome, height: box - chrome }
  const area = works.reduce((min, w) => Math.min(min, commonArea(w, w, inner)), Infinity)

  return (
    /* 제 화면을 갖는다. 6rem 은 네브바와 지면 위쪽 여백 몫이다 — 실측값이다 */
    <section className="landing-work-section flex h-[calc(100dvh-6rem)] items-center">
      {/* 넘치는 것은 숨긴다. 가로 스크롤 막대가 보이면 흐르는 게 아니라
          밀어야 하는 것으로 읽힌다 */}
      <div
        ref={rail}
        className="landing-work-rail w-full overflow-hidden"
        style={{ '--work-box': `${box}px` } as React.CSSProperties}
      >
        <ul
          ref={strip}
          className="arc-marquee relative z-[2] flex w-max items-start gap-6"
          data-paused={hoverPose !== null || clickedReaction || undefined}
          style={
            {
              '--arc-marquee-duration': `${works.length * SECONDS_PER_WORK}s`,
            } as React.CSSProperties
          }
        >
          {/* 두 벌이다. 뒤 한 벌은 이음매를 메우는 그림자라 읽어주지 않는다 */}
          {works.map((w) => (
            <Hung
              key={w.workId}
              work={w}
              area={area}
              box={box}
              onEnter={holdForWork}
              onLeave={releaseWork}
            />
          ))}
          {works.map((w) => (
            <Hung
              key={`echo-${w.workId}`}
              work={w}
              area={area}
              box={box}
              aria-hidden
              onEnter={holdForWork}
              onLeave={releaseWork}
            />
          ))}
        </ul>
        {mascotArrived && (
          <div ref={traveler} className="landing-work-traveler">
            <div className="landing-work-arrival">
              <LandingMascot
                externalReaction={hoverPose}
                dancing={hoverPose !== null}
                onReactingChange={holdForClick}
              />
            </div>
          </div>
        )}
      </div>
    </section>
  )
}

function Hung({
  work,
  area,
  box,
  onEnter,
  onLeave,
  'aria-hidden': hidden,
}: {
  work: WorkCard
  area: number
  box: number
  onEnter: () => void
  onLeave: () => void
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
        onPointerEnter={onEnter}
        onPointerLeave={onLeave}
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
