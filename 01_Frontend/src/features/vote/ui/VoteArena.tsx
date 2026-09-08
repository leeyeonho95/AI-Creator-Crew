import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { commonArea, fitToArea } from '@/shared/lib/fitArea'
import type { Pair } from '@/shared/api/schema'

/* 두 장을 나란히 놓는다.
 *
 * **표시 면적을 같게 맞춘다.** 규격 검사를 없애서 800×600 과 4096×4096 이
 * 같은 화면에 놓이는데, 면적이 다르면 그 차이가 승패에 섞이고 Elo 가
 * 그걸 작품 실력으로 기록한다. 블록체인 스펙 v8 §5 파급효과 1
 *
 * 화면에 두 장과 진행률 말고는 아무것도 두지 않는다.
 * 받을 토큰·지금까지 고른 것·남은 시간을 전부 뺀다. SC-07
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
}

export function VoteArena({ pair, onPick, disabled }: VoteArenaProps) {
  const wrapRef = useRef<HTMLDivElement>(null)
  const box = useArenaBox(wrapRef)
  const [hover, setHover] = useState<'a' | 'b' | null>(null)

  // 두 작품이 같은 면적으로, 각자 비율을 지킨 채 상자에 들어가는 값
  const area = commonArea(pair.a, pair.b, box)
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
    <div ref={wrapRef} className="w-full">
      {/* **높이를 상자 높이로 고정한다.**
          쌍마다 달라지는 값(둘 중 큰 쪽)에 맞추면 버튼이 계속 움직인다.
          상자 높이는 화면 크기에만 의존하므로 세션 내내 같은 자리에 선다 */}
      <div className="flex items-end justify-center gap-4 sm:gap-8" style={{ height: box.height }}>
        <Side
          side="a"
          label="왼쪽"
          work={pair.a}
          fit={fitA}
          dimmed={hover === 'b'}
          onEnter={() => setHover('a')}
          onLeave={() => setHover(null)}
          onPick={onPick}
          disabled={disabled}
        />
        <Side
          side="b"
          label="오른쪽"
          work={pair.b}
          fit={fitB}
          dimmed={hover === 'a'}
          onEnter={() => setHover('b')}
          onLeave={() => setHover(null)}
          onPick={onPick}
          disabled={disabled}
        />
      </div>

      {/* 버튼 줄은 이미지 밖에 따로 둔다. 이미지 폭과 무관하게 규격이 같다 */}
      <div
        className="flex items-start justify-center gap-4 sm:gap-8"
        style={{ marginTop: BUTTON_GAP }}
      >
        <PickButton
          side="a"
          dimmed={hover === 'b'}
          active={hover === 'a'}
          slot={fitA.width}
          onEnter={() => setHover('a')}
          onLeave={() => setHover(null)}
          onClick={() => !disabled && onPick(pair.a.workId)}
          disabled={disabled}
        />
        <PickButton
          side="b"
          dimmed={hover === 'a'}
          active={hover === 'b'}
          slot={fitB.width}
          onEnter={() => setHover('b')}
          onLeave={() => setHover(null)}
          onClick={() => !disabled && onPick(pair.b.workId)}
          disabled={disabled}
        />
      </div>
    </div>
  )
}

interface SideProps {
  side: 'a' | 'b'
  label: string
  work: Pair['a']
  fit: { width: number; height: number }
  dimmed: boolean
  onEnter: () => void
  onLeave: () => void
  onPick: (id: string) => void
  disabled?: boolean
}

function Side({ label, work, fit, dimmed, onEnter, onLeave, onPick, disabled }: SideProps) {
  return (
    <button
      onClick={() => !disabled && onPick(work.workId)}
      onMouseEnter={onEnter}
      onMouseLeave={onLeave}
      onFocus={onEnter}
      onBlur={onLeave}
      disabled={disabled}
      aria-label={`${label} 작품 고르기`}
      style={{ width: fit.width, height: fit.height }}
      className={[
        'block shrink-0 overflow-hidden rounded-sm bg-surface outline-none',
        'transition-[transform,box-shadow,opacity] duration-150',
        'hover:-translate-y-1 hover:shadow-lg focus-visible:ring-2 focus-visible:ring-accent',
        dimmed ? 'opacity-55' : 'opacity-100',
        disabled ? 'cursor-not-allowed' : 'cursor-pointer',
      ].join(' ')}
    >
      {/* 잘라내지 않는다. 비율이 표시 범위를 벗어나면 여백이 생긴다 */}
      <img src={work.mediumUrl} alt="" className="size-full object-contain" draggable={false} />
    </button>
  )
}

/** 이미지가 차지한 자리 가운데에 규격 버튼을 놓는다. */
function PickButton({
  side,
  dimmed,
  active,
  slot,
  onEnter,
  onLeave,
  onClick,
  disabled,
}: {
  side: 'a' | 'b'
  dimmed: boolean
  active: boolean
  slot: number
  onEnter: () => void
  onLeave: () => void
  onClick: () => void
  disabled?: boolean
}) {
  return (
    <div className="flex shrink-0 justify-center" style={{ width: slot }}>
      <button
        onClick={onClick}
        onMouseEnter={onEnter}
        onMouseLeave={onLeave}
        disabled={disabled}
        tabIndex={-1}
        aria-hidden="true"
        style={{ width: BUTTON_WIDTH, height: BUTTON_HEIGHT }}
        className={[
          'flex items-center justify-center rounded-full border text-xl',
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
    </div>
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
function useArenaBox(ref: React.RefObject<HTMLDivElement | null>) {
  const [box, setBox] = useState({ width: 420, height: 480 })

  useLayoutEffect(() => {
    const el = ref.current
    if (!el) return

    function measure() {
      const rect = el!.getBoundingClientRect()
      const gap = window.innerWidth < 640 ? 16 : 32

      const width = Math.max(120, (rect.width - gap) / 2)
      // 버튼 줄과 아래 여백만 남기고 전부 이미지에 준다
      const height = Math.max(160, window.innerHeight - rect.top - BUTTON_GAP - BUTTON_HEIGHT - 28)

      // 같은 값이면 상태를 안 바꾼다. 상자 높이가 컨테이너 높이를 정하므로
      // 매번 새 객체를 주면 ResizeObserver 와 물려서 계속 돈다
      setBox((prev) => (prev.width === width && prev.height === height ? prev : { width, height }))
    }

    measure()
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    window.addEventListener('resize', measure)

    return () => {
      ro.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [ref])

  return box
}
