import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from '@/features/coach/api'
import type { GenerateInput } from '@/features/studio/api/mutations'
import type { GenerateState } from '@/features/studio/model/useGenerate'

/* 대화형 스튜디오 — 턴 상태.
 *
 * **AI 가 말을 걸지 않는다.** 응답은 이미지뿐이다. 되묻기가 필요한 사람은
 * AI 가이드 토글을 켠다 — 같은 화면에서 성격이 정반대인 두 기능이 갈린다.
 *
 * 흐름은 한 턴에 두 번 나간다.
 *
 *     지시 ─▶ /coach/compose ─▶ 프롬프트 ─▶ useGenerate.run() ─▶ 이미지
 *
 * 계약은 `docs/studio-chat-api.md` 다.
 *
 * ── 왜 이력을 안 보내나 ───────────────────────────────────
 *
 * 서버가 무상태다. 그런데 이력을 통째로 보낼 필요도 없다 — **누적 프롬프트가
 * 곧 대화 기억이다.** 매 턴 이전 프롬프트에 녹여 왔으므로 지금까지 말한 것이
 * 한 줄에 다 들어 있다.
 *
 * 이력을 다 보내면 「방금 건 빼고」까지 되지만, LLM 이 누적 문장을 다시 쓰다가
 * **앞 턴에서 확정한 표현을 슬쩍 바꿔놓는다.** 사용자는 밝기만 건드렸는데
 * 골목이 거리가 되는 식이다.
 */

/** 한 턴 = 카드 하나. 지시가 위, 그림이 아래 */
export interface Turn {
  id: string
  /** 사용자가 쓴 한국어 */
  instruction: string
  /** `compose` 결과. 실패하면 `null` 로 남는다 */
  prompt: string | null
  status: 'composing' | 'drawing' | 'done' | 'failed'
  image?: { workId: string; url: string }
  /** 이 턴을 그리는 데 걸린 시간(ms)과 쓰인 시드. **로컬 확인 경로에서만 찬다.**
   *
   *  모델을 견줄 때 그림만 봐서는 「느리지만 낫다」인지 「빠르고 낫다」인지 못
   *  가른다. 배포에서는 `undefined` 라 화면에 아무것도 안 뜬다
   *  (`studio/model/useGenerate.ts` 의 `elapsedMs`) */
  meter?: { ms: number; seed?: number }
  error?: string
  /** 되돌리기로 **접힌** 턴. 대화에서 빠지지만 지워지지는 않는다.
   *
   *  ⚠️ **자르지 않는 이유.** 잘라내면 그 그림들이 화면에서 사라지고 되돌릴
   *     방법이 없다. 접으면 다음 지시가 접힌 것을 건너뛰고, 펼치면 돌아온다 */
  folded?: boolean
}

/** 앞 그림을 이을까, 새로 그릴까.
 *
 *  화면에는 **「시드」라고 쓰지 않는다** — 사용자 용어가 아니고, 칩 두 개면
 *  설명이 필요 없다. 이 값이 두 가지를 한꺼번에 정한다: 이전 프롬프트를 실을지,
 *  시드를 물려줄지. */
export type Mode = 'continue' | 'fresh'

let seq = 0
const nextId = () => `t${(seq += 1)}`

/** `at` 번째 턴 **앞에서** 마지막으로 성공한 프롬프트. 없으면 빈 문자열.
 *
 *  접힌 턴은 건너뛴다 — 되돌리기의 뜻이 그것이다. 실패한 턴도 `prompt` 가
 *  없으므로 자연히 건너뛰어져, 끊어진 데서 다시 이어진다. */
function lastPromptBefore(turns: Turn[], at: number): string {
  for (let i = at - 1; i >= 0; i -= 1) {
    const t = turns[i]
    if (t && !t.folded && t.prompt) return t.prompt
  }
  return ''
}

