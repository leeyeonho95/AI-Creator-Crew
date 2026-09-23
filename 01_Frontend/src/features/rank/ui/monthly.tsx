/* 월별 랭킹의 두 조각. 작품 화면과 창작자 화면이 같이 쓴다. */

import { NO_VALUE } from '@/shared/lib/glyph'

/** 어느 달의 순위인지.
 *
 *  `ongoing`(집계 중인 달인가)은 **화면에 안 쓴다.** 순위표에 매달아 두면
 *  순위보다 단서가 먼저 읽힌다. 값은 응답에 그대로 있으므로, 배지처럼
 *  「확정」이 걸리는 자리가 생기면 그때 쓴다 */
export function MonthLead({ month }: { month: string }) {
  const [y, m] = month.split('-')
  return (
    <>
      {y}년 {Number(m)}월
    </>
  )
}

/** 그 달 승률. 경기가 없으면 나눌 수 없다 */
export function winRateOf(votes: number, matches: number) {
  if (matches === 0) return NO_VALUE
  return `${Math.round((votes / matches) * 100)}%`
}
