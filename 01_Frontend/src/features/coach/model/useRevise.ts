import { useCallback, useState } from 'react'
import { api } from '../api'
import type { ChosenAxis, CoachAxis, CoachOption, Taxonomy } from '../api/schema'
import type { Shot } from './shot'

/* `Shot` 은 대화도 쓰므로 `model/shot.ts` 로 옮겼다.
   여기서 다시 내보낸다 — 부르는 자리가 여럿이라 한꺼번에 바꾸면 무엇이 바뀌었는지
   묻히고, import 를 고치는 커밋과 기능을 고치는 커밋이 섞인다 */
export type { Shot }

/* 생성 이후 — 고쳐가기.
 *
 * 프로토타입(`kca/prototype-ai-coaching.html`)의 `stage0` ~ `applyChange` 를 옮겼다.
 * 되묻기(F1)가 **만들기 전**이라면 여기는 **만든 뒤**다.
 *
 * **이 루프가 가이드의 값이다.** 프롬프트를 한 번 만들어주는 것까지는 번역기도 한다.
 * 만든 뒤 「무엇 때문에 이렇게 나왔는지」를 갈라 보여주는 게 배우는 지점이다.
 *
 * 설계에서 가져온 규칙 셋 — 이걸 지키지 않으면 화면만 비슷하고 값은 없다.
 *
 *   ① **운과 문장을 먼저 가른다.** 같은 문장으로도 결과는 매번 다르다. 문장을 고치기
 *      전에 「여러 장이 비슷하게 아쉬운가」를 봐야 문장 문제인지 알 수 있다
 *   ② **한 번에 두 곳까지만** 바꾼다. 세 곳을 같이 바꾸면 무엇 때문에 달라졌는지 모른다
 *   ③ **교체가 기본**이다. 같은 기준에 표현을 둘 넣으면 서로 부딪힌다
 *
 * 서버는 `/coach/assemble` 하나만 쓴다 — LLM 을 안 부르는 순수 조립이다.
 * 이미지 판독(F3)은 여기 없다. 그건 **사람이 보고 고르는** 흐름이고, F3 는 VLM 이
 * 「반영 안 된 것」을 짚어주는 별개의 기능이다.
 */

export type Stage =
  /** 고쳐가기에 들어오지 않았다 */
  | 'none'
  /** 한 장 나왔다. 고를지 고칠지 */
  | 'shot'
  /** 운인가 문장인가 */
  | 'fork'
  /** 여러 장 중 기준 고르기 */
  | 'pick'
  /** 어디를 바꿀까 */
  | 'which'
  /** 무엇으로 바꿀까 */
  | 'replace'
  /** 이전과 지금 비교 */
  | 'compare'

/** 한 번에 고를 수 있는 기준 수. **셋이면 원인을 못 가린다** */
export const MAX_PICK = 2

/** 「같은 문장으로 더」에서 몇 장을 뽑나.
 *
 *  시드 탓인지 문장 탓인지를 가르는 게 목적이라 **한 장으로는 안 된다.**
 *  프로토타입도 V100 대기 때문에 3장에서 2장으로 줄였다.
 *
 *  ⚠️ **지정해서 바꿀 때는 이 값을 쓰지 않는다.** 거기는 늘 한 장이다 —
 *     아래 `build()` 참고. */
export const SHOTS = 2

export interface Revise {
  stage: Stage
  /** 기준으로 삼은 그림들. 비교의 「이전」 */
  baseSet: Shot[]
  /** 바꾸기로 고른 기준들. 최대 `MAX_PICK` */
  picked: string[]
  /** 고른 기준마다 무엇으로 바꿀지 */
  swap: Record<string, CoachOption>
  /** 바꾸기 전 문장. 비교에 나란히 놓는다 */
  prevPrompt: string
  /** 바꾼 뒤 문장 */
  nextPrompt: string
  /** 되묻기에서 이미 갈림길을 봤나. 두 번째부터는 건너뛴다 */
  seenFork: boolean
}

