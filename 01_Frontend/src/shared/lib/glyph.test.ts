import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

/* 서체에 없는 글자를 화면에 적지 않는다.
 *
 * 꾹꾹체에 `—`(em dash)와 `–`(en dash)가 없다. 폭이 0 이라 **자리도 안 차지하고
 * 아무것도 안 보인다.** 두 번 당했다 - 화살표 `‹ ›`(2026-09), 그리고 값 없음을
 * 뜻하던 `—`(2026-09-22, 배포에서 발견). 값이 없는 자리는 `NO_VALUE` 를 쓴다.
 *
 * **주석은 안 본다.** 이 저장소는 주석에 em dash 를 많이 쓰고 그건 화면에 안
 * 나간다. 그래서 주석만 지우고 본다 - 문자열과 JSX 글은 남긴다.
 */

const SKIP = /\.test\.|\.d\.ts$/
/* 화면에 안 나가는 곳. 개발용 견본 지면과 목 데이터다 */
const OFF_SCREEN = ['src/pages/dev', 'src/mocks']

function sourceFiles(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const p = join(dir, e.name)
    if (e.isDirectory()) {
      return OFF_SCREEN.includes(p.replaceAll('\\', '/')) ? [] : sourceFiles(p)
    }
    return /\.tsx?$/.test(e.name) && !SKIP.test(e.name) ? [p] : []
  })
}

/**
 * 주석만 지운다. 줄 수는 그대로 둬서 어디인지 짚을 수 있게 한다.
 *
 * 줄 앞을 보고 판단하면 `{/* … *␘/}` 같은 JSX 주석과 여러 줄에 걸친 주석의
 * 가운데 줄을 못 잡는다. 그래서 글자 단위로 훑으며 문자열 안인지까지 본다 -
 * 문자열 안의 `//` 는 주석이 아니다.
 */
function stripComments(text: string): string {
  let out = ''
  let i = 0
  let quote: string | null = null

  while (i < text.length) {
    const c = text[i]!
    const next = text[i + 1]

    if (quote) {
      if (c === '\\') {
        out += c + (next ?? '')
        i += 2
        continue
      }
      if (c === quote) quote = null
      out += c
      i += 1
      continue
    }

    if (c === '"' || c === "'" || c === '`') {
      quote = c
      out += c
      i += 1
      continue
    }

    if (c === '/' && next === '/') {
      while (i < text.length && text[i] !== '\n') i += 1
      continue
    }

    if (c === '/' && next === '*') {
      i += 2
      while (i < text.length && !(text[i] === '*' && text[i + 1] === '/')) {
        // 줄 번호가 밀리지 않게 줄바꿈만 남긴다
        if (text[i] === '\n') out += '\n'
        i += 1
      }
      i += 2
      continue
    }

    out += c
    i += 1
  }
  return out
}

describe('지면 서체에 없는 글자', () => {
  it('화면에 em dash·en dash 를 적지 않는다 - 폭 0 이라 안 보인다', () => {
    const hits: string[] = []

    for (const file of sourceFiles('src')) {
      stripComments(readFileSync(file, 'utf8'))
        .split('\n')
        .forEach((line, i) => {
          if (/[–—]/.test(line)) hits.push(`${file}:${i + 1}  ${line.trim()}`)
        })
    }

    expect(hits).toEqual([])
  })
})
