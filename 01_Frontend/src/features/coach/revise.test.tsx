import { describe, expect, it } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { CoachPanel } from '@/features/coach/ui/CoachPanel'
import type { Shot } from '@/features/coach/model/useRevise'

/* AI 가이드 — 만든 뒤 고쳐가기.
 *
 * 프로토타입의 `stage0` ~ `applyChange` 를 옮긴 부분이다.
 * **여기가 가이드의 값이다** — 프롬프트를 한 번 만들어주는 것까지는 번역기도 한다.
 *
 * 여기서 지키는 것은 설계에서 온 규칙 셋이다.
 *   ① 운과 문장을 **먼저 가른다**
 *   ② 한 번에 **두 곳까지만** 바꾼다
 *   ③ 바꾼 뒤 **이전과 지금을 나란히** 놓는다
 *
 * 생성은 페이지가 한다. 여기서는 `shots` 를 직접 넣어 그 자리를 대신한다 —
 * 지갑·토큰·폴링까지 끌고 오면 무엇을 검사하는 테스트인지 알 수 없게 된다.
 */

const TIMEOUT = { timeout: 4000 }

/** 시드까지 들고 있다. **지정해서 바꿀 때 이게 물려가야** 한다 */
const SHOT = (n: number): Shot => ({
  workId: `w${n}`,
  url: `/shot${n}.webp`,
  seed: 1000 + n,
  prompt: `EN(prompt ${n})`,
})

/** 되묻기를 건너뛰고 프롬프트까지 만든 상태로 간다 */
async function buildPrompt(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByRole('textbox'), '고양이')
  await user.click(screen.getByRole('button', { name: '보내기' }))
  await screen.findByText(/^턴 1 \//, {}, TIMEOUT)
  await user.click(screen.getByRole('button', { name: '이대로 만들기' }))
  await screen.findByRole('button', { name: '이 프롬프트로 만들기' }, TIMEOUT)
}

/** 프롬프트를 만들고 한 장 받은 상태까지. 고쳐가기는 그 뒤의 이야기다 */
async function renderWithShot() {
  const user = userEvent.setup()
  /* **횟수까지 센다.** 지정 변경도 한 장이 되면서 `count` 만으로는 첫 생성과
     구분이 안 된다 — 기다리는 시늉만 하고 지나가는 테스트가 된다 */
  const sent: { prompt: string; count: number; seed?: number }[] = []
  let handed = ''
  const props = (shots: Shot[]) => ({
    onPrompt: (v: string) => {
      handed = v
    },
    shots,
    genBusy: false,
    onGenerate: (prompt: string, count: number, seed?: number) => {
      sent.push({ prompt, count, seed })
    },
  })

  const view = render(<CoachPanel {...props([])} />)
  await buildPrompt(user)
  await user.click(screen.getByRole('button', { name: '이 프롬프트로 만들기' }))

  /** 페이지가 그림을 돌려준 것처럼 다시 그린다 */
  const deliver = (shots: Shot[]) => view.rerender(<CoachPanel {...props(shots)} />)

  deliver([SHOT(1)])
  await screen.findByRole('button', { name: '고치고 싶어요' }, TIMEOUT)
  return { user, deliver, sent, handed: () => handed }
}

/** 화풍을 수채화로 바꿔 한 장 받는 데까지 */
async function swapStyle(user: ReturnType<typeof userEvent.setup>, sent: unknown[]) {
  await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
  await user.click(screen.getByRole('button', { name: /문장 고치기/ }))
  const style = screen.getAllByRole('button').find((b) => b.textContent?.startsWith('화풍'))
  await user.click(style!)
  await user.click(screen.getByRole('button', { name: '선택한 곳 바꾸기' }))
  await user.click(await screen.findByRole('button', { name: /수채화/ }, TIMEOUT))
  const before = sent.length
  await user.click(screen.getByRole('button', { name: '이걸로 바꿔서 만들기' }))
  await waitFor(() => expect(sent.length).toBe(before + 1), TIMEOUT)
}

