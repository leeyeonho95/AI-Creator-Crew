import { describe, expect, it } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { CoachPanel } from '@/features/coach/ui/CoachPanel'
import { CoachToggle } from '@/features/coach/ui/CoachToggle'

/* AI 코칭 UI.
 *
 * **아직 mock 이다.** BE 프록시(`/api/coach/*`)가 붙기 전이라 고정 응답으로 돈다.
 * 그래서 여기서 지키는 것은 **흐름과 약속**이지 판정 정확도가 아니다.
 *
 * 특히 「꺼진 동안은 평소 화면과 같다」는 약속을 고정해 둔다 —
 * 스튜디오에 얹는 조건이 그거였다 (`docs/ai-coaching.md` §2).
 *
 * 되묻기는 **턴 단위**다. 한 카드에 기준 몇 개가 같이 펼쳐지고 「다음」으로 넘어간다.
 * 한 문항씩 주고받던 때의 테스트를 그대로 두면 안 된다 — 흐름이 다르다.
 */

const TIMEOUT = { timeout: 4000 }

/** 첫 입력을 보내고 첫 턴이 뜰 때까지 기다린다 */
async function startWith(user: ReturnType<typeof userEvent.setup>, text: string) {
  await user.type(screen.getByRole('textbox'), text)
  await user.click(screen.getByRole('button', { name: '보내기' }))
  return screen.findByText(/^턴 1 \//, {}, TIMEOUT)
}

describe('코칭 토글', () => {
  it('기본은 꺼져 있다', () => {
    render(<CoachToggle on={false} onChange={() => {}} />)
    expect(screen.getByRole('switch', { name: /AI 가이드/ })).toHaveAttribute(
      'aria-checked',
      'false',
    )
  })

  it('켜지면 켜졌다는 것이 글자로도 보인다', () => {
    /* 색만 바뀌면 토글이 먹었는지 모르고 다시 누르게 된다.
     **색에 의존하지 않는 신호**가 하나는 있어야 한다 */
    render(<CoachToggle on onChange={() => {}} />)
    const btn = screen.getByRole('switch', { name: /AI 가이드/ })
    expect(btn).toHaveAttribute('aria-checked', 'true')
    expect(btn).toHaveTextContent('켜짐')
  })
})

describe('코칭 대화', () => {
  it('켠 직후 시작됐다는 것을 알린다', () => {
    render(<CoachPanel onPrompt={() => {}} />)
    expect(screen.getByText('AI 가이드가 시작됐어요')).toBeInTheDocument()
    expect(screen.getByText('무엇을 만들고 싶으세요?')).toBeInTheDocument()
  })

  it('첫 입력을 받으면 한 턴에 여러 기준을 한 번에 묻는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    await startWith(user, '고양이')

    /* 첫 턴은 화풍·조명·배경이다. 화풍이 먼저인 이유는 사진인지 그림인지에 따라
       나머지 선택의 뜻이 달라지기 때문이다 */
    expect(screen.getByText('어떤 그림체로 만들까요?')).toBeInTheDocument()
    expect(screen.getByText('빛은 어떤 느낌인가요?')).toBeInTheDocument()
    expect(screen.getByText('어디에서 본 장면인가요?')).toBeInTheDocument()
  })

  it('한 턴에 세 개를 넘겨 묻지 않는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    await startWith(user, '고양이')

    /* 네 개부터는 아래 기준이 접혀서 「다음」만 누르고 지나가게 된다.
     **상한을 화면에 고정해 둔다** — 기준이 늘어도 한 턴은 세 개다 */
    expect(screen.getAllByRole('button', { name: '건너뛰기' })).toHaveLength(3)
  })

  it('이미 적은 것은 다시 묻지 않는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    /* 「노을」·「골목」이 들어 있으면 조명·배경이 채워져 그 둘을 안 묻는다.
       상세하게 쓴 사람에게 이미 말한 걸 또 묻는 게 가장 나쁘다 */
    await startWith(user, '노을 지는 골목의 여자')

    expect(screen.queryByText('빛은 어떤 느낌인가요?')).not.toBeInTheDocument()
    expect(screen.queryByText('어디에서 본 장면인가요?')).not.toBeInTheDocument()

    /* **말풍선이 아니라 머리줄에 남는다.** 안내문이 대화를 채우면 질문이 안 보인다 */
    const strip = screen.getByText('정해둔 것').parentElement as HTMLElement
    expect(strip).toHaveTextContent('조명 노을빛')
    expect(strip).toHaveTextContent('배경 좁은 골목')
  })

  it('안내는 말풍선으로 띄우지 않는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    /* 질문이 나오기도 전에 안내문이 대화를 채우면 정작 물어본 게 안 보인다.
     **정해진 것·남은 개수는 상태지 대화가 아니다** — 머리줄로 옮겼다 */
    await startWith(user, '노을 지는 골목의 여자')

    expect(screen.queryByText(/이미 적어주셔서/)).not.toBeInTheDocument()
    expect(screen.queryByText(/적어주신 말 안에 있어서/)).not.toBeInTheDocument()
    expect(screen.queryByText(/나눠 여쭤볼게요/)).not.toBeInTheDocument()
  })

  it('막연하게만 말한 것은 그 말을 되비추며 다시 묻는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    /* `level: 1` — 말은 했지만 방향이 없다. **채워진 걸로 치면 안 된다.**
       그렇다고 원래 질문을 그대로 띄우면 「아까 말했는데」가 된다 */
    await startWith(user, '분위기 있는 여자')

    /* 분위기는 마지막 묶음(3 분위기)에 있다. 몇 턴째인지는 묶음에 달렸으니
     **번호를 박지 않고** 나올 때까지 넘긴다 */
    for (let i = 0; i < 5; i += 1) {
      if (screen.queryByText(/지금은 「분위기 있게」 라고만/)) break
      const nextBtn = screen.queryByRole('button', { name: '다음' })
      if (!nextBtn) break
      await user.click(nextBtn)
      await waitFor(() => expect(screen.queryByText(/^턴 /)).toBeInTheDocument(), TIMEOUT)
    }

    /* **문구는 사전에서 온다.** 화면이 지어 쓰면 사전을 고쳐도 안 따라온다 */
    expect(
      await screen.findByText(
        /분위기를 더 정해볼까요\? 지금은 「분위기 있게」 라고만/,
        {},
        TIMEOUT,
      ),
    ).toBeInTheDocument()
  })

  it('주제가 사람이 아니면 묻는 것이 달라진다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    /* 서버가 카테고리를 판정해 기준을 갈라 준다 — 표정·의상은 인물에만,
       재질은 동물·사물·건축에만. **고양이에게 표정을 물으면 안 된다** */
    await startWith(user, '고양이')

    /* **무엇으로 봤는지는 말풍선으로 알린다.** 여기가 갈리면 묻는 것 자체가
       달라지므로, 잘못 잡았을 때 사용자가 알아챌 수 있어야 한다.
       「동물로」 — 받침이 ㄹ 이라 「으로」가 아니다 */
    expect(screen.getByText('동물로 보고 진행할게요.')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '다음' }))
    await screen.findByText(/^턴 2 \//, {}, TIMEOUT)

    expect(screen.getByText('무엇으로 만들어졌나요?')).toBeInTheDocument()
    expect(screen.queryByText('어떤 표정인가요?')).not.toBeInTheDocument()
    /* 선택지도 갈린다. 고양이에게 「기대선」을 보여주면 안 된다 */
    expect(screen.getByRole('button', { name: /부드러운 털/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /기대선/ })).not.toBeInTheDocument()
  })

  it('goes back to an earlier turn and keeps what was chosen there', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)
    await startWith(user, '고양이')

    /* 첫 턴에는 돌아갈 곳이 없다 */
    expect(screen.queryByRole('button', { name: '이전' })).not.toBeInTheDocument()

    const chip = screen.getByRole('button', { name: /수채화/ })
    await user.click(chip)
    await user.click(screen.getByRole('button', { name: '다음' }))
    await screen.findByText(/^턴 2 \//, {}, TIMEOUT)

    /* **「다음」을 누르면 그 카드가 사라져 돌아갈 길이 없었다.**
       세 번째 턴에서 첫 턴의 화풍을 바꾸려면 처음부터 다시 해야 했다 */
    await user.click(screen.getByRole('button', { name: '이전' }))
    await screen.findByText(/^턴 1 \//, {}, TIMEOUT)

    /* 고른 것은 지우지 않는다 — 지우면 돌아간 게 벌이 된다 */
    expect(screen.getByRole('button', { name: /수채화/ })).toHaveAttribute('aria-pressed', 'true')
  })

  it('주제 안에 이미 적은 것은 다시 묻지 않는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    /* 「잠자는 고양이」라고 썼는데 「어떤 자세인가요? 자는 · 뛰는」을 또 물으면
       쓴 걸 안 읽은 것으로 보인다.

       ⚠️ **서버는 이걸 안 걸러준다** — 실측해보니 `pose` 가 level 0 으로 온다.
          자세를 주제 문장에 통째로 넣고 축은 비워 둔다. 화면이 한 번 더 거른다 */
    await startWith(user, '잠자는 고양이')

    expect(screen.getByText('정해둔 것').parentElement).toHaveTextContent('자세 · 동작 자는')

    /* 마지막 턴까지 자세를 안 묻는지 본다 */
    for (let i = 0; i < 3; i += 1) {
      expect(screen.queryByText('어떤 자세나 동작인가요?')).not.toBeInTheDocument()
      const nextBtn = screen.queryByRole('button', { name: '다음' })
      if (!nextBtn) break
      await user.click(nextBtn)
      await screen.findByText(new RegExp(`^턴 ${i + 2} /`), {}, TIMEOUT)
    }
  })

  it('스튜디오에 쓰던 프롬프트를 채워두되 보내지는 않는다', () => {
    render(<CoachPanel initial="비 온 뒤 골목" onPrompt={() => {}} />)

    expect(screen.getByRole('textbox')).toHaveValue('비 온 뒤 골목')
    /* 자동으로 보내면 사용자 의도를 앞지른다. 첫 화면이 그대로 있어야 한다 */
    expect(screen.getByText('무엇을 만들고 싶으세요?')).toBeInTheDocument()
  })

  it('칩을 고르면 눌린 채로 남고 다시 누르면 취소된다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)
    await startWith(user, '고양이')

    const chip = screen.getByRole('button', { name: /수채화/ })
    /* **칩에는 한국어만 둔다.** 영어와 「검증됨」(✓)을 같이 얹었더니 칩마다 두
       줄이 되어 고르는 일보다 읽는 일이 많아졌다. 영어는 끝에 완성된
       프롬프트로 한 번에 보여준다 — `만들어진 프롬프트` 카드가 그 자리다 */
    expect(chip).not.toHaveTextContent('✓')
    expect(chip).not.toHaveTextContent('watercolour painting')

    await user.click(chip)
    expect(chip).toHaveAttribute('aria-pressed', 'true')

    /* **되돌릴 수 있어야 한다.** 한 문항씩 주고받던 때는 잘못 누르면 끝이었다 */
    await user.click(chip)
    expect(chip).toHaveAttribute('aria-pressed', 'false')
  })

  it('같은 기준에서는 하나만 남는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)
    await startWith(user, '고양이')

    const water = screen.getByRole('button', { name: /수채화/ })
    const photo = screen.getByRole('button', { name: /^사진/ })
    await user.click(water)
    await user.click(photo)

    expect(photo).toHaveAttribute('aria-pressed', 'true')
    expect(water).toHaveAttribute('aria-pressed', 'false')
  })

  it('사전에 없는 표현은 직접 적어 살릴 수 있다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)
    await startWith(user, '고양이')

    /* 칩만 있으면 사용자 머릿속 표현에서 막힌다. 직접 쓴 말은 서버가
       「사전 밖이지만 방향은 있다」로 구제해 살려준다 */
    await user.click(screen.getAllByRole('button', { name: '직접 적기' })[0])
    await user.type(screen.getByRole('textbox', { name: '화풍 직접 적기' }), '동양화 느낌{Enter}')

    expect(await screen.findByText(/「동양화 느낌」 로 넣을게요/, {}, TIMEOUT)).toBeInTheDocument()
  })

  it('프롬프트로 못 고치는 것은 되묻지 않고 알린다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)
    await startWith(user, '사람 손')

    await user.click(screen.getAllByRole('button', { name: '직접 적기' })[0])
    await user.type(
      screen.getByRole('textbox', { name: '화풍 직접 적기' }),
      '손가락이 이상해요{Enter}',
    )

    /* 고칠 수 있는 것처럼 되묻는 쪽이 못 고친다고 말하는 것보다 해롭다 */
    expect(
      await screen.findByText(/문장으로 고치기 어려운 편이에요/, {}, TIMEOUT),
    ).toBeInTheDocument()
  })

  it('다음을 누르면 고른 것이 남고 다음 턴으로 넘어간다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)
    await startWith(user, '고양이')

    await user.click(screen.getByRole('button', { name: /수채화/ }))
    await user.click(screen.getByRole('button', { name: '다음' }))

    expect(await screen.findByText(/^턴 2 \//, {}, TIMEOUT)).toBeInTheDocument()
    /* 넘어간 뒤에도 무엇을 골랐는지 남아야 한다 */
    expect(screen.getByText(/화풍 수채화/)).toBeInTheDocument()
  })

  it('이대로 만들기로 남은 턴을 건너뛸 수 있다', async () => {
    const user = userEvent.setup()
    let handed = ''
    render(<CoachPanel onPrompt={(v) => (handed = v)} />)
    await startWith(user, '고양이')

    /* **끝까지 답할 마음이 없는 사람을 붙잡아 두지 않는다** */
    await user.click(screen.getByRole('button', { name: '이대로 만들기' }))

    expect(
      await screen.findByRole('button', { name: '이 프롬프트로 만들기' }, { timeout: 6000 }),
    ).toBeInTheDocument()
    /* **코칭을 꺼도 결과가 남아야** 한다. 대화가 통째로 사라지면 헛수고가 된다 */
    await waitFor(() => expect(handed).not.toBe(''))
  })

  it('끝까지 가면 고른 것이 프롬프트에 들어간다', async () => {
    const user = userEvent.setup()
    let handed = ''
    render(<CoachPanel onPrompt={(v) => (handed = v)} />)
    await startWith(user, '고양이')

    await user.click(screen.getByRole('button', { name: /수채화/ }))

    /* 마지막 턴에서는 「다음」이 「프롬프트 만들기」가 된다. 같은 자리에 같은 뜻의
       버튼이 둘 있으면 어느 쪽이 끝인지 알 수 없다 */
    for (let i = 0; i < 5; i += 1) {
      const nextBtn = screen.queryByRole('button', { name: '다음' })
      if (!nextBtn) break
      await user.click(nextBtn)
      await waitFor(() => {
        const card = screen.queryByText(/^턴 \d+ \//)
        expect(card === null || !card.textContent?.includes(`턴 ${i + 1} /`)).toBe(true)
      }, TIMEOUT)
    }
    await user.click(await screen.findByRole('button', { name: '프롬프트 만들기' }, TIMEOUT))

    await waitFor(() => expect(handed).toContain('watercolour'), { timeout: 6000 })

    /* 만들어진 프롬프트를 화면에서도 확인할 수 있어야 한다 */
    /* 제목과 복사 버튼이 한 줄로 묶여 있어 프롬프트는 **카드 기준**으로 찾는다 */
    const built = await screen.findByText(/만들어진 프롬프트/, {}, TIMEOUT)
    const card = built.parentElement?.parentElement as HTMLElement
    expect(within(card).getByText(/watercolour/)).toBeInTheDocument()
  })

  it('puts English in the prompt when the word is not in the dictionary', async () => {
    /* **한국어가 프롬프트에 실리면 안 된다.**
     *
     * 서버가 「이미 말한 것은 다시 묻지 않는다」로 바뀌면서 사전 밖 값(「사무실」)도
     * level 2 로 내려오게 됐다. 그런데 화면이 그걸 `{ extra: value_ko }` 로 넣어서
     * `A photograph of ..., 사무실, ...` 이 나갔다 — SDXL 은 그걸 그대로 토큰으로
     * 먹는다. 이제는 서버가 같이 준 `value_en` 을 쓴다 (2026-09-23) */
    const user = userEvent.setup()
    let handed = ''
    render(<CoachPanel onPrompt={(v) => (handed = v)} />)
    await startWith(user, '사무실에서 일하는 남자')

    await user.click(screen.getByRole('button', { name: '이대로 만들기' }))
    await waitFor(() => expect(handed).not.toBe(''), { timeout: 6000 })

    expect(handed).toContain('in an office')
    expect(handed).not.toContain('사무실')
    expect(handed).not.toMatch(/[가-힣]/)
  })

  it('copies the built prompt to the clipboard', async () => {
    /* **다른 도구에 붙여 넣으려고 만든다.** 문장이 길어서 손으로 못 옮긴다 */
    /* `userEvent.setup()` 이 `navigator.clipboard` 를 대신 깔아준다 —
       jsdom 에는 원래 없고, getter 라 직접 대입도 안 된다 */
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)
    await startWith(user, '고양이')
    await user.click(screen.getByRole('button', { name: '이대로 만들기' }))

    const copy = await screen.findByRole('button', { name: '복사' }, { timeout: 6000 })
    await user.click(copy)

    expect(await navigator.clipboard.readText()).toContain('A photograph of a cat')
    expect(await screen.findByRole('button', { name: '복사했어요' })).toBeInTheDocument()
  })

  it('rewrites the subject when a count is chosen', async () => {
    /* **개수는 주어를 다시 옮겨야 반영된다.**
     *
     * 조립기는 개수를 문장에 따로 안 넣는다 — 주어가 이미 말하기 때문이다.
     * 그래서 주어를 복수로 안 바꾸면 「둘」을 골라도 프롬프트는 단수인 채로
     * 남는다. `subjectCount` 가 만들어져 있었는데 **아무도 안 불렀다** (2026-09-23) */
    const user = userEvent.setup()
    let handed = ''
    render(<CoachPanel onPrompt={(v) => (handed = v)} />)
    await startWith(user, '고양이')

    /* 개수는 둘째 묶음(구도)에 있다. 나올 때까지 넘긴다 */
    for (let i = 0; i < 5; i += 1) {
      if (screen.queryByRole('button', { name: '둘' })) break
      const next = screen.queryByRole('button', { name: '다음' })
      if (!next) break
      await user.click(next)
      await waitFor(() => expect(screen.queryByRole('button', { name: '다음' })).toBeTruthy(), {
        timeout: 3000,
      }).catch(() => {})
    }

    await user.click(await screen.findByRole('button', { name: '둘' }, TIMEOUT))
    await user.click(screen.getByRole('button', { name: '이대로 만들기' }))
    await waitFor(() => expect(handed).not.toBe(''), { timeout: 6000 })

    expect(handed).toContain('two')
  })
})

