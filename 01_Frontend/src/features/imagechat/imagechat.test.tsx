import { describe, expect, it, vi } from 'vitest'
import { useRef, useState } from 'react'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { GenerateInput } from '@/features/studio/api/mutations'
import type { GenerateState, Phase } from '@/features/studio/model/useGenerate'
import { useImageChat } from './model/useImageChat'
import { ChatStage } from './ui/ChatStage'

/* 대화형 AI 스튜디오.
 *
 * **여기서 지키는 것은 「이어진다」와 「안 죽는다」 둘이다.**
 *
 *   ① 「좀 더 밝게」가 **앞 프롬프트를 물고** 간다 — 안 그러면 대화가 아니다
 *   ② 같은 대화에서는 **시드를 물려준다** — 안 그러면 매번 딴 그림이 나온다
 *   ③ 한 턴이 실패해도 **앞 턴이 남는다** — 맥락을 잃으면 처음부터 다시 적는다
 *   ④ 그리는 중에는 **입력이 잠긴다** — 연달아 보내면 앞 그림이 사라진다
 *
 * 지갑·토큰·폴링은 끌고 오지 않는다. 가짜 `useGenerate` 로 대신한다 —
 * 그걸 다 끌어오면 무엇을 검사하는 테스트인지 알 수 없게 된다.
 */

const TIMEOUT = { timeout: 4000 }

/** `compose` 로 나간 인자. **실제로 무엇을 물고 갔는지**를 여기서 본다 */
const composed: { instruction: string; prev: string }[] = []

vi.mock('@/features/coach/api', () => ({
  api: {
    compose: async (instruction: string, prev = '') => {
      composed.push({ instruction, prev })
      if (instruction === '망가진 지시') throw new Error('서버 없음')
      /* 서버처럼 「녹이지」는 않는다. 이어 붙여도 **무엇이 물려갔는지**는 보인다 */
      return { prompt: prev ? `${prev} + ${instruction}` : `EN(${instruction})`, notes: [] }
    },
  },
  USE_SERVER: false,
  SOURCE_LABEL: '목 데이터',
}))

const SETTINGS = { modelId: 'sdxl-base', negative: '', aspect: '1:1', resolution: 1024 } as const

/** 생성을 가짜로 돌린다. `outcome` 으로 성공·실패를 정한다 */
function Harness({ outcome = 'ok' }: { outcome?: 'ok' | 'fail' }) {
  const [phase, setPhase] = useState<Phase>('idle')
  const [result, setResult] = useState<GenerateState['result']>(null)
  const n = useRef(0)

  const gen: GenerateState = {
    phase,
    label: '',
    progress: 0,
    etaSec: null,
    error: outcome === 'fail' ? 'AI 서버가 응답하지 않습니다' : null,
    result,
    wallet: {} as GenerateState['wallet'],
    run: async (input: GenerateInput) => {
      sent.push(input)
      setPhase('running')
      await Promise.resolve()
      if (outcome === 'fail') {
        setPhase('failed')
        return
      }
      const i = (n.current += 1)
      setResult({
        status: 'done',
        workId: `w${i}`,
        mediumUrl: `/s${i}.webp`,
        width: 1024,
        height: 1024,
        seed: 777,
      } as GenerateState['result'])
      setPhase('done')
    },
    reset: () => {
      setPhase('idle')
      setResult(null)
    },
  }

  const chat = useImageChat(gen, SETTINGS)
  return <ChatStage chat={chat} blockedReason={null} onPublish={() => {}} />
}

/** 생성으로 나간 입력. **프롬프트와 시드를 여기서 본다** */
const sent: GenerateInput[] = []

function setup(outcome: 'ok' | 'fail' = 'ok') {
  composed.length = 0
  sent.length = 0
  const user = userEvent.setup()
  render(<Harness outcome={outcome} />)
  return user
}

async function say(user: ReturnType<typeof userEvent.setup>, text: string) {
  await user.type(screen.getByRole('textbox'), text)
  await user.click(screen.getByRole('button', { name: '보내기' }))
}

