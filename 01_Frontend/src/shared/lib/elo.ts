/* Elo 레이팅 — 정수 전용 구현. 블록체인 스펙 v8 §4-2
 *
 * **이 구현이 정본이다.** v8 §4-2가 「/verify 의 JS 검증 스크립트를 정본으로 하고
 * 백엔드가 그 결과를 따른다」고 정했다. Spring 구현이 여기에 맞춘다.
 *
 * 그래서 **부동소수점을 한 번도 거치지 않는다.**
 * `pow`/`exp` 는 라이브러리마다 마지막 비트가 갈리고, 48,204경기를 누적하면
 * 그 차이가 정수 레이팅 단위로 올라온다. 그러면 검증 화면의 「10/10 일치」가 깨진다.
 *
 * `BigInt` 를 쓰는 이유 — `/` 가 0 방향 절단이라 Java 의 `/` 와 결과가 같다.
 * `Number` 도 이 값 범위에서는 정확하지만, 범위가 바뀌면 조용히 깨진다.
 */

/** 레이팅은 1/1000 단위 정수다. 1842.375 → 1842375n */
export type Milli = bigint

export const INITIAL_RATING_MILLI: Milli = 1_000_000n

/** K 계수도 1/1000 단위. K=32 → 32000n */
export const K_NEW_MILLI: Milli = 32_000n
export const K_SETTLED_MILLI: Milli = 16_000n

/** 경계를 20 에 둔 이유는 랭킹 노출 임계값과 맞추기 위해서다.
 *  순위표에 오르는 시점에는 레이팅이 안정돼 있어야 한다. */
export const K_THRESHOLD = 20

export function kFactorMilli(matchCount: number): Milli {
  return matchCount < K_THRESHOLD ? K_NEW_MILLI : K_SETTLED_MILLI
}

/* ── 기대승률 룩업 테이블 ────────────────────────────────────
 *
 * 런타임에 pow() 로 만들지 않는다. 1601개 상수 배열을 저장소에 커밋하고
 * 그 해시를 eloParamsHash 에 넣는다.
 *
 * ⚠ 아래 generateTable() 은 **잠정본**이다.
 *   정본 테이블은 BE 가 Day 3 에 골든 픽스처와 함께 준다.
 *   받으면 이 함수를 지우고 상수 배열로 교체한다.
 */

export const TABLE_SIZE = 1601
export const TABLE_OFFSET = 800
export const PPM = 1_000_000

/** 점수차 d(정수) 에 대한 기대승률을 백만분율로. `E = 1/(1+10^(d/400))` */
export function generateTable(): Int32Array {
  const t = new Int32Array(TABLE_SIZE)
  for (let i = 0; i < TABLE_SIZE; i++) {
    const d = i - TABLE_OFFSET
    t[i] = Math.round(PPM / (1 + 10 ** (d / 400)))
  }
  return t
}

let table: Int32Array | null = null

/** 테이블을 갈아끼운다. BE 정본이 오면 여기로 넣는다. */
export function setTable(t: Int32Array) {
  if (t.length !== TABLE_SIZE) throw new Error(`테이블 길이가 ${TABLE_SIZE} 이 아니다: ${t.length}`)
  table = t
}

export function getTable(): Int32Array {
  if (!table) table = generateTable()
  return table
}

/* ── 계산 ─────────────────────────────────────────────────── */

/** 정수 점수차. BigInt 나눗셈은 이미 0 방향 절단이라 부호 처리가 필요 없다.
 *  `Math.trunc` 는 BigInt 를 거부하므로 쓰지 않는다. */
export function toPoints(diffMilli: Milli): bigint {
  return diffMilli / 1000n
}

/** ±800 밖은 포화시킨다. 그 밖은 승률이 사실상 고정이라 정보량이 없다. */
export function clampPoints(d: bigint): number {
  if (d < -800n) return -800
  if (d > 800n) return 800
  return Number(d)
}

/** 승자 기준 기대승률(백만분율). */
export function expectedPpm(winnerMilli: Milli, loserMilli: Milli): number {
  const d = clampPoints(toPoints(loserMilli - winnerMilli))
  return getTable()[d + TABLE_OFFSET]!
}

export interface MatchInput {
  winnerMilli: Milli
  loserMilli: Milli
  winnerMatchCount: number
}

export interface MatchOutput {
  winnerMilli: Milli
  loserMilli: Milli
  deltaMilli: Milli
}

/** 한 경기를 반영한다.
 *
 *  **승자 기준으로 delta 를 한 번만 계산해 부호만 바꿔 적용한다.**
 *  양쪽을 각각 계산하면 절단이 두 번 일어나 총합이 보존되지 않고,
 *  구현체마다 결과가 어긋난다.
 *
 *  무승부는 없다. 1:1 선택이라 항상 승자가 정해진다. */
export function applyMatch({ winnerMilli, loserMilli, winnerMatchCount }: MatchInput): MatchOutput {
  const k = kFactorMilli(winnerMatchCount)
  const e = BigInt(expectedPpm(winnerMilli, loserMilli))

  // 분자가 항상 0 이상이라 절단 방향 문제가 없다
  const deltaMilli = (k * (BigInt(PPM) - e)) / BigInt(PPM)

  return {
    winnerMilli: winnerMilli + deltaMilli,
    loserMilli: loserMilli - deltaMilli,
    deltaMilli,
  }
}

/** 표시용. 중간에 반올림하지 않는다 — 하면 재계산이 어긋난다. */
export function toDisplay(ratingMilli: Milli): number {
  return Math.round(Number(ratingMilli) / 1000)
}
