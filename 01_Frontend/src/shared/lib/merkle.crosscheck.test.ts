import { describe, expect, it } from 'vitest'
import type { Hex } from 'viem'
import { leafOf, merkleRoot, rootFromCsv, type MatchLeaf } from './merkle'

/* 머클 구현 크로스체크 — Jira S15P21A302-208
 *
 * 같은 계산을 프론트(여기), Node listener(03_Chain/listener/src/merkle.js),
 * 백엔드 세 곳에서 한다. **한 곳이라도 다르면 검증 화면(-162)이 항상 불일치를
 * 띄운다.** 코드는 멀쩡한데 화면이 거짓말을 하는 상태가 되므로, 셋이 바이트
 * 단위로 같음을 CI 가 계속 지켜야 한다.
 *
 * 직접 listener 코드를 불러오지 않는다. 대신 **공유 테스트 벡터를 계약으로 삼는다** —
 * listener 도 같은 파일로 테스트하므로(03_Chain/listener/test/merkle.test.js),
 * 양쪽이 각각 벡터를 통과하면 서로 일치한다. 패키지 경계를 넘지 않아도 된다.
 *
 * 벡터 파일이 정본이다. 기대값을 여기 베껴 적지 않는다 — 베끼면 벡터가 바뀌어도
 * 이 테스트는 통과해버린다. 그래서 03_Chain 의 파일을 그대로 import 한다(사본 금지).
 *
 * ⚠ 이 테스트가 깨졌을 때 기대값을 새 결과로 덮어쓰면 안 된다. 계산 규칙이 바뀌면
 *   eloParamsHash 와 datasetRoot 가 바뀌고, 이미 온체인에 봉인된 과거 시즌의 검증이
 *   영구히 깨진다. 규칙을 의도적으로 바꾼 게 아니라면 깨진 쪽은 항상 코드다.
 */

import vectorJson from '../../../../03_Chain/listener/test/fixtures/merkle-vector.json'
import goldenJson from '../../../../03_Chain/contracts/elo/fixtures/elo-golden.json'

interface RawMatch {
  matchId: number
  workA: number
  workB: number
  choice: 0 | 1
  votedAt: number
}
interface VectorCase {
  name: string
  matchCount: number
  matches?: RawMatch[]
  root: Hex
}

const vector = vectorJson as unknown as { rules: Record<string, string>; cases: VectorCase[] }
const golden = goldenJson as unknown as { matches: RawMatch[] }

/** 벡터 rules 의 정규화: workA < workB 가 되도록 재배치하고 choice 를 함께 뒤집는다.
 *  프론트 merkle.ts 는 정규화를 하지 않는다 — 이미 정규화된 입력을 받는 전제다.
 *  그 전제가 성립하는지를 여기서 같이 지킨다. */
function normalize(m: RawMatch): RawMatch {
  if (m.workA <= m.workB) return m
  return { ...m, workA: m.workB, workB: m.workA, choice: m.choice === 0 ? 1 : 0 }
}

const toLeaf = (m: RawMatch): MatchLeaf => ({
  matchId: BigInt(m.matchId),
  workA: BigInt(m.workA),
  workB: BigInt(m.workB),
  choice: m.choice,
  votedAt: BigInt(m.votedAt),
})

