import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { MIN_RATIO, commonArea, fitToArea } from '@/shared/lib/fitArea'
import { FRAME_CHROME, Frame } from '@/shared/ui/Frame'
import type { Pair } from '@/shared/api/schema'

/* 두 장을 나란히 놓는다.
 *
 * **표시 면적을 같게 맞춘다.** 규격 검사를 없애서 800×600 과 4096×4096 이
 * 같은 화면에 놓이는데, 면적이 다르면 그 차이가 승패에 섞이고 Elo 가
 * 그걸 작품 실력으로 기록한다. 블록체인 스펙 v8 §5 파급효과 1
 *
 * 화면에 두 장과 진행률 말고는 아무것도 두지 않는다.
 * 받을 토큰·지금까지 고른 것·남은 시간을 전부 뺀다. SC-07
 *
 * **액자 바깥 치수를 맞춘다.** 면적만 맞추면 공정하긴 한데 세로 한 장과
 * 가로 한 장이 나란히 안 보인다 — 「양쪽이 안 맞는다」가 그 얘기였다.
 * 미술관처럼 액자를 같게 걸고 안쪽 매트가 모양 차이를 먹는다.
 */

/** 선택 버튼 규격. 이미지 폭에 맞추면 쌍마다 버튼 크기가 달라진다 */
const BUTTON_WIDTH = 132
const BUTTON_HEIGHT = 48
/** 이미지 하단선과 버튼 사이 */
const BUTTON_GAP = 20

interface VoteArenaProps {
  pair: Pair
  onPick: (winnerId: string) => void
  disabled?: boolean
  /** 화면 한복판이 아니라 긴 페이지 중간에 끼워 넣을 때 쓸 높이.
   *  안 주면 「여기서 화면 아래까지」를 다 쓴다 — 투표 화면의 동작이다 */
  maxHeight?: number
  /** 아래 화살표 버튼을 뺀다.
   *
   *  이건 **그림을 누르는 것과 똑같은 일을 하는 두 번째 버튼**이다
   *  (`aria-hidden`, `tabIndex=-1`). 투표 화면에서는 시선이 두 장 사이를
   *  오가느라 어디를 눌러야 할지가 안 보여서 과녁을 하나 더 둔다.
   *
   *  랜딩 체험판은 다르다. 「어느 쪽이 더 마음에 드나요」를 바로 위에
   *  적어두고, 화면을 훑어 내려가는 중이라 과녁이 두 개면 그만큼만
   *  길어진다. 거기서는 그림을 누르게 둔다. */
  hidePicker?: boolean
}

