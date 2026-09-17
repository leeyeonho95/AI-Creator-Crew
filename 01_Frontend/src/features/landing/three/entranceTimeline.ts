export const ENTRANCE_REVEAL_MS = 9000
export const ENTRANCE_DONE_MS = 9850
export const ENTRANCE_START_Z = 4.35
export const ENTRANCE_END_Z = -4.85
export const ENTRANCE_WALK_START = 1.5
export const ENTRANCE_WALK_SECONDS = 5
export const ENTRANCE_STRIDE_SECONDS = 0.24

function progress(time: number, start: number, end: number) {
  return Math.max(0, Math.min(1, (time - start) / (end - start)))
}

export function sampleEntrance(time: number) {
  return {
    carpet: progress(time, 0.2, 1.2),
    walk: progress(time, ENTRANCE_WALK_START, 6.5),
    zoom: progress(time, 6.5, 8.2),
    logo: progress(time, 6.5, 8.2),
    release: progress(time, 9, 9.85),
  }
}
