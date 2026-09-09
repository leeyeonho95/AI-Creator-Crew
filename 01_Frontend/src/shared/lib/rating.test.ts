import { describe, expect, it } from 'vitest'
import { fromMilli, isMeasuring, tierOf } from './rating'

describe('tierOf', () => {
  it('경계값', () => {
    expect(tierOf(1600)).toBe('DIAMOND')
    expect(tierOf(1599)).toBe('PLATINUM')
    expect(tierOf(1400)).toBe('PLATINUM')
    expect(tierOf(1399)).toBe('GOLD')
    expect(tierOf(1200)).toBe('GOLD')
    expect(tierOf(1199)).toBe('SILVER')
    expect(tierOf(1000)).toBe('SILVER')
    expect(tierOf(999)).toBe('BRONZE')
  })

  it('극단값에서도 티어가 나온다', () => {
    expect(tierOf(0)).toBe('BRONZE')
    expect(tierOf(99999)).toBe('DIAMOND')
  })

  it('초기 레이팅 1000 은 SILVER 다', () => {
    // ⚠ 초기값을 1200 으로 올리면 신규 작품이 전부 GOLD 로 시작한다.
    //   블록체인 스펙 v5 §8-3 확정 시 이 테스트가 깨져야 한다.
    expect(tierOf(1000)).toBe('SILVER')
  })
})

describe('isMeasuring', () => {
  it('10경기 미만', () => {
    expect(isMeasuring(0)).toBe(true)
    expect(isMeasuring(9)).toBe(true)
    expect(isMeasuring(10)).toBe(false)
  })
})

describe('fromMilli', () => {
  it('1/1000 단위를 표시용 정수로', () => {
    expect(fromMilli(1842375)).toBe(1842)
    expect(fromMilli(1000000)).toBe(1000)
    expect(fromMilli(1842500)).toBe(1843)
  })
})