export function VoteArena({ pair, onPick, disabled, maxHeight, hidePicker }: VoteArenaProps) {
  const wrapRef = useRef<HTMLDivElement>(null)
  const box = useArenaBox(wrapRef, maxHeight)
  const [hover, setHover] = useState<'a' | 'b' | null>(null)

  /* 두 작품이 같은 면적으로, 각자 비율을 지킨 채 들어가는 값.
   *
   * **액자 안쪽으로 잰다.** 바깥 치수로 재면 몰딩과 매트가 먹는 62px 만큼
   * 넘쳐서, 가로로 긴 작품만 상자에 눌린다. 실제로 그랬다 —
   * 680×453 으로 계산된 것이 618 로 찌그러져 면적이 10% 작아졌고,
   * 그 차이가 그대로 승패에 섞이고 있었다. */
  const area = commonArea(pair.a, pair.b, { width: box.innerWidth, height: box.innerHeight })
  const fitA = fitToArea(pair.a, area)
  const fitB = fitToArea(pair.b, area)

  useEffect(() => {
    if (disabled) return
    function onKey(e: KeyboardEvent) {
      if (e.key === 'ArrowLeft') onPick(pair.a.workId)
      if (e.key === 'ArrowRight') onPick(pair.b.workId)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [pair, onPick, disabled])

  return (
    <div ref={wrapRef} className="relative w-full">
      {/* 화면을 반으로 가르는 선.
          두 작품이 각자의 자리에 놓인 것으로 읽혀야 비교가 쉽다.
          슬롯 사이 간격 안에 들어가므로 이미지를 가리지 않는다 */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-y-0 left-1/2 w-px -translate-x-1/2 bg-gradient-to-b from-transparent via-line-2 to-transparent"
      />

      {/* **자리를 화면 기준으로 고정한다.**
          이미지 폭에 맞추면 쌍마다 이미지도 버튼도 좌우로 미끄러진다.
          한쪽 슬롯을 box.width 로 못 박고 그 안에서 가운데 정렬한다 —
          슬롯 크기는 화면 크기에만 의존하므로 세션 내내 같은 자리다. */}
      <div className="flex justify-center gap-4 sm:gap-8">
        <Slot width={box.width} height={box.height}>
          <Side
            side="a"
            label="왼쪽"
            work={pair.a}
            fit={fitA}
            box={box}
            hovered={hover === 'a'}
            dimmed={hover === 'b'}
            onEnter={() => setHover('a')}
            onLeave={() => setHover(null)}
            onPick={onPick}
            disabled={disabled}
          />
        </Slot>
        <Slot width={box.width} height={box.height}>
          <Side
            side="b"
            label="오른쪽"
            work={pair.b}
            fit={fitB}
            box={box}
            hovered={hover === 'b'}
            dimmed={hover === 'a'}
            onEnter={() => setHover('b')}
            onLeave={() => setHover(null)}
            onPick={onPick}
            disabled={disabled}
          />
        </Slot>
      </div>

      {/* 없앨 때는 줄째로 없앤다. 버튼만 감추면 그 높이가 빈칸으로 남는다 */}
      {!hidePicker && (
        <div className="flex justify-center gap-4 sm:gap-8" style={{ marginTop: BUTTON_GAP }}>
          <Slot width={box.width}>
            <PickButton
              side="a"
              dimmed={hover === 'b'}
              active={hover === 'a'}
              onEnter={() => setHover('a')}
              onLeave={() => setHover(null)}
              onClick={() => !disabled && onPick(pair.a.workId)}
              disabled={disabled}
            />
          </Slot>
          <Slot width={box.width}>
            <PickButton
              side="b"
              dimmed={hover === 'a'}
              active={hover === 'b'}
              onEnter={() => setHover('b')}
              onLeave={() => setHover(null)}
              onClick={() => !disabled && onPick(pair.b.workId)}
              disabled={disabled}
            />
          </Slot>
        </div>
      )}
    </div>
  )
}

/** 화면 기준으로 고정된 한쪽 자리. 안에 든 것이 무엇이든 위치가 안 변한다. */
function Slot({
  width,
  height,
  children,
}: {
  width: number
  height?: number
  children: React.ReactNode
}) {
  return (
    <div className="flex shrink-0 items-end justify-center" style={{ width, height }}>
      {children}
    </div>
  )
}

interface SideProps {
  side: 'a' | 'b'
  label: string
  work: Pair['a']
  fit: { width: number; height: number }
  /** 액자 바깥 치수. 양쪽이 같다 */
  box: { width: number; height: number }
  hovered: boolean
  dimmed: boolean
  onEnter: () => void
  onLeave: () => void
  onPick: (id: string) => void
  disabled?: boolean
}

function Side({
  label,
  work,
  fit,
  box,
  hovered,
  dimmed,
  onEnter,
  onLeave,
  onPick,
  disabled,
}: SideProps) {
  return (
    <button
      onClick={() => !disabled && onPick(work.workId)}
      onMouseEnter={onEnter}
      onMouseLeave={onLeave}
      onFocus={onEnter}
      onBlur={onLeave}
      disabled={disabled}
      aria-label={`${label} 작품 고르기`}
      className={[
        'block shrink-0 rounded-sm outline-none',
        'transition-transform duration-200 ease-out',
        // 걸린 그림 앞으로 한 걸음 다가서는 느낌
        !disabled && !dimmed ? 'hover:-translate-y-1.5' : '',
        'focus-visible:ring-2 focus-visible:ring-accent focus-visible:ring-offset-2',
        disabled ? 'cursor-not-allowed' : 'cursor-pointer',
      ].join(' ')}
    >
      {/* 액자 바깥 치수는 양쪽이 같다. 안쪽 작품만 면적을 맞춰 놓인다 */}
      <Frame size="wall" width={box.width} height={box.height} lit={hovered} dimmed={dimmed}>
        {/* 잘라내지 않는다. 비율이 표시 범위를 벗어나면 매트가 넓어질 뿐이다 */}
        <img
          src={work.mediumUrl}
          alt=""
          draggable={false}
          style={{ width: fit.width, height: fit.height }}
          className="object-contain"
        />
      </Frame>
    </button>
  )
}

/** 규격 버튼. 크기가 이미지와 무관하게 항상 같다. */
function PickButton({
  side,
  dimmed,
  active,
  onEnter,
  onLeave,
  onClick,
  disabled,
}: {
  side: 'a' | 'b'
  dimmed: boolean
  active: boolean
  onEnter: () => void
  onLeave: () => void
  onClick: () => void
  disabled?: boolean
}) {
  return (
    <button
      onClick={onClick}
      onMouseEnter={onEnter}
      onMouseLeave={onLeave}
      disabled={disabled}
      tabIndex={-1}
      aria-hidden="true"
      style={{ width: BUTTON_WIDTH, height: BUTTON_HEIGHT }}
      className={[
        'flex items-center justify-center border text-xl',
        'transition-colors duration-150',
        active
          ? 'border-accent bg-accent text-accent-fg'
          : 'border-line-2 bg-surface text-ink-2 hover:border-ink-2',
        dimmed ? 'opacity-55' : 'opacity-100',
        disabled ? 'cursor-not-allowed opacity-50' : 'cursor-pointer',
      ].join(' ')}
    >
      {side === 'a' ? '←' : '→'}
    </button>
  )
}

/** 두 장이 들어갈 한쪽 상자 크기.
 *
 *  창 크기를 산수로 추정하지 않고 **실제 컨테이너를 잰다.**
 *  추정하면 레이아웃이 바뀔 때마다 어긋나고, 실제로 이미지가 화면의
 *  1/3 밖에 못 쓰고 있었다.
 *
 *  ResizeObserver 를 쓰는 이유는 observe() 하는 순간 한 번 발화해서
 *  마운트 직후 값을 확실히 잡아주기 때문이다. */
function useArenaBox(ref: React.RefObject<HTMLDivElement | null>, maxHeight?: number) {
  /* width/height 는 **액자 바깥**, innerWidth/innerHeight 는 **작품이 놓이는 안쪽**.
     둘을 같이 돌려주는 이유는 쓰는 쪽에서 빼먹지 않게 하기 위해서다 */
  const [box, setBox] = useState({ width: 420, height: 480, innerWidth: 374, innerHeight: 434 })

  useLayoutEffect(() => {
    const el = ref.current
    if (!el) return

    function measure() {
      const rect = el!.getBoundingClientRect()
      const gap = window.innerWidth < 640 ? 16 : 32

      const width = Math.max(120, (rect.width - gap) / 2)
      /* 버튼 줄과 아래 여백만 남기고 전부 이미지에 준다.
         **화면 기준으로 재는 건 투표 화면에서만 맞다.** 긴 페이지 중간에 끼면
         rect.top 이 커져서 usable 이 바닥값까지 주저앉고 이미지가 우표만 해진다 */
      const usable = maxHeight ?? window.innerHeight - rect.top - BUTTON_GAP - BUTTON_HEIGHT - 28
      // 비율을 0.5 까지만 허용하므로 폭이 정해지면 이미지는 그 두 배보다 높아질 수 없다.
      // 남는 세로를 그대로 잡아두면 좁은 화면에서 이미지 위로 빈 공간만 길어진다.
      const height = Math.max(160, Math.min(usable, width / MIN_RATIO))

      // 매트 폭이 sm 에서 넓어진다. 화면 폭으로 갈린다
      const chrome = window.innerWidth < 640 ? FRAME_CHROME.wall.base : FRAME_CHROME.wall.sm
      const innerWidth = Math.max(40, width - chrome)
      const innerHeight = Math.max(40, height - chrome)

      // 같은 값이면 상태를 안 바꾼다. 상자 높이가 컨테이너 높이를 정하므로
      // 매번 새 객체를 주면 ResizeObserver 와 물려서 계속 돈다
      setBox((prev) =>
        prev.width === width && prev.height === height
          ? prev
          : { width, height, innerWidth, innerHeight },
      )
    }

    measure()
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    window.addEventListener('resize', measure)

    return () => {
      ro.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [ref, maxHeight])

  return box
}
