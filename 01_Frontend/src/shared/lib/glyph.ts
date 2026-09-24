/* 지면 서체(꾹꾹체)에 없는 글자.
 *
 * ⚠ **`—`(em dash)와 `–`(en dash)는 폭이 0 이다.** 자리를 차지하지도 않아서
 *   화면에서는 **아무것도 안 그려진 것과 같다.** 배포에서 재보니
 *
 *       —  0.00px      –  0.00px      ‹ ›  0.00px
 *       -  8.56px      0  8.42px      ·  7.20px
 *
 *   「값이 아직 없다」를 `—` 로 표시하던 자리가 전부 빈칸으로 보였다.
 *   스튜디오 문의 「잔액」 줄이 통째로 비어 보인 것이 이것이고, 토큰 배지·
 *   작품 상세 승률·랭킹 승률·관리자 표도 같았다. 화살표를 SVG 로 그린 것과
 *   같은 함정이다(`shared/ui/Carousel`).
 *
 * 그래서 값이 없는 자리는 **하이픈**으로 적는다. 꾹꾹체에 있는 글자다.
 */

/** 값이 없거나 아직 모를 때 그 자리에 적는다. `—` 를 쓰면 안 보인다 */
export const NO_VALUE = '-'

/** 모르는 값은 `-`(NO_VALUE). 0 은 0 으로 그린다 */
export function orDash(
  value: number | null | undefined,
  format: (n: number) => string = (n) => n.toLocaleString(),
) {
  return value === null || value === undefined ? NO_VALUE : format(value)
}
