export const ENTRANCE_REVEAL_MS = 7450
export const ENTRANCE_DONE_MS = 8350
export const ENTRANCE_WALK_START = 5.1
export const ENTRANCE_WALK_SECONDS = 2.15

function progress(time: number, start: number, end: number) {
  return Math.max(0, Math.min(1, (time - start) / (end - start)))
}

export function sampleEntrance(time: number) {
  return {
    doorReveal: progress(time, 2.75, 3.35),
    carpet: progress(time, 3.2, 3.85),
    mascot: progress(time, 3.7, 4.1),
    turn: progress(time, 4.55, ENTRANCE_WALK_START),
    walk: progress(time, ENTRANCE_WALK_START, ENTRANCE_WALK_START + ENTRANCE_WALK_SECONDS),
    light: progress(time, 6.5, 7.45),
    release: progress(time, 7.45, 8.35),
  }
}