describe('대화형 AI 스튜디오', () => {
  it('shows what to do before anything has been drawn', () => {
    setup()
    expect(screen.getByText('무엇을 그려볼까요?')).toBeInTheDocument()
  })

  it('translates the first instruction without a previous prompt', async () => {
    const user = setup()
    await say(user, '노을 지는 골목')

    await waitFor(() => expect(sent).toHaveLength(1), TIMEOUT)
    expect(composed[0]).toEqual({ instruction: '노을 지는 골목', prev: '' })
    expect(sent[0]!.prompt).toBe('EN(노을 지는 골목)')
  })

  it('starts on 새로 그리기 so nothing is carried by accident', async () => {
    /* **기본이 「이어서 고치기」면 안 된다.** 처음 들어온 사람은 앞 그림의
       프롬프트가 따라붙는 줄 모르고 다음 주제를 적는다. 이어갈 사람은 누르면 된다 */
    const user = setup()
    await say(user, '고양이')
    await screen.findByAltText('고양이', {}, TIMEOUT)

    await say(user, '강아지')
    await waitFor(() => expect(sent).toHaveLength(2), TIMEOUT)
    expect(composed[1]!.prev).toBe('')
    expect(sent[1]!.seed).toBeUndefined()
  })

  it('carries the previous prompt into the next instruction', async () => {
    const user = setup()
    await say(user, '노을 지는 골목')
    await screen.findByAltText('노을 지는 골목', {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: '이어서 고치기' }))
    await say(user, '좀 더 밝게')
    await waitFor(() => expect(sent).toHaveLength(2), TIMEOUT)

    /* **이게 대화의 핵심이다.** 앞 프롬프트를 안 물고 가면 그냥 번역기다 */
    expect(composed[1]!.prev).toBe('EN(노을 지는 골목)')
    expect(sent[1]!.prompt).toBe('EN(노을 지는 골목) + 좀 더 밝게')
  })

  it('reuses the seed so the next image stays related', async () => {
    const user = setup()
    await say(user, '고양이')
    await screen.findByAltText('고양이', {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: '이어서 고치기' }))
    await say(user, '좀 더 밝게')
    await waitFor(() => expect(sent).toHaveLength(2), TIMEOUT)

    expect(sent[0]!.seed).toBeUndefined() // 첫 장은 서버가 정한다
    expect(sent[1]!.seed).toBe(777) // 그다음부터 물려받는다
  })

  it('drops the previous prompt and the seed when drawing fresh', async () => {
    const user = setup()
    await say(user, '고양이')
    await screen.findByAltText('고양이', {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: '새로 그리기' }))
    await say(user, '강아지')
    await waitFor(() => expect(sent).toHaveLength(2), TIMEOUT)

    expect(composed[1]!.prev).toBe('')
    expect(sent[1]!.seed).toBeUndefined()
  })

  it('keeps earlier turns when one fails', async () => {
    const user = setup('fail')
    await say(user, '고양이')

    await screen.findByText('AI 서버가 응답하지 않습니다', {}, TIMEOUT)
    /* 지시는 남아 있어야 한다. 대화를 비우면 처음부터 다시 적어야 한다 */
    expect(screen.getByText('고양이')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '다시 보내기' })).toBeInTheDocument()
  })

  it('says the token was not spent on a failure', async () => {
    const user = setup('fail')
    await say(user, '고양이')
    await screen.findByText('토큰은 빠지지 않았습니다.', {}, TIMEOUT)
  })

  it('locks the input while drawing', async () => {
    const user = setup()
    await say(user, '고양이')
    /* 보내는 순간 잠긴다 — 연달아 보내면 뒤엣것이 앞엣것을 덮는다 */
    expect(screen.getByRole('button', { name: '보내기' })).toBeDisabled()
    await screen.findByAltText('고양이', {}, TIMEOUT)
  })

  it('surfaces a compose failure on that turn only', async () => {
    const user = setup()
    await say(user, '망가진 지시')
    await screen.findByText('AI 서버에 닿지 못했어요', {}, TIMEOUT)
    /* compose 에서 끊겼으니 생성은 안 나갔다 */
    expect(sent).toHaveLength(0)
  })

  it('continues from an earlier turn when rewound', async () => {
    const user = setup()
    await say(user, '고양이')
    await screen.findByAltText('고양이', {}, TIMEOUT)
    await say(user, '좀 더 밝게')
    await screen.findByAltText('좀 더 밝게', {}, TIMEOUT)

    /* 두 번째가 마음에 안 들어서 첫 그림으로 되돌아간다 */
    await user.click(screen.getAllByRole('button', { name: '여기서 다시' })[0]!)
    await screen.findByText(/1개를 접어뒀습니다/, {}, TIMEOUT)

    await say(user, '수채화로')
    await waitFor(() => expect(sent).toHaveLength(3), TIMEOUT)

    /* **접힌 턴을 건너뛴다.** 「좀 더 밝게」가 아니라 첫 프롬프트에서 이어진다 */
    expect(composed[2]!.prev).toBe('EN(고양이)')
  })

  it('keeps folded turns instead of deleting them', async () => {
    const user = setup()
    await say(user, '고양이')
    await screen.findByAltText('고양이', {}, TIMEOUT)
    await say(user, '좀 더 밝게')
    await screen.findByAltText('좀 더 밝게', {}, TIMEOUT)

    await user.click(screen.getAllByRole('button', { name: '여기서 다시' })[0]!)
    /* 접혔어도 화면에 남아 있다 — 지운 게 아니다 */
    expect(screen.getByText('좀 더 밝게')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '펼치기' }))
    await waitFor(() => expect(screen.queryByText(/접어뒀습니다/)).not.toBeInTheDocument())
  })

  it('never shows the english prompt', async () => {
    const user = setup()
    await say(user, '고양이')
    await screen.findByAltText('고양이', {}, TIMEOUT)

    /* **스튜디오는 그냥 그리는 곳이다.** 영어를 익히는 일은 가이드 몫이라
       여기서 프롬프트를 보여주면 두 화면의 역할이 겹친다 */
    expect(screen.queryByText(/EN\(/)).not.toBeInTheDocument()
  })

  it('starts a new conversation without carrying anything over', async () => {
    /* **처음부터 다시 할 길이 없었다.** 주제를 바꾸려면 앞 대화를 계속 끌고
       가거나 새로고침해야 했다. 비울 때 시드도 같이 버려야 진짜 새 대화가 된다 */
    const user = setup()
    await say(user, '고양이')
    await screen.findByAltText('고양이', {}, TIMEOUT)

    await user.click(screen.getByRole('button', { name: '새 대화 시작' }))
    expect(screen.queryByAltText('고양이')).not.toBeInTheDocument()
    expect(screen.getByText('무엇을 그려볼까요?')).toBeInTheDocument()

    await say(user, '강아지')
    await waitFor(() => expect(sent).toHaveLength(2), TIMEOUT)
    expect(composed[1]!.prev).toBe('')
    expect(sent[1]!.seed).toBeUndefined()
  })

  it('hides the restart control while nothing has been said', async () => {
    setup()
    expect(screen.queryByRole('button', { name: '새 대화 시작' })).not.toBeInTheDocument()
  })
})
