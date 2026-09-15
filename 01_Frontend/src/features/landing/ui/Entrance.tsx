import { useEffect, useRef, useState } from 'react'

/* 입장.
 *
 * 로고가 이미 미술관 문이다 — 아치가 있고, 안에서 빛이 쏟아지고, 팔레트를
 * 든 사람이 걸어 들어간다. **그 그림을 그대로 움직이게 한 것이다.**
 *
 *   다가간다  문이 커진다. 바닥의 빛이 우리 쪽으로 길어진다
 *   들어간다  문 안이 하얗게 부푼다
 *   전시장    빛이 걷히고 이번 주 작품이 걸려 있다
 *
 * **영상 파일을 쓰지 않는다.** 몇 MB 를 받아야 첫 화면이 뜨고, 화면 크기마다
 * 다시 만들어야 하고, 모션을 끈 사람에게는 줄 것이 없다. SVG 와 CSS 면
 * 셋 다 해결된다.
 *
 * **한 세션에 한 번만 튼다.** 좋은 연출도 열 번 보면 방해물이다.
 * 건너뛰기는 항상 열어 둔다.
 */

/** 문에 다가가는 시간. 넘기면 지루하고, 줄이면 들어간 느낌이 안 난다 */
const APPROACH_MS = 2600
/** 빛이 걷히는 시간 */
const FLASH_MS = 900

/** 이번 세션에 문을 지났는가. **로그아웃도 이걸 지운다** — 나갔으면
 *  다음에 들어올 때 또 걸어 들어가는 게 맞다 */
export const ENTRANCE_SEEN_KEY = 'arc:entered'

type Phase = 'approach' | 'flash' | 'done'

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

export function Entrance({ children }: { children: React.ReactNode }) {
  // 이미 들어와 본 사람과 모션을 끈 사람은 곧바로 전시장이다
  const [phase, setPhase] = useState<Phase>(() =>
    alreadyEntered() || prefersReducedMotion() ? 'done' : 'approach',
  )
  const timers = useRef<number[]>([])
  /** 마운트 시점에 문이 닫혀 있었는가. 이펙트가 이 값만 본다 */
  const startsClosed = useRef(phase === 'approach')

  /* 시퀀스는 **마운트에 한 번만** 건다.
   *
   * `phase` 를 의존성에 넣었더니, 문턱(flash)으로 넘어가는 순간 이펙트가
   * 다시 돌면서 정리 함수가 **아직 안 터진 다음 타이머까지 지웠다.**
   * 화면이 하얀 채로 멈춘다. 조건은 이펙트 밖에서 이미 정해져 있다 */
  useEffect(() => {
    if (!startsClosed.current) return

    const ids = [
      window.setTimeout(() => setPhase('flash'), APPROACH_MS),
      window.setTimeout(() => {
        setPhase('done')
        try {
          globalThis.sessionStorage?.setItem(ENTRANCE_SEEN_KEY, '1')
        } catch {
          // 저장소가 막혀 있으면 다음에 한 번 더 볼 뿐이다
        }
      }, APPROACH_MS + FLASH_MS),
    ]
    timers.current = ids

    return () => ids.forEach(clearTimeout)
  }, [])

  const skip = () => {
    timers.current.forEach(clearTimeout)
    try {
      globalThis.sessionStorage?.setItem(ENTRANCE_SEEN_KEY, '1')
    } catch {
      /* 무시 */
    }
    setPhase('done')
  }

  return (
    <div className="relative">
      {/* 전시장은 처음부터 거기 있다. 문이 걷히면 드러날 뿐이다 —
          늦게 그리면 빛이 걷힌 자리에 빈 화면이 한 박자 보인다 */}
      <div
        className={
          phase === 'done'
            ? 'opacity-100 transition-opacity duration-700'
            : 'pointer-events-none opacity-0'
        }
      >
        {children}
      </div>

      {phase !== 'done' && (
        <div
          className="fixed inset-0 z-[var(--z-curtain)] overflow-hidden bg-[#231b18]"
          aria-hidden="true"
        >
          <Doorway running={phase === 'approach'} />

          {/* 문지방. 빛이 화면을 덮었다가 걷힌다 */}
          <div
            className="absolute inset-0 bg-[#fffdf7]"
            style={{
              opacity: phase === 'flash' ? 1 : 0,
              transition: `opacity ${phase === 'flash' ? 420 : 0}ms ease-in`,
            }}
          />
        </div>
      )}

      {phase !== 'done' && (
        <button
          type="button"
          onClick={skip}
          className="fixed bottom-8 right-8 z-[var(--z-curtain-skip)] rounded-full border border-light/40 px-4 py-2 text-sm text-light/80 transition hover:border-light hover:text-light"
        >
          건너뛰기
        </button>
      )}
    </div>
  )
}

