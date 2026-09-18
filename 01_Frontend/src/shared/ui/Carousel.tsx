import { Children, useCallback, useEffect, useRef, useState } from 'react'

/* 한 장씩 넘겨 보는 줄.
 *
 * **저절로 넘어가지 않는다.** 처음엔 5.2초마다 넘겼는데, 보고 있던 그림이
 * 읽는 중에 사라진다. 넘기는 것은 보는 사람이 정한다 — 끌거나, 화살표를
 * 누르거나, 점을 짚거나, 방향키로.
 *
 * ── 양옆이 조금씩 보인다 ─────────────────────────────────
 *
 * 한 장이 줄 폭을 통째로 쓰고 있었다. 그러면 **옆에 더 있다는 것 자체가
 * 안 보여서** 화살표를 찾아 눈이 돌아간다.
 *
 * 한 장을 양쪽 `PEEK` 만큼 줄이고 **가운데에 세운다**(`snap-center`).
 * 앞뒤 장의 가장자리가 같이 보이니 어디쯤인지가 그림으로 읽힌다.
 * 오른쪽만 보이면 늘 첫 장에 서 있는 것처럼 느껴진다.
 *
 * 줄 **앞뒤에 빈 칸을 하나씩** 단다. 첫 장과 마지막 장도 가운데에 서야
 * 하는데, 없으면 그 자리에 도달하지 못해 튕겨 돌아온다.
 *
 * ⚠ 여백(`padding`)으로 하면 안 된다. `box-sizing: border-box` 라
 *   **칸의 퍼센트 폭이 패딩을 뺀 자리를 기준으로 계산돼서** 엿보기가
 *   12.5% 가 아니라 23% 가 된다. 실제로 그렇게 나왔다.
 *
 * ⚠ 칸 사이를 `gap` 으로 벌리지 않는다. 앞 빈 칸과 첫 장 사이에도 `gap` 이
 *   끼어서 **첫 장이 가운데에서 그만큼 밀린다.** 간격은 칸 안쪽 여백으로 준다.
 *
 * ── 스크롤 스냅 위에 얹는다 ───────────────────────────────
 *
 * `transform` 으로 트랙을 미는 흔한 방식 대신 **브라우저의 스크롤을 그대로
 * 쓴다.** 손가락으로 미는 것·트랙패드·방향키·스크린 리더의 이동이 전부
 * 공짜로 따라온다. 우리가 얹는 것은 마우스 끌기와 화살표·점뿐이다.
 *
 * ⚠ 칸 폭이 줄 폭과 다르므로 **`clientWidth` 로 위치를 계산하면 안 된다.**
 *   칸 사이 거리(`step`)를 실제로 재서 쓴다.
 *
 * ── 끌고 나서 눌리면 안 된다 ──────────────────────────────
 *
 * 슬라이드 안에 링크가 들어 있다. 끌어서 넘긴 손을 떼는 순간 그게 클릭으로
 * 잡히면 **넘기려 했는데 작품 상세로 끌려간다.** 5px 넘게 움직였으면 그 다음
 * 클릭 한 번을 삼킨다.
 */

/** 이만큼 넘게 끌면 넘기려던 것으로 본다. 손떨림은 2~3px 이다 */
const DRAG_SLOP = 5
/** 한쪽에 보이는 옆 장의 기본 비율. 양쪽이니 한 장은 `100 - 2×peek` 를 쓴다.
 *
 *  **이 값이 곧 칸 크기다.** 액자를 줄이고 싶으면 `max-h` 가 아니라 이걸 키운다 —
 *  높이만 자르면 비율이 깨져 가로로 길쭉해진다 */
const PEEK = 12.5
/** 부드럽게 미는 게 시작이나 했는지 확인하는 시점 */
const SLIDE_CHECK_MS = 90
/** 민 게 끝났다고 보고 스냅을 되살리는 시점 */
const SETTLE_MS = 420
/** 이만큼 끌었으면 절반을 안 넘겼어도 그쪽으로 넘긴다.
 *  칸의 1/8. 절반을 넘겨야만 넘어가면 한 칸 옮기려고 화면 절반을 끌어야 한다 */
