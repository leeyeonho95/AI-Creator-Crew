import { describe, expect, it } from 'vitest'
import { DEMO_STYLE_ID, logSourceOf } from './seasons'

const KST_OFFSET_SECONDS = 9 * 60 * 60
const kstMonth = (year: number, monthIndex: number) =>
  Date.UTC(year, monthIndex, 1) / 1000 - KST_OFFSET_SECONDS

describe('시즌 경기 로그 주소', () => {
  it('시연 시즌은 저장소의 공개 CSV를 사용한다', () => {
    expect(
      logSourceOf({
        styleId: DEMO_STYLE_ID,
        seasonNo: 9001,
        startsAt: 0,
        endsAt: 0,
      }),
    ).toEqual({ kind: 'static', url: '/season-logs/demo-season-9001.csv' })
  })

  it('실제 시즌은 style과 KST 달력 월로 공개 API를 호출한다', () => {
    expect(
      logSourceOf({
        styleId: 2,
        seasonNo: 7,
        startsAt: kstMonth(2026, 8),
        endsAt: kstMonth(2026, 9),
      }),
    ).toEqual({ kind: 'api', style: 2, month: '2026-09' })
  })

  it('달력 월과 경계가 다른 실제 시즌은 열지 않는다', () => {
    expect(
      logSourceOf({
        styleId: 2,
        seasonNo: 8,
        startsAt: kstMonth(2026, 8) + 1,
        endsAt: kstMonth(2026, 9),
      }),
    ).toBeNull()
  })

  it('CSV가 없는 시연 시즌은 열지 않는다', () => {
    expect(
      logSourceOf({
        styleId: DEMO_STYLE_ID,
        seasonNo: 1234,
        startsAt: 0,
        endsAt: 0,
      }),
    ).toBeNull()
  })
})
