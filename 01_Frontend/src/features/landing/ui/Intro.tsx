import { useCallback, useEffect, useRef, useState } from 'react'
import type { CSSProperties } from 'react'
import { createPortal } from 'react-dom'
import { IntroStage } from './IntroStage'
import {
  INTRO_DONE_AT,
  INTRO_ENTER_AT,
  INTRO_ENTER_MS,
  INTRO_REVEAL_AT,
  INTRO_REVEAL_MS,
  INTRO_WALK_MS,
} from './introTimeline'
import type { IntroPhase } from './introTimeline'
import './Intro.css'

/* **예전 3D 입구(`Entrance.tsx`)와 같은 열쇠를 쓴다.**
 *
 * 「이미 들어왔다」는 사실 자체는 연출이 바뀌어도 그대로다. 열쇠를 새로
 * 파면 기존 방문자가 문을 한 번 더 지나고, main.tsx 주석이 알려주는
 * `localStorage.removeItem('arc:entered')` 도 안 듣는다.
 *
 * ⚠ **`localStorage` 다. `sessionStorage` 가 아니다.** 이 화면을 만들 때는
 *   세션이었는데, 연호님이 172e323 에서 「새 탭마다 인트로가 다시 돈다」를
 *   고치며 옮겼다. 세션으로 되돌리면 그 고침이 같이 사라진다. */
export const INTRO_SEEN_KEY = 'arc:entered'

function alreadyEntered() {
  try {
    return globalThis.localStorage?.getItem(INTRO_SEEN_KEY) === '1'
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

function rememberIntro() {
  try {
    globalThis.localStorage?.setItem(INTRO_SEEN_KEY, '1')
  } catch {
    // 저장소가 막혀 있으면 다음 방문 때 인트로가 한 번 더 보일 뿐이다.
  }
}

/** 홈 앞에 서는 입장 화면.
 *
 *  **라우트가 아니라 오버레이다.** `/intro` 같은 주소를 만들면 기능명세서
 *  §5 라우팅 맵에 없는 화면이 하나 생기고, 무엇보다 `/gallery` 나 작품
 *  링크로 바로 들어온 사람은 문을 못 지난다. 그래서 `main.tsx` 가 라우터
 *  **바깥에서** 이걸로 앱을 감싼다 — 어느 주소로 들어와도 문이 먼저다.
 *
 *  한 탭에 한 번만 돌고(`arc:entered`), 움직임을 끈 사람에게는 안 돈다.
 *
 *  ⚠ 여기 있던 3D 입구(`Entrance.tsx` + `three/`)는 **지우지 않았다.**
 *    파일은 그대로 있고 아무도 안 부를 뿐이다. 되돌리려면 main.tsx 에서
 *    `<Intro>` 를 `<Entrance>` 로 바꾸면 된다.
 */
export function Intro({
  children,
  preview = false,
}: {
  children: React.ReactNode
  preview?: boolean
}) {
  const [phase, setPhase] = useState<IntroPhase>(() =>
    (!preview && alreadyEntered()) || prefersReducedMotion() ? 'done' : 'idle',
  )
  const timers = useRef<number[]>([])
  /* 연출은 **한 번만** 돈다. `phase` 로 판단하면 같은 프레임에 두 번 눌렀을 때
     둘 다 'idle' 을 보고 통과한다 — 타이머가 두 벌 걸린다 */
  const started = useRef(false)

  useEffect(
    () => () => {
      timers.current.forEach(clearTimeout)
    },
    [],
  )

  const enter = useCallback(() => {
    if (started.current) return
    started.current = true
    setPhase('walking')
    timers.current = [
      window.setTimeout(() => setPhase('entering'), INTRO_ENTER_AT),
      window.setTimeout(() => setPhase('revealing'), INTRO_REVEAL_AT),
      window.setTimeout(() => {
        if (!preview) rememberIntro()
        setPhase('done')
      }, INTRO_DONE_AT),
    ]
  }, [preview])

  const skip = useCallback(() => {
    started.current = true
    timers.current.forEach(clearTimeout)
    timers.current = []
    if (!preview) rememberIntro()
    setPhase('done')
  }, [preview])

  const locked = phase !== 'done'
  /* 빛이 터지는 동안 뒤에서 홈이 떠오른다. 커튼이 다 걷힌 뒤에 띄우면
     흰 화면이 한 번 스치고, 그 사이 이미지가 늦게 뜬다 */
  const contentVisible = phase === 'revealing' || phase === 'done'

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
        data-testid="intro-content"
        className={`intro-content${contentVisible ? ' intro-content--visible' : ''}${
          phase === 'done' ? ' intro-content--settled' : ''
        }`}
        /* 커튼은 body 로 포탈돼 나가므로 여기까지 변수가 안 내려온다.
           홈이 떠오르는 시간과 커튼이 걷히는 시간은 같아야 한다 */
        style={{ '--intro-reveal-ms': `${INTRO_REVEAL_MS}ms` } as CSSProperties}
        inert={locked ? true : undefined}
        aria-hidden={locked ? true : undefined}
      >
        {children}
      </div>

      {locked &&
        createPortal(
          <div
            data-testid="intro-curtain"
            data-phase={phase}
            className="intro"
            /* 타이밍은 `introTimeline.ts` 한 곳에서 온다. CSS 에 초를 다시
               적으면 두 벌이 되고, 언젠가 한쪽만 고친다 */
            style={
              {
                '--intro-walk-ms': `${INTRO_WALK_MS}ms`,
                '--intro-enter-ms': `${INTRO_ENTER_MS}ms`,
                '--intro-reveal-ms': `${INTRO_REVEAL_MS}ms`,
              } as CSSProperties
            }
          >
            <IntroStage phase={phase} onEnter={enter} />
            <button type="button" onClick={skip} className="intro-skip">
              건너뛰기
              <span aria-hidden="true">↗</span>
            </button>
          </div>,
          document.body,
        )}
    </div>
  )
}
