import { describe, expect, it } from 'vitest'
import { PAGE_WINDOW, pageWindow } from './pageWindow'

/* 쪽 번호 창.
 *
 * 화면 없이 검사한다. 끝쪽에서 창이 밀리는 규칙은 눈으로 보면 놓치기 쉽다.
 */

describe('pageWindow', () => {
  it('쪽이 창보다 적으면 있는 만큼만 낸다', () => {
    expect(pageWindow(1, 1)).toEqual([1])
    expect(pageWindow(2, 3)).toEqual([1, 2, 3])
  })

  it('가운데서는 현재 쪽이 가운데 온다', () => {
    expect(pageWindow(5, 20)).toEqual([3, 4, 5, 6, 7])
  })

  it('첫쪽 근처에서도 창을 다 채운다 — 오른쪽이 비면 갈 곳이 없어 보인다', () => {
    expect(pageWindow(1, 20)).toEqual([1, 2, 3, 4, 5])
    expect(pageWindow(2, 20)).toEqual([1, 2, 3, 4, 5])
  })

  it('끝쪽 근처에서도 창을 다 채운다', () => {
    expect(pageWindow(20, 20)).toEqual([16, 17, 18, 19, 20])
    expect(pageWindow(19, 20)).toEqual([16, 17, 18, 19, 20])
  })

  it('언제나 현재 쪽을 포함하고 길이가 일정하다', () => {
    for (let last = 1; last <= 30; last++) {
      for (let cur = 1; cur <= last; cur++) {
        const w = pageWindow(cur, last)
        expect(w).toContain(cur)
        expect(w).toHaveLength(Math.min(PAGE_WINDOW, last))
        expect(w[0]).toBeGreaterThanOrEqual(1)
        expect(w[w.length - 1]).toBeLessThanOrEqual(last)
        // 연속이어야 한다
        for (let i = 1; i < w.length; i++) expect(w[i]).toBe(w[i - 1]! + 1)
      }
    }
  })
})
