/* 표시 면적 정규화.
 *
 * 업로드 규격 검사를 없애기로 하면서 800×600 과 4096×4096 이 같은 화면에 놓인다.
 * 투표는 1대1 비교라 **표시 면적이 다르면 그 차이가 승패에 섞이고,
 * Elo 는 그걸 작품 실력으로 기록한다.**
 *
 * 블록체인 스펙 v5 §5 파급효과 1 / docs/design/블록체인-협의사항.md §2-2
 *
 * object-fit: contain + 고정 박스로는 안 된다. 세로 이미지가 구조적으로 손해를 본다.
 * 두 작품의 렌더 **면적**을 같게 두고 비율만 유지한다.
 */

export interface Size {
  width: number
  height: number
}

/** 면적을 `area` 로 고정하고 원본 비율을 유지하는 렌더 크기. */
export function fitToArea(natural: Size, area: number): Size {
  const ratio = natural.width / natural.height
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

/** 비율을 유지한 채 박스 안에 들어가는 최대 면적. */
function maxAreaIn(natural: Size, box: Size): number {
  const scale = Math.min(box.width / natural.width, box.height / natural.height)
  return natural.width * scale * (natural.height * scale)
}
