import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { api } from '../api'
import type { ChosenAxis, CoachAxis, CoachOption, ParsedAxis, Taxonomy } from '../api/schema'
import type { Shot } from './shot'
import { labelOf } from '../lib/optionLabel'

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
 *  「다음」만 누르고 지나가게 된다. */
const TURN_SIZE = 3

/** 「주제 안에 이미 있나」를 **안 보는** 기준.
 *
 *  개수는 사전 표현이 「하나」·「둘」·「셋」이라 너무 짧아서, 주제 문장에 우연히
 *  들어가기만 해도 걸린다 — 「둘레길」에 「둘」이 있다. 개수는 서버에
 *  `/coach/subject-count` 라는 제 길이 따로 있다. */
const ABSORB_EXEMPT = new Set(['count'])

/** 목록에서 주제를 가리키는 이름. 기준 하나처럼 다루지만 사전이 없다.
 *
 *  ⚠️ **`chosen` 에 들어가는 모양이 다르다.** 다른 기준은 `{entry}` 인데 주제는
 *     `{value_en, value_ko}` 다 — 조립이 번역된 영어를 문장 머리에 그대로 쓴다.
 *     그래서 「고른 것인가」를 볼 때 주제만 따로 봐야 한다 (`TurnCard`). */
export const SUBJECT = 'subject'

export type Phase = 'idle' | 'parsing' | 'asking' | 'assembling' | 'done'

