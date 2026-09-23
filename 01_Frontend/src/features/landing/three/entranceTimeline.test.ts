import { describe, expect, it } from 'vitest'
import { sampleEntrance } from './entranceTimeline'

describe('logo-to-landing entrance sequence', () => {
  it('holds the complete logo before crossfading directly to the landing door', () => {
    expect(sampleEntrance(2.7).doorReveal).toBe(0)
    expect(sampleEntrance(3.05).doorReveal).toBeCloseTo(0.5)
    expect(sampleEntrance(3.35).doorReveal).toBe(1)
    expect(sampleEntrance(3.35).mascot).toBe(0)
  })
  it('fully unrolls the carpet and turns the mascot before walking', () => {
    expect(sampleEntrance(0).carpet).toBe(0)
    expect(sampleEntrance(3.85).carpet).toBe(1)
    expect(sampleEntrance(4.55).turn).toBe(0)
    expect(sampleEntrance(5.1).turn).toBe(1)
    expect(sampleEntrance(5.1).walk).toBe(0)
  })
  it('brightens the connected door after the walk and then opens the landing', () => {
    expect(sampleEntrance(6.5).light).toBe(0)
    expect(sampleEntrance(7.25).walk).toBeCloseTo(1)
    expect(sampleEntrance(7.45).release).toBe(0)
    expect(sampleEntrance(8.35).release).toBe(1)
  })
  it('clamps progress before and after the sequence', () => {
    expect(sampleEntrance(-1)).toEqual(sampleEntrance(0))
    expect(sampleEntrance(10)).toEqual(sampleEntrance(8.35))
  })
})
