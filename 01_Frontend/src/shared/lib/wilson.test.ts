import { describe, expect, it } from 'vitest'
import { clearlyAbove, clearlyBelow, wilson } from './wilson'

/* 신뢰구간 판정.
 *
 * 여기서 지키려는 것은 하나다 — **표본이 적으면 아무 말도 하지 않는다.**
 * 이 규칙이 무너지면 리포트가 없는 패턴을 있다고 말하기 시작한다.
 */

describe('wilson', () => {
  it('시행이 없으면 아무것도 모른다', () => {
    expect(wilson(0, 0)).toEqual({ lower: 0, upper: 1 })
  })

  it('구간이 0과 1 안에 있고 하한이 상한보다 작다', () => {
    for (const n of [1, 3, 10, 50, 500]) {
      for (let k = 0; k <= n; k++) {
        const { lower, upper } = wilson(k, n)
        expect(lower).toBeGreaterThanOrEqual(0)
        expect(upper).toBeLessThanOrEqual(1)
        expect(lower).toBeLessThan(upper)
      }
    }
  })

  it('전승·전패에서도 구간이 0으로 죽지 않는다 — Wald 를 안 쓰는 이유', () => {
    expect(wilson(0, 10).upper).toBeGreaterThan(0.2)
    expect(wilson(10, 10).lower).toBeLessThan(0.85)
  })

  it('표본이 늘면 구간이 좁아진다', () => {
    const small = wilson(5, 10)
    const big = wilson(500, 1000)
    expect(big.upper - big.lower).toBeLessThan(small.upper - small.lower)
  })
})

describe('약점·강점 판정', () => {
  it('14승 16패는 약점이 아니다 — 동전 던지기와 구분이 안 된다', () => {
    // 실제 화면에 「평균보다 1.4배 자주 집니다」로 떠 있던 값이다
    expect(clearlyAbove(16, 30, 0.39)).toBe(false)
  })

  it('3패 21승은 강점이 맞다', () => {
    expect(clearlyBelow(3, 24, 0.39)).toBe(true)
  })

  it('두 번 붙어 두 번 져도 약점이 아니다', () => {
    expect(clearlyAbove(2, 2, 0.4)).toBe(false)
  })

  it('같은 비율이라도 표본이 커지면 판정이 선다', () => {
    expect(clearlyAbove(7, 10, 0.4)).toBe(false)
    expect(clearlyAbove(70, 100, 0.4)).toBe(true)
  })

  it('약점과 강점이 동시에 성립할 수 없다', () => {
    for (const n of [8, 20, 100]) {
      for (let k = 0; k <= n; k++) {
        expect(clearlyAbove(k, n, 0.4) && clearlyBelow(k, n, 0.4)).toBe(false)
      }
    }
  })
})
