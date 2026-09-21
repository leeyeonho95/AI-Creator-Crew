import { useCallback, useMemo, useState } from 'react'
import { api } from '../api'
import type { ChosenAxis, CoachAxis, CoachOption, ParsedAxis, Taxonomy } from '../api/schema'

/* 코칭 대화 상태.
 *
 * **서버가 무상태다.** 세션을 서버가 기억하지 않으므로 지금까지 고른 것을
 * 여기가 전부 들고 있다가 조립할 때 통째로 보낸다. 그래야 서버를 여러 대로
 * 늘려도 되고, 어느 서버로 붙든 같은 답이 나온다.
 *
 * mock 인지 실서버인지 **여기는 모른다** — `../api` 가 갈라준다.
 *
 * 흐름은 프로토타입(`kca/prototype-ai-coaching.html` 의 `askGroup()`)에서 옮겼다.
 * 새로 설계한 게 아니라 이미 돌아가던 것을 React 로 옮긴 것이다.
 *
 * ⚠️ **한 번에 하나씩 묻지 않는다.** 한 턴에 여러 기준을 한 화면에 펼쳐 놓고
 *    고르게 한 뒤 「다음」으로 넘어간다. 한 문항씩 주고받으면 같은 수를 물어도
 *    왕복이 그만큼 늘어 취조처럼 읽히고, **앞 답을 고치려면 되돌아갈 길이 없다.**
 *    턴 안에서는 아무 때나 다시 눌러 취소·변경할 수 있다.
 */

/** 한 턴에 몇 개까지 펼칠까.
 *
 *  세 개가 한 화면에 칩까지 들어가는 한계다. 네 개부터는 아래 기준이 접혀
 *  「다음」만 누르고 지나가게 된다.
 *
 *  ⚠️ **순서대로 세 개씩 자르는 건 임시다.** 서버 사전에는 기준마다 `group` 이
 *     있어서(프로토타입은 그걸로 묶었다) 성격이 비슷한 것끼리 한 턴에 온다.
 *     `/coach/taxonomy` 가 아직 `group` 을 안 내보내서 `priority` 순으로 자른다. */
const TURN_SIZE = 3

/** 한 카테고리에 몇 개까지 물을까.
 *
 *  서버는 11개(인물)까지 준다. **서버를 안 고치고 여기서 자른다** —
 *  숫자를 바꿔가며 화면에서 느껴보고 정해진 값을 나중에 서버의 `priority`
 *  기준으로 옮긴다 (S15P21A302-250).
 *
 *  턴 방식이라 9여도 화면은 세 번만 넘긴다. 한 문항씩 묻던 때의 5와는
 *  체감이 다르다. */
const MAX_QUESTIONS = 9

/** 「주제 안에 이미 있나」를 **안 보는** 기준.
 *
 *  개수는 사전 표현이 「하나」·「둘」·「셋」이라 너무 짧아서, 주제 문장에 우연히
 *  들어가기만 해도 걸린다 — 「둘레길」에 「둘」이 있다. 개수는 서버에
 *  `/coach/subject-count` 라는 제 길이 따로 있다. */
const ABSORB_EXEMPT = new Set(['count'])

export type Phase = 'idle' | 'parsing' | 'asking' | 'assembling' | 'done'

export interface Msg {
  id: number
  who: 'user' | 'ai'
  text: string
  /** 「왜 묻는지」 한 줄. 되묻기가 잔소리로 읽히지 않게 하는 장치다 */
  why?: string
  /** 프롬프트로 못 고치는 한계를 알릴 때 */
  hard?: boolean
}

/** 한 기준에 무엇을 물을지. `level === 1` 이면 문구가 달라진다 */
export interface Question {
  text: string
  why: string | null
}

/** **묻기 전에 이미 정해진 것.** 첫 입력에서 읽어냈거나 주제 안에 들어 있던 것.
 *  대화에 안 남기고 머리줄에 조용히 놓는다 */
export interface Preset {
  ko: string
  value: string
}

