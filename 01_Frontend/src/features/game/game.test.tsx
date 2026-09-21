import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { handlers } from '@/mocks/handlers'
import { API_BASE } from '@/shared/api/client'
import { renderWithProviders } from '@/test/renderWithProviders'
import GameRatingPage from '@/pages/GameRatingPage'
import GamePromptPage from '@/pages/GamePromptPage'
import {
  answerPrompt,
  answerRating,
  difficultyOf,
  promptQuiz,
  ratingQuiz,
  startPromptGame,
  startRatingGame,
  WORKS,
  workDetail,
} from '@/mocks/fixtures'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { PromptAnswerSchema, RatingAnswerSchema } from '@/shared/api/schema'

/* SC-09 · SC-10 안목 게임.
 *
 * 이 게임이 무너지는 방식은 정해져 있다 —
 * 정답이 프론트로 새거나, 아직 확정 안 된 작품으로 출제하거나,
 * 비공개 프롬프트를 흘리거나, 답한 뒤 결과를 안 보여주고 넘겨버리거나.
 * 넷 다 눈으로는 안 보여서 테스트가 없으면 조용히 무너진다. §8.4
 */

const server = setupServer(...handlers)

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))
/** 게임은 보던 판을 세션 저장소에 남긴다. 안 비우면 앞 테스트 판을 이어받는다 */
beforeEach(() => sessionStorage.clear())
afterEach(() => server.resetHandlers())
afterAll(() => server.close())

const byId = (id: string) => WORKS.find((w) => w.workId === id)!

/** 들어오자마자 판이 열리지 않는다. 「시작하기」를 눌러야 한다 */
async function begin(user: ReturnType<typeof userEvent.setup>) {
  await user.click(await screen.findByRole('button', { name: '시작하기' }, { timeout: 4000 }))
}

describe('SC-09 출제 규칙', () => {
  it('경기를 채운 작품만 낸다 — 측정 중인 작품은 정답이 나중에 바뀐다', () => {
    const g = startRatingGame()
    expect(g.pairs.length).toBeGreaterThan(0)
    for (const p of g.pairs) {
      expect(byId(p.a).matchCount).toBeGreaterThanOrEqual(RANKING_THRESHOLD)
      expect(byId(p.b).matchCount).toBeGreaterThanOrEqual(RANKING_THRESHOLD)
    }
  })

  it('한 판 안에 난이도가 섞인다 — 쉬운 문제만 나오면 보상 차등이 의미가 없다', () => {
    const g = startRatingGame()
    const levels = new Set(
      g.pairs.map((p) => difficultyOf(Math.abs(byId(p.a).rating - byId(p.b).rating)).difficulty),
    )
    expect(levels.size).toBeGreaterThanOrEqual(2)
  })

  it('어려울수록 많이 준다', () => {
    expect(difficultyOf(900).reward).toBeLessThan(difficultyOf(300).reward)
    expect(difficultyOf(300).reward).toBeLessThan(difficultyOf(50).reward)
    expect(difficultyOf(600)).toEqual({ difficulty: 'easy', reward: 2 })
    expect(difficultyOf(599).difficulty).toBe('normal')
    expect(difficultyOf(199).difficulty).toBe('hard')
  })

  it('같은 작품이 한 판에서 두 번 나오지 않는다', () => {
    const g = startRatingGame()
    const seen = g.pairs.flatMap((p) => [p.a, p.b])
    expect(new Set(seen).size).toBe(seen.length)
  })

  it('문제에 정답이 실려 나가지 않는다 — 개발자 도구로 다 보인다', () => {
    const g = startRatingGame()
    const q = ratingQuiz(g.gameId)!
    const keys = Object.keys(q)
    expect(keys).not.toContain('winnerId')
    expect(keys).not.toContain('answers')
    // 레이팅도 안 된다. 두 숫자를 비교하면 그게 곧 정답이다
    expect(JSON.stringify(q)).not.toContain('rating')
  })

  it('레이팅은 채점한 뒤에만 내려온다', () => {
    const g = startRatingGame()
    const p = g.pairs[0]!
    const r = answerRating(g.gameId, p.a)!
    expect(r.ratings[p.a]).toBe(byId(p.a).rating)
    expect(r.ratings[p.b]).toBe(byId(p.b).rating)
  })

  it('맞혀야 준다. 틀리면 0이고 연속도 끊긴다', () => {
    const g = startRatingGame()
    const p0 = g.pairs[0]!
    const wrongPick = g.answers[0] === p0.a ? p0.b : p0.a

    const miss = answerRating(g.gameId, wrongPick)!
    expect(miss.correct).toBe(false)
    expect(miss.earned).toBe(0)
    expect(miss.streak).toBe(0)

    const hit = answerRating(g.gameId, g.answers[1]!)!
    expect(hit.correct).toBe(true)
    expect(hit.earned).toBeGreaterThan(0)
    expect(hit.streak).toBe(1)
    expect(hit.correctCount).toBe(1)
    expect(hit.totalEarned).toBe(hit.earned)
  })

  it('마지막 문제를 답하면 done 이고, 그 뒤로는 문제가 없다', () => {
    const g = startRatingGame()
    let last: ReturnType<typeof answerRating> = null
    for (const a of g.answers) last = answerRating(g.gameId, a)

    expect(last!.done).toBe(true)
    expect(last!.correctCount).toBe(g.pairs.length)
    expect(ratingQuiz(g.gameId)).toBeNull()
    expect(answerRating(g.gameId, g.answers[0]!)).toBeNull()
  })
})