describe('머클 크로스체크 — 공유 벡터가 정본이다 (-208)', () => {
  it('벡터 파일을 읽을 수 있다 — 경로가 깨지면 나머지 테스트가 조용히 비어버린다', () => {
    expect(vector.cases.length).toBeGreaterThan(0)
    expect(golden.matches.length).toBeGreaterThanOrEqual(1000)
  })

  it.each(vector.cases.map((c) => [c.name, c] as const))(
    '%s — 프론트 계산이 벡터 root 와 일치한다',
    (_name, c) => {
      // 1000건 케이스는 matches 를 담지 않고 elo-golden.json 을 참조한다 (벡터 source 필드).
      const raw = c.matches ?? golden.matches.slice(0, c.matchCount)
      const normed = [...raw].map(normalize).sort((a, b) => a.matchId - b.matchId)
      const root = merkleRoot(normed.map((m) => leafOf(toLeaf(m))))
      expect(root.toLowerCase()).toBe(String(c.root).toLowerCase())
    },
  )

  /* 여기까지는 leafOf·merkleRoot 라는 **부품**만 본다. 화면이 실제로 부르는 것은
     rootFromCsv 이고, 예전에는 CSV 가 이미 정규화·정렬돼 있다고 가정해서 이 경로가
     덮이지 않았다 — 순서만 달라도 조작이 없는데 "조작됨" 이 뜬다.
     (이연호님 지적, 2026-09-16) */
  describe('rootFromCsv — 화면이 실제로 부르는 경로', () => {
    const HEADER = 'match_id,work_a,work_b,choice,voted_at'
    const toCsv = (ms: RawMatch[]) =>
      [
        HEADER,
        ...ms.map((m) => `${m.matchId},${m.workA},${m.workB},${m.choice},${m.votedAt}`),
      ].join('\n')

    const SEALED = '0xe20cb4c2689e835a00593d39c7ae9014095648caf20d35f1d3d73e99b70da136'
    const raw = golden.matches.slice(0, 1000)

    it('정렬되지 않은 CSV 를 줘도 봉인된 루트가 나온다', () => {
      // 역순으로 준다. 정렬을 안 하면 전혀 다른 루트가 나온다
      const csv = toCsv([...raw].reverse())
      expect(rootFromCsv(csv).toLowerCase()).toBe(SEALED)
    })

    it('순서가 달라도 같은 루트다 — 입력 순서에 의존하지 않는다', () => {
      const a = rootFromCsv(toCsv(raw))
      const b = rootFromCsv(toCsv([...raw].reverse()))
      expect(a).toBe(b)
    })

    it('정규화되지 않은 행(workA > workB)도 같은 루트를 낸다', () => {
      // 좌우를 바꾸고 choice 도 함께 뒤집으면 **같은 경기의 다른 표현**이다.
      // 정규화가 없으면 이 둘이 다른 루트를 내고, 화면이 거짓 불일치를 띄운다
      const swapped = raw.map((m) => ({
        ...m,
        workA: m.workB,
        workB: m.workA,
        choice: (m.choice === 0 ? 1 : 0) as 0 | 1,
      }))
      expect(rootFromCsv(toCsv(swapped)).toLowerCase()).toBe(SEALED)
    })

    it('matchId 가 중복이면 던진다 — 조용히 다른 루트를 내지 않는다', () => {
      const dup = [raw[0]!, raw[0]!, raw[1]!]
      expect(() => rootFromCsv(toCsv(dup))).toThrow(/중복/)
    })

    /* 깨진 CSV 는 **던져야 한다.** 조용히 0 으로 읽으면 에러 없이 틀린 루트가 나오고,
       화면은 "불일치" 만 띄우며 왜 그런지는 알려주지 않는다 — 검증 도구가 낼 수 있는
       최악의 출력이다. 리스너 assertValid 와 같은 규칙을 본다.
       (이연호님 지적, 2026-09-16) */
    it.each([
      ['choice 가 9', '1,10,20,9,100', /choice/],
      ['choice 가 문자', '1,10,20,abc,100', /choice/],
      ['choice 가 빈 칸', '1,10,20, ,100', /choice/],
      ['work_a 와 work_b 가 같다', '1,10,10,1,100', /같다/],
      ['match_id 가 빈 칸', ',10,20,1,100', /match_id/],
      ['음수', '-1,10,20,1,100', /match_id/],
      ['소수', '1.5,10,20,1,100', /match_id/],
      ['컬럼이 모자람', '1,10,20,1', /컬럼/],
    ])('%s → 던진다', (_name, row, pattern) => {
      expect(() => rootFromCsv([HEADER, row].join('\n'))).toThrow(pattern)
    })

    /* 헤더도 검사한다. 예전에는 1행을 그냥 버려서 컬럼 순서가 바뀐 CSV 가 통과했다 —
       work_a 자리에 work_b 값이 들어가면 정규화가 한 번 더 뒤집어서 **승자가 반대로
       기록된 채 에러 없이 틀린 루트**가 나온다. CLI 는 여기서 던지는데 화면만
       통과시켜서 두 구현이 같은 파일에 다르게 답했다. (이연호님 지적, 2026-09-16) */
    it.each([
      ['컬럼 순서가 바뀜', 'match_id,work_b,work_a,choice,voted_at'],
      ['엉뚱한 헤더', '아무거나,막,써도,되나,요'],
      ['camelCase', 'matchId,workA,workB,choice,votedAt'],
      ['컬럼이 모자람', 'match_id,work_a,work_b,choice'],
      ['헤더가 없고 데이터부터', '1,10,20,1,100'],
    ])('헤더 %s → 던진다', (_name, header) => {
      expect(() => rootFromCsv([header, '1,10,20,1,100'].join('\n'))).toThrow(/헤더가 다르다/)
    })

    it('헤더 칸에 공백이 있어도 받는다 — 의미를 바꾸지 않는다', () => {
      const csv = toCsv(raw).replace(HEADER, 'match_id, work_a , work_b ,choice, voted_at')
      expect(rootFromCsv(csv).toLowerCase()).toBe(SEALED)
    })

    it('BOM 이 붙어 있어도 받는다 — 엑셀로 열었다 저장하면 붙는다', () => {
      expect(rootFromCsv('\ufeff' + toCsv(raw)).toLowerCase()).toBe(SEALED)
    })

    it('CRLF 로 저장된 파일도 같은 루트를 낸다', () => {
      expect(rootFromCsv(toCsv(raw).split('\n').join('\r\n')).toLowerCase()).toBe(SEALED)
    })

    it('빈 CSV 는 던진다 — 조용히 빈 루트를 내지 않는다', () => {
      expect(() => rootFromCsv('  ')).toThrow(/비어 있다/)
    })

    it('오류 메시지가 몇 번째 행인지 알려준다', () => {
      // 2행은 멀쩡하고 3행이 깨졌다. "3행" 이라고 나와야 찾아갈 수 있다
      const csv = [HEADER, '1,10,20,1,100', '2,30,40,9,200'].join('\n')
      expect(() => rootFromCsv(csv)).toThrow(/^3행/)
    })
  })

  it('온체인에 봉인된 테스트 시즌의 datasetRoot 와도 같다', () => {
    // styleId 255 · seasonNo 999001 로 실제 봉인한 값 (tx 0x30d7baed…, 블록 11269214).
    // 봉인은 되돌릴 수 없으므로 이 값이 바뀌면 그 시즌 검증이 영구히 깨진다.
    const SEALED = '0xe20cb4c2689e835a00593d39c7ae9014095648caf20d35f1d3d73e99b70da136'
    const raw = golden.matches
      .slice(0, 1000)
      .map(normalize)
      .sort((a, b) => a.matchId - b.matchId)
    expect(merkleRoot(raw.map((m) => leafOf(toLeaf(m)))).toLowerCase()).toBe(SEALED)
  })
})