export interface ImageChat {
  turns: Turn[]
  mode: Mode
  setMode: (m: Mode) => void
  /** 보낼 수 있나. **그리는 중에는 잠근다** */
  busy: boolean
  send: (instruction: string) => void
  /** 실패한 턴을 지우고 같은 지시로 다시 */
  retry: (id: string) => void
  /** 이 턴의 그림을 대화의 현재 지점으로 삼는다. 뒤엣것은 **접힌다** */
  rewind: (id: string) => void
  /** 접힌 것을 모두 되돌린다 */
  unfold: () => void
  /** 대화를 비우고 처음부터. **시드와 누적 프롬프트도 같이 버린다** —
   *  그 둘이 남아 있으면 「새 대화」인데 앞 그림이 따라온다 */
  reset: () => void
  /** 접힌 턴이 있나. 화면이 「펼치기」를 띄울지 정한다 */
  foldedCount: number
}

/** 생성 입력 중 이 훅이 정하지 않는 것들. 화면이 레일에서 고른 값을 넘긴다 */
export type ChatSettings = Omit<GenerateInput, 'prompt' | 'seed'>

export function useImageChat(gen: GenerateState, settings: ChatSettings | null): ImageChat {
  const [turns, setTurns] = useState<Turn[]>([])
  /* **기본은 「새로 그리기」다.**
   *
   * 「이어서 고치기」로 두면 첫 그림의 프롬프트가 그 대화 내내 따라다닌다.
   * 처음 들어온 사람은 그걸 모르고 다음 주제를 적는데, 앞 그림의 문장이 녹아
   * 있어서 엉뚱한 것이 섞여 나온다. 이어갈 생각이 있는 사람은 칩을 누르면 된다 —
   * 모르고 당하는 쪽보다 알고 켜는 쪽이 낫다. */
  const [mode, setMode] = useState<Mode>('fresh')

  /** 지금 그리는 중인 턴. 결과가 나오면 여기에 꽂는다.
   *
   *  **ref 가 아니라 상태다.** ref 로 두면 렌더가 그 변화를 못 봐서
   *  `busy` 가 안 바뀌고, 그리는 중에도 보내기가 열려 있다 */
  const [drawingId, setDrawingId] = useState<string | null>(null)
  /** 대화의 시드. **첫 성공 결과에서 받아 계속 물려준다** */
  const seed = useRef<number | undefined>(undefined)
  /** 이미 담은 결과. 같은 `gen.result` 를 두 번 담지 않는다 */
  const taken = useRef<unknown>(null)

  const patch = useCallback((id: string, next: Partial<Turn>) => {
    setTurns((prev) => prev.map((t) => (t.id === id ? { ...t, ...next } : t)))
  }, [])

  /* 나온 그림을 그 턴에 꽂는다.
     **`gen.result` 를 그냥 보면 안 된다** — 다음 턴을 시작한 순간에도 직전
     결과가 `done` 으로 남아 있어서, 같은 그림이 두 턴에 걸린다 */
  useEffect(() => {
    const r = gen.result
    if (!r || r === taken.current || !drawingId) return
    taken.current = r
    setDrawingId(null)
    if (seed.current === undefined && typeof r.seed === 'number') seed.current = r.seed
    patch(drawingId, {
      status: 'done',
      image: { workId: r.workId, url: r.mediumUrl },
      ...(gen.elapsedMs == null
        ? {}
        : {
            meter: { ms: gen.elapsedMs, ...(typeof r.seed === 'number' ? { seed: r.seed } : {}) },
          }),
    })
  }, [gen.result, gen.elapsedMs, drawingId, patch])

  /* 실패도 그 턴에만 남긴다. **대화를 비우지 않는다** — 앞에서 쌓은 맥락이
     사라지면 처음부터 다시 적어야 한다 */
  useEffect(() => {
    if (gen.phase !== 'failed' || !drawingId) return
    setDrawingId(null)
    patch(drawingId, { status: 'failed', error: gen.error ?? '그리지 못했어요' })
  }, [gen.phase, gen.error, drawingId, patch])

  /* **상태에서 끌어낸다.** 「지금 일하는 중인 턴이 있나」가 곧 잠금 조건이다 */
  const working = turns.some((t) => t.status === 'composing' || t.status === 'drawing')
  const busy = working || !settings

  const run = useCallback(
    async (id: string, instruction: string, prevPrompt: string) => {
      let prompt: string
      try {
        const r = await api.compose(instruction, prevPrompt)
        prompt = r.prompt
      } catch {
        patch(id, { status: 'failed', error: 'AI 서버에 닿지 못했어요' })
        return
      }

      if (!prompt.trim()) {
        /* 첫 턴에서 물러설 곳이 없으면 서버가 빈 문자열을 준다 */
        patch(id, { status: 'failed', error: '무엇을 그릴지 알아듣지 못했어요' })
        return
      }
      if (!settings) return

      patch(id, { prompt, status: 'drawing' })
      setDrawingId(id)

      /* ⚠️ **먼저 지운다.** 직전이 `failed` 로 끝나 있으면 러너 효과가 안 돌아
         「그리는 중」에서 영영 멈춘다 — 배치 생성에서 실제로 그렇게 걸렸다 */
      gen.reset()
      /* `await` 하지 않는다. `run` 은 실패해도 던지지 않고 `phase` 만 바꾸는데,
         그 `phase` 는 이 렌더에 묶인 낡은 값이라 여기서 못 알아챈다.
         결과와 실패는 위의 두 효과가 받는다 */
      void gen.run({ ...settings, prompt, seed: mode === 'fresh' ? undefined : seed.current })
    },
    [gen, mode, patch, settings],
  )

  const send = useCallback(
    (instruction: string) => {
      const text = instruction.trim()
      if (!text || busy) return

      /* 「새로 그리기」는 앞을 안 본다. 시드도 새로 뽑는다 */
      if (mode === 'fresh') seed.current = undefined
      /* 이어갈 때는 **가장 최근에 성공한 프롬프트**를 잇는다. 실패한 턴은
         `prompt` 가 없으므로 건너뛰어진다 — 끊어진 데서 다시 이어진다 */
      const prev = mode === 'fresh' ? '' : lastPromptBefore(turns, turns.length)

      const id = nextId()
      setTurns((p) => [...p, { id, instruction: text, prompt: null, status: 'composing' }])
      void run(id, text, prev)
    },
    [busy, mode, run, turns],
  )

  const retry = useCallback(
    (id: string) => {
      if (busy) return
      const at = turns.findIndex((x) => x.id === id)
      const t = turns[at]
      if (!t) return
      patch(id, { status: 'composing', error: undefined })
      /* **그 턴 앞까지만** 본다. 뒤엣것을 잇으면 시간이 거꾸로 간다 */
      void run(id, t.instruction, lastPromptBefore(turns, at))
    },
    [busy, patch, run, turns],
  )

  /* **자르지 않고 접는다.** 그 턴 뒤를 전부 접으면 다음 지시가 여기서 이어진다 —
     `lastPromptBefore` 가 접힌 것을 건너뛰기 때문이다.

     시드는 그대로 둔다. 같은 대화를 되감은 것이라 딴 그림이 될 이유가 없다 */
  const rewind = useCallback(
    (id: string) => {
      if (busy) return
      const at = turns.findIndex((t) => t.id === id)
      if (at < 0) return
      setTurns((prev) => prev.map((t, i) => (i > at ? { ...t, folded: true } : t)))
      /* 되돌렸으면 이어가는 게 뜻에 맞다. 「새로 그리기」로 두면 앞을 안 본다 */
      setMode('continue')
    },
    [busy, turns],
  )

  const unfold = useCallback(() => {
    setTurns((prev) => prev.map((t) => (t.folded ? { ...t, folded: false } : t)))
  }, [])

  /* **대화만 비우는 게 아니다.** 시드(`seed`)와 마지막 결과(`taken`)까지 버려야
     새 대화가 진짜로 새로 시작된다. 시드를 안 버리면 앞 그림과 비슷한 것이
     계속 나오고, `taken` 을 안 버리면 첫 결과를 이미 담은 것으로 보고 흘린다 */
  const reset = useCallback(() => {
    setTurns([])
    setDrawingId(null)
    setMode('fresh')
    seed.current = undefined
    taken.current = null
    gen.reset()
  }, [gen])

  const foldedCount = turns.filter((t) => t.folded).length

  return { turns, mode, setMode, busy, send, retry, rewind, unfold, reset, foldedCount }
}