describe('SC-10 출제 규칙', () => {
  it('공개된 프롬프트만 낸다 — 게임으로 흘리면 아무도 공개를 안 한다', () => {
    const g = startPromptGame()
    expect(g.items.length).toBeGreaterThan(0)
    for (const it of g.items) {
      const p = workDetail(it.answer)!.prompt
      expect(p.visibility).toBe('public')
      // 좁혀야 text 를 볼 수 있다. 좁혀지지 않으면 위 단언이 먼저 터진다
      if (p.visibility !== 'public') continue
      expect(it.prompt).toBe(p.text)
    }
  })

  it('오답은 같은 스타일에서 고른다 — 다른 스타일이면 그림만 보고 걸러진다', () => {
    const g = startPromptGame()
    for (const it of g.items) {
      const style = byId(it.answer).styleId
      expect(it.choices).toHaveLength(4)
      expect(it.choices).toContain(it.answer)
      for (const c of it.choices) expect(byId(c).styleId).toBe(style)
    }
  })

  it('작품마다 프롬프트가 다르다 — 넷이 같은 문제를 들면 고를 근거가 없다', () => {
    const g = startPromptGame()
    const texts = g.items.map((it) => it.prompt)
    expect(new Set(texts).size).toBe(texts.length)

    // 같은 스타일 안에서도 갈려야 한다. 오답을 같은 스타일에서 고르기 때문이다
    const sameStyle: string[] = []
    for (const w of WORKS.filter((x) => x.styleId === '1')) {
      const p = workDetail(w.workId)!.prompt
      if (p.visibility === 'public') sameStyle.push(p.text)
    }
    expect(sameStyle.length).toBeGreaterThan(1)
    expect(new Set(sameStyle).size).toBeGreaterThan(1)
  })

  it('단서가 프롬프트 안에 실제로 들어 있다 — 없으면 화면이 짚지 못한다', () => {
    const g = startPromptGame()
    for (const it of g.items) {
      expect(it.clues.length).toBeGreaterThan(0)
      for (const c of it.clues) expect(it.prompt).toContain(c)
    }
  })

  it('문제에 정답이 실려 나가지 않는다', () => {
    const g = startPromptGame()
    const q = promptQuiz(g.gameId)!
    const keys = Object.keys(q)
    expect(keys).not.toContain('answerId')
    // 단서도 안 된다. 정답 프롬프트에서 뽑은 말이라 그 자체가 답이다
    expect(keys).not.toContain('clues')
  })

  it('채점하면 단서를 준다 — 정답만 알려주면 찍기 게임이 된다', () => {
    const g = startPromptGame()
    const it = g.items[0]!
    const wrong = it.choices.find((c) => c !== it.answer)!

    const r = answerPrompt(g.gameId, wrong)!
    expect(r.correct).toBe(false)
    expect(r.answerId).toBe(it.answer)
    expect(r.clues).toEqual(it.clues)
  })
})

