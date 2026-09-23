import { useCallback, useEffect, useRef, useState } from 'react'
import type { RecomputeMessage } from './recompute.worker'

/* 재계산을 워커에 맡기고 진행률만 받는다.
 *
 * **워커는 쓸 때 만들고 끝나면 버린다.** 한 번 쓰고 마는 무거운 계산이라
 * 살려두면 메모리만 잡는다. 화면을 벗어나면 즉시 종료한다 — 안 그러면
 * 뒤로 간 뒤에도 CPU 를 물고 돈다.
 */

export interface Recomputed {
  matchRoot: string
  /** 최종 순위 해시. 체인의 `rankingHash` 와 대조한다 */
  rankingHash: string
  matchCount: number
  ranking: Array<{ workId: string; rating: number; matches: number }>
  ms: number
}

export interface RecomputeState {
  running: boolean
  step: 'merkle' | 'elo' | null
  done: number
  total: number
  result: Recomputed | null
  error: string | null
  run: (csv: string) => void
  reset: () => void
}

export function useRecompute(): RecomputeState {
  const worker = useRef<Worker | null>(null)
  const [running, setRunning] = useState(false)
  const [step, setStep] = useState<'merkle' | 'elo' | null>(null)
  const [done, setDone] = useState(0)
  const [total, setTotal] = useState(0)
  const [result, setResult] = useState<Recomputed | null>(null)
  const [error, setError] = useState<string | null>(null)

  const stop = useCallback(() => {
    worker.current?.terminate()
    worker.current = null
  }, [])

  // 화면을 벗어나면 돌던 계산을 끊는다
  useEffect(() => stop, [stop])

  const reset = useCallback(() => {
    stop()
    setRunning(false)
    setStep(null)
    setDone(0)
    setTotal(0)
    setResult(null)
    setError(null)
  }, [stop])

  const run = useCallback(
    (csv: string) => {
      stop()
      setRunning(true)
      setStep('merkle')
      setDone(0)
      setTotal(0)
      setResult(null)
      setError(null)

      /* Vite 가 이 형태를 보고 워커를 따로 번들한다. 경로를 변수로 만들면
         정적 분석이 안 돼서 빌드에서 빠진다 */
      const w = new Worker(new URL('./recompute.worker.ts', import.meta.url), {
        type: 'module',
      })
      worker.current = w

      w.onmessage = (e: MessageEvent<RecomputeMessage>) => {
        const m = e.data
        if (m.type === 'progress') {
          setStep(m.step)
          setDone(m.done)
          setTotal(m.total)
          return
        }
        if (m.type === 'result') {
          setResult({
            matchRoot: m.matchRoot,
            rankingHash: m.rankingHash,
            matchCount: m.matchCount,
            ranking: m.ranking,
            ms: m.ms,
          })
        } else {
          setError(m.message)
        }
        setRunning(false)
        stop()
      }

      w.onerror = () => {
        setError('재계산에 실패했습니다')
        setRunning(false)
        stop()
      }

      w.postMessage({ csv })
    },
    [stop],
  )

  return { running, step, done, total, result, error, run, reset }
}