export interface Msg {
  id: number
  who: 'user' | 'ai'
  text: string
  /** 「왜 묻는지」 한 줄. 되묻기가 잔소리로 읽히지 않게 하는 장치다 */
  why?: string
  /** 프롬프트로 못 고치는 한계를 알릴 때 */
  hard?: boolean
  /** 그때 만든 그림들. **대화에 남는다** — 스크롤을 올리면 지난 라운드가 보인다 */
  shots?: Shot[]
  /** 그 그림들을 만든 상태.
   *
   *  **그림만 남겨서는 부족하다.** 3라운드까지 간 뒤 1라운드 그림을 기준으로
   *  잡으면 그림은 1라운드인데 정해진 것은 3라운드라, 「고친 곳만 달라졌다」가
   *  깨진다. 그래서 그때의 `chosen` 과 문장을 통째로 들고 있다가 되돌린다 */
  snap?: { chosen: Record<string, ChosenAxis>; prompt: string }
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

/** `n` 개 이하로 **고르게** 나눈다. 남는 것은 앞 턴에 붙인다.
 *
 *  앞에서부터 `n` 개씩 끊으면 4개가 `3+1` 이 되어 **마지막 턴에 하나만** 남는다.
 *  카드 하나에 질문 하나는 앞 카드들과 결이 안 맞는다. `2+2` 로 나눈다.
 *
 *  **뒤가 아니라 앞을 채운다** — 5개를 `2+3` 으로 나누면 첫 턴이 허전하다.
 *  처음 보는 화면이 제일 중요하다. `3+2` 로 간다. */
function chunk<T>(xs: T[], n: number): T[][] {
  if (xs.length <= n) return xs.length ? [xs] : []
  const parts = Math.ceil(xs.length / n)
  const base = Math.floor(xs.length / parts)
  let extra = xs.length % parts
  const out: T[][] = []
  let i = 0
  for (let p = 0; p < parts; p += 1) {
    const take = base + (extra > 0 ? 1 : 0)
    if (extra > 0) extra -= 1
    out.push(xs.slice(i, i + take))
    i += take
  }
  return out
}

/** 성격이 비슷한 기준끼리 묶어 턴을 만든다.
 *
 *  **`priority` 순으로 그냥 자르면 안 된다.** 그 순서는 「무엇을 먼저 정해야
 *  나머지 뜻이 정해지나」일 뿐이라, 자세(장면)와 앵글(구도)이 한 턴에 섞인다.
 *  섞이면 「지금 무엇을 정하는 중인지」가 흐려진다.
 *
 *  서버 사전의 `group` 이 그 묶음이다 — **1 장면 · 2 구도 · 3 분위기.**
 *  프로토타입의 `groupsOf()` 와 같은 방식으로, 같은 묶음은 떨어져 있어도 모은다.
 *  묶음이 `TURN_SIZE` 를 넘으면 그 안에서 다시 자른다.
 *
 *  `group` 이 없으면(옛 서버) 묶음 하나로 보고 순서대로 자른다 — 전과 같아진다. */
function turnsOf(names: string[], groupOf: (n: string) => number | null): string[][] {
  const slots: { g: number | null; axes: string[] }[] = []
  for (const n of names) {
    const g = groupOf(n)
    let slot = slots.find((x) => x.g === g)
    if (!slot) {
      slot = { g, axes: [] }
      slots.push(slot)
    }
    slot.axes.push(n)
  }
  return slots.flatMap((s) => chunk(s.axes, TURN_SIZE))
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
  /** 이 그림에 동작이 있나. **거리를 고를 때 미리 알리는 데** 쓴다 */
  const [hasAction, setHasAction] = useState(false)
  const [prompt, setPrompt] = useState('')
  const [busy, setBusy] = useState(false)

  /** 주인공 되묻기를 기준 하나처럼 꾸민 것. 서버가 만들어 준 선택지로 채운다.
   *  `null` 이면 안 묻는다 — 이미 구체적이거나 서버가 쓸 만한 걸 못 만든 경우 */
  const [subjectAxis, setSubjectAxis] = useState<CoachAxis | null>(null)
  /** 되묻기 전의 주제. 골랐다가 취소하면 여기로 돌아온다 */
  const origSubject = useRef<ChosenAxis | null>(null)
  /** 지금 몇 번째 턴인가. **뒤에서 온 응답이 볼 수 있어야** 한다 —
   *  효과 밖에서 읽으므로 상태로는 낡은 값을 본다 */
  const tiRef = useRef(0)
  useEffect(() => {
    tiRef.current = ti
  }, [ti])

  const byName = useCallback(
    (name: string): CoachAxis | undefined =>
      name === SUBJECT ? (subjectAxis ?? undefined) : tax?.axes.find((a) => a.name === name),
    [tax, subjectAxis],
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
    /* ⚠️ **끝난 화면은 되돌리지 않는다.**
     *
     * 전에는 무조건 `idle` 로 돌렸다. 그러면 프롬프트를 다 만든 뒤(`done`)에
     * 뒤늦게 뭔가 실패했을 때 화면이 **처음 상태로 돌아간다** — 되묻기에서 고른
     * 것이 전부 「비어 있음」으로 보이고, 고쳐가기에 들어가도 바꿀 기준이 없다.
     * 실제로 그렇게 걸렸다 (2026-09-26).
     *
     * 실패는 말풍선으로 알리면 된다. 이미 만든 것까지 버릴 이유가 없다. */
    setPhase((p) => (p === 'done' ? p : 'idle'))
    setBusy(false)
  }

  /** 기준 하나에 띄울 질문.
   *
   *  `level === 1` 은 **말은 했지만 방향이 없는** 경우다. 그냥 원래 질문을 띄우면
   *  「아까 말했는데 왜 또 묻지」가 되므로, 한 말을 되비추고 좁혀 묻는다.
   *
   *  ⚠️ **문구를 화면이 짓지 않는다.** 사전(`coaching/taxonomy.py`)의 `q1` 을 쓴다.
   *     화면이 따로 지으면 사전을 고쳐도 안 따라와 두 벌이 된다.
   *     `q1` 이 없는 옛 서버를 만나면 그때만 대신 짓는다. */
  const questionOf = useCallback(
    (axis: CoachAxis): Question => {
      const p = parsed[axis.name]
      const why = axis.why ?? null
      if (p?.level === 1 && p.value_ko) {
        const q1 = axis.question_vague
        return {
          text: q1
            ? q1.replace('{value}', `「${p.value_ko}」`)
            : `「${p.value_ko}」라고 하셨는데, 어느 쪽일까요?`,
          why,
        }
      }
      return { text: axis.question ?? `${axis.ko}을(를) 알려주세요`, why }
    },
    [parsed],
  )

  /** 조립. 턴을 다 돌았거나 「이대로 만들기」를 누르면 여기로 온다 */
  const build = useCallback(async (picked: Record<string, ChosenAxis>) => {
    setPhase('assembling')
    try {
      /* **개수는 주어를 다시 옮겨야 반영된다.**
       *
       * 조립기는 개수를 문장에 따로 안 넣는다 — 주어가 이미 말하기 때문이다
       * (`assemble.py`: 「clause 가 빈 기준(개수)은 서술형 문장에 넣지 않는다」).
       * 그래서 주어를 복수로 바꾸지 않으면 「여럿」을 골라도 프롬프트는
       * `a young businessperson` 인 채로 남는다. 실제로 그랬다 (2026-09-23).
       *
       * 복수형은 코드로 만들면 틀린다(person/people). 서버가 옮겨준다.
       *
       * ⚠️ **실패해도 조립은 그대로 간다.** 개수 하나 때문에 정리 전체가
       *    날아가면 앞에서 고른 것을 다 잃는다 */
      let use = picked
      const cnt = picked['count']
      const subj = picked['subject']
      const countKo = cnt?.entry?.ko ?? cnt?.extra ?? ''
      if (countKo && subj?.value_ko) {
        try {
          const r = await api.subjectCount(subj.value_ko, countKo)
          if (r.en) use = { ...picked, subject: { ...subj, value_en: r.en } }
        } catch {
          // 개수만 못 살린다. 나머지는 그대로 만든다
        }
      }

      const built = await api.assemble(use)
      setPrompt(built.prompt)
      /* ⚠️ **없는 기능을 말하지 않는다.** 전에는 「마음에 안 드는 곳은 바로
         고쳐도 됩니다」였는데, 이 단계에서 고칠 길이 없다 — 할 수 있는 것은
         만들기·다시 하기·복사뿐이다. 고치기를 붙이게 되면 그때 문구도 되돌린다 */
      push(msg('ai', '이렇게 정리했어요. 이대로 만들어 볼까요?'))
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
        setHasAction(Boolean(p.has_action))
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
        /** 주제가 이미 말한 것. 묻지도 조립하지도 않고 **화면에만** 보인다 */
        const inSubject: Preset[] = []
        for (const [name, a] of Object.entries(src)) {
          if (name === 'subject' || a?.level !== 2 || !a.value_ko) continue
          /* ⚠️ **주제가 이미 말한 것은 문장에 안 넣는다.**
           *
           * 서버가 `in_subject` 로 표시해 준다. 「밥 먹는 고양이」의 「밥 먹는」이
           * 그렇다 — 주제 영어(`a cat eating cat food`)에 이미 들어 있어서, 또 넣으면
           * `a cat eating cat food, eating food` 가 되고 서로 부딪힌다.
           *
           * `skipped` 로 넣는다. 아래 `absorbed` 와 같은 모양이다 —
           * **묻지 않고**(`filled` 에 있으니 `rest` 에서 빠진다), **조립에도 안 들어가고**
           * (서버 `_live()` 가 거른다), 화면 머리줄에는 「정해둠」으로 보인다.
           * 안 보여주면 「내가 쓴 걸 안 읽었나」가 된다 */
          if (a.in_subject) {
            filled[name] = { skipped: true }
            inSubject.push({ ko: t.axis_ko[name] ?? name, value: a.value_ko })
            continue
          }
          /* 사전에 있는 표현이면 그 항목을 쓴다.
           *
           * ⚠️ **사전 밖이면 `value_en` 을 쓴다. 한국어를 넣으면 안 된다.**
           *    전에는 `{ extra: a.value_ko }` 였다. 서버가 사전 밖 값을 버리던
           *    시절에는 이 경로가 거의 안 탔는데, 서버가 「이미 말한 것은 다시
           *    묻지 않는다」로 바뀌자 **한국어가 그대로 프롬프트에 실렸다** —
           *    `A photograph of ..., 작업하고 있는, ... 사무실, ...` (2026-09-23).
           *    SDXL 은 그걸 그대로 토큰으로 먹고 그림이 망가진다.
           *
           *    영어가 없으면 아예 채우지 않는다. 그 기준은 되묻기로 넘어가고,
           *    `classify` 가 영어로 옮겨준다 — 한국어를 싣는 것보다 낫다 */
          const hit = t.axes.find((x) => x.name === name)?.options.find((o) => o.ko === a.value_ko)
          if (!hit && !a.value_en) continue
          filled[name] = hit ? { entry: hit } : { extra: a.value_en! }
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

        /* **남은 것을 다 묻는다. 상한을 두지 않는다.**
           전에는 앞 9개만 물어서, 아무것도 안 적어도 시간대·의상은 **영영 안
           물었다.** 그러면 「간단히 쓰면 많이 묻고 자세히 쓰면 적게 묻는다」가
           성립하지 않는다 — 대충 쓴 사람에게 오히려 덜 묻게 된다.
           몇 개를 물을지는 **서버의 `axes_for(category)`** 가 정한다.

           **선택지가 없는 기준은 뺀다.** `order` 에는 있는데 `axes` 에 없는
           이름이 오면 빈 블록이 생겨 화면에 구멍이 뚫린다.

           ⚠️ 위 두 블록(`filled`)이 **다 끝난 뒤에** 걸러야 한다. 먼저 걸러내면
              이미 채워진 기준이 질문 목록에 남는다 */
        const rest = t.order.filter((n) => !filled[n] && t.axes.some((a) => a.name === n))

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
          ...inSubject,
          ...absorbed,
        ])

        setChosen(filled)
        setTurns(turnsOf(rest, (n) => t.axes.find((a) => a.name === n)?.group ?? null))
        setTi(0)
        setBusy(false)

        if (!rest.length) {
          await build(filled)
          return
        }
        setPhase('asking')

        /* **주인공을 되묻는다 — 다만 첫 턴을 띄운 뒤에.**
           주제가 제일 중요하니 맨 앞에서 물어야 할 것 같지만, 그러면 LLM 한 번을
           더 기다린 뒤에야 첫 화면이 뜬다. 사용자가 화풍·조명을 고르는 동안
           뒤에서 받아두면 **대기가 0** 이고, 준비되면 다음 턴으로 끼운다.

           실패해도 조용히 넘어간다 — 있으면 좋은 것이지 없으면 못 쓰는 게 아니다 */
        origSubject.current = filled[SUBJECT] ?? null
        void api
          .subjectAsk(subj?.value_ko ?? text, p.category ?? undefined, subj?.value_en ?? '')
          .then((ask) => {
            if (!ask.needed || ask.options.length < 3) return
            setSubjectAxis({
              name: SUBJECT,
              ko: '주제',
              question: ask.question,
              why: '주인공이 그림을 가장 크게 바꿉니다',
              question_vague: null,
              priority: -1,
              group: null,
              /* `en` 은 조각이 아니라 **완성된 주제**다. 그래서 `clause` 에도
                 같은 값을 넣는다 — 조립은 주제를 `value_en` 으로 따로 읽는다 */
              options: ask.options.map((o) => ({
                ko: o.ko,
                term: o.en,
                clause: o.en,
                verified: false,
              })),
            })
            /* **지금 턴 바로 다음에** 끼운다. 맨 앞에 넣으면 이미 고르고 있던
               카드가 뒤로 밀려 사용자가 하던 일이 사라진 것처럼 보인다 */
            setTurns((prev) => {
              if (prev.some((t2) => t2.includes(SUBJECT))) return prev
              const at = Math.min(tiRef.current + 1, prev.length)
              return [...prev.slice(0, at), [SUBJECT], ...prev.slice(at)]
            })
          })
          .catch(() => {})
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
      /* 주제는 키 이름이 다르다(`value_en`·`value_ko`) — 조립이 번역된 영어를
         문장 머리에 그대로 쓴다. 그리고 **비워둘 수 없다.** 취소하면 지우는 게
         아니라 되묻기 전의 주제로 돌아간다 */
      if (name === SUBJECT) {
        const same = prev[SUBJECT]?.value_en === o.term
        next[SUBJECT] = same
          ? (origSubject.current ?? { value_en: o.term, value_ko: o.ko })
          : { value_en: o.term, value_ko: o.ko }
        return next
      }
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
      /* ⚠️ **주제는 비워두면 안 된다.** `skipped` 로 두면 조립이 걸러내서
         주인공 없는 문장이 나간다. 되묻기 전의 주제로 돌린다 */
      if (name === SUBJECT) {
        if (origSubject.current) next[SUBJECT] = origSubject.current
        return next
      }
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
          push(msg('ai', r.askback.question, { why: `${ko}. 위에서 골라도 됩니다` }))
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
          /* 부르는 말로 적는다. **저장되는 값은 사전의 `ko` 그대로다** —
             화면에서 「가깝게(상반신)」을 골랐는데 대화에는 「상반신」이 남으면
             같은 것을 두 이름으로 부르는 꼴이 된다 */
          return v ? `${a.ko} ${labelOf(a.name, v)}` : null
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

  /** 「이전」. **앞 턴으로 돌아가 다시 고른다.**
   *
   *  한 턴 안에서는 아무 때나 다시 눌러 바꿀 수 있는데, 「다음」을 누르면 그
   *  카드가 사라져 **돌아갈 길이 없었다.** 세 번째 턴에서 첫 턴의 화풍을
   *  바꾸고 싶어지면 처음부터 다시 하는 수밖에 없었다.
   *
   *  **고른 것은 지우지 않는다.** 돌아가면 그때 고른 것이 눌린 채로 보이고,
   *  바꾸고 싶은 것만 바꾸면 된다. 지우면 돌아간 게 벌이 된다. */
  const prevTurn = useCallback(() => {
    if (busy || phase !== 'asking' || ti === 0) return
    setTi(ti - 1)
  }, [busy, phase, ti])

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

  /** 한 라운드를 **대화에 남긴다.**
   *
   *  전에는 그림이 페이지 상태로만 있어서 다음 배치를 시작하면 사라졌다 —
   *  두 장을 보고 고치고 나면 앞의 것이 화면에서 없어져 무엇에서 무엇으로 왔는지
   *  되짚을 수가 없었다 (2026-09-26 요청).
   *
   *  ⚠️ **같은 라운드를 두 번 남기지 않는다.** 부르는 쪽이 `workId` 로 막는다. */
  const noteShots = useCallback((shots: Shot[], text: string, snap: Msg['snap']) => {
    if (!shots.length) return
    push(msg('ai', text, { shots, ...(snap ? { snap } : {}) }))
  }, [])

  /** 사전이 없으면 받아온다.
   *
   *  **사전은 첫 입력(`start`)에서만 채워진다.** 그런데 고쳐가기는 첫 입력 없이도
   *  열릴 수 있다 — 가이드를 껐다 켜면 이 훅은 새로 시작하는데 그림(`shots`)은
   *  페이지가 들고 있어 살아남는다. 그때 사전이 없으면 「어디를 바꿔볼까요?」에
   *  **고를 기준이 하나도 없다.**
   *
   *  전에는 그 경우 고쳐가기를 아예 안 열었는데, 그러면 **그림까지 안 보였다.**
   *  막는 대신 받아온다. 카테고리를 모르므로 기본(전체) 사전을 쓴다.
   *
   *  ⚠️ **한 번만 시도한다.** 실패했는데 계속 부르면 효과가 돌 때마다 요청이 나간다 */
  const taxTried = useRef(false)
  const ensureTax = useCallback(() => {
    if (tax || taxTried.current) return
    taxTried.current = true
    void api
      .taxonomy()
      .then(setTax)
      .catch(() => {
        /* 못 받아도 대화는 살아 있다. 고쳐가기만 안 열린다 */
      })
  }, [tax])

  const reset = useCallback(() => {
    setPhase('idle')
    setMessages([])
    setTurns([])
    setTi(0)
    setChosen({})
    setParsed({})
    setPreset([])
    setCategoryKo(null)
    setHasAction(false)
    setSubjectAxis(null)
    origSubject.current = null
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
    hasAction,
    /** 묻기 전에 이미 정해진 것. 머리줄에 둔다 — **대화에는 안 남긴다** */
    preset,
    chosen,
    /** 고쳐가기가 기준·선택지를 다시 쓴다 */
    tax,
    questionOf,
    applyChosen,
    setBuilt,
    noteShots,
    ensureTax,
    start,
    choose,
    skipAxis,
    writeIn,
    next,
    prevTurn,
    finishNow,
    reset,
  }
}
