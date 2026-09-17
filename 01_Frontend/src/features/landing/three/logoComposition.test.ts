import { describe, expect, it } from 'vitest'
import { logoFraming, logoWalker } from './logoComposition'

describe('single full-logo entrance composition', () => {
  it('opens closer to the doorway and hides the wordmark until the reveal', () => {
    expect(logoFraming(1200, 850, 0).scale).toBeGreaterThan(1.25)
    expect(logoFraming(390, 844, 0).scale).toBeGreaterThan(0.7)
    expect(logoFraming(390, 844, 0)).toMatchObject({
      wordmarkEdge: 500,
      footerEdge: 400,
      footerTop: 480,
    })
    expect(logoFraming(390, 844, 1)).toMatchObject({
      wordmarkEdge: 1324,
      footerEdge: 1324,
      footerTop: 623,
    })
  })
  it.each([
    [390, 844],
    [1200, 850],
  ])('fits the complete logo after zooming out at %sx%s', (width, height) => {
    const frame = logoFraming(width, height, 1)
    expect(frame.x).toBeGreaterThan(0)
    expect(frame.y).toBeGreaterThan(0)
    expect(frame.x + 1324 * frame.scale).toBeLessThan(width)
    expect(frame.y + 623 * frame.scale).toBeLessThan(height)
  })
  it('keeps the starting character and the door visible in the close-up', () => {
    const frame = logoFraming(390, 844, 0)
    expect(frame.x + 85 * frame.scale).toBeGreaterThan(35)
    expect(frame.y + 598 * frame.scale).toBeLessThan(780)
    expect(frame.x + 500 * frame.scale).toBeLessThan(390)
  })
  it('moves into the original doorway before the character disappears', () => {
    expect(logoWalker(0).x).toBe(85)
    expect(logoWalker(0).opacity).toBe(1)
    expect(logoWalker(0.8).opacity).toBe(1)
    expect(logoWalker(1).x).toBe(364)
    expect(logoWalker(1).y).toBe(390)
    expect(logoWalker(1).opacity).toBe(0)
  })
})
