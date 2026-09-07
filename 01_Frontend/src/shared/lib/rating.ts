/* 레이팅 표시 규칙. 기능명세서 §6.5 · §7.3
 *
 * 경계값은 아직 확정이 아니다. 블록체인 스펙 v5 §8-3 이 열려 있고,
 * 초기 레이팅을 1200 으로 올리면 신규 작품이 전부 GOLD 로 시작한다.
 * 확정되면 TIER_FLOOR 만 고치면 된다.
 */

export const TIERS = ['BRONZE', 'SILVER', 'GOLD', 'PLATINUM', 'DIAMOND'] as const
export type Tier = (typeof TIERS)[number]

/** 각 티어의 하한. 내림차순으로 본다. */
const TIER_FLOOR: ReadonlyArray<readonly [Tier, number]> = [
  ['DIAMOND', 1600],
  ['PLATINUM', 1400],
  ['GOLD', 1200],
  ['SILVER', 1000],
  ['BRONZE', -Infinity],
]

export function tierOf(rating: number): Tier {
  for (const [tier, floor] of TIER_FLOOR) {
    if (rating >= floor) return tier
  }
  return 'BRONZE'
}

/** 이 아래로는 레이팅 대신 「측정 중」을 보여준다.
 *  첫인상이 「3전 3패」면 그날로 떠난다. 명세 §7.4 */
export const MEASURING_THRESHOLD = 10

/** 랭킹에 이름이 오르는 최소 경기 수. */
export const RANKING_THRESHOLD = 20

export function isMeasuring(matchCount: number): boolean {
  return matchCount < MEASURING_THRESHOLD
}

/* 블록체인 스펙 v5 §4-2 는 레이팅을 1/1000 단위 정수로 보관한다.
 * 화면에는 정수로 보여준다. 표시 시점에만 나눈다 — 중간 반올림을 하면
 * 검증 화면의 재계산과 어긋난다. */
export function fromMilli(ratingMilli: number): number {
  return Math.round(ratingMilli / 1000)
}