describe('동작과 보는 거리', () => {
  /* **동작은 작은 영역에서 일어난다.** 얼굴과 그릇 사이 몇십 픽셀이다.
     멀리 잡으면 물리적으로 안 보인다 — 「밥 먹는 고양이」를 중간 거리로 뽑으면
     밥그릇은 그려지는데 먹지는 않았다. 클로즈업에서는 뚜렷했다
     (2026-09-26 화면 확인).

     **막지는 않는다.** 넓게 찍고 싶을 수도 있다. 말해주고 고르게 한다. */

  /** 「보는 거리」 질문이 뜰 때까지 「다음」을 누른다 */
  async function untilShot(user: ReturnType<typeof userEvent.setup>) {
    for (let i = 0; i < 8; i += 1) {
      if (screen.queryByText('얼마나 가까이서 본 장면인가요?')) return
      const next = screen.queryByRole('button', { name: '다음' })
      if (!next) break
      await user.click(next)
    }
    throw new Error('보는 거리 질문이 안 나왔다')
  }

  it('동작이 있으면 거리를 고르기 전에 알린다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    await startWith(user, '밥 먹는 고양이')
    await untilShot(user)

    expect(screen.getByText(/동작이 들어 있어요/)).toBeInTheDocument()
    /* 어느 것이 가까운 거리인지 글자로만 말하면 찾아야 한다 */
    expect(screen.getAllByText('추천')).toHaveLength(2) // 얼굴 클로즈업 · 접사
  }, 20000)

  it('동작이 없으면 아무 말도 하지 않는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    await startWith(user, '고양이')
    await untilShot(user)

    expect(screen.queryByText(/동작이 들어 있어요/)).not.toBeInTheDocument()
    expect(screen.queryByText('추천')).not.toBeInTheDocument()
  }, 20000)
})

