import { describe, expect, it } from 'vitest'
import {
  clampedRatio,
  commonArea,
  fitToArea,
  isExtremeRatio,
  MAX_RATIO,
  MIN_RATIO,
} from './fitArea'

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
    // 정사각은 박스를 꽉 채우면 250,000. 1:2 세로는 그 절반이다.
    // 1:4 를 넣어도 결과가 같다 — 클램프가 1:2 로 가두기 때문이다
    const square = { width: 100, height: 100 }
    const tall = { width: 100, height: 200 }
    expect(commonArea(square, tall, BOX)).toBeCloseTo(250 * 500, 6)
    expect(commonArea(square, { width: 100, height: 400 }, BOX)).toBeCloseTo(250 * 500, 6)
  })

  it('둘이 같은 비율이면 박스를 꽉 채운다', () => {
    const a = { width: 100, height: 100 }
    const b = { width: 800, height: 800 }
    expect(commonArea(a, b, BOX)).toBeCloseTo(500 * 500, 6)
  })
})

describe('비율 클램프 — 극단 비율이 상대를 쪼그라뜨리지 않게', () => {
  const BOX = { width: 576, height: 800 }
  const SQUARE = { width: 1024, height: 1024 }
  const PANORAMA = { width: 3000, height: 500 } // 6:1

  it('범위 안 비율은 그대로 쓴다', () => {
    expect(clampedRatio({ width: 16, height: 9 })).toBeCloseTo(16 / 9, 6)
    expect(clampedRatio({ width: 9, height: 16 })).toBeCloseTo(9 / 16, 6)
    expect(clampedRatio({ width: 1, height: 1 })).toBe(1)
  })

  it('범위 밖은 0.5 ~ 2.0 으로 가둔다', () => {
    expect(clampedRatio(PANORAMA)).toBe(MAX_RATIO)
    expect(clampedRatio({ width: 500, height: 3000 })).toBe(MIN_RATIO)
  })

  it('스튜디오 생성 비율 5종은 전부 범위 안이다', () => {
    for (const [w, h] of [
      [1, 1],
      [4, 5],
      [3, 2],
      [16, 9],
      [9, 16],
    ]) {
      expect(isExtremeRatio({ width: w!, height: h! })).toBe(false)
    }
  })

  it('파노라마와 붙어도 정사각이 크게 줄지 않는다', () => {
    const withPanorama = fitToArea(SQUARE, commonArea(SQUARE, PANORAMA, BOX))
    const alone = fitToArea(SQUARE, commonArea(SQUARE, SQUARE, BOX))

    // 클램프가 없으면 235px 까지 떨어진다. 407px 언저리는 나와야 한다
    expect(withPanorama.width).toBeGreaterThan(alone.width * 0.65)
    expect(withPanorama.width).toBeGreaterThan(380)
  })

  it('불이익은 극단 비율 쪽이 진다 — 표시 상자가 2:1 로 잘린다', () => {
    const area = commonArea(SQUARE, PANORAMA, BOX)
    const box = fitToArea(PANORAMA, area)
    // 원본은 6:1 인데 상자는 2:1 이다. 안에서 contain 되어 여백이 생긴다
    expect(box.width / box.height).toBeCloseTo(MAX_RATIO, 6)
  })

  it('클램프해도 두 상자의 면적은 여전히 같다', () => {
    const area = commonArea(SQUARE, PANORAMA, BOX)
    const a = fitToArea(SQUARE, area)
    const b = fitToArea(PANORAMA, area)
    expect(a.width * a.height).toBeCloseTo(b.width * b.height, 6)
  })

  it('둘 다 박스를 안 넘는다', () => {
    for (const pair of [
      [SQUARE, PANORAMA],
      [
        { width: 500, height: 3000 },
        { width: 1600, height: 900 },
      ],
    ] as const) {
      const area = commonArea(pair[0], pair[1], BOX)
      for (const s of pair) {
        const f = fitToArea(s, area)
        expect(f.width).toBeLessThanOrEqual(BOX.width + 1e-6)
        expect(f.height).toBeLessThanOrEqual(BOX.height + 1e-6)
      }
    }
  })
})
