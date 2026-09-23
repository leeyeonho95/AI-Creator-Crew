import { describe, expect, it } from 'vitest'
import { GenerateJobSchema } from '@/shared/api/schema'

/* 생성 결과의 시드 계약.
 *
 * 생성 서비스가 아직 없어 `optional` 이지만 **자리는 미리 열어둔다.**
 * `GenerateJobSchema` 가 `.passthrough()` 를 안 써서 **zod 가 모르는 키를 버린다** —
 * 여기 안 적어두면 서버가 실어 보내도 화면까지 오지 않는다.
 *
 * 시드가 들어오면 「같은 그림 다시」와 「토큰으로 프롬프트 열람」이 성립하고,
 * AI 가이드는 비교용 장수를 줄일 수 있다 (`useRevise` 의 `SHOTS`).
 */

describe('시드', () => {
  it('결과의 시드를 버리지 않는다', () => {
    /* **zod 는 모르는 키를 조용히 버린다**(`passthrough` 를 안 쓴다).
       스키마에 안 적어두면 서버가 실어 보내도 화면까지 오지 않고,
       그러면 「같은 그림 다시」도 「토큰으로 프롬프트 열람」도 성립하지 않는다.
       생성 서비스가 아직 없어 `optional` 이지만, 자리는 지금 열어둔다 */
    const got = GenerateJobSchema.parse({
      status: 'done',
      workId: '1127',
      mediumUrl: '/x.webp',
      width: 1024,
      height: 1024,
      seed: 12345,
    })

    expect(got).toMatchObject({ status: 'done', seed: 12345 })
  })

  it('시드가 없어도 깨지지 않는다 — 아직 서버가 안 준다', () => {
    const got = GenerateJobSchema.parse({
      status: 'done',
      workId: '1127',
      mediumUrl: '/x.webp',
      width: 1024,
      height: 1024,
    })

    expect(got).toMatchObject({ status: 'done' })
  })
})