const FLICK_RATIO = 0.125

export function Carousel({
  label,
  children,
  peek = PEEK,
  className = '',
}: {
  /** 이 줄이 무엇인지. 읽어주는 기계와 화살표 라벨에 쓴다 */
  label: string
  children: React.ReactNode
  /** 한쪽에 보이는 옆 장의 비율. 키우면 칸이, 따라서 액자가 작아진다 */
  peek?: number
  className?: string
}) {
  const rail = useRef<HTMLUListElement>(null)
  const slides = Children.toArray(children)
  const [at, setAt] = useState(0)
  /* 끌기 처리기가 마지막 번호를 알아야 한다. **렌더 중에 ref 를 쓰지 않는다** —
     효과 안에서 채운다. 장 수가 바뀌면 그때 다시 맞춘다 */
  const count = useRef(slides.length)
  useEffect(() => {
    count.current = slides.length
  }, [slides.length])

  /* 칸 사이 거리. **재서 쓴다** — 칸 폭도 여백도 CSS 가 정하므로 여기서
     산수로 맞추면 한쪽만 바뀌었을 때 조용히 어긋난다.
     ⚠ 앞뒤 빈 칸은 빼고 **진짜 장끼리** 재야 한다 */
  const stepOf = (el: HTMLElement) => {
    const items = el.querySelectorAll<HTMLElement>('[data-slide]')
    if (items.length > 1) {
      const d = items[1]!.offsetLeft - items[0]!.offsetLeft
      if (d > 0) return d
    }
    return items[0]?.offsetWidth || el.clientWidth || 1
  }

  /* 어디쯤 와 있나. **스크롤을 읽어서 정한다** — 우리가 들고 있는 번호로
     그리면 손으로 민 것과 어긋난다 */
  const sync = useCallback(() => {
    const el = rail.current
    if (!el) return
    const i = Math.round(el.scrollLeft / stepOf(el))
    setAt(Math.max(0, Math.min(slides.length - 1, i)))
  }, [slides.length])

  const go = (i: number) => {
    const el = rail.current
    if (!el) return
    /* **번호를 먼저 옮긴다.** 스크롤 이벤트만 믿으면 안 된다 — 브라우저는
       그것을 화면을 다시 그리는 차례에 흘리는데, 문서가 안 보이는 동안에는
       그 차례 자체가 안 온다. 그러면 화살표와 점이 제자리에 얼어붙는다.
       뒤이어 `sync` 가 진짜 위치로 고쳐준다 */
    setAt(i)
    slideTo(el, i * stepOf(el))
  }

  // 마우스로 끌기. 터치는 브라우저가 이미 한다
  useEffect(() => {
    const el = rail.current
    if (!el) return

    let from: { x: number; left: number } | null = null
    let moved = false
    /** 끌고 나서 따라오는 클릭 한 번을 삼킬 차례인가 */
    let swallow = false
    let restore = 0

    const onDown = (e: PointerEvent) => {
      // 마우스 왼쪽 단추만. 펜과 손가락은 브라우저에 맡긴다
      if (e.pointerType !== 'mouse' || e.button !== 0) return
      window.clearTimeout(restore)
      from = { x: e.clientX, left: el.scrollLeft }
      moved = false
    }

    const onMove = (e: PointerEvent) => {
      if (!from) return
      const dx = e.clientX - from.x
      if (!moved && Math.abs(dx) < DRAG_SLOP) return
      moved = true
      // 끄는 동안에는 스냅을 끈다. 안 끄면 손을 따라오지 않고 칸마다 걸린다
      el.style.scrollSnapType = 'none'
      el.scrollLeft = from.left - dx
      e.preventDefault()
    }

    const onUp = () => {
      const start = from
      from = null
      if (!start || !moved) return
      swallow = true

      /* 어디에 붙일지 **우리가 정한다.**
       *
       * 스냅을 바로 되살리면 브라우저가 제 나름대로 붙이는데, 그게 우리가
       * 미는 것과 겹쳐서 두 번 움직이는 것처럼 보였다 — 끌고 놓을 때마다
       * 한 번 튕기는 느낌의 정체가 이거였다. 다 미끄러진 뒤에 되살린다.
       *
       * 살짝만 끌어도 넘어가야 한다. 절반을 넘겨야만 넘어가면 한 칸
       * 옮기려고 화면 절반을 끌어야 한다 */
      const step = stepOf(el)
      const dragged = el.scrollLeft - start.left
      const base = start.left / step
      const target =
        Math.abs(dragged) > step * FLICK_RATIO
          ? dragged > 0
            ? Math.floor(base) + 1
            : Math.ceil(base) - 1
          : Math.round(el.scrollLeft / step)

      const i = Math.max(0, Math.min(count.current - 1, target))
      setAt(i)
      slideTo(el, i * step)
      restore = window.setTimeout(() => {
        el.style.scrollSnapType = ''
      }, SETTLE_MS)
    }

    const onClick = (e: MouseEvent) => {
      if (!swallow) return
      swallow = false
      e.preventDefault()
      e.stopPropagation()
    }

    el.addEventListener('pointerdown', onDown)
    window.addEventListener('pointermove', onMove)
    window.addEventListener('pointerup', onUp)
    // 캡처 단계여야 링크에 닿기 전에 막는다
    el.addEventListener('click', onClick, true)
    return () => {
      window.clearTimeout(restore)
      el.removeEventListener('pointerdown', onDown)
      window.removeEventListener('pointermove', onMove)
      window.removeEventListener('pointerup', onUp)
      el.removeEventListener('click', onClick, true)
    }
  }, [])

  if (slides.length === 0) return null
  const many = slides.length > 1

  return (
    <div className={className}>
      {/* 화살표가 액자 높이의 한가운데 서야 한다. 점까지 감싸면
          그만큼 아래로 내려가 그림 밖을 가리킨다 */}
      <div className="relative">
        <ul
          ref={rail}
          onScroll={sync}
          className="arc-rail flex snap-x snap-mandatory overflow-x-auto overscroll-x-contain"
          style={{ touchAction: 'pan-y' }}
          aria-label={label}
        >
          {/* 첫 장이 가운데에 설 자리. 스냅 지점이 아니라 그냥 빈 칸이다 */}
          {many && <li aria-hidden="true" className="shrink-0" style={{ width: `${peek}%` }} />}

          {slides.map((slide, i) => (
            <li
              key={i}
              data-slide=""
              // 칸 안쪽 여백으로 간격을 준다. `gap` 은 빈 칸까지 밀어서 못 쓴다
              className="shrink-0 snap-center px-2"
              style={{ width: many ? `${100 - peek * 2}%` : '100%' }}
            >
              {slide}
            </li>
          ))}

          {/* 마지막 장이 가운데에 설 자리 */}
          {many && <li aria-hidden="true" className="shrink-0" style={{ width: `${peek}%` }} />}
        </ul>

        {/* 액자 위에 겹친다. 밖에 두면 액자가 그만큼 좁아지는데,
            이 화면에서 제일 중요한 건 그림 크기다.
            **끝에서도 감추지 않는다** — 사라지면 넘길 수단이 있었다는 것조차
            안 보인다. 못 누르는 상태로 흐려두기만 한다.

            ⚠ **엿보이는 옆 장 위가 아니라 지금 보는 액자 안쪽**에 둔다.
            줄 가장자리에 붙이면 옆 장 조각 위에 떠서 무엇을 가리키는
            단추인지가 흐려진다 */}
        {many && (
          <>
            <Arrow
              side="prev"
              label={label}
              offset={`calc(${peek}% + 1rem)`}
              disabled={at === 0}
              onClick={() => go(at - 1)}
            />
            <Arrow
              side="next"
              label={label}
              offset={`calc(${peek}% + 1rem)`}
              disabled={at === slides.length - 1}
              onClick={() => go(at + 1)}
            />
          </>
        )}
      </div>

      {many && (
        <div className="mt-3 flex justify-center gap-1.5">
          {slides.map((_, i) => (
            <button
              key={i}
              type="button"
              onClick={() => go(i)}
              aria-label={`${label} ${i + 1}번째`}
              aria-current={i === at}
              className={`h-1 w-8 rounded-full transition-colors duration-200 ${
                i === at ? 'bg-oak' : 'bg-line-2 hover:bg-ink-2'
              }`}
            />
          ))}
        </div>
      )}
    </div>
  )
}

