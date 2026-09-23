/* 레이팅 표시 규칙. 기능명세서 §6.5 · §7.3
 *
 * ⛔ **경계값은 확정이고, 여기서 고치면 안 된다.**
 *
 * 값의 정본은 `03_Chain/contracts/elo/lib/elo-params.json` 의 `tierBounds`
 * 이고(밀리 단위: 1000000·1200000·1400000·1600000), **그 파일의 해시가
 * `eloParamsHash` 로 시즌 5건에 이미 봉인돼 있다.** 아래 `TIER_FLOOR` 는
 * 그 값을 화면용으로 옮겨 적은 사본이라 지금 서로 일치한다.
 *
 * 여기 숫자를 바꾸면 봉인된 시즌의 검증이 전부 깨진다. 1200 으로 올리는
 * 안은 닫혔다(블록체인 스펙 v5 §8-3).
 *
 * ⚠ 전에 이 자리에 「확정되면 TIER_FLOOR 만 고치면 된다」고 적어뒀었다.
 *   **주석이 하면 안 되는 일을 권하고 있었다** (이연호님 지적, 2026-09-21).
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
/* **측정 기준과 같은 수다(2026-09-23).** 20 으로 두었더니 점수는 보이는데 순위만
   「-」인 구간이 열 판 생겼다 — 화면이 그 이유를 말해주지도 않았다.
   BE `RatingDisclosure.RANK_ELIGIBLE_FROM` 과 같이 움직여야 한다 */
export const RANKING_THRESHOLD = MEASURING_THRESHOLD

export function isMeasuring(matchCount: number): boolean {
  return matchCount < MEASURING_THRESHOLD
}

/* 블록체인 스펙 v5 §4-2 는 레이팅을 1/1000 단위 정수로 보관한다.
 * 화면에는 정수로 보여준다. 표시 시점에만 나눈다 — 중간 반올림을 하면
 * 검증 화면의 재계산과 어긋난다. */
export function fromMilli(ratingMilli: number): number {
  return Math.round(ratingMilli / 1000)
}
