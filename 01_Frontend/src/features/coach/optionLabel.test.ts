import { describe, expect, it } from 'vitest'
import { labelOf } from '@/features/coach/lib/optionLabel'

/* 선택지를 **화면에서만** 다르게 부르는 층.
 *
 * 사전(`05_ML/coaching/taxonomy.py`)의 `ko` 는 라벨이면서 식별자다 —
 * 「이미 말했나」·「사전의 어느 표현인가」·「무엇을 골랐나」가 전부 그 글자로 맞춰진다.
 * 그래서 부르는 말이 어색하다고 사전을 고치면 그 줄기가 다 흔들린다.
 *
 * **여기서 지키는 건 하나다** — 부르는 말만 바뀌고, 오가는 값은 그대로다.
 */
describe('선택지를 부르는 말', () => {
  it('적어둔 것만 바꿔 부른다', () => {
    /* 이 기준은 「보는 거리」인데 이것만 몸을 가리켜서, 「아주 넓게 · 넓게」 사이에
       놓이면 거리인지 구도인지가 흐려진다 (2026-09-26) */
    expect(labelOf('composition_shot', '상반신')).toBe('가깝게(상반신)')
  })

  it('적어둔 것이 없으면 사전 이름 그대로 둔다', () => {
    expect(labelOf('composition_shot', '넓게')).toBe('넓게')
    expect(labelOf('style', '수채화')).toBe('수채화')
  })

  it('기준이 다르면 안 바꾼다', () => {
    /* 열쇠가 `기준:이름` 이라 같은 글자가 다른 기준에 있어도 안 번진다 */
    expect(labelOf('pose', '상반신')).toBe('상반신')
  })
})
