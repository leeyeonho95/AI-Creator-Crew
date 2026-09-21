import { describe, expect, it } from 'vitest'
import {
  applyMatch,
  clampPoints,
  expectedPpm,
  generateTable,
  INITIAL_RATING_MILLI,
  kFactorMilli,
  PPM,
  TABLE_OFFSET,
  TABLE_SIZE,
  toDisplay,
  toPoints,
} from './elo'

describe('룩업 테이블', () => {
  const t = generateTable()

  it('1601개다', () => {
    expect(t.length).toBe(TABLE_SIZE)
  })

  it('점수차 0 이면 50%', () => {
    expect(t[TABLE_OFFSET]).toBe(500_000)
  })

  it('400점 차이면 약 91:9', () => {
    // 상대가 400 낮으면(d = -400) 이길 확률 10/11
    expect(t[TABLE_OFFSET - 400]).toBeCloseTo(909_091, -1)
    expect(t[TABLE_OFFSET + 400]).toBeCloseTo(90_909, -1)
  })

  it('단조 감소한다', () => {
    for (let i = 1; i < TABLE_SIZE; i++) {
      expect(t[i]!).toBeLessThanOrEqual(t[i - 1]!)
    }
  })

  it('대칭이다 — E(d) + E(-d) = 100만', () => {
    for (const d of [0, 1, 50, 200, 400, 800]) {
      expect(t[TABLE_OFFSET + d]! + t[TABLE_OFFSET - d]!).toBeCloseTo(PPM, -1)
    }
  })
})

describe('toPoints — BigInt 나눗셈은 0 방향 절단', () => {
  it('양수', () => {
    expect(toPoints(7_400n)).toBe(7n)
    expect(toPoints(7_999n)).toBe(7n)
  })

  it('음수도 0 방향으로 자른다. floor 였다면 -8 이 된다', () => {
    expect(toPoints(-7_400n)).toBe(-7n)
    expect(toPoints(-7_999n)).toBe(-7n)
    // 이 한 줄이 갈리면 잘못된 테이블 항목을 읽어 전체 레이팅이 어긋난다
    expect(toPoints(-1n)).toBe(0n)
  })
})

describe('clampPoints', () => {
  it('±800 밖은 포화', () => {
    expect(clampPoints(-1200n)).toBe(-800)
    expect(clampPoints(1200n)).toBe(800)
    expect(clampPoints(0n)).toBe(0)
  })
})

describe('kFactorMilli', () => {
  it('20경기 미만은 32000', () => {
    expect(kFactorMilli(0)).toBe(32_000n)
    expect(kFactorMilli(19)).toBe(32_000n)
  })

  it('20경기부터 16000 — 랭킹 노출 임계값과 경계를 맞췄다', () => {
    expect(kFactorMilli(20)).toBe(16_000n)
  })
})

