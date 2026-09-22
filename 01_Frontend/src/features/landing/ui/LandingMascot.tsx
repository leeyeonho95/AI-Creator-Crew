import { forwardRef, useEffect, useRef, useState } from 'react'
import type { CSSProperties } from 'react'
import './LandingMascot.css'
import { ASSET } from '@/shared/config/asset'

const MASCOT_IMAGE = `${ASSET}brand/entrance-mascot-front-right.webp`
const MASCOT_STEP_LEFT = `${ASSET}brand/entrance-mascot-front-left.webp`
const MASCOT_STEP_RIGHT = `${ASSET}brand/entrance-mascot-front-right.webp`
const REACTION_IMAGES = [
  `${ASSET}brand/mascot-painter-wave.webp`,
  `${ASSET}brand/mascot-painter-bow.webp`,
  `${ASSET}brand/mascot-painter-cheer.webp`,
] as const

type LandingMascotProps = {
  className?: string
  style?: CSSProperties
  externalReaction?: number | null
  dancing?: boolean
  onReactingChange?: (reacting: boolean) => void
}

/** 랜딩의 화가 캐릭터.
 *
 *  그림 자체는 사용자가 고른 원본을 그대로 쓴다. 움직임은 바깥 여행자
 *  레이어가 맡고, 이 버튼은 눌렀을 때의 인사만 맡는다. 둘을 한 요소에서
 *  처리하면 걷기 transform 과 반응 transform 이 서로 덮어쓴다.
 */
export const LandingMascot = forwardRef<HTMLButtonElement, LandingMascotProps>(
  function LandingMascot(
    { className = '', style, externalReaction = null, dancing = false, onReactingChange },
    ref,
  ) {
    const [reaction, setReaction] = useState<number | null>(null)
    const nextReaction = useRef(0)
    const timer = useRef<number | undefined>(undefined)

    useEffect(
      () => () => {
        clearTimeout(timer.current)
        onReactingChange?.(false)
      },
      [onReactingChange],
    )

    const visibleReaction = externalReaction ?? reaction

    const greet = () => {
      clearTimeout(timer.current)
      setReaction(null)
      onReactingChange?.(false)
      requestAnimationFrame(() => {
        const pose = nextReaction.current
        nextReaction.current = (pose + 1) % REACTION_IMAGES.length
        setReaction(pose)
        onReactingChange?.(true)
        timer.current = window.setTimeout(() => {
          setReaction(null)
          onReactingChange?.(false)
        }, 1400)
      })
    }

    return (
      <button
        ref={ref}
        type="button"
        className={`landing-mascot ${className}`}
        style={style}
        data-reacting={visibleReaction !== null || undefined}
        data-dancing={dancing || undefined}
        onClick={greet}
        aria-label="화가 캐릭터에게 인사하기"
      >
        <span className="landing-mascot-frames" aria-hidden="true">
          <img
            className="landing-mascot-frame landing-mascot-frame--still"
            src={MASCOT_IMAGE}
            alt=""
            draggable={false}
            decoding="async"
          />
          <img
            className="landing-mascot-frame landing-mascot-frame--left"
            src={MASCOT_STEP_LEFT}
            alt=""
            draggable={false}
            decoding="async"
          />
          <img
            className="landing-mascot-frame landing-mascot-frame--right"
            src={MASCOT_STEP_RIGHT}
            alt=""
            draggable={false}
            decoding="async"
          />
          {visibleReaction !== null && (
            <img
              className="landing-mascot-frame landing-mascot-frame--reaction"
              src={REACTION_IMAGES[visibleReaction % REACTION_IMAGES.length]}
              alt=""
              draggable={false}
              decoding="async"
            />
          )}
        </span>
      </button>
    )
  },
)