/* 스키마가 필드를 빠뜨리면 zod 가 조용히 잘라낸다. 화면은 「+0 T」로
 * 뜨고 마지막 문제를 답해도 결과로 안 넘어간다 — 둘 다 에러가 안 난다 */
describe('채점 응답 계약', () => {
  it('레이팅 채점에 판 전체 진행 상황이 실려 온다', () => {
    const g = startRatingGame()
    const raw = answerRating(g.gameId, g.answers[0]!)!
    const parsed = RatingAnswerSchema.parse(raw)

    expect(parsed.totalEarned).toBe(raw.totalEarned)
    expect(parsed.totalEarned).toBeGreaterThan(0)
    expect(parsed.total).toBe(g.pairs.length)
    expect(parsed.done).toBe(false)
  })

  it('마지막 문제의 done 이 살아서 넘어온다', () => {
    const g = startRatingGame()
    let raw: ReturnType<typeof answerRating> = null
    for (const a of g.answers) raw = answerRating(g.gameId, a)
    expect(RatingAnswerSchema.parse(raw).done).toBe(true)
  })

  it('프롬프트 채점도 마찬가지다', () => {
    const g = startPromptGame()
    const raw = answerPrompt(g.gameId, g.items[0]!.answer)!
    const parsed = PromptAnswerSchema.parse(raw)

    expect(parsed.totalEarned).toBe(raw.totalEarned)
    expect(parsed.total).toBe(g.items.length)
    expect(parsed.done).toBe(false)
  })
})

describe('시작 화면', () => {
  it('들어오자마자 판이 열리지 않는다 — 지나가다 들른 사람 몫까지 만들 이유가 없다', async () => {
    const seen: string[] = []
    const watch = ({ request }: { request: Request }) => {
      if (request.url.includes('/start')) seen.push(request.url)
    }
    server.events.on('request:start', watch)

    try {
      renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
      expect(
        await screen.findByRole('button', { name: '시작하기' }, { timeout: 4000 }),
      ).toBeInTheDocument()

      // 몇 문제이고 얼마를 버는지 보고 누르는 게 순서다
      expect(screen.getByText('7문제')).toBeInTheDocument()
      await waitFor(() => expect(seen).toHaveLength(0))
    } finally {
      server.events.removeListener('request:start', watch)
    }
  })

  /* 전에는 **묻지 않고 곧장 이어갔다.** 판이 도는 중에 탭을 옮기면
     「게임을 그만할까요?」를 묻게 되면서(`LeaveGuard`) 나가는 것이 의도된 행동이
     됐고, 의도해서 나간 사람을 말없이 판 한가운데로 되돌리는 쪽이 더
     놀랍다. 시작 화면을 한 번 보여주고 단추만 바꾼다 */
  it('두고 온 판이 있으면 단추가 「이어하기」가 된다', async () => {
    const user = userEvent.setup()
    const first = renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    await begin(user)
    await screen.findByText(/1번째/, {}, { timeout: 4000 })
    first.unmount()

    // 같은 탭에서 다시 들어온다
    renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    expect(
      await screen.findByRole('button', { name: '이어하기' }, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '시작하기' })).toBeNull()

    // 누르면 처음이 아니라 풀던 자리로 간다
    await user.click(screen.getByRole('button', { name: '이어하기' }))
    expect(await screen.findByText(/1번째/, {}, { timeout: 4000 })).toBeInTheDocument()
  })

  it('진행 중인 게임에서 나가기 버튼으로 시작 화면에 돌아갈 수 있다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    await begin(user)
    await screen.findByText(/1번째/, {}, { timeout: 4000 })

    await user.click(screen.getByRole('button', { name: '게임 나가기' }))
    expect(screen.getByRole('heading', { name: '게임을 그만할까요?' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '그만두기' }))

    expect(await screen.findByRole('button', { name: '이어하기' })).toBeInTheDocument()
  })
})

