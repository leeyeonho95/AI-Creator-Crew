/* 멘토 자격. 기능명세서 §8.7 SC-19
 *
 * ── 2026-09-16 규칙이 바뀌었다 ────────────────────────────
 *
 *   전   스타일별 작품 3장 + 그중 2장이 기준 레이팅(1200) 이상 + 각 20경기
 *   후   매달 스타일 랭킹 **상위 10%** 면 그 달 배지.
 *        최근 1년에 배지 **3개 이상**이면 자격
 *
 * **절대 점수로 끊지 않는 이유** — 1200 으로 박아두면 초기에는 아무도 못 넘고
 * 모수가 커지면 전부 넘는다. §6.5 티어 미결이 안고 있는 것과 같은 문제다.
 * 백분율은 사람이 늘어도 같은 비율을 유지한다.
 *
 * **한 달치로 안 끊는 이유** — 한 달 반짝한 사람이 1년 내내 멘토가 된다.
 * 1년에 세 번을 요구하면 꾸준한 사람만 남는다.
 *
 * 🟡 배지를 **무엇의** 상위 10% 로 주는지는 확정이 아니다. 여기서는
 *    창작자 랭킹 점수(§6.4 상위 3작 평균 레이팅)로 본다 — 「레이팅 기준」이라
 *    들었고, 월별 랭킹의 표 수는 실력이 아니라 참가량이 섞이기 때문이다.
 *    docs/design/FE-협의사항.md
 */

/** 그 달 배지를 받는 상위 비율 */
export const MENTOR_TOP_PERCENTILE = 0.1
/** 자격에 필요한 배지 수 */
export const MENTOR_BADGES_REQUIRED = 3
/** 배지를 세는 기간 */
export const MENTOR_BADGE_WINDOW_MONTHS = 12

/** 배지를 받는 마지막 등수.
 *
 *  **올림이다.** 24명이면 2.4등까지가 아니라 3등까지가 상위 10% 다 —
 *  경계에 걸친 사람을 떨어뜨리면 「상위 10%」라는 말과 어긋난다.
 *  사람이 아주 적어도 한 명은 나온다. 아무도 못 받으면 그 스타일에서는
 *  멘토가 영영 안 생긴다 */
export function badgeCutoff(total: number): number {
  if (total <= 0) return 0
  return Math.max(1, Math.ceil(total * MENTOR_TOP_PERCENTILE))
}

export function earnsBadge(rank: number, total: number): boolean {
  return total > 0 && rank >= 1 && rank <= badgeCutoff(total)
}

/** `YYYY-MM` 을 달 수로. 창 안인지 보려면 뺄셈이 돼야 한다 */
export function monthIndex(month: string): number {
  const [y, m] = month.split('-').map(Number)
  if (!Number.isFinite(y) || !Number.isFinite(m)) return NaN
  return y! * 12 + (m! - 1)
}

/** `now` 에서 `back` 달 전의 `YYYY-MM` */
export function monthBefore(now: string, back: number): string {
  const at = monthIndex(now) - back
  const y = Math.floor(at / 12)
  const m = at - y * 12 + 1
  return `${y}-${String(m).padStart(2, '0')}`
}

/** 최근 1년 안의 배지만 남긴다. 앞으로 받을 달은 안 센다 */
export function badgesInWindow<T extends { month: string }>(badges: T[], now: string): T[] {
  const end = monthIndex(now)
  return badges.filter((b) => {
    const at = monthIndex(b.month)
    return Number.isFinite(at) && at <= end && end - at < MENTOR_BADGE_WINDOW_MONTHS
  })
}

export function qualifiesAsMentor(badgeCount: number): boolean {
  return badgeCount >= MENTOR_BADGES_REQUIRED
}
