import { describe, expect, it } from 'vitest'
import { sampleEntrance } from './entranceTimeline'

describe('3D entrance sequence', () => {
  it('fully unrolls the carpet before the painter walks', () => {
    expect(sampleEntrance(0).carpet).toBe(0)
    expect(sampleEntrance(1.2).carpet).toBe(1)
    expect(sampleEntrance(1.2).walk).toBe(0)
    expect(sampleEntrance(5).walk).toBeGreaterThan(0)
  })
  it('finishes entering before zooming out and holds the actual logo before release', () => {
    expect(sampleEntrance(6.5).walk).toBe(1)
    expect(sampleEntrance(6.5).zoom).toBe(0)
    expect(sampleEntrance(6.5).logo).toBe(0)
    expect(sampleEntrance(8.2).logo).toBe(1)
    expect(sampleEntrance(8.9).release).toBe(0)
    expect(sampleEntrance(9.85).release).toBe(1)
  })
  it('clamps progress before and after the sequence', () => {
    expect(sampleEntrance(-1)).toEqual(sampleEntrance(0))
    expect(sampleEntrance(10)).toEqual(sampleEntrance(9.85))
  })
})
