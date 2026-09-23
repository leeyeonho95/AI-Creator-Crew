export const LOGO_WIDTH = 1324
export const LOGO_HEIGHT = 623

export function smooth(value: number) {
  const t = Math.max(0, Math.min(1, value))
  return t * t * (3 - 2 * t)
}
export function logoFraming(width: number, height: number, zoom: number) {
  const close = Math.min(2.4, (height * 0.94) / LOGO_HEIGHT, (width * 0.9) / 470)
  const fit = Math.min((width * 0.9) / LOGO_WIDTH, (height * 0.72) / LOGO_HEIGHT)
  const t = smooth(zoom)
  return {
    x: (width / 2 - 240 * close) * (1 - t) + ((width - LOGO_WIDTH * fit) / 2) * t,
    y: (height / 2 - 315 * close) * (1 - t) + ((height - LOGO_HEIGHT * fit) / 2) * t,
    scale: close * (1 - t) + fit * t,
    wordmarkEdge: 500 + 824 * t,
    footerEdge: 400 + 924 * t,
    footerTop: 480 + 143 * t,
  }
}
export function logoWalker(walk: number) {
  const t = Math.max(0, Math.min(1, walk))
  return {
    x: 85 + 279 * t,
    y: 598 - 208 * t,
    scale: 0.66 - 0.14 * t,
    opacity: 1 - smooth((t - 0.9) / 0.1),
  }
}