describe('AI 가이드 — 만든 뒤 고쳐가기', () => {
  it('fetches the dictionary and still shows the shot', async () => {
    /* **가이드를 껐다 켜면** `useCoach` 는 새로 시작하는데(사전도 없다) `shots` 는
       페이지가 들고 있어 살아남는다.
       처음에는 그럴 때 고쳐가기를 아예 안 열게 했는데, 그러면 **그림까지 안 보였다** —
       서버는 만들었고 화면까지 왔는데 아무것도 안 뜨는 상태가 됐다 (2026-09-26).
       이제는 사전을 받아오고, 받아오면 정상으로 이어진다.
       여기서는 첫 입력을 하지 않아 사전이 없는 상태를 그대로 만든다 */
    render(<CoachPanel onPrompt={() => {}} shots={[SHOT(1)]} genBusy={false} />)

    expect(
      await screen.findByRole('button', { name: '고치고 싶어요' }, TIMEOUT),
    ).toBeInTheDocument()
  })

  it('한 장 나오면 고를지 고칠지부터 묻는다', async () => {
    await renderWithShot()

    /* **이름이 하는 일을 말해야 한다.** 전에는 「이 그림으로 할게요」였는데,
       눌러도 어디로 가는지가 이름에 없었다 (2026-09-23) */
    expect(screen.getByRole('button', { name: '이 그림으로 작품 올리기' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '고치고 싶어요' })).toBeInTheDocument()
  })

  it('shows the prompt of each image when it is clicked', async () => {
    /* **만들고 나면 문장을 볼 자리가 없었다.** 고쳐가는 동안 문장이 계속 바뀌는데
       카드 아래에 하나만 두면 어느 그림의 것인지 알 수 없다 (2026-09-26) */
    const { user } = await renderWithShot()

    expect(screen.queryByText('이 그림의 프롬프트')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /만든 그림/ }))

    expect(screen.getByText('이 그림의 프롬프트')).toBeInTheDocument()
    expect(screen.getByText(SHOT(1).prompt!)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '복사' })).toBeInTheDocument()
  })

  it('leaves an image without a prompt as a plain image', async () => {
    /* 눌러도 아무 일 없는 버튼은 고장으로 보인다 */
    const { deliver } = await renderWithShot()
    deliver([{ workId: 'w9', url: '/shot9.webp' }])

    await waitFor(() =>
      expect(screen.queryByRole('button', { name: /만든 그림/ })).not.toBeInTheDocument(),
    )
  })

  it('그림마다 저장을 내놓는다', async () => {
    await renderWithShot()

    /* 만든 그림을 가져갈 방법이 화면에 없으면 「올리기」 말고는 길이 없다 */
    expect(screen.getByRole('button', { name: '저장' })).toBeInTheDocument()
  })

  it('문장을 고치기 전에 시드 탓인지 문장 탓인지를 먼저 가른다', async () => {
    const { user } = await renderWithShot()
    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))

    /* **이 갈림길이 이 루프의 출발점이다.** 같은 문장으로도 결과는 매번 달라서,
       여럿을 안 보고 문장부터 고치면 시드 탓이었던 걸 문장 탓으로 배운다 */
    expect(screen.getByText('두 가지 길이 있어요')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /같은 문장으로 2장 더/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /문장 고치기/ })).toBeInTheDocument()

    /* **왜 달라지는지를 말해야** 같은 문장으로 더 뽑는 이유가 설명된다.
       「운」이라고만 하면 결과를 부를 뿐 원인이 안 보인다 */
    expect(screen.getByText(/그림이 시작되는 난수/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /시드만 바꿉니다/ })).toBeInTheDocument()
  })

  it('「같은 문장으로 더」는 같은 문장으로 두 장을 부탁한다', async () => {
    const { user, sent } = await renderWithShot()
    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))

    await user.click(screen.getByRole('button', { name: /같은 문장으로 2장 더/ }))

    /* 문장은 그대로여야 한다. 바뀌면 비교가 성립하지 않는다.
       **기준은 그림이 들고 있는 문장이다** — 가이드의 `prompt` 가 아니다.
       고쳐가기는 `shots` 만 보고 열려서, 가이드를 껐다 켜면 그쪽이 비어 있다
       (2026-09-26). 실서버에서는 둘이 같은 값이고, 여기서는 그림에 심어둔
       `EN(prompt 1)` 로 **어느 쪽을 읽는지**가 드러난다 */
    expect(sent[1]!.prompt).toBe(SHOT(1).prompt)
    expect(sent[1]!.count).toBe(2)

    /* **시드는 일부러 안 준다.** 흔드는 게 이 기능의 목적이다 —
       고정해 버리면 같은 그림이 두 장 나와서 「운인가 문장인가」를 못 가른다 */
    expect(sent[1]!.seed).toBeUndefined()
  })

  it('그림만 남은 채로 열려도 그 그림의 문장으로 더 만든다', async () => {
    /* **고쳐가기는 `shots` 만 보고 열린다.** 가이드를 껐다 켜면 그림은 페이지에
       남는데 `useCoach` 는 새로 시작해 `prompt` 가 빈다. 전에는 그 상태로
       「2장 더」를 누르면 **빈 문장이 나가 422 로 죽었다** — 화면에는
       「만들지 못했습니다」만 뜨고 토큰만 헛걸음했다 (2026-09-26 화면 확인).

       문장은 그림이 들고 있다. 시드를 그림에서 꺼내 쓰는 것과 같은 자리다. */
    const user = userEvent.setup()
    const sent: { prompt: string; count: number }[] = []
    render(
      <CoachPanel
        shots={[SHOT(1)]}
        genBusy={false}
        onPrompt={() => {}}
        onGenerate={(prompt: string, count: number) => {
          sent.push({ prompt, count })
        }}
      />,
    )

    /* 되묻기를 한 번도 안 거친 채로 고쳐가기가 열린다 */
    await user.click(await screen.findByRole('button', { name: '고치고 싶어요' }, TIMEOUT))
    await user.click(screen.getByRole('button', { name: /같은 문장으로 2장 더/ }))

    expect(sent).toHaveLength(1)
    expect(sent[0]!.prompt).toBe(SHOT(1).prompt)
    expect(sent[0]!.count).toBe(2)
  })

  it('문장이 없으면 아예 내보내지 않는다', async () => {
    /* 빈 문장은 서버가 422 로 되돌려 보내는데 화면에는 「만들지 못했습니다」만
       뜬다. **왜 못 만들었는지 알 길이 없고** 토큰만 오간다 */
    const user = userEvent.setup()
    const sent: unknown[] = []
    render(
      <CoachPanel
        shots={[{ workId: 'w9', url: '/shot9.webp' }]}
        genBusy={false}
        onPrompt={() => {}}
        onGenerate={(prompt: string) => {
          sent.push(prompt)
        }}
      />,
    )

    await user.click(await screen.findByRole('button', { name: '고치고 싶어요' }, TIMEOUT))
    await user.click(screen.getByRole('button', { name: /같은 문장으로 2장 더/ }))

    expect(sent).toHaveLength(0)
  })

  it('한 장씩 도착해도 같은 그림이 두 번 걸리지 않는다', async () => {
    /* 「2장 더」는 **한 장씩** 만든다. 그래서 `shots` 가 자라는 동안 받는 쪽이
       여러 번 불리고, 부르는 자리가 `[...baseSet, ...shots]` 로 합치는 바람에
       앞선 장이 두 번 담겼다 — 화면에 같은 그림이 나란히 떴다 (2026-09-26). */
    const { user, deliver } = await renderWithShot()
    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
    await user.click(screen.getByRole('button', { name: /같은 문장으로 2장 더/ }))

    deliver([SHOT(2)]) // 첫 장
    deliver([SHOT(2), SHOT(3)]) // 둘째 장까지

    /* 기준 1장 + 새로 만든 2장 = 3장. 4장이면 하나가 겹친 것이다 */
    await waitFor(() => expect(screen.getAllByRole('button', { name: '저장' })).toHaveLength(3))
  })

  it('지난 라운드가 대화에 남는다', async () => {
    /* **그림이 페이지 상태로만 있어서 다음 배치를 시작하면 사라졌다.**
       두 장을 보고 고치고 나면 앞의 것이 화면에서 없어져, 무엇에서 무엇으로
       왔는지 되짚을 수가 없었다 (2026-09-26 요청).

       지금 라운드는 카드에만 두고 **지난 라운드만** 대화에 쌓는다 —
       둘 다 그리면 같은 그림이 두 번 보인다 */
    const { user, deliver } = await renderWithShot()

    /* 아직 한 라운드뿐이라 대화에는 아무것도 안 쌓인다 */
    expect(screen.queryByText('이때 만든 그림이에요')).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
    await user.click(screen.getByRole('button', { name: /같은 문장으로 2장 더/ }))
    deliver([SHOT(2), SHOT(3)])

    /* 새 라운드로 넘어가면서 앞 라운드가 대화로 내려갔다 */
    expect(await screen.findByText('이때 만든 그림이에요', {}, TIMEOUT)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '이 그림으로 고치기' })).toBeInTheDocument()
  })

  it('대화에 남은 그림은 한 번에 하나만 프롬프트를 펼친다', async () => {
    /* 프롬프트가 그림 칸 폭(112px)에 갇혀 **한 낱말씩 세로로 말려 내려갔다**
       (2026-09-26 화면 확인). 줄이 「어느 것을 펼쳤나」를 들고 있다가 그림 아래에
       가로로 펼친다 — 그래서 여럿을 동시에 펼칠 수는 없다 */
    const { user, deliver } = await renderWithShot()
    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
    await user.click(screen.getByRole('button', { name: /같은 문장으로 2장 더/ }))
    deliver([SHOT(2), SHOT(3)])
    await screen.findByText('이때 만든 그림이에요', {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: `만든 그림 ${SHOT(1).workId}` }))
    expect(screen.getByText(SHOT(1).prompt!)).toBeInTheDocument()

    /* 다시 누르면 접힌다 */
    await user.click(screen.getByRole('button', { name: `만든 그림 ${SHOT(1).workId}` }))
    expect(screen.queryByText(SHOT(1).prompt!)).not.toBeInTheDocument()
  }, 20000)

  it('지난 그림을 기준으로 삼으면 그때 문장까지 돌아온다', async () => {
    /* ⚠️ **그림만 되돌리면 어긋난다.** 고쳐가기는 그림이 아니라 그때 정해진 것을
       바탕으로 문장을 다시 조립한다. 그림은 1라운드인데 정해진 것이 3라운드면
       「고친 곳만 달라졌다」가 깨진다 (`Msg.snap`). */
    const { user, deliver, handed } = await renderWithShot()

    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
    await user.click(screen.getByRole('button', { name: /같은 문장으로 2장 더/ }))
    deliver([SHOT(2), SHOT(3)])
    await screen.findByText('이때 만든 그림이에요', {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: '이 그림으로 고치기' }))

    /* 스튜디오 입력줄도 그 그림의 문장으로 돌아간다 —
       화면에 보이는 그림과 문장이 어긋나면 안 된다 */
    await waitFor(() => expect(handed()).toBe(SHOT(1).prompt), TIMEOUT)
    /* 기준이 한 장으로 좁혀져 바로 「어디를 바꿀까」로 간다 */
    expect(await screen.findByText(/어디를 바꿔볼까요/, {}, TIMEOUT)).toBeInTheDocument()
  })

  it('화풍을 바꾸면 구도까지 바뀐다고 미리 말한다', async () => {
    /* ⚠️ **시드를 물려준다고 「바꾼 것만 달라진다」가 되지는 않는다.**
       전에는 「달라진 건 바꾼 항목 때문입니다」라고만 적었는데, 그게
       「바꾼 것만 달라진다」로 읽혀서 화풍만 바꿨는데 구도가 달라지면
       고장으로 보였다 (2026-09-26 화면 확인).

       시드가 고정하는 건 출발 노이즈뿐이고, 어디로 걸어갈지는 문장이 정한다.
       **「화풍은 국소 수정이 아니다」는 가이드가 가르칠 거리다.** 숨기지 않는다 */
    const { user, deliver, sent } = await renderWithShot()
    await swapStyle(user, sent)
    deliver([SHOT(2)])

    expect(await screen.findByText(/구도까지 달라지는 것이/, {}, TIMEOUT)).toBeInTheDocument()
    expect(screen.queryByText(/달라진 건 바꾼 항목 때문입니다/)).not.toBeInTheDocument()
  }, 20000)

  it('비교에서 바꾼 그림을 안고 이어 고칠 수 있다', async () => {
    /* **여기가 막혀 있었다.** 비교 화면의 「다른 곳도 바꿔보기」는 이름과 달리
       방금 바꾼 것을 **버리고** 이전으로 돌아갔다 — 화풍을 바꾼 뒤 구도도
       바꾸려 하면 화풍이 사라졌다 (2026-09-26 화면 확인).

       이제 두 그림 옆에서 어디서 이어갈지 고른다. 「지금」을 고르면 바꾼 것이
       `chosen` 에 얹히고 문장도 갈아 끼워진 채 다음 바꿀 곳으로 간다. */
    const { user, deliver, sent, handed } = await renderWithShot()
    await swapStyle(user, sent)
    deliver([SHOT(2)])
    await screen.findByText(/만 바꿨어요/, {}, TIMEOUT)

    const rows = screen.getAllByRole('button', { name: /이 그림에서\s*이어 고치기/ })
    expect(rows).toHaveLength(2) // 이전 · 지금

    await user.click(rows[1]!) // 「지금」
    expect(await screen.findByText(/어디를 바꿔볼까요/, {}, TIMEOUT)).toBeInTheDocument()

    /* **바꾼 문장이 살아 있어야 한다.** 이전 문장으로 돌아가면 화풍이 사라진 것이다 */
    await waitFor(() => expect(handed()).toContain('watercolour'), TIMEOUT)
    /* 단계를 여럿 거쳐서 기본 5초로는 모자란다 */
  }, 20000)

  it('고칠 수 있는 모델이면 기준 그림을 같이 보낸다', async () => {
    /* **시드 고정으로는 구도가 안 남았다.** 화풍만 바꿔도 통째로 달라졌다
       (2026-09-26 실측). 그 그림을 고치면 구도가 남는다.

       ⚠️ **그림이 아니라 id 를 넘긴다.** 전에는 여기서 `toBase64` 로 바이트를 떠서
          넘겼는데, 그러면 수 MB 가 Spring 과 RabbitMQ 를 지나간다. 서버가 id 를
          저장 키로 바꿔 05_ML 이 MinIO 에서 직접 꺼낸다.

       그때는 시드를 안 보낸다 — 이 모델에는 시드가 아예 없다. */
    const user = userEvent.setup()
    const sent: { prompt: string; seed?: number; base?: Shot }[] = []
    const props = (shots: Shot[]) => ({
      onPrompt: () => {},
      shots,
      genBusy: false,
      canEdit: true,
      onGenerate: (prompt: string, _n: number, seed?: number, base?: Shot) => {
        sent.push({ prompt, seed, base })
      },
    })
    const view = render(<CoachPanel {...props([])} />)
    await buildPrompt(user)
    await user.click(screen.getByRole('button', { name: '이 프롬프트로 만들기' }))
    view.rerender(
      <CoachPanel
        {...props([{ workId: 'w1', url: 'data:image/png;base64,QUJD', prompt: 'EN(1)' }])}
      />,
    )
    await screen.findByRole('button', { name: '고치고 싶어요' }, TIMEOUT)

    await swapStyle(user, sent)

    expect(sent[1]!.base?.workId).toBe('w1')
    expect(sent[1]!.seed).toBeUndefined()
  }, 20000)

  it('못 고치는 모델이면 예전처럼 시드만 물려준다', async () => {
    /* 보내봐야 서버가 「새로 그렸습니다」 경고를 달고 새 그림을 준다.
       괜히 수 MB 를 나를 이유가 없다 */
    const { user, sent } = await renderWithShot()
    await swapStyle(user, sent)

    expect(sent[1]!.seed).toBe(1001)
  })

  it('carries the base image seed into a targeted change', async () => {
    /* **이게 「고친 곳만 달라졌다」의 전부다.**
     *
     * 시드가 새로 뽑히면 화풍만 바꿔도 구도·인물·배경이 통째로 달라져서,
     * 무엇 때문에 달라졌는지 가릴 수가 없다. 전에는 `startBatch` 가 시드를
     * 아예 안 실어 보냈다 (2026-09-23) */
    const { user, sent } = await renderWithShot()

    await swapStyle(user, sent)

    /* 기준 그림은 `SHOT(1)` 이고 그 시드는 1001 이다 */
    expect(sent[1]!.seed).toBe(1001)
  })

  it('falls back to a random seed when the base image has none', async () => {
    /* 옛 서버는 시드를 안 준다. 그때도 죽지 않고 예전처럼 무작위로 간다 */
    const { user, deliver, sent } = await renderWithShot()
    deliver([{ workId: 'w9', url: '/shot9.webp' }])

    await swapStyle(user, sent)

    expect(sent[1]!.seed).toBeUndefined()
  })

  it('세 곳을 같이 바꾸려 하면 막고 이유를 말한다', async () => {
    const { user } = await renderWithShot()
    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
    await user.click(screen.getByRole('button', { name: /문장 고치기/ }))

    const rows = screen.getAllByRole('button', { pressed: false })
    const axisRows = rows.filter((b) => /정해둠|비어 있음/.test(b.textContent ?? ''))
    expect(axisRows.length).toBeGreaterThanOrEqual(3)

    await user.click(axisRows[0]!)
    await user.click(axisRows[1]!)
    await user.click(axisRows[2]!)

    /* 잠그기만 하면 고장으로 보인다. **왜 안 되는지를 말한다** */
    expect(screen.getByText(/2곳까지만 골라주세요/)).toBeInTheDocument()
    expect(screen.getByText('2 / 2 선택')).toBeInTheDocument()
    expect(axisRows[2]!).toHaveAttribute('aria-pressed', 'false')
  })

  it('한 곳만 바꾸면 그 곳만 바뀐 문장을 이전과 나란히 보여준다', async () => {
    const { user, deliver, sent } = await renderWithShot()
    const first = sent[0]!.prompt

    await swapStyle(user, sent)

    /* **지정해서 바꿀 때는 한 장이다.** 고칠 때마다 두 배를 쓰면 여러 번
       고쳐보는 걸 망설이게 되는데, 여러 번 고쳐보는 게 이 루프의 목적이다 */
    const next = sent[1]!.prompt
    expect(sent[1]!.count).toBe(1)
    expect(next).not.toBe(first)
    expect(next).toContain('watercolour')

    deliver([SHOT(2)])

    /* **나란히 놓아야 무엇이 달라졌는지 보인다** */
    expect(await screen.findByText(/만 바꿨어요/, {}, TIMEOUT)).toBeInTheDocument()
    expect(screen.getByText('이전')).toBeInTheDocument()
    expect(screen.getByText('지금')).toBeInTheDocument()
    expect(screen.getByText(first)).toBeInTheDocument()
    expect(screen.getByText(next)).toBeInTheDocument()
  })

  it('compares two sentences built from the same basis', async () => {
    /* **「이전」도 지금의 고른 값으로 다시 조립한다.**
     *
     * 전에는 처음 만들었을 때의 문장을 그대로 「이전」으로 썼다. 그 사이 주인공
     * 되묻기가 도착해 주제가 바뀌면 두 문장이 **서로 다른 바탕**에서 나와서,
     * 화풍만 바꿨는데 주제까지 달라 보였다 (2026-09-26).
     *
     * 바탕이 같으면 두 문장은 **바꾼 곳 하나만** 달라야 한다 */
    const { user, deliver, sent } = await renderWithShot()
    await swapStyle(user, sent)
    deliver([SHOT(2)])
    await screen.findByText(/만 바꿨어요/, {}, TIMEOUT)

    const before = screen.getByText('이전').nextElementSibling?.textContent ?? ''
    const after = screen.getByText('지금').nextElementSibling?.textContent ?? ''
    expect(before).not.toBe('')

    /* 문장 머리(화풍)만 빼면 나머지가 같아야 한다 */
    const tail = (s: string) => s.slice(s.indexOf(' of ') + 4)
    expect(tail(after)).toBe(tail(before))
  })

  it('되돌리면 바꾼 것이 남지 않는다', async () => {
    const { user, deliver, sent } = await renderWithShot()

    await swapStyle(user, sent)
    deliver([SHOT(2)])
    await screen.findByText(/만 바꿨어요/, {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: '되돌리기' }))

    /* 문장과 기준 그림이 그대로 남는다 */
    expect(await screen.findByText(/문장과 기준 그림이 그대로/, {}, TIMEOUT)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
    /* 갈림길은 한 번만 본다 — 두 번째부터는 바로 「어디를」로 간다 */
    expect(screen.getByText('어디를 바꿔볼까요?')).toBeInTheDocument()
    /* 화풍은 **안 바뀌어 있어야** 한다 */
    const styleRow = screen.getAllByRole('button').find((b) => b.textContent?.startsWith('화풍'))
    expect(styleRow).not.toHaveTextContent('수채화')
  })

  it('「이걸로 유지」를 누르면 새 그림이 새 기준이 된다', async () => {
    const { user, deliver, sent, handed } = await renderWithShot()

    await swapStyle(user, sent)
    const changed = sent[1]!.prompt
    deliver([SHOT(2)])
    await screen.findByText(/만 바꿨어요/, {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: '이걸로 유지' }))

    /* ① 무엇이 됐는지 말해준다 */
    expect(await screen.findByText(/새 기준이 됩니다/, {}, TIMEOUT)).toBeInTheDocument()
    /* ② **바뀐 문장이 스튜디오로 올라간다** — 화면의 그림과 문장이 어긋나면 안 된다 */
    expect(handed()).toBe(changed)
    /* ③ 이어서 또 고칠 수 있다. 갈림길은 이미 봤으니 바로 「어디를」로 간다 */
    await user.click(screen.getByRole('button', { name: '고치고 싶어요' }))
    expect(screen.getByText('어디를 바꿔볼까요?')).toBeInTheDocument()
    /* ④ **화풍이 「수채화」로 정해져 있다** — 새 기준이 반영됐다는 뜻 */
    const styleRow = screen.getAllByRole('button').find((b) => b.textContent?.startsWith('화풍'))
    expect(styleRow).toHaveTextContent('수채화')
  })
})
