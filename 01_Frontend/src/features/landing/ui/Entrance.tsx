import { useCallback, useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { EntranceStage } from './EntranceStage'
import { ENTRANCE_DONE_MS, ENTRANCE_REVEAL_MS } from '../three/entranceTimeline'
import './Entrance.css'

export const ENTRANCE_SEEN_KEY = 'arc:entered'

type Phase = 'approach' | 'reveal' | 'done'

function alreadyEntered() {
  try {
    return globalThis.sessionStorage?.getItem(ENTRANCE_SEEN_KEY) === '1'
  } catch {
    return false
  }
}

function prefersReducedMotion() {
  try {
    return globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
  } catch {
    return false
  }
}

function rememberEntrance() {
  try {
    globalThis.sessionStorage?.setItem(ENTRANCE_SEEN_KEY, '1')
  } catch {
    // 저장소가 막혀 있으면 다음 방문 때 인트로가 한 번 더 보일 뿐이다.
  }
}

export function Entrance({
  children,
  preview = false,
}: {
  children: React.ReactNode
  preview?: boolean
}) {
  const [phase, setPhase] = useState<Phase>(() =>
    (!preview && alreadyEntered()) || prefersReducedMotion() ? 'done' : 'approach',
  )
  const timers = useRef<number[]>([])
  const ready = useRef(false)
  const watchdog = useRef<number | undefined>(undefined)

  const start = useCallback(() => {
    if (ready.current) return
    ready.current = true
    clearTimeout(watchdog.current)
    timers.current.forEach(clearTimeout)
    timers.current = [
      window.setTimeout(() => setPhase('reveal'), ENTRANCE_REVEAL_MS),
      window.setTimeout(() => {
        if (!preview) rememberEntrance()
        setPhase('done')
      }, ENTRANCE_DONE_MS),
    ]
  }, [preview])

  const skip = useCallback(() => {
    timers.current.forEach(clearTimeout)
    if (!preview) rememberEntrance()
    setPhase('done')
  }, [preview])

  useEffect(
    () => () => {
      timers.current.forEach(clearTimeout)
      clearTimeout(watchdog.current)
      ready.current = false
    },
    [],
  )

  useEffect(() => {
    if (phase !== 'approach' || ready.current) return
    watchdog.current = window.setTimeout(skip, 12000)
    return () => clearTimeout(watchdog.current)
  }, [phase, skip])

  const locked = phase !== 'done'
  const contentVisible = phase !== 'approach'

  useEffect(() => {
    if (!locked) return
    const appRoot = document.getElementById('root')
    const wasInert = appRoot?.inert ?? false
    const overflow = document.body.style.overflow
    if (appRoot) appRoot.inert = true
    document.body.style.overflow = 'hidden'
    return () => {
      if (appRoot) appRoot.inert = wasInert
      document.body.style.overflow = overflow
    }
  }, [locked])

  return (
    <div className="relative">
      <div
        data-testid="entrance-content"
        className={`entrance-content${contentVisible ? ' entrance-content--visible' : ''}`}
        inert={locked ? true : undefined}
        aria-hidden={locked ? true : undefined}
      >
        {children}
      </div>

      {locked &&
        createPortal(
          <>
            <div data-testid="entrance-curtain" data-phase={phase} className="entrance-curtain">
              <EntranceStage onReady={start} onError={skip} />
              <button type="button" onClick={skip} className="entrance-skip">
                건너뛰기
                <span aria-hidden="true">↗</span>
              </button>
            </div>
          </>,
          document.body,
        )}
    </div>
  )
}