describe('SC-09 화면', () => {
  it('답을 고르면 결과를 보여주고 멈춘다 — 자동으로 넘어가지 않는다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    await begin(user)

    await screen.findByText(/1번째/, {}, { timeout: 4000 })
    const choices = screen.getAllByRole('button', { name: /고르기/ })
    await user.click(choices[0]!)

    await screen.findByText(/정답!|아쉽네요!/, {}, { timeout: 4000 })
    // 그래도 아직 1번째다. 눌러야 넘어간다
    expect(screen.getByText(/1번째/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /다음 대결|결과 보기/ })).toBeInTheDocument()
  })

  it('결과를 본 뒤에는 다시 못 고른다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    await begin(user)

    await screen.findByText(/1번째/, {}, { timeout: 4000 })
    await user.click(screen.getAllByRole('button', { name: /고르기/ })[0]!)
    await screen.findByText(/정답!|아쉽네요!/, {}, { timeout: 4000 })

    for (const b of screen.getAllByRole('button', { name: /고르기/ })) expect(b).toBeDisabled()
  })

  it('다음 문제를 누르면 2번째로 간다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    await begin(user)

    await screen.findByText(/1번째/, {}, { timeout: 4000 })
    await user.click(screen.getAllByRole('button', { name: /고르기/ })[0]!)
    await user.click(
      await screen.findByRole('button', { name: /다음 대결|결과 보기/ }, { timeout: 4000 }),
    )

    expect(await screen.findByText(/2번째/, {}, { timeout: 4000 })).toBeInTheDocument()
    expect(screen.queryByText(/정답!|아쉽네요!/)).toBeNull()
  })

  it('다음 문제를 연타해도 문제를 한 번만 더 받아온다', async () => {
    const user = userEvent.setup()

    /* 문제 번호는 서버가 매긴다. 연타해도 화면 숫자는 안 변하니 그걸로는
       못 잡는다 — **터지는 건 요청 쪽이다.** 클라이언트 문제 번호만 앞질러
       달리면 그 수만큼 GET 이 나가고, 목이 아니라 실서버면 그대로 부하다 */
    const quizzes: string[] = []
    const watch = ({ request }: { request: Request }) => {
      if (request.url.includes('/quiz')) quizzes.push(request.url)
    }
    server.events.on('request:start', watch)

    try {
      renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
      await begin(user)

      await screen.findByText(/1번째/, {}, { timeout: 4000 })
      await user.click(screen.getAllByRole('button', { name: /고르기/ })[0]!)

      const next = await screen.findByRole(
        'button',
        { name: /다음 대결|결과 보기/ },
        { timeout: 4000 },
      )
      // 한 틱에 몰아넣어야 연타가 된다. userEvent 는 사이에 await 가 끼어
      // 그 틈에 다음 문제가 도착해 버린다
      fireEvent.click(next)
      fireEvent.click(next)
      fireEvent.click(next)

      await screen.findByText(/2번째/, {}, { timeout: 4000 })
      await waitFor(() => expect(screen.queryByText(/정답!|아쉽네요!/)).toBeNull())

      // 1번째 한 번, 2번째 한 번
      expect(quizzes).toHaveLength(2)
    } finally {
      server.events.removeListener('request:start', watch)
    }
  })

  /* 걸린 것을 알고 골라야 한다. **다만 문제 옆에 적지는 않는다** —
     2026-09-18 에 게임 화면의 부가설명을 다 걷어냈다. 보상은 시작 화면에서
     말하고, 판이 도는 동안에는 사진만 남긴다.

     ⚠ 이 게임은 보상이 문제마다 다르다(레이팅 차가 작을수록 2 · 5 · 9 T).
       「이번 문제가 몇 점짜리인지」를 화면에서 못 보게 된 것은 맞다.
       되살린다면 부가설명 줄이 아니라 HUD 배지가 맞다. */
  it('시작 화면이 보상 규칙을 말한다', async () => {
    renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    expect(await screen.findByText(/2 · 5 · 9 T/, {}, { timeout: 4000 })).toBeInTheDocument()
  })

  it('판이 도는 동안에는 부가설명이 없다 — 사진만 남긴다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GameRatingPage />, { route: '/game/rating' })
    await begin(user)
    await screen.findByText(/1번째/, {}, { timeout: 4000 })

    expect(screen.queryByText(/(쉬움|보통|어려움) · 맞히면/)).toBeNull()
    expect(screen.getByText('어떤 작품이 더 높은 점수를 받았을까요?')).toBeInTheDocument()
  })
})

