/** 한 번에 보여줄 쪽 번호 개수. 홀수여야 현재 쪽이 가운데 온다 */
export const PAGE_WINDOW = 5

/** 현재 쪽 주변의 번호를 낸다.
 *
 *  **양 끝에서는 창이 밀린다.** 1쪽에 있을 때 그냥 `current ± 2` 를 쓰면
 *  `1 2 3` 만 보여서 오른쪽이 비고, 이동할 곳이 적어 보인다.
 *  전체 쪽이 창보다 많으면 언제나 PAGE_WINDOW 개를 채운다. */
export function pageWindow(current: number, last: number): number[] {
  const n = Math.min(PAGE_WINDOW, Math.max(1, last))
  let start = current - Math.floor(n / 2)
  start = Math.max(1, Math.min(start, last - n + 1))
  return Array.from({ length: n }, (_, i) => start + i)
}