/* 그 자리로 민다.
 *
 * ⚠ **`scrollTo({behavior:'smooth'})` 하나만 믿으면 안 된다.** 문서가 안 보이는
 *   상태(배경 탭·숨은 패널)에서는 스크롤 애니메이션이 아예 안 돌아서 제자리에
 *   머문다. 화살표를 눌렀는데 아무 일도 안 일어나는 것으로 보인다.
 *
 *   그래서 조금 뒤에 **한 픽셀도 안 움직였으면 그냥 옮긴다.**
 *   `requestAnimationFrame` 으로 재면 안 된다 — 그것도 같이 멈춰 있다. */
function slideTo(el: HTMLElement, left: number) {
  const from = el.scrollLeft
  if (Math.abs(from - left) < 1) return

  el.scrollTo({ left, behavior: 'smooth' })
  window.setTimeout(() => {
    if (el.scrollLeft === from) el.scrollLeft = left
  }, SLIDE_CHECK_MS)
}

function Arrow({
  side,
  label,
  disabled,
  offset,
  onClick,
}: {
  side: 'prev' | 'next'
  label: string
  disabled: boolean
  /** 줄 가장자리에서 얼마나 안쪽인지. 엿보이는 옆 장만큼 들어온다 */
  offset?: string
  onClick: () => void
}) {
  const prev = side === 'prev'
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      aria-label={`${label} ${prev ? '이전' : '다음'}`}
      style={prev ? { left: offset ?? '0.5rem' } : { right: offset ?? '0.5rem' }}
      className={[
        'absolute top-1/2 z-10 flex size-12 -translate-y-1/2 items-center justify-center',
        /* **속을 채운다.** 흰 동그라미에 얇은 테였는데, 얹히는 자리가 액자
           매트라 벽과 같은 밝기다 — 화살표가 있는데 안 보였다. 넘길 수단이
           없는 줄 알고 드래그만 하다 나갔다.
           짙은 잉크로 채우면 매트 위에서도 어두운 그림 위에서도 읽힌다 */
        'rounded-full bg-ink text-bg',
        'shadow-[0_3px_14px_rgba(46,37,33,0.45)] ring-2 ring-bg',
        'transition hover:bg-oak',
        // 끝에서도 보일 만큼은 남긴다. 너무 흐리면 「화살표가 없다」로 읽힌다
        'disabled:pointer-events-none disabled:opacity-35',
      ].join(' ')}
    >
      {/* ⚠ **글자로 그리면 안 된다.** `‹` `›` 를 넣었더니 **빈 동그라미**가
          나왔다 — 지면 서체(꾹꾹체)에 그 글리프가 없어서 폭 0으로 떨어진다.
          가운뎃점이 없는 것과 같은 문제다. 서체를 안 타는 SVG 로 그린다 */}
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none" aria-hidden="true">
        <path
          d={prev ? 'M15 5 8 12l7 7' : 'M9 5l7 7-7 7'}
          stroke="currentColor"
          strokeWidth="2.5"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
    </button>
  )
}
