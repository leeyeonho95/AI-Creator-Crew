import { describe, expect, it } from 'vitest'
import { commonArea, fitToArea } from './fitArea'

const AREA = 400 * 400

describe('fitToArea', () => {
  it('면적이 정확히 맞는다', () => {
    for (const s of [
      { width: 4096, height: 4096 },
      { width: 800, height: 600 },
      { width: 1024, height: 1536 },
    ]) {
      const r = fitToArea(s, AREA)
      expect(r.width * r.height).toBeCloseTo(AREA, 6)
    }
  })

  it('원본 비율이 유지된다', () => {
    const s = { width: 1024, height: 1536 }
    const r = fitToArea(s, AREA)
    expect(r.width / r.height).toBeCloseTo(s.width / s.height, 10)
  })

  it('비율이 달라도 면적은 같다 — 이게 이 함수의 존재 이유다', () => {
    const wide = fitToArea({ width: 4096, height: 4096 }, AREA)
    const tall = fitToArea({ width: 800, height: 1600 }, AREA)
    expect(wide.width * wide.height).toBeCloseTo(tall.width * tall.height, 6)
  })

  it('정사각은 변이 sqrt(면적)', () => {
    const r = fitToArea({ width: 512, height: 512 }, AREA)
    expect(r.width).toBeCloseTo(400, 6)
    expect(r.height).toBeCloseTo(400, 6)
  })
})

describe('commonArea', () => {
  const BOX = { width: 500, height: 500 }

  it('둘 다 박스를 넘지 않는다', () => {
    const a = { width: 4096, height: 4096 }
    const b = { width: 800, height: 1600 }
    const area = commonArea(a, b, BOX)

    for (const s of [a, b]) {
      const r = fitToArea(s, area)
      expect(r.width).toBeLessThanOrEqual(BOX.width + 1e-6)
      expect(r.height).toBeLessThanOrEqual(BOX.height + 1e-6)
    }
  })

  it('더 극단적인 비율 쪽이 공통 면적을 결정한다', () => {
    // 정사각은 박스를 꽉 채우면 250,000. 1:4 세로는 훨씬 작다.
    const square = { width: 100, height: 100 }
    const tall = { width: 100, height: 400 }
    expect(commonArea(square, tall, BOX)).toBeCloseTo(125 * 500, 6)
  })

  it('둘이 같은 비율이면 박스를 꽉 채운다', () => {
    const a = { width: 100, height: 100 }
    const b = { width: 800, height: 800 }
    expect(commonArea(a, b, BOX)).toBeCloseTo(500 * 500, 6)
  })
})
