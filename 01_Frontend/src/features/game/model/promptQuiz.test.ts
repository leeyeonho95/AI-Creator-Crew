import { describe, expect, it } from 'vitest'
import { PROMPT_MAX, clipPrompt, visibleClues } from './promptQuiz'

describe('프롬프트 맞히기 지문', () => {
  it('짧으면 그대로 둔다', () => {
    expect(clipPrompt('짧은 프롬프트')).toBe('짧은 프롬프트')
  })

  it('300자를 넘으면 끊고 … 를 붙인다', () => {
    const out = clipPrompt('가'.repeat(500))
    expect(out.length).toBeLessThanOrEqual(PROMPT_MAX + 1)
    expect(out.endsWith('…')).toBe(true)
  })

  it('낱말 가운데를 자르지 않는다', () => {
    // 300자 조금 앞에 빈칸이 오게 만든다
    const text = 'word '.repeat(80) // 400자
    const out = clipPrompt(text)
    expect(out.replace('…', '').trim().endsWith('word')).toBe(true)
  })

  it('띄어쓰기가 없으면 그냥 자른다 — 길이가 우선이다', () => {
    const out = clipPrompt('나'.repeat(400))
    expect(out).toBe('나'.repeat(PROMPT_MAX) + '…')
  })
})

describe('단서', () => {
  const prompt = 'A lone lighthouse at dusk, long exposure over a calm sea'

  it('지문에 있는 것만 남긴다', () => {
    /* 배포에서 실제로 나온 값이다. 올린 사람의 정리용 꼬리표라
       지문에 없고, 그래서 짚어줄 자리도 없었다 */
    expect(visibleClues(prompt, ['lighthouse', '갤러리시드', '계정02'])).toEqual(['lighthouse'])
  })

  it('대소문자는 가리지 않는다', () => {
    expect(visibleClues(prompt, ['LIGHTHOUSE'])).toEqual(['LIGHTHOUSE'])
  })

  it('같은 말이 두 번 오면 한 번만', () => {
    expect(visibleClues(prompt, ['dusk', 'Dusk'])).toEqual(['dusk'])
  })

  it('잘려나간 뒤쪽의 낱말은 단서가 아니다', () => {
    const long = 'A'.repeat(PROMPT_MAX) + ' lighthouse'
    expect(visibleClues(clipPrompt(long), ['lighthouse'])).toEqual([])
  })
})