/** 아치문. 로고를 그대로 세운 것이다 */
function Doorway({ running }: { running: boolean }) {
  return (
    <div className="absolute inset-0 flex items-center justify-center">
      <svg
        viewBox="0 0 400 400"
        className="h-full w-full"
        preserveAspectRatio="xMidYMid slice"
        style={{
          /* **비율로 준다.** transform-origin 은 CSS 픽셀이라 뷰박스 좌표를
             그대로 쓰면 화면 왼쪽 위가 기준이 되어 문이 한쪽으로 쏠린다.
             slice 로 잘린 뒤 문 한가운데가 오는 자리가 대략 50% / 52% 다 */
          transformOrigin: '50% 52%',
          // 카메라가 문 안으로 들어간다. 끝에서 가속해야 빨려드는 느낌이 난다
          animation: running
            ? `dolly ${APPROACH_MS}ms cubic-bezier(0.5, 0, 0.85, 0.3) forwards`
            : undefined,
        }}
      >
        <defs>
          <linearGradient id="beam" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#FCEFD3" stopOpacity="0.95" />
            <stop offset="100%" stopColor="#F2D9A0" stopOpacity="0" />
          </linearGradient>
          <radialGradient id="glow">
            <stop offset="0%" stopColor="#FFF9EC" />
            <stop offset="65%" stopColor="#F7E3B8" />
            <stop offset="100%" stopColor="#F2D9A0" />
          </radialGradient>
        </defs>

        {/* 바닥으로 쏟아진 빛. 우리 쪽으로 길게 눕는다 */}
        <path d="M160 250 L240 250 L420 430 L-20 430 Z" fill="url(#beam)" />

        {/* 문 안쪽 */}
        <path d="M160 250 L160 160 A40 40 0 0 1 240 160 L240 250 Z" fill="url(#glow)" />

        {/* 아치와 기둥 */}
        {/* 아치와 기둥. **어두운 방보다 한 단계 밝아야** 구조가 읽힌다 */}
        <path
          d="M140 250 L140 150 A60 60 0 0 1 260 150 L260 250 L240 250 L240 160
             A40 40 0 0 0 160 160 L160 250 Z"
          fill="#4A3833"
        />
        <rect x="126" y="140" width="28" height="112" rx="4" fill="#4A3833" />
        <rect x="246" y="140" width="28" height="112" rx="4" fill="#4A3833" />
        <rect x="120" y="132" width="40" height="14" rx="4" fill="#4A3833" />
        <rect x="240" y="132" width="40" height="14" rx="4" fill="#4A3833" />

        {/* 앞서 걸어 들어가는 사람.
            **작아야 한다.** 크면 우리가 그 사람을 보는 그림이 되고,
            작아야 우리가 그 뒤를 따라가는 그림이 된다 */}
        <g
          fill="#3A2C27"
          style={{
            animation: running ? 'walk 620ms ease-in-out infinite' : undefined,
            transformOrigin: '50% 60%',
          }}
        >
          <circle cx="200" cy="222" r="3.4" />
          <rect x="196.6" y="226" width="6.8" height="12" rx="2.4" />
          <rect x="196.4" y="237" width="2.8" height="8" rx="1.2" />
          <rect x="200.8" y="237" width="2.8" height="8" rx="1.2" />
          {/* 팔레트 */}
          <ellipse cx="206" cy="231" rx="3.2" ry="2.1" />
        </g>
      </svg>

      <style>{`
        @keyframes dolly {
          0%   { transform: scale(0.62) translateY(14px); }
          70%  { transform: scale(1.6)  translateY(0); }
          100% { transform: scale(6.5)  translateY(-8px); }
        }
        @keyframes walk {
          0%, 100% { transform: translateY(0); }
          50%      { transform: translateY(-1px); }
        }
        @media (prefers-reduced-motion: reduce) {
          @keyframes dolly { from, to { transform: scale(1); } }
          @keyframes walk  { from, to { transform: none; } }
        }
      `}</style>
    </div>
  )
}
