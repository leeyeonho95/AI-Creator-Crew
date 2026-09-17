import { describe, expect, it } from 'vitest'
import { sampleGait } from './gait'
import { logoWalker } from './logoComposition'

describe('painter articulated gait', () => {
  it('reaches the foot targets at every scale on the lower-angle logo path', () => {
    const distance = Math.hypot(2.79, 2.08 / Math.sin((28 * Math.PI) / 180))
    for (let walk = 0; walk <= 1; walk += 0.1) {
      const scale = logoWalker(walk).scale * 0.52
      const step = ((distance / 5) * 0.6 * 0.36) / (2 * scale)
      for (let phase = 0; phase < 1; phase += 0.025) {
        const pose = sampleGait(phase, true, step, 0.8)
        for (const leg of [pose.left, pose.right]) {
          const y = pose.hipY - 0.45 * Math.cos(leg.hip) - 0.45 * Math.cos(leg.hip + leg.knee)
          const z = -0.45 * Math.sin(leg.hip) - 0.45 * Math.sin(leg.hip + leg.knee)
          expect(y).toBeCloseTo(leg.footY, 6)
          expect(z).toBeCloseTo(leg.footZ, 6)
        }
      }
    }
  })
  it('keeps the entrance supporting foot planted as the character advances', () => {
    const speed = 9.2 / 5
    const period = 0.24
    const scale = 0.68 * 0.52
    const step = (speed * 0.6 * period) / (2 * scale)
    const worldZ = (seconds: number) => {
      const pose = sampleGait(seconds / period, true, step, 0.84)
      const localZ =
        -0.45 * Math.sin(pose.left.hip) - 0.45 * Math.sin(pose.left.hip + pose.left.knee)
      return -speed * seconds - localZ * scale
    }
    expect(worldZ(0.02)).toBeCloseTo(worldZ(0.12), 6)
  })
  it('reaches every entrance foot target throughout the full waddle cycle', () => {
    const step = ((9.2 / 5) * 0.6 * 0.24) / (2 * 0.68 * 0.52)
    for (let t = 0; t < 1; t += 0.01) {
      const pose = sampleGait(t, true, step, 0.84)
      for (const leg of [pose.left, pose.right]) {
        const y = pose.hipY - 0.45 * Math.cos(leg.hip) - 0.45 * Math.cos(leg.hip + leg.knee)
        const z = -0.45 * Math.sin(leg.hip) - 0.45 * Math.sin(leg.hip + leg.knee)
        expect(y).toBeCloseTo(leg.footY, 6)
        expect(z).toBeCloseTo(leg.footZ, 6)
      }
    }
  })
  it('alternates the supporting and swinging feet', () => {
    const pose = sampleGait(0.7, true)
    expect(pose.left.footY).toBeGreaterThan(0.08)
    expect(pose.right.footY).toBeCloseTo(0.08)
  })
  it('solves both leg chains to their foot targets without penetrating the floor', () => {
    for (let t = 0; t < 1; t += 0.025) {
      const pose = sampleGait(t, true)
      for (const leg of [pose.left, pose.right]) {
        const y = pose.hipY - 0.45 * Math.cos(leg.hip) - 0.45 * Math.cos(leg.hip + leg.knee)
        const z = -0.45 * Math.sin(leg.hip) - 0.45 * Math.sin(leg.hip + leg.knee)
        expect(y).toBeCloseTo(leg.footY, 6)
        expect(z).toBeCloseTo(leg.footZ, 6)
        expect(y).toBeGreaterThanOrEqual(0.079)
        expect(leg.hip + leg.knee + leg.ankle).toBeCloseTo(0)
      }
    }
  })
  it('returns a stable balanced pose while standing', () => {
    expect(sampleGait(0.2, false)).toEqual(sampleGait(0.8, false))
    expect(sampleGait(0, false).left.footZ).toBe(0)
  })
  it('loops continuously over a full stride', () => {
    const a = sampleGait(0, true)
    const b = sampleGait(1, true)
    expect(a).toEqual(b)
  })
})
