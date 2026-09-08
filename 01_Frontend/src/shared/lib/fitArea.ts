/* 표시 면적 정규화.
 *
 * 업로드 규격 검사를 없애기로 하면서 800×600 과 4096×4096 이 같은 화면에 놓인다.
 * 투표는 1대1 비교라 **표시 면적이 다르면 그 차이가 승패에 섞이고,
 * Elo 는 그걸 작품 실력으로 기록한다.**
 *
 * 블록체인 스펙 v8 §5 파급효과 1 / docs/design/블록체인-협의사항.md §2-2
 *
 * object-fit: contain + 고정 박스로는 안 된다. 세로 이미지가 구조적으로 손해를 본다.
 * 두 작품의 렌더 **면적**을 같게 두고 비율만 유지한다.
 */

export interface Size {
  width: number
  height: number
}

/* ── 비율 클램프 ─────────────────────────────────────────────
 *
 * 공통 면적은 더 제약이 심한 쪽에 맞춰지므로, **극단 비율 한 장이
 * 상대 작품까지 같이 쪼그라뜨린다.**
 *
 *   1920×1080 화면, 한쪽 상자 576×800 기준
 *     정사각 vs 정사각      576 × 576
 *     정사각 vs 16:9        432 × 432   -25%
 *     정사각 vs 6:1 파노라마 235 × 235   -59%  ← 정사각이 죄 없이 반토막
 *
 * 그래서 상자 계산에 쓰는 비율만 가둔다. 범위 밖 작품은 그 상자 안에
 * contain 되어 여백이 생긴다 — **불이익을 그 작품이 지고 상대에게 넘기지 않는다.**
 *
 * 범위는 스튜디오 생성 비율 5종(1:1 · 4:5 · 3:2 · 16:9 · 9:16)에서 잡았다.
 * 그 5종은 0.5625 ~ 1.78 이라 전부 안에 들어온다.
 */
export const MIN_RATIO = 0.5
export const MAX_RATIO = 2

export function clampedRatio(s: Size): number {
  const r = s.width / s.height
  return Math.min(MAX_RATIO, Math.max(MIN_RATIO, r))
}

/** 원본 비율이 표시 범위를 벗어나 여백이 생기는가. 업로드 경고에 쓴다 */
export function isExtremeRatio(s: Size): boolean {
  const r = s.width / s.height
  return r < MIN_RATIO || r > MAX_RATIO
}

/** 면적을 `area` 로 고정하고 (클램프된) 비율을 유지하는 표시 상자. */
export function fitToArea(natural: Size, area: number): Size {
  const ratio = clampedRatio(natural)
  return {
    width: Math.sqrt(area * ratio),
    height: Math.sqrt(area / ratio),
  }
}

/** 두 작품을 나란히 놓을 때, 주어진 박스 안에 둘 다 들어가는 최대 공통 면적.
 *
 *  각 작품이 박스를 넘지 않는 면적을 구하고 그중 작은 쪽을 쓴다.
 *  큰 쪽에 맞추면 다른 하나가 박스를 넘는다. */
export function commonArea(a: Size, b: Size, box: Size): number {
  return Math.min(maxAreaIn(a, box), maxAreaIn(b, box))
}

/** 클램프된 비율을 유지한 채 박스 안에 들어가는 최대 면적. */
function maxAreaIn(natural: Size, box: Size): number {
  const r = clampedRatio(natural)
  const width = Math.min(box.width, box.height * r)
  return width * (width / r)
}