/** 「로」인가 「으로」인가. 받침이 없거나 ㄹ 받침이면 「로」다 —
 *  「동물로」·「풍경으로」. 프로토타입은 늘 「으로」였는데 그건 틀린 표기다 */
function ro(word: string): string {
  const code = word.charCodeAt(word.length - 1) - 0xac00
  if (code < 0 || code > 11171) return '로'
  const jong = code % 28
  return jong === 0 || jong === 8 ? '로' : '으로'
}

let seq = 0
const msg = (who: Msg['who'], text: string, extra?: Partial<Msg>): Msg => ({
  id: ++seq,
  who,
  text,
  ...extra,
})

function chunk<T>(xs: T[], n: number): T[][] {
  const out: T[][] = []
  for (let i = 0; i < xs.length; i += n) out.push(xs.slice(i, i + n))
  return out
}

export function useCoach() {
  const [phase, setPhase] = useState<Phase>('idle')
  const [messages, setMessages] = useState<Msg[]>([])
  const [tax, setTax] = useState<Taxonomy | null>(null)
  /** 기준 이름을 `TURN_SIZE` 개씩 묶은 것. `turns[ti]` 가 지금 화면 */
  const [turns, setTurns] = useState<string[][]>([])
  const [ti, setTi] = useState(0)
  const [chosen, setChosen] = useState<Record<string, ChosenAxis>>({})
  /** 첫 입력 분석 결과.
   *  **`level === 1` 인 기준의 막연한 말을 질문에 되비추려고** 들고 있다 */
  const [parsed, setParsed] = useState<Record<string, ParsedAxis>>({})
  /** 묻기 전에 이미 정해진 것. 머리줄에 조용히 놓는다 */
  const [preset, setPreset] = useState<Preset[]>([])
  /** 「동물」. 무엇으로 보고 있는지 — 이게 갈리면 묻는 것 자체가 달라진다 */
  const [categoryKo, setCategoryKo] = useState<string | null>(null)
  const [prompt, setPrompt] = useState('')
  const [busy, setBusy] = useState(false)

  const byName = useCallback(
    (name: string): CoachAxis | undefined => tax?.axes.find((a) => a.name === name),
    [tax],
  )

  /** 지금 턴에 펼칠 기준들 */
  const turnAxes = useMemo(
    () => (turns[ti] ?? []).map(byName).filter((a): a is CoachAxis => Boolean(a)),
    [turns, ti, byName],
  )

  const push = (...m: Msg[]) => setMessages((prev) => [...prev, ...m])

  /* 서버가 죽거나 주소가 틀렸을 때 **대화가 멈추면 안 된다.**
     무엇이 잘못됐는지 말풍선으로 알리고 끝낸다 — 화면만 얼어 있으면 원인을 모른다 */
  const fail = (e: unknown) => {
    push(msg('ai', `AI 서버에 닿지 못했어요. ${String(e).slice(0, 120)}`, { hard: true }))
    setPhase('idle')
    setBusy(false)
  }

  /** 기준 하나에 띄울 질문.
   *
   *  `level === 1` 은 **말은 했지만 방향이 없는** 경우다. 그냥 원래 질문을 띄우면
   *  「아까 말했는데 왜 또 묻지」가 되므로, 한 말을 되비추고 좁혀 묻는다.
   *
   *  ⚠️ **문구를 여기서 짓고 있다.** 서버 사전(`coaching/taxonomy.py`)에는 기준마다
   *     `q1`("분위기를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요")이 이미
   *     있는데 `/coach/taxonomy` 가 `q0` 만 내보낸다. 05_ML 쪽에서 `q1` 을 응답에
   *     넣으면 이 분기를 지우고 그걸 쓴다 — 지금은 브랜치가 달라 손대지 않았다. */
  const questionOf = useCallback(
    (axis: CoachAxis): Question => {
      const p = parsed[axis.name]
      const why = axis.why ?? null
      if (p?.level === 1 && p.value_ko) {
        return { text: `「${p.value_ko}」라고 하셨는데, 어느 쪽일까요?`, why }
      }
      return { text: axis.question ?? `${axis.ko}을(를) 알려주세요`, why }
    },
    [parsed],
  )

  /** 조립. 턴을 다 돌았거나 「이대로 만들기」를 누르면 여기로 온다 */
  const build = useCallback(async (picked: Record<string, ChosenAxis>) => {
    setPhase('assembling')
    try {
      const built = await api.assemble(picked)
      setPrompt(built.prompt)
      push(msg('ai', '이렇게 정리했어요. 마음에 안 드는 곳은 바로 고쳐도 됩니다.'))
      setPhase('done')
    } catch (e) {
      fail(e)
    }
  }, [])

  /** 첫 입력. 여기서 카테고리와 **이미 채워진 기준**이 정해진다 */
  const start = useCallback(
    async (text: string) => {
      if (!text.trim() || busy) return
      setBusy(true)
      push(msg('user', text))
      setPhase('parsing')

      try {
        const p = await api.parse(text)
        /* 카테고리가 정해진 **뒤에** 기준을 받는다 — 인물이면 표정을 묻고
           풍경이면 안 묻는다. 코칭이 꺼져 있는 동안 호출이 0 인 것도 이 순서 덕이다 */
        const t = await api.taxonomy(p.category ?? undefined)
        setTax(t)
        setParsed(p.axes ?? {})

        /* **무엇으로 보고 있는지는 말풍선으로 알린다.**
           여기서 사람인지 동물인지가 갈리면 **묻는 것 자체가 달라진다** —
           표정은 인물에만, 날씨는 풍경에만 묻는다. 잘못 잡았는데 조용히 넘어가면
           엉뚱한 걸 묻는 이유를 알 수 없다. 나머지 안내와 달리 이건 대화로 남긴다 */
        const catKo = p.category ? (t.categories?.[p.category] ?? p.category) : null
        setCategoryKo(catKo)
        if (catKo) push(msg('ai', `${catKo}${ro(catKo)} 보고 진행할게요.`))

        /* 첫 입력만으로 **구체적으로** 채워진 기준은 묻지 않는다.
           상세하게 쓴 사람에게 이미 말한 걸 또 묻는 게 가장 나쁘다.

           ⚠️ `level` 이 기준이다 — 0 언급 없음 · 1 **막연함** · 2 구체적.
              **1 도 물어야 한다.** 「분위기 있게」처럼 말은 했지만 방향이 없는
              경우라, 채워진 걸로 치면 막연한 말이 프롬프트에 그대로 들어간다.

           주제만 키 이름이 다르다(`value_en`·`value_ko`) — 서버가 번역된 영어를
           문장 머리에 그대로 쓰기 때문이다. 번역이 없으면 `<한국어>` 로 남아
           **빠진 게 눈에 보인다** */
        const src = p.axes ?? {}
        const subj = src.subject
        const filled: Record<string, ChosenAxis> = {
          subject: { value_en: subj?.value_en, value_ko: subj?.value_ko ?? text },
        }
        const answered: string[] = []
        for (const [name, a] of Object.entries(src)) {
          if (name === 'subject' || a?.level !== 2 || !a.value_ko) continue
          /* 사전에 있는 표현이면 그 항목을 쓰고, 없으면 사용자 말을 그대로 살린다 */
          const hit = t.axes.find((x) => x.name === name)?.options.find((o) => o.ko === a.value_ko)
          filled[name] = hit ? { entry: hit } : { extra: a.value_ko }
          answered.push(name)
        }

        /* **주제 문장에 이미 들어 있는 말은 묻지 않는다.**
           「잠자는 고양이」라고 썼는데 「어떤 자세인가요? 자는 · 뛰는」을 또 물으면
           쓴 걸 안 읽은 것으로 보인다.

           서버가 이걸 **주제로만 가져가고 축은 비워 둔다** — 실측해보니
           「잠자는 고양이」에서 `pose` 가 level 0 으로 온다. 그래서 화면에서 한 번 더
           거른다. 05_ML 의 `parse_axes` 가 고쳐지면 이 블록은 지운다.

           ⚠️ **한국어 원문으로 맞춘다.** 영어는 어간이 달라 못 믿는다 —
              주제 번역은 `a sleeping cat` 인데 사전 표현은 `asleep` 이다.

           ⚠️ **채우되 조립에는 안 넣는다**(`skipped`). 주제가 이미 「a sleeping cat」
              이라 자세를 또 끼우면 `A photograph of a sleeping cat, asleep.` 이 된다. */
        const said = subj?.value_ko ?? text
        const absorbed: Preset[] = []
        for (const ax of t.axes) {
          if (filled[ax.name] || ABSORB_EXEMPT.has(ax.name)) continue
          const hit = ax.options.find((o) => said.includes(o.ko))
          if (!hit) continue
          filled[ax.name] = { skipped: true }
          absorbed.push({ ko: ax.ko, value: hit.ko })
        }

        /* **선택지가 없는 기준은 빼고 묶는다.** `order` 에는 있는데 `axes` 에 없는
           이름이 오면 빈 블록이 생겨 화면에 구멍이 뚫린다.

           ⚠️ 위 두 블록(`filled`)이 **다 끝난 뒤에** 잘라야 한다. 먼저 자르면
              이미 채워진 기준이 질문 목록에 남는다 */
        const rest = t.order
          .filter((n) => !filled[n] && t.axes.some((a) => a.name === n))
          .slice(0, MAX_QUESTIONS)

        /* **이미 정해진 것은 말풍선으로 안 알린다.**
           「조명·배경은 그대로 쓸게요」·「자세는 적어주신 말 안에 있어요」·
           「9가지를 3번에 나눠 여쭤볼게요」를 다 말풍선으로 띄우니, 질문이 나오기도
           전에 화면이 안내문으로 찼다. 정보는 필요하지만 **대화는 아니다** —
           머리줄에 조용히 놓고 대화에는 안 남긴다 */
        setPreset([
          ...answered.map((n) => ({
            ko: t.axis_ko[n] ?? n,
            value: filled[n]?.entry?.ko ?? filled[n]?.extra ?? '',
          })),
          ...absorbed,
        ])

        setChosen(filled)
        setTurns(chunk(rest, TURN_SIZE))
        setTi(0)
        setBusy(false)

        if (!rest.length) {
          await build(filled)
          return
        }
        setPhase('asking')
      } catch (e) {
        fail(e)
      }
    },
    [build, busy],
  )

  /** 칩을 눌렀다.
   *
   *  **서버를 안 부른다** — 사전에 있는 항목을 누른 것이라 무엇인지 이미 안다.
   *  같은 칩을 다시 누르면 취소된다(프로토타입과 같다). 한 기준에 하나만 남는다. */
  const choose = useCallback((name: string, o: CoachOption) => {
    setChosen((prev) => {
      const next = { ...prev }
      if (prev[name]?.entry?.ko === o.ko) delete next[name]
      else next[name] = { entry: o }
      return next
    })
  }, [])

  /** 건너뛰기. **안 물어본 척이 아니라 비워두는 것**이라 기록에 남는다.
   *  다시 누르면 취소된다 */
  const skipAxis = useCallback((name: string) => {
    setChosen((prev) => {
      const next = { ...prev }
      if (prev[name]?.skipped) delete next[name]
      else next[name] = { skipped: true }
      return next
    })
  }, [])

  /** 「직접 적기」로 쓴 말. **여기만 서버를 탄다** — 사전 밖 표현이라
   *  네 갈래(A 한계 · B 사전 매칭 · C 구제 · D 되묻기)로 갈라야 한다.
   *
   *  @returns 입력칸을 닫아도 되는가. 되물어야 하면 열어 둔다 */
  const writeIn = useCallback(
    async (name: string, text: string): Promise<boolean> => {
      if (!text.trim() || busy || !tax) return false
      setBusy(true)
      try {
        const r = await api.classify(text, name)
        const ko = tax.axis_ko[name] ?? name

        // A — 프롬프트로 못 고치는 것. **되묻지 않고 알린다**
        if (r.hard_limit) {
          const hard = tax.known_hard[r.hard_limit]
          push(msg('ai', hard?.msg ?? '이건 프롬프트로 고치기 어려운 부분이에요.', { hard: true }))
          setBusy(false)
          return true
        }

        // D — 막연하다. 고를 것을 알려주고 입력칸을 열어 둔다
        if (r.askback) {
          push(msg('ai', r.askback.question, { why: `${ko} — 위에서 골라도 됩니다` }))
          setBusy(false)
          return false
        }

        // B 사전 매칭 · C 사전 밖 구제
        setChosen((prev) => ({
          ...prev,
          [name]: r.entry ? { entry: r.entry } : { extra: r.extra },
        }))
        setBusy(false)
        return true
      } catch (e) {
        fail(e)
        return true
      }
    },
    [busy, tax],
  )

  /** 이번 턴에 고른 것을 한 줄로. 넘어간 뒤에도 무엇을 골랐는지 남아야 한다 */
  const summarize = useCallback(
    (axes: CoachAxis[]) => {
      const picked = axes
        .map((a) => {
          const p = chosen[a.name]
          const v = p && !p.skipped ? (p.entry?.ko ?? p.extra ?? '') : ''
          return v ? `${a.ko} ${v}` : null
        })
        .filter(Boolean)
      return picked.length ? picked.join(' · ') : null
    },
    [chosen],
  )

  /** 「다음」. 마지막 턴이면 조립으로 넘어간다 */
  const next = useCallback(async () => {
    if (busy || phase !== 'asking') return
    const line = summarize(turnAxes)
    push(line ? msg('user', line) : msg('ai', '이번 것들은 비워두고 넘어갈게요.'))
    const to = ti + 1
    if (to >= turns.length) {
      await build(chosen)
      return
    }
    setTi(to)
  }, [build, busy, chosen, phase, summarize, ti, turnAxes, turns.length])

  /** 「이대로 만들기」. **남은 턴을 버리고** 지금까지 고른 것으로 조립한다.
   *  끝까지 답할 마음이 없는 사람을 붙잡아 두지 않는다 */
  const finishNow = useCallback(async () => {
    if (busy || phase !== 'asking') return
    const line = summarize(turnAxes)
    if (line) push(msg('user', line))
    await build(chosen)
  }, [build, busy, chosen, phase, summarize, turnAxes])

  /** 고쳐가기에서 바꾼 것을 확정한다. **여기서만 `chosen` 이 뒤에서 바뀐다** —
   *  되돌릴 수 있어야 해서 비교 화면까지는 건드리지 않는다 */
  const applyChosen = useCallback((next: Record<string, ChosenAxis>) => {
    setChosen(next)
  }, [])

  /** 고쳐가기가 만든 문장으로 갈아 끼운다 */
  const setBuilt = useCallback((v: string) => {
    setPrompt(v)
  }, [])

  const reset = useCallback(() => {
    setPhase('idle')
    setMessages([])
    setTurns([])
    setTi(0)
    setChosen({})
    setParsed({})
    setPreset([])
    setCategoryKo(null)
    setPrompt('')
  }, [])

  return {
    phase,
    messages,
    busy,
    prompt,
    /** 지금 턴에 펼칠 기준들. 최대 `TURN_SIZE` 개 */
    turnAxes,
    /** 「턴 2 / 3」 표시용 */
    turnIndex: ti,
    turnCount: turns.length,
    /** 무엇으로 보고 있나. 머리줄에 둔다 */
    categoryKo,
    /** 묻기 전에 이미 정해진 것. 머리줄에 둔다 — **대화에는 안 남긴다** */
    preset,
    chosen,
    /** 고쳐가기가 기준·선택지를 다시 쓴다 */
    tax,
    questionOf,
    applyChosen,
    setBuilt,
    start,
    choose,
    skipAxis,
    writeIn,
    next,
    finishNow,
    reset,
  }
}
