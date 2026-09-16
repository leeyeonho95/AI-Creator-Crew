/* 월별 랭킹의 두 조각. 작품 화면과 창작자 화면이 같이 쓴다. */

/** 어느 달의 순위인지. **끝난 달인지가 중요하다** —
 *  집계 중인 달의 순위는 내일 바뀐다. 그걸 안 적으면 오늘 3위를 보고
 *  3위라고 믿는다 */
export function MonthLead({ month, ongoing }: { month: string; ongoing: boolean }) {
  const [y, m] = month.split('-')
  return (
    <>
      {y}년 {Number(m)}월{ongoing && <span className="text-mute"> · 집계 중</span>}
    </>
  )
}

/** 그 달 승률. 경기가 없으면 나눌 수 없다 */
export function winRateOf(votes: number, matches: number) {
  if (matches === 0) return '—'
  return `${Math.round((votes / matches) * 100)}%`
}