interface Args {
  /** 되묻기에서 정해진 것 */
  chosen: Record<string, ChosenAxis>
  tax: Taxonomy | null
  /** 지금 쓰고 있는 문장 */
  prompt: string
}

export function useRevise({ chosen, tax, prompt }: Args) {
  const [stage, setStage] = useState<Stage>('none')
  const [baseSet, setBaseSet] = useState<Shot[]>([])
  const [picked, setPicked] = useState<string[]>([])
  const [swap, setSwap] = useState<Record<string, CoachOption>>({})
  const [prevPrompt, setPrevPrompt] = useState('')
  const [nextPrompt, setNextPrompt] = useState('')
  const [seenFork, setSeenFork] = useState(false)
  const [note, setNote] = useState<string | null>(null)

  /** 바꿀 수 있는 기준들. 선택지가 없는 것은 바꿀 방법이 없으니 뺀다 */
  const axes: CoachAxis[] = (tax?.axes ?? []).filter((a) => a.options.length > 0)

  /** 그 기준에 지금 무엇이 들어 있나. 비어 있으면 「모델 기본값」이다 */
  const valueOf = useCallback(
    (name: string): string | null => {
      const c = chosen[name]
      if (!c || c.skipped) return null
      return c.entry?.ko ?? c.extra ?? null
    },
    [chosen],
  )

  /** 생성 결과가 왔다. **한 장이면 고를지 고칠지부터 묻는다** */
  const arrived = useCallback((shots: Shot[]) => {
    if (!shots.length) return
    /* ⚠️ **같은 그림을 두 번 담지 않는다.**
     *
     * 「2장 더」는 **한 장씩** 만들어서 `shots` 가 자라는 동안 이 함수가 여러 번
     * 불린다. 부르는 쪽이 `[...baseSet, ...shots]` 로 합치는데, 앞선 호출에서
     * `baseSet` 에 이미 들어간 장이 `shots` 에도 그대로 있어서 **두 번 담겼다** —
     * 화면에 같은 그림이 나란히 뜨고 React 도 키가 겹친다고 경고했다
     * (2026-09-26 화면 확인).
     *
     * 합치는 쪽을 고치지 않고 여기서 막는다. 부르는 자리가 셋이라 한 곳만
     * 고치면 나머지가 같은 자국을 다시 낸다. */
    const seen = new Set<string>()
    const uniq = shots.filter((s) => !seen.has(s.workId) && seen.add(s.workId))
    setBaseSet(uniq)
    setStage(uniq.length > 1 ? 'pick' : 'shot')
  }, [])

  /** 「고치고 싶어요」. 갈림길을 한 번은 보여준다 —
   *  운과 문장을 가르는 게 이 루프의 출발점이다 */
  const wantFix = useCallback(() => {
    setStage(seenFork ? 'which' : 'fork')
  }, [seenFork])

  /** 갈림길에서 「문장 고치기」 */
  const toWhich = useCallback(() => {
    setSeenFork(true)
    setNote(null)
    setStage('which')
  }, [])

  /** 갈림길에서 「같은 문장으로 더」. 실제 생성은 부르는 쪽이 한다 */
  const toMore = useCallback(() => {
    setSeenFork(true)
    setStage('pick')
  }, [])

  /** 여러 장 중 기준 한 장을 확정한다 */
  const useAsBase = useCallback((s: Shot) => {
    setBaseSet([s])
    setStage('which')
  }, [])

  /** 바꿀 기준을 고른다. 다시 누르면 취소.
   *  **셋째부터는 막고 이유를 말한다** — 잠기기만 하면 고장으로 보인다 */
  const togglePick = useCallback((name: string) => {
    setPicked((prev) => {
      if (prev.includes(name)) {
        setNote(null)
        return prev.filter((x) => x !== name)
      }
      if (prev.length >= MAX_PICK) {
        setNote(
          `한 번에 ${MAX_PICK}곳까지만 골라주세요. 세 곳을 같이 바꾸면 어느 것 때문에 달라졌는지 알 수 없어요.`,
        )
        return prev
      }
      setNote(null)
      return [...prev, name]
    })
  }, [])

  const toReplace = useCallback(() => {
    if (!picked.length) return
    setSwap({})
    setStage('replace')
  }, [picked.length])

  /** 그 기준을 무엇으로 바꿀지. **교체다** — 기존 것을 밀어낸다 */
  const chooseSwap = useCallback((name: string, o: CoachOption) => {
    setSwap((prev) => (prev[name]?.ko === o.ko ? prev : { ...prev, [name]: o }))
  }, [])

  /** 바꾼 문장을 만든다. **상태를 아직 안 건드린다** — 되돌릴 수 있어야 한다.
   *
   *  @returns 새 문장과 몇 장을 뽑을지. 생성은 부르는 쪽이 한다 */
  const build = useCallback(async (): Promise<{ prompt: string; shots: number } | null> => {
    const changes = picked.filter((n) => swap[n])
    if (!changes.length) return null

    /* ⚠️ **주제 없이 조립하지 않는다.**
     *
     * 조립기는 주제가 없으면 `an image` 로 때운다. 그러면 「병원에서 주사맞는
     * 아이」가 `An anime illustration of an image.` 가 되어, 고친 것과 아무
     * 상관없는 그림이 나온다 — 토큰만 쓰고 배우는 것도 없다. 실제로 그렇게
     * 나갔다 (2026-09-26).
     *
     * 되묻기 기록이 통째로 사라졌을 때 이렇게 된다. 여기서 막고 이유를 말한다. */
    if (!chosen['subject']?.value_en) {
      setNote('고칠 바탕이 사라졌어요. 머리의 「처음부터」로 다시 시작해주세요.')
      return null
    }

    const merged: Record<string, ChosenAxis> = { ...chosen }
    for (const n of changes) merged[n] = { entry: swap[n] }

    try {
      /* ⚠️ **「이전」도 지금의 `chosen` 으로 다시 조립한다.**
       *
       * 전에는 `prompt`(처음 조립했을 때의 문장)를 그대로 「이전」으로 썼다.
       * 그런데 그 사이 주인공 되묻기 결과가 도착해 주제가 바뀌면 **두 문장이
       * 서로 다른 바탕에서 나온다** — 화풍만 바꿨는데 주제까지 달라 보이고,
       * 「고친 곳만 달라졌다」가 성립하지 않는다. 실제로 그랬다 (2026-09-26):
       *
       *     이전  a black cat, eating, …
       *     지금  a black cat eating rice, eating, …   ← 주제가 바뀌었다
       *
       * 같은 바탕에서 **바꾼 것 하나만** 달라야 비교가 뜻을 갖는다.
       * `assemble` 은 서버 조립이라 LLM 을 안 타서 한 번 더 불러도 싸다. */
      const [base, built] = await Promise.all([api.assemble(chosen), api.assemble(merged)])
      setPrevPrompt(base.prompt)
      setNextPrompt(built.prompt)
      setStage('compare')
      /* **지정해서 바꿀 때는 한 장이다.**
         편차를 상쇄하려면 세트가 낫지만 장당 토큰이 그대로 나간다. 고칠 때마다
         두 배를 쓰면 여러 번 고쳐보는 걸 망설이게 되는데, **여러 번 고쳐보는 게
         이 루프의 목적**이다. 헷갈리면 유지한 뒤 「같은 문장으로 2장 더」로
         확인하는 길이 따로 있다.
         시드가 API 에 들어오면 나머지가 고정되어 이 한 장이 정확해진다 */
      return { prompt: built.prompt, shots: 1 }
    } catch {
      setNote('문장을 다시 만들지 못했어요. 잠시 뒤에 다시 시도해주세요.')
      return null
    }
  }, [chosen, picked, prompt, swap])

  /** 지금 고른 것을 **정해진 것에 얹은 결과.**
   *
   *  「유지」를 누르기 전까지 `chosen` 은 안 바뀌는데(되돌릴 수 있어야 하니까),
   *  지정해서 바꾼 그림을 대화에 남길 때는 **그 그림을 만든 상태**가 필요하다.
   *  `keep()` 이 쓰던 계산을 꺼내 둘이 같이 쓴다 — 두 벌로 두면 어긋난다. */
  const merged = useCallback((): Record<string, ChosenAxis> => {
    const got: Record<string, ChosenAxis> = { ...chosen }
    for (const n of picked) if (swap[n]) got[n] = { entry: swap[n] }
    return got
  }, [chosen, picked, swap])

  /** 「이걸로 유지」 — 바꾼 것을 확정한다.
   *
   *  **새 그림이 새 기준이 된다.** 여기서 기준을 안 옮기면 다음에 「고치고 싶어요」를
   *  눌렀을 때 옛 그림과 비교하게 되어, 무엇에서 무엇으로 갔는지가 어긋난다.
   *  문장도 같이 갈아 끼운다 — 화면에 보이는 그림과 문장이 달라지면 안 된다.
   *
   *  @param fresh 방금 나온 그림들. 이것이 새 기준이 된다
   *  @param goTo 확정한 뒤 어디로 갈까. 「이 그림에서 이어 고치기」는 `which` 다 —
   *              바꾼 것을 안고 **곧바로 다음 바꿀 곳**을 고른다
   *  @returns 확정된 선택과 문장. **부르는 쪽이 위로 올려보내야 한다** */
  const keep = useCallback(
    (
      fresh: Shot[],
      goTo: 'shot' | 'which' = 'shot',
    ): { chosen: Record<string, ChosenAxis>; prompt: string } => {
      const got = merged()
      const next = nextPrompt || prompt
      if (fresh.length) setBaseSet(fresh)
      setPicked([])
      setSwap({})
      setNextPrompt('')
      setNote(
        goTo === 'which'
          ? '이 그림에서 이어서 고칩니다. 바꾼 것은 그대로예요.'
          : '유지했습니다. 이 그림이 새 기준이 됩니다.',
      )
      setStage(goTo)
      return { chosen: got, prompt: next }
    },
    [merged, nextPrompt, prompt],
  )

  /** 되돌리기. 고른 것을 버리고 **문장과 기준 그림이 그대로** 남는다 */
  const undo = useCallback(() => {
    setPicked([])
    setSwap({})
    setNextPrompt('')
    setNote('되돌렸습니다. 문장과 기준 그림이 그대로예요.')
    setStage('shot')
  }, [])

  /** 고른 것을 버리고 **기준 그림에서 다시** 바꿀 곳을 고른다.
   *
   *  바꾸는 중(`replace`)에는 「다시 고르기」이고, 비교(`compare`)에서는
   *  **「이전」에서 이어 고치는 길**이다 — `chosen` 과 기준 그림이 그대로 남는다.
   *
   *  ⚠️ 전에는 비교 화면에서 이것이 **「다른 곳도 바꿔보기」**로 붙어 있었다.
   *     이름은 「도」인데 실제로는 **방금 바꾼 것을 버리고** 이전으로 돌아가서,
   *     화풍을 바꾼 뒤 구도도 바꾸려 하면 화풍이 사라졌다 (2026-09-26 화면 확인).
   *     지금은 두 그림 중 어디서 이어갈지를 **그림 옆에서 고르게** 한다. */
  const again = useCallback(() => {
    setPicked([])
    setSwap({})
    setStage('which')
  }, [])

  const reset = useCallback(() => {
    setStage('none')
    setBaseSet([])
    setPicked([])
    setSwap({})
    setPrevPrompt('')
    setNextPrompt('')
    setSeenFork(false)
    setNote(null)
  }, [])

  return {
    stage,
    baseSet,
    picked,
    swap,
    prevPrompt,
    nextPrompt,
    note,
    axes,
    valueOf,
    arrived,
    wantFix,
    toWhich,
    toMore,
    useAsBase,
    togglePick,
    toReplace,
    chooseSwap,
    build,
    keep,
    undo,
    again,
    reset,
  }
}
