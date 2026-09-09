import { isMeasuring, MEASURING_THRESHOLD } from '@/shared/lib/rating'

/* 레이팅 표시.
 *
 * **경기 10회 미만이면 숫자 대신 「측정 중」이다.**
 * 첫인상이 「3전 3패」면 그날로 떠난다. 명세 §7.4
 *
 * 컴포넌트가 이 판단을 갖고 있는 이유는, 부르는 쪽마다 조건을 다시 쓰면
 * 어느 한 화면에서 빠뜨리는 순간 초보에게 그 숫자가 노출되기 때문이다.
 */

interface RatingProps {
  value: number
  matchCount: number
}

export function Rating({ value, matchCount }: RatingProps) {
  if (isMeasuring(matchCount)) {
    return (
      <span
        className="font-mono text-xs text-mute"
        title={`${MEASURING_THRESHOLD}경기부터 표시됩니다 · 현재 ${matchCount}경기`}
      >
        측정 중
      </span>
    )
  }

  return (
    <span className="font-mono text-xs text-ink-2">
      {value.toLocaleString()}
      <span className="ml-1 text-mute">· {matchCount}경기</span>
    </span>
  )
}
