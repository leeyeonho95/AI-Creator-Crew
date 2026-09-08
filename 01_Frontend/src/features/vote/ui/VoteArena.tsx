import { useEffect, useRef, useState } from 'react'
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

interface VoteArenaProps {
  pair: Pair
  onPick: (winnerId: string) => void
  disabled?: boolean
}

export function VoteArena({ pair, onPick, disabled }: VoteArenaProps) {
  const box = useArenaBox()
  const [hover, setHover] = useState<'a' | 'b' | null>(null)

  // 두 작품이 같은 면적으로, 각자 비율을 지킨 채 상자에 들어가는 값
  const area = commonArea(pair.a, pair.b, box)
  const fitA = fitToArea(pair.a, area)
  const fitB = fitToArea(pair.b, area)

  // **버튼을 같은 높이에 고정한다.**
  // 이미지 바로 밑에 붙이면 세로·가로에 따라 버튼 y 가 매 쌍마다 움직여서
  // 마우스를 다시 조준해야 한다. 둘 중 큰 쪽에 맞춰 한 줄로 세운다.
  const rowHeight = Math.max(fitA.height, fitB.height)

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
    <div className="flex items-start justify-center gap-4 sm:gap-10">
      <Side
        side="a"
        label="왼쪽"
        work={pair.a}
        fit={fitA}
        rowHeight={rowHeight}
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
        rowHeight={rowHeight}
        dimmed={hover === 'a'}
        onEnter={() => setHover('b')}
        onLeave={() => setHover(null)}
        onPick={onPick}
        disabled={disabled}
      />
    </div>
  )
}

interface SideProps {
  side: 'a' | 'b'
  label: string
  work: Pair['a']
  fit: { width: number; height: number }
  rowHeight: number
  dimmed: boolean
  onEnter: () => void
  onLeave: () => void
  onPick: (id: string) => void
  disabled?: boolean
}

function Side({
  side,
  label,
  work,
  fit,
  rowHeight,
  dimmed,
  onEnter,
  onLeave,
  onPick,
  disabled,
}: SideProps) {
  const pick = () => !disabled && onPick(work.workId)

  return (
    <div
      className="group flex flex-col items-center gap-5"
      onMouseEnter={onEnter}
      onMouseLeave={onLeave}
    >
      {/* 높이를 둘 중 큰 쪽으로 고정해 아래 버튼이 같은 줄에 선다 */}
      <div className="flex items-end" style={{ height: rowHeight }}>
        <button
          onClick={pick}
          onFocus={onEnter}
          onBlur={onLeave}
          disabled={disabled}
          aria-label={`${label} 작품 고르기`}
          style={{ width: fit.width, height: fit.height }}
          className={[
            'block overflow-hidden rounded-sm bg-surface outline-none',
            'transition-[transform,box-shadow,opacity] duration-150',
            'group-hover:-translate-y-1 group-hover:shadow-lg',
            'group-focus-within:ring-2 group-focus-within:ring-accent',
            dimmed ? 'opacity-55' : 'opacity-100',
            disabled ? 'cursor-not-allowed' : 'cursor-pointer',
          ].join(' ')}
        >
          {/* 잘라내지 않는다. 비율이 표시 범위를 벗어나면 여백이 생긴다 */}
          <img src={work.mediumUrl} alt="" className="size-full object-contain" draggable={false} />
        </button>
      </div>

      <button
        onClick={pick}
        onFocus={onEnter}
        onBlur={onLeave}
        disabled={disabled}
        tabIndex={-1}
        aria-hidden="true"
        style={{ width: fit.width }}
        className={[
          'flex h-11 items-center justify-center rounded-full border text-lg',
          'transition-colors duration-150',
          'border-line-2 bg-surface text-mute',
          'group-hover:border-accent group-hover:bg-accent group-hover:text-accent-fg',
          disabled ? 'cursor-not-allowed opacity-50' : 'cursor-pointer',
        ].join(' ')}
      >
        {side === 'a' ? '←' : '→'}
      </button>
    </div>
  )
}

/** 두 장이 들어갈 한쪽 상자 크기. 화면 크기에 따라 다시 잰다. */
function useArenaBox() {
  const [box, setBox] = useState({ width: 420, height: 480 })
  const raf = useRef(0)

  useEffect(() => {
    function measure() {
      cancelAnimationFrame(raf.current)
      raf.current = requestAnimationFrame(() => {
        const gap = window.innerWidth < 640 ? 16 : 40
        // 좌우 여백 96px, 두 장 + 간격
        const width = Math.max(120, (Math.min(window.innerWidth, 1280) - 96 - gap) / 2)
        // 진행률·버튼 자리를 남긴다
        const height = Math.max(160, window.innerHeight - 300)
        setBox({ width, height })
      })
    }
    measure()
    window.addEventListener('resize', measure)
    return () => {
      window.removeEventListener('resize', measure)
      cancelAnimationFrame(raf.current)
    }
  }, [])

  return box
}