/* 끝난 판을 들고 다시 들어오는 길.
 *
 * 「결과 보기」를 안 누르고 나가면 저장된 판 번호가 남는다. 돌아오면 서버가
 * 「끝난 게임」이라고 닫는데, 그때 **맞힌 수와 번 토큰은 페이지에 없다** —
 * 그걸 0 으로 그리면 3개 맞히고 15 T 를 번 사람에게 0점이라고 말하게 된다.
 *
 * 모르는 값은 안 그린다. 저장된 판을 버리고 시작 화면으로 돌린다.
 * (서버에 성적을 물어보는 창구가 생기면 그걸로 바꾼다 — BE 요청 건) */
describe('끝난 판을 들고 다시 들어왔을 때', () => {
  it('0점이라고 하지 않고 시작 화면으로 돌린다', async () => {
    sessionStorage.setItem('game:prompt', JSON.stringify({ gameId: 'GONE', total: 5 }))
    server.use(
      http.get(`${API_BASE}/game/prompt/:gameId/quiz`, () =>
        HttpResponse.json(
          { code: 'GAME_FINISHED', message: '끝난 게임입니다.', traceId: 'mock', fields: [] },
          { status: 409 },
        ),
      ),
    )

    const user = userEvent.setup()
    renderWithProviders(<GamePromptPage />, { route: '/game/prompt' })

    // 두고 온 판으로 보이니 「이어하기」가 뜬다. 눌러야 끝난 판인 걸 안다
    await user.click(await screen.findByRole('button', { name: '이어하기' }, { timeout: 4000 }))

    expect(
      await screen.findByRole('button', { name: '시작하기' }, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.queryByText('0 / 5')).toBeNull()
    // 다음에 또 걸리지 않게 지운다
    expect(sessionStorage.getItem('game:prompt')).toBeNull()
  })

  /* 저장소만 지우면 모자란다.
   *
   * 판 번호는 `['game', kind, round]` 쿼리에도 들어 있고 그쪽은
   * `staleTime: Infinity` 다. 저장소를 비워도 캐시에 낡은 번호가 그대로
   * 남아서, 다시 「시작하기」를 눌러도 같은 번호로 또 끝난 게임을 받고
   * 곧바로 시작 화면으로 되돌아왔다 — **버튼이 먹통으로 보였다.** */
  it('끝난 판을 지운 뒤 시작하기를 누르면 새 판이 열린다', async () => {
    const user = userEvent.setup()
    sessionStorage.setItem('game:prompt', JSON.stringify({ gameId: 'GONE', total: 5 }))
    server.use(
      http.get(`${API_BASE}/game/prompt/:gameId/quiz`, ({ params }) =>
        params['gameId'] === 'GONE'
          ? HttpResponse.json(
              { code: 'GAME_FINISHED', message: '끝난 게임입니다.', traceId: 'mock', fields: [] },
              { status: 409 },
            )
          : undefined,
      ),
    )

    renderWithProviders(<GamePromptPage />, { route: '/game/prompt' })

    // 이어하기 → 끝난 판이라 시작 화면으로 되돌아온다 → 새로 시작
    await user.click(await screen.findByRole('button', { name: '이어하기' }, { timeout: 4000 }))
    await begin(user)

    expect(await screen.findByText(/1번째/, {}, { timeout: 4000 })).toBeInTheDocument()
  })
})

describe('SC-10 화면', () => {
  /* 전에는 「단서는 4자보다 길다」를 박아뒀었다. 그게 쉼표 조각을 통째로
     단서로 주던 시절의 규칙이라, **지문의 42% 가 물들어도 통과**했다.
     그 정도면 어디가 단서였는지가 아니라 지문 다시 읽기다. 규칙을 뒤집는다 */
  it('채점하면 단서를 짚는다 — 지문을 통째로 칠하지 않는다', async () => {
    const user = userEvent.setup()
    const { container } = renderWithProviders(<GamePromptPage />, { route: '/game/prompt' })
    await begin(user)

    await screen.findByText(/1번째/, {}, { timeout: 4000 })
    await user.click(screen.getAllByRole('button', { name: /고르기/ })[0]!)
    await screen.findByText(/정답!|아쉽네요!/, {}, { timeout: 4000 })

    await waitFor(() => expect(container.querySelectorAll('mark').length).toBeGreaterThan(0))

    const marks = [...container.querySelectorAll('mark')]
    const prompt = marks[0]!.closest('p')!.textContent!
    const painted = marks.reduce((n, m) => n + m.textContent!.length, 0)
    expect(painted / prompt.length).toBeLessThan(0.2)

    /* 짚은 낱말이 결과 줄에 칩으로 다시 나온다. 둘이 같은 말이어야 눈이
       「저기 저 말이었구나」로 이어진다 */
    for (const m of marks) {
      expect(screen.getAllByText(m.textContent!).length).toBeGreaterThan(1)
    }
  })

  /* 시험지가 아니라 게임으로 보여야 한다는 브리핑(2026-09-18).
     **겉모습은 테스트로 못 잡지만 장치가 붙어 있는지는 잡힌다** —
     보기가 A·B·C·D 로 불리고, 고르기 전에는 다음 버튼이 없고,
     고른 뒤에 정답 쪽에 표시가 붙는다. */
  it('보기를 A·B·C·D 로 부르고, 고르기 전에는 다음 버튼이 없다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GamePromptPage />, { route: '/game/prompt' })
    await begin(user)
    await screen.findByText(/1번째/, {}, { timeout: 4000 })

    for (const mark of ['A', 'B', 'C', 'D']) {
      expect(screen.getByRole('button', { name: `${mark} 고르기` })).toBeEnabled()
    }
    expect(screen.queryByRole('button', { name: /다음 문제|결과 보기/ })).toBeNull()

    await user.click(screen.getByRole('button', { name: 'A 고르기' }))
    await screen.findByText(/정답!|아쉽네요!/, {}, { timeout: 4000 })

    // 넷 다 잠기고 다음으로 가는 길이 열린다
    for (const mark of ['A', 'B', 'C', 'D']) {
      expect(screen.getByRole('button', { name: `${mark} 고르기` })).toBeDisabled()
    }
    expect(screen.getByRole('button', { name: /다음 문제|결과 보기/ })).toBeInTheDocument()
  })

  /* 진행과 점수를 계기판으로 보여준다. **읽어주는 기계에도 남아야 한다** —
     배지는 그림에 가까워서 진행 막대에 값을 실어 둔다 */
  it('진행 막대가 문제를 넘길수록 찬다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GamePromptPage />, { route: '/game/prompt' })
    await begin(user)
    await screen.findByText(/1번째/, {}, { timeout: 4000 })

    const bar = screen.getByRole('progressbar', { name: '진행' })
    expect(bar).toHaveAttribute('aria-valuenow', '0')

    await user.click(screen.getByRole('button', { name: 'A 고르기' }))
    await user.click(await screen.findByRole('button', { name: /다음 문제|결과 보기/ }))

    await screen.findByText(/2번째/, {}, { timeout: 4000 })
    expect(screen.getByRole('progressbar', { name: '진행' })).toHaveAttribute('aria-valuenow', '1')
  })

  it('끝까지 풀면 성적과 번 토큰을 보여주고 한 판 더를 준다', async () => {
    const user = userEvent.setup()
    renderWithProviders(<GamePromptPage />, { route: '/game/prompt' })
    await begin(user)

    await screen.findByText(/1번째/, {}, { timeout: 4000 })

    // 문제 수는 픽스처가 정한다. 다 풀릴 때까지 고르고 넘긴다.
    // 다음 문제가 도착하기 전에는 방금 답한 문제가 그대로 있으므로
    // **고를 수 있게 된 버튼**을 기다려야 한 문제를 두 번 넘기지 않는다
    for (let i = 0; i < 20; i++) {
      const ready = await waitFor(
        () => {
          const open = screen
            .queryAllByRole('button', { name: /고르기/ })
            .filter((b) => !(b as HTMLButtonElement).disabled)
          if (open.length === 0) throw new Error('아직 다음 문제가 안 왔다')
          return open
        },
        { timeout: 4000 },
      ).catch(() => null)
      if (!ready) break

      await user.click(ready[0]!)
      const next = await screen.findByRole(
        'button',
        { name: /다음 문제|결과 보기/ },
        { timeout: 4000 },
      )
      const last = next.textContent === '결과 보기'
      await user.click(next)
      if (last) break
    }

    expect(
      await screen.findByRole('button', { name: '한 판 더' }, { timeout: 4000 }),
    ).toBeInTheDocument()
    expect(screen.getByText(/토큰은 투표와 합산해/)).toBeInTheDocument()
  })
})
