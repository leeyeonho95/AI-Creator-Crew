/* Elo 레이팅. 기능명세서 §6.1
 *
 * 이 파일은 검증 화면(SC-28)에서 순위를 처음부터 다시 계산하는 데 쓴다.
 * 따라서 BE 구현과 결과가 **정확히** 같아야 한다. 부동소수점 처리까지.
 * 다르면 검증이 항상 「불일치」로 나오는데 어디가 틀렸는지 알 방법이 없다.
 */

export const INITIAL_RATING = 1000

/** 경기 수가 적을 때는 크게 움직인다. 초반 수렴을 빠르게 하려는 것.
 *
 *  경계를 20 에 둔 이유는 랭킹 노출 임계값과 맞추기 위해서다.
 *  순위표에 오르는 시점에는 레이팅이 안정돼 있어야 한다.
 *  블록체인 스펙 v8 §4-1 확정값. */
export const K_NEW = 32
export const K_SETTLED = 16
export const K_THRESHOLD = 20

export function kFactor(matchCount: number): number {
  return matchCount < K_THRESHOLD ? K_NEW : K_SETTLED
}

/** A 가 이길 기대 확률. */
export function expectedScore(ratingA: number, ratingB: number): number {
  return 1 / (1 + 10 ** ((ratingB - ratingA) / 400))
}

export interface EloInput {
  ratingA: number
  ratingB: number
  matchCountA: number
  matchCountB: number
  /** true 면 A 승 */
  aWon: boolean
}

export interface EloResult {
  ratingA: number
  ratingB: number
}

/** 한 경기의 결과를 반영한다. 무승부는 없다. */
export function applyMatch(input: EloInput): EloResult {
  const { ratingA, ratingB, matchCountA, matchCountB, aWon } = input

  const expectedA = expectedScore(ratingA, ratingB)
  const expectedB = 1 - expectedA

  const scoreA = aWon ? 1 : 0
  const scoreB = aWon ? 0 : 1

  return {
    ratingA: ratingA + kFactor(matchCountA) * (scoreA - expectedA),
    ratingB: ratingB + kFactor(matchCountB) * (scoreB - expectedB),
  }
}

/* ⚠ 미결
 *
 * 표시용 반올림 시점을 BE 와 맞춰야 한다.
 *   (a) 매 경기 정수로 반올림해서 저장   → 반올림 오차가 누적된다
 *   (b) 실수로 누적하고 표시할 때만 반올림 → 재계산이 정확하다
 *
 * 재계산을 하려면 (b) 여야 한다. BE 가 (a) 면 검증이 영원히 안 맞는다.
 * BE-협의사항에 항목을 추가할 것.
 */