describe('주인공 되묻기', () => {
  it('첫 턴을 막지 않고, 준비되면 다음 턴으로 끼운다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    /* **첫 화면이 먼저 뜬다.** 주제가 제일 중요하다고 맨 앞에서 기다리게 하면
       LLM 한 번만큼 첫 화면이 늦어진다. 고르는 동안 뒤에서 받아둔다 */
    await startWith(user, '고양이')
    expect(screen.getByText('어떤 그림체로 만들까요?')).toBeInTheDocument()
    expect(screen.queryByText('어떤 고양이인가요?')).not.toBeInTheDocument()

    /* 받아오면 턴이 하나 늘어난다 */
    await waitFor(() => expect(screen.getByText(/^턴 1 \/ 6/)).toBeInTheDocument(), TIMEOUT)

    await user.click(screen.getByRole('button', { name: '다음' }))
    expect(await screen.findByText('어떤 고양이인가요?', {}, TIMEOUT)).toBeInTheDocument()
  })

  it('고르면 주제가 통째로 바뀐다', async () => {
    const user = userEvent.setup()
    let handed = ''
    render(<CoachPanel onPrompt={(v) => (handed = v)} />)

    await startWith(user, '고양이')
    await waitFor(() => expect(screen.getByText(/^턴 1 \/ 6/)).toBeInTheDocument(), TIMEOUT)
    await user.click(screen.getByRole('button', { name: '다음' }))
    await screen.findByText('어떤 고양이인가요?', {}, TIMEOUT)

    /* 선택지의 영어는 **조각이 아니라 완성된 주제**다 — 「샴」이 아니라 a siamese cat.
       그래서 고른 뒤에 서버를 또 부르지 않아도 된다 */
    const siamese = screen.getByRole('button', { name: /샴/ })
    await user.click(siamese)

    /* **고른 것이 화면에도 보여야 한다.**
     *
     * 주제는 `chosen` 에 `{value_en, value_ko}` 로 들어가는데 다른 기준은 `{entry}` 다.
     * 화면이 `entry.ko` 로만 비교하는 바람에 **눌러도 칩이 안 켜졌다** — 상태는
     * 바뀌는데 화면이 그대로라 「선택이 안 된다」로 보였다 (2026-09-26) */
    expect(siamese).toHaveAttribute('aria-pressed', 'true')

    await user.click(screen.getByRole('button', { name: '이대로 만들기' }))
    await waitFor(() => expect(handed).toContain('a siamese cat'), { timeout: 6000 })
  })

  it('shows the subject chip as unpressed until it is picked', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    await startWith(user, '고양이')
    await waitFor(() => expect(screen.getByText(/^턴 1 \/ 6/)).toBeInTheDocument(), TIMEOUT)
    await user.click(screen.getByRole('button', { name: '다음' }))
    await screen.findByText('어떤 고양이인가요?', {}, TIMEOUT)

    /* 고르기 전에는 꺼져 있어야 한다. 늘 켜져 있으면 「켜짐」이 뜻을 잃는다 */
    expect(screen.getByRole('button', { name: /샴/ })).toHaveAttribute('aria-pressed', 'false')
  })

  it('주제는 비워둘 수 없다 — 「그대로 둘게요」는 원래 주제로 돌린다', async () => {
    const user = userEvent.setup()
    let handed = ''
    render(<CoachPanel onPrompt={(v) => (handed = v)} />)

    await startWith(user, '고양이')
    await waitFor(() => expect(screen.getByText(/^턴 1 \/ 6/)).toBeInTheDocument(), TIMEOUT)
    await user.click(screen.getByRole('button', { name: '다음' }))
    await screen.findByText('어떤 고양이인가요?', {}, TIMEOUT)

    /* 건너뛰기로 비워두면 **주인공 없는 문장**이 나간다. 그래서 되돌리기만 한다 */
    await user.click(screen.getByRole('button', { name: '그대로 둘게요' }))
    await user.click(screen.getByRole('button', { name: '이대로 만들기' }))

    await waitFor(() => expect(handed).not.toBe(''), { timeout: 6000 })
    expect(handed).toContain('a cat')
  })

  it('이미 구체적이면 안 묻는다', async () => {
    const user = userEvent.setup()
    render(<CoachPanel onPrompt={() => {}} />)

    await startWith(user, '창가에 앉은 샴 고양이')
    /* 턴이 늘지 않는다 — 서버가 needed:false 를 준다 */
    await new Promise((r) => setTimeout(r, 1200))
    expect(screen.queryByText(/어떤 고양이인가요/)).not.toBeInTheDocument()
  })
})
