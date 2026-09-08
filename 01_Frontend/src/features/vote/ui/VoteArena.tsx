import { useEffect, useRef, useState } from 'react'
import { commonArea, fitToArea } from '@/shared/lib/fitArea'
import type { Pair } from '@/shared/api/schema'

/* 두 장을 나란히 놓는다.
 *
 * **표시 면적을 같게 맞춘다.** 규격 검사를 없애서 800×600 과 4096×4096 이
 * 같은 화면에 놓이는데, 면적이 다르면 그 차이가 승패에 섞이고 Elo 가
 * 그걸 작품 실력으로 기록한다. 블록체인 스펙 v5 §5 파급효과 1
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
    <div className="flex items-center justify-center gap-4 sm:gap-8">
      <Side label="왼쪽" work={pair.a} fit={fitA} onPick={onPick} disabled={disabled} hint="←" />
      <Side label="오른쪽" work={pair.b} fit={fitB} onPick={onPick} disabled={disabled} hint="→" />
    </div>
  )
}

function Side({
  label,
  work,
  fit,
  onPick,
  disabled,
  hint,
}: {
  label: string
  work: Pair['a']
  fit: { width: number; height: number }
  onPick: (id: string) => void
  disabled?: boolean
  hint: string
}) {
  return (
    <div className="flex flex-col items-center gap-3">
      <button
        onClick={() => !disabled && onPick(work.workId)}
        disabled={disabled}
        aria-label={`${label} 작품 고르기`}
        className="block overflow-hidden rounded-sm bg-surface transition disabled:opacity-60"
        style={{ width: fit.width, height: fit.height }}
      >
        <img
          src={work.mediumUrl}
          alt=""
          width={work.width}
          height={work.height}
          className="size-full object-cover"
          draggable={false}
        />
      </button>

      <button
        onClick={() => !disabled && onPick(work.workId)}
        disabled={disabled}
        className="flex items-center gap-2 rounded-full border border-line-2 bg-surface px-5 py-2 text-sm text-ink-2 transition hover:border-ink-2 hover:text-ink disabled:opacity-60"
      >
        이쪽
        <kbd className="font-mono text-xs text-mute">{hint}</kbd>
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
        const gap = window.innerWidth < 640 ? 16 : 32
        // 좌우 여백 48px, 두 장 + 간격
        const width = Math.max(120, (Math.min(window.innerWidth, 1280) - 96 - gap) / 2)
        // 진행률·버튼 자리를 남긴다
        const height = Math.max(160, window.innerHeight - 280)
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
