/* 비율의 신뢰구간. 성적 리포트의 약점·강점 판정에 쓴다. §6.7.5
 *
 * **「평균보다 1.4배 자주 진다」는 대부분 거짓이다.**
 * 30경기에서 16패면 패율 53% 인데, 이 표본의 95% 신뢰구간은 [36%, 70%] 다.
 * 동전 던지기와 구분이 안 되는 값을 소수점까지 찍어 보여주면 정밀해 보여서
 * 더 나쁘다. 그걸 믿고 그림을 고치면 손해다.
 *
 * 그래서 리프트 임계값 대신 **신뢰구간이 기준선을 넘는지**로 판정한다.
 * 표본이 작으면 구간이 넓어져 자동으로 걸러지므로 최소 표본 조건이 따로
 * 거의 필요 없다.
 *
 * 정규근사(Wald)를 쓰지 않는다. 0승이나 전승에서 구간 폭이 0 이 되어
 * 「확실히 강하다」고 단정해버린다. Wilson 은 그 끝에서도 성립한다.
 *
 * **이 정의는 BE 와 한 벌이어야 한다.** 실제 계산은 서버가 한다.
 */

/** 95% */
const Z = 1.96

export interface Interval {
  lower: number
  upper: number
}

/** 성공 k 회 / 시행 n 회의 Wilson 점수 구간 */
export function wilson(k: number, n: number, z = Z): Interval {
  if (n <= 0) return { lower: 0, upper: 1 }

  const p = k / n
  const z2 = z * z
  const denom = 1 + z2 / n
  const center = (p + z2 / (2 * n)) / denom
  const half = (z / denom) * Math.sqrt((p * (1 - p)) / n + z2 / (4 * n * n))

  return {
    lower: Math.max(0, center - half),
    upper: Math.min(1, center + half),
  }
}

/** 이 비율이 기준선보다 **확실히** 높은가. 구간 전체가 위에 있어야 한다 */
export function clearlyAbove(k: number, n: number, baseline: number): boolean {
  return wilson(k, n).lower > baseline
}

/** 이 비율이 기준선보다 **확실히** 낮은가 */
export function clearlyBelow(k: number, n: number, baseline: number): boolean {
  return wilson(k, n).upper < baseline
}
