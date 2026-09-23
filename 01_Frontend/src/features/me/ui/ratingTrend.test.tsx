import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { RatingTrend } from './RatingTrend'

/* 레이팅 추이의 **가로 눈금**.
 *
 * 눈금 후보가 5일부터라 하루 안에 다 치른 작품에는 한 칸도 안 떨어졌다. 라벨이 0개면
 * 가로가 시간이라는 것 자체가 안 보이고, 선이 왼쪽에 뭉쳐 보이는 이유도 설명되지 않는다 —
 * 몰아서 친 경기라 실제로 그렇게 생긴 것인데 고장으로 읽힌다.
 *
 * 씨드 데이터가 전부 하루 안에 있어 **늘 이 경우**였다. 배포본에서야 눈에 띄었고,
 * 화면 확인은 경기 기록이 있는 계정이 있어야 해서 늘 되는 것이 아니다. 여기서 막는다.
 */

/** 경기 한 판. 분 단위로 시각만 밀어 준다 */
function point(minutesFromStart: number, rating: number) {
  const base = new Date(2026, 8, 22, 3, 10, 0).getTime()
  return { at: new Date(base + minutesFromStart * 60_000).toISOString(), rating }
}

/** 눈금 라벨만 긁어 온다. 세로 눈금(1,100 같은 수)과 섞이지 않게 형태로 가른다 */
function tickLabels() {
  return screen
    .getAllByText(/^\d+\/\d+$|^\d+시$/)
    .map((el) => el.textContent ?? '')
    .filter(Boolean)
}

describe('레이팅 추이 가로 눈금', () => {
  it('하루 안에 친 경기에도 눈금이 붙는다', () => {
    // 03:10 부터 4시간 18분. 배포본의 실제 모양이다
    render(<RatingTrend points={[point(0, 984), point(15, 1000), point(258, 1080)]} />)

    const labels = tickLabels()
    expect(labels.length).toBeGreaterThanOrEqual(2)
    // 칸이 하루보다 짧으면 시각을 쓴다
    expect(labels.some((t) => t.endsWith('시'))).toBe(true)
    // 맨 앞에는 날짜를 둔다 — 시각만 늘어놓으면 언제 이야기인지가 빠진다
    expect(labels[0]).toBe('9/22')
  })

  it('몇 분 안에 몰아친 경기에도 양 끝은 찍는다', () => {
    /* 한 칸(한 시간)도 안 떨어지는 경우. 눈금이 없는 그래프는 「그리다 만 것」으로 보인다 */
    render(<RatingTrend points={[point(0, 1000), point(3, 1012), point(7, 1004)]} />)

    expect(tickLabels().length).toBeGreaterThanOrEqual(2)
  })

  it('여러 날에 걸치면 날짜로 끊는다', () => {
    const day = 24 * 60
    render(<RatingTrend points={[point(0, 1000), point(day * 6, 1040), point(day * 12, 1080)]} />)

    const labels = tickLabels()
    expect(labels.length).toBeGreaterThanOrEqual(2)
    // 날 단위 칸에서는 시각을 쓰지 않는다
    expect(labels.every((t) => /^\d+\/\d+$/.test(t))).toBe(true)
  })

  it('두 점이 안 되면 그래프 대신 말로 답한다', () => {
    render(<RatingTrend points={[point(0, 1000)]} />)

    expect(screen.getByText('추이를 그릴 만큼 경기가 쌓이지 않았습니다')).toBeInTheDocument()
  })
})
