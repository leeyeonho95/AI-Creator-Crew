import { describe, expect, it } from 'vitest'
import { applyMatch, expectedScore, kFactor, INITIAL_RATING } from './elo'

describe('expectedScore', () => {
  it('레이팅이 같으면 0.5', () => {
    expect(expectedScore(1000, 1000)).toBe(0.5)
  })

  it('400 높으면 약 0.909', () => {
    expect(expectedScore(1400, 1000)).toBeCloseTo(10 / 11, 10)
  })

  it('두 기대값의 합은 항상 1', () => {
    for (const [a, b] of [
      [1000, 1000],
      [1200, 900],
      [800, 1600],
    ]) {
      expect(expectedScore(a!, b!) + expectedScore(b!, a!)).toBeCloseTo(1, 12)
    }
  })
})

describe('kFactor', () => {
  it('20경기 미만은 32', () => {
    expect(kFactor(0)).toBe(32)
    expect(kFactor(19)).toBe(32)
  })

  it('20경기부터 16 — 랭킹 노출 임계값과 경계를 맞췄다', () => {
    expect(kFactor(20)).toBe(16)
    expect(kFactor(200)).toBe(16)
  })
})

describe('applyMatch', () => {
  it('동률에서 이기면 K의 절반만큼 오른다', () => {
    const r = applyMatch({
      ratingA: INITIAL_RATING,
      ratingB: INITIAL_RATING,
      matchCountA: 0,
      matchCountB: 0,
      aWon: true,
    })
    expect(r.ratingA).toBeCloseTo(1016, 10)
    expect(r.ratingB).toBeCloseTo(984, 10)
  })

  it('강자가 약자를 이기면 거의 안 움직인다', () => {
    const r = applyMatch({
      ratingA: 1600,
      ratingB: 1000,
      matchCountA: 100,
      matchCountB: 100,
      aWon: true,
    })
    expect(r.ratingA - 1600).toBeLessThan(1)
  })

  it('약자가 강자를 이기면 크게 움직인다', () => {
    const r = applyMatch({
      ratingA: 1000,
      ratingB: 1600,
      matchCountA: 100,
      matchCountB: 100,
      aWon: true,
    })
    expect(r.ratingA - 1000).toBeGreaterThan(15)
  })

  it('경기 수가 다르면 K가 달라 변동폭이 비대칭이다', () => {
    const r = applyMatch({
      ratingA: 1000,
      ratingB: 1000,
      matchCountA: 0, // K=32
      matchCountB: 30, // K=16
      aWon: true,
    })
    expect(r.ratingA - 1000).toBeCloseTo(16, 10)
    expect(1000 - r.ratingB).toBeCloseTo(8, 10)
  })
})
