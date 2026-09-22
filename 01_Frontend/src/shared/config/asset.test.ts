import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

/* 코드에 박힌 `public/` 자산 경로를 막는다.
 *
 * dev 배포는 `/dev/` 밑에 선다. Vite 는 **코드 안의 문자열 경로에는 base 를
 * 안 붙인다.** 그래서 `'/brand/로고.webp'` 는 도메인 바로 밑을 부르고 502 다.
 *
 * 두 번 당했다 — 로고·마스코트 13개, 화풍 견본 7개(2026-09-21). 둘 다 로컬에서는
 * 멀쩡하고 배포에서만 깨져서 늦게 찾았다. 앞에 `ASSET` 을 붙이면 된다.
 */

const PUBLIC_DIRS = readdirSync('public', { withFileTypes: true })
  .filter((e) => e.isDirectory())
  .map((e) => e.name)

function sourceFiles(dir: string): string[] {
  return readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    const p = join(dir, e.name)
    if (e.isDirectory()) return sourceFiles(p)
    return /\.tsx?$/.test(e.name) && !/\.test\./.test(e.name) ? [p] : []
  })
}

describe('public 자산 경로', () => {
  it('코드에 절대경로를 박지 않는다 — ASSET 을 붙인다', () => {
    /* 파일만 본다. 화면 주소에는 라우터가 base 를 따로 붙이므로 여기서
       걸면 안 된다 — 그래서 확장자가 있는 것만 잡는다.

       자산 폴더 이름이 화면 주소와 겹치지 않는 것도 중요하다. `public/verify`
       가 `/verify` 화면과 겹쳐서 nginx 가 301 을 쏘는 바람에 배포에서 그
       화면이 통째로 날아갔다. 지금 이름은 `season-logs` 다 */
    const pattern = new RegExp(
      `['"\`](/(?:${PUBLIC_DIRS.join('|')})/[^'"\`]*\.(?:webp|png|jpe?g|gif|svg|csv|woff2?|json|js))`,
      'g',
    )
    const hits: string[] = []

    for (const file of sourceFiles('src')) {
      // 이 규칙을 설명하는 주석에도 예시가 들어 있다. 주석 줄은 건너뛴다
      for (const line of readFileSync(file, 'utf8').split('\n')) {
        if (/^\s*(\*|\/\/)/.test(line)) continue
        for (const m of line.matchAll(pattern)) hits.push(`${file}  ${m[1]}`)
      }
    }

    expect(hits).toEqual([])
  })
})
