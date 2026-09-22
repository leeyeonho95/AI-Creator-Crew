import { useEffect, useRef, useState } from 'react'

/* 숫자가 튀지 않고 굴러간다.
 *
 * **짧아야 한다.** 500ms 를 넘기면 다음 문제를 보려는데 숫자가 아직 돌아간다.
 * 움직임을 끈 사람에게는 바로 최종값을 준다 — 굴리는 것은 장식이다.
 *
 * 두 게임이 같이 쓴다. SCORE 배지와 대결 화면의 레이팅 공개가 같은 리듬으로
 * 움직여야 한 서비스로 읽힌다.
 *
 * `start` 를 주면 **거기서부터** 굴린다. 안 주면 처음 받은 값에 그대로 앉는다 —
 * SCORE 배지는 이미 쌓인 점수를 들고 시작해야 하고(0 에서 굴러오면 매번
 * 처음부터 번 것처럼 보인다), 대결 화면의 레이팅 공개는 0 에서 올라와야 한다.
 */
export function useCountUp(value: number, ms = 420, start?: number) {
  const [shown, setShown] = useState(start ?? value)
  const from = useRef(start ?? value)

  useEffect(() => {
    const start = from.current
    if (start === value) return

    let reduce = false
    try {
      reduce = globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
    } catch {
      reduce = false
    }
    if (reduce) {
      from.current = value
      setShown(value)
      return
    }

    let raf = 0
    const t0 = performance.now()
    const tick = (now: number) => {
      const p = Math.min(1, (now - t0) / ms)
      // 끝에서 천천히 멈춘다. 선형으로 두면 뚝 끊긴 것처럼 보인다
      const eased = 1 - (1 - p) ** 3
      setShown(Math.round(start + (value - start) * eased))
      if (p < 1) raf = requestAnimationFrame(tick)
      else from.current = value
    }
    raf = requestAnimationFrame(tick)
    return () => cancelAnimationFrame(raf)
  }, [value, ms])

  return shown
}