describe('applyMatch', () => {
  it('동률에서 이기면 K의 절반만큼 오른다', () => {
    const r = applyMatch({
      winnerMilli: INITIAL_RATING_MILLI,
      loserMilli: INITIAL_RATING_MILLI,
      winnerMatchCount: 0,
      loserMatchCount: 0,
    })
    expect(r.deltaMilli).toBe(16_000n)
    expect(r.winnerMilli).toBe(1_016_000n)
    expect(r.loserMilli).toBe(984_000n)
  })

  /* ⛔ **제로섬이 아니다.** 전에 「오른 만큼 내린다」로 적어뒀는데 틀렸다.
   *
   * 봉인된 규칙은 승자와 패자가 **각자 자기 K** 를 쓴다. K 는 20경기를
   * 경계로 32000 → 16000 으로 떨어지므로, 한쪽만 그 선을 넘었으면 오른 값과
   * 내린 값이 다르다.
   *
   * 이 잘못된 믿음 때문에 프론트 `applyMatch` 가 승자 K 하나로 양쪽을
   * 처리하고 있었고, 검증 화면이 시즌 9001 의 순위 해시를 못 맞췄다.
   * (2026-09-21, `03_Chain/contracts/elo/lib/elo.js` 와 대조해 확인) */
  it('경기 수가 같으면 오른 만큼 내린다', () => {
    for (const [w, l, n] of [
      [1_000_000n, 1_000_000n, 0],
      [1_600_000n, 1_000_000n, 100],
      [1_000_000n, 1_600_000n, 5],
    ] as const) {
      const r = applyMatch({
        winnerMilli: w,
        loserMilli: l,
        winnerMatchCount: n,
        loserMatchCount: n,
      })
      expect(r.winnerMilli - w).toBe(l - r.loserMilli)
    }
  })

  it('경기 수가 다르면 제로섬이 아니다 — 각자 자기 K 를 쓴다', () => {
    // 승자는 19경기(K 32000), 패자는 20경기(K 16000)
    const r = applyMatch({
      winnerMilli: INITIAL_RATING_MILLI,
      loserMilli: INITIAL_RATING_MILLI,
      winnerMatchCount: 19,
      loserMatchCount: 20,
    })
    expect(r.deltaMilli).toBe(16_000n)
    expect(r.loserDeltaMilli).toBe(-8_000n)
    expect(r.winnerMilli - INITIAL_RATING_MILLI).not.toBe(INITIAL_RATING_MILLI - r.loserMilli)
  })

  it('강자가 약자를 이기면 거의 안 움직인다', () => {
    const r = applyMatch({
      winnerMilli: 1_600_000n,
      loserMilli: 1_000_000n,
      winnerMatchCount: 100,
      loserMatchCount: 100,
    })
    expect(r.deltaMilli).toBeLessThan(1_500n)
  })

  it('약자가 강자를 이기면 크게 움직인다', () => {
    const r = applyMatch({
      winnerMilli: 1_000_000n,
      loserMilli: 1_600_000n,
      winnerMatchCount: 100,
      loserMatchCount: 100,
    })
    expect(r.deltaMilli).toBeGreaterThan(14_000n)
  })

  it('부동소수점을 거치지 않는다 — 결과가 항상 정수 BigInt', () => {
    const r = applyMatch({
      winnerMilli: 1_234_567n,
      loserMilli: 1_098_765n,
      winnerMatchCount: 7,
      loserMatchCount: 7,
    })
    expect(typeof r.winnerMilli).toBe('bigint')
    expect(typeof r.deltaMilli).toBe('bigint')
  })

  it('같은 입력이면 항상 같은 출력이다', () => {
    const input = { winnerMilli: 1_337_000n, loserMilli: 1_042_000n, winnerMatchCount: 13 }
    const a = applyMatch(input)
    const b = applyMatch(input)
    expect(a).toEqual(b)
  })
})

describe('expectedPpm', () => {
  it('동률이면 50%', () => {
    expect(expectedPpm(1_000_000n, 1_000_000n)).toBe(500_000)
  })

  it('승자가 강할수록 기대값이 크다', () => {
    const weak = expectedPpm(1_000_000n, 1_600_000n)
    const even = expectedPpm(1_000_000n, 1_000_000n)
    const strong = expectedPpm(1_600_000n, 1_000_000n)
    expect(weak).toBeLessThan(even)
    expect(even).toBeLessThan(strong)
  })
})

describe('toDisplay', () => {
  it('1/1000 단위를 표시용 정수로', () => {
    expect(toDisplay(1_842_375n)).toBe(1842)
    expect(toDisplay(1_842_500n)).toBe(1843)
  })
})

/* ⚠ 여기까지는 알고리즘만 검증한다.
 *
 * 진짜로 필요한 건 BE 가 만든 룩업 테이블과 경기 1000건 픽스처로
 * 같은 최종 레이팅이 나오는지다. Day 3 에 받으면 아래 형태로 추가한다.
 *
 *   it('골든 픽스처', () => {
 *     setTable(BE_TABLE)
 *     expect(replay(BE_MATCHES)).toEqual(BE_EXPECTED_RATINGS)
 *   })
 *
 * 이 테스트가 생기기 전에는 SC-28 을 완료로 올리지 않는다.
 */
