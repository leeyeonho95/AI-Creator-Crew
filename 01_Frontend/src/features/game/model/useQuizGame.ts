import { useCallback, useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { request } from '@/shared/api/client'
import type { GameTally } from '@/shared/api/schema'
import { meQueryKey } from '@/features/account/model/session'

/* 안목 게임 한 판.
 *
 * 두 게임(SC-09 레이팅 · SC-10 프롬프트)이 흐름이 같다 —
 * **문제 받기 → 고르기 → 결과 보기 → 다음.**
 *
 * **답을 고른 뒤 바로 다음 문제로 넘어가지 않는다.** 정답과 근거를 보는
 * 단계가 이 게임의 값이다. 자동으로 넘기면 뭘 틀렸는지 모른 채 끝난다.
 *
 * 채점은 서버가 한다. 정답을 프론트에 내려주면 개발자 도구로 다 보인다.
 *
 * **효과로 불러오지 않는다.** 판 번호와 문제 번호를 쿼리 키에 넣으면
 * 나머지는 react-query 가 한다 — 중복 요청도, 언마운트 취소도 공짜다.
 * 다른 화면이 다 그렇게 가져온다.
 */

const StartSchema = z.object({ gameId: z.string(), total: z.number() })

export type Stage =
  /** 아직 판을 안 열었다. **들어오자마자 시작하지 않는다** — 몇 문제인지
   *  얼마를 버는지 보고 누르는 게 순서다. 투표(`/play`)와 같다 */
  'ready' | 'loading' | 'asking' | 'revealed' | 'done' | 'empty' | 'error'

export interface QuizGame<Q, A extends GameTally> {
  stage: Stage
  quiz: Q | null
  answer: A | null
  /** 내가 고른 보기. 화면이 「내가 이걸 골랐다」를 표시하려면 있어야 한다.
   *  결과와 같이 낡는다 — 다음 문제가 오면 null */
  pickedId: string | null
  /** 지금까지 맞힌 수 */
  correctCount: number
  earned: number
  total: number
  /** 두고 온 판이 있다. 시작 화면 단추가 「이어하기」가 된다 */
  resumable: boolean
  /** 판을 연다. `ready` 에서만 뜻이 있다 */
  begin: () => void
  /** 다음 문제를 받아오는 중. **이때 「다음 문제」를 또 누를 수 있으면 안 된다** */
  busy: boolean
  pick: (choiceId: string) => void
  next: () => void
  /** 판을 저장한 채 시작 화면으로 나간다 */
  leave: () => void
  restart: () => void
}

interface Options<Q, A extends GameTally> {
  /** `/game/rating` 처럼 종류를 가르는 경로 조각 */
  kind: 'rating' | 'prompt'
  quizSchema: z.ZodType<Q>
  answerSchema: z.ZodType<A>
}

/* 한 번 받은 문제는 다시 받지 않는다.
 *
 * 채점을 넘기면 서버 쪽 커서가 다음 문제로 옮겨간다. 같은 키를 다시
 * 가져오면 **이미 답한 자리에 다음 문제가 들어와** 화면이 어긋난다.
 * 창을 다시 봤다고 재요청하는 일이 없어야 한다. */
const ONCE = {
  staleTime: Infinity,
  gcTime: 0,
  retry: false,
  refetchOnMount: false,
  refetchOnWindowFocus: false,
  refetchOnReconnect: false,
} as const

/* 보던 판을 기억한다.
 *
 * **작품을 보러 나갔다 돌아오면 처음부터 다시 시작하던 문제.** 게임이 탐색으로
 * 이어지길 바라면서 정작 나갔다 오면 판이 날아가면 아무도 안 누른다.
 *
 * 문제 번호는 안 들고 있어도 된다 — **커서는 서버가 쥐고 있다.** 판 번호만
 * 있으면 다음 `GET /quiz` 가 알아서 이어서 준다. */
interface Saved {
  gameId: string
  total: number
}

const savedKey = (kind: string) => `game:${kind}`

function readSaved(kind: string): Saved | null {
  try {
    const raw = globalThis.sessionStorage?.getItem(savedKey(kind))
    if (!raw) return null
    const v = JSON.parse(raw) as Partial<Saved>
    return typeof v.gameId === 'string' && typeof v.total === 'number'
      ? { gameId: v.gameId, total: v.total }
      : null
  } catch {
    return null
  }
}

function writeSaved(kind: string, v: Saved | null) {
  try {
    if (v) globalThis.sessionStorage?.setItem(savedKey(kind), JSON.stringify(v))
    else globalThis.sessionStorage?.removeItem(savedKey(kind))
  } catch {
    // 저장소가 막힌 환경이면 이어하기만 안 된다. 게임은 돈다
  }
}

export function useQuizGame<Q, A extends GameTally>({
  kind,
  quizSchema,
  answerSchema,
}: Options<Q, A>): QuizGame<Q, A> {
  const qc = useQueryClient()

  /** 판 번호. 올리면 새 게임이 시작된다 */
  const [round, setRound] = useState(0)
  /** 문제 번호. 올리면 다음 문제를 가져온다 */
  const [step, setStep] = useState(0)
  /** 채점 결과. **어느 문제의 결과인지 같이 들고 있는다** — 다음 문제가
   *  도착하는 순간 저절로 낡아서 화면이 알아서 넘어간다 */
  const [graded, setGraded] = useState<{ quizId: string; picked: string; data: A } | null>(null)
  /** 맞힌 수·번 토큰은 판 전체 누계다. 문제가 바뀌어도 남는다 */
  const [tally, setTally] = useState<GameTally | null>(null)
  const [finished, setFinished] = useState(false)
  /* 보던 판이 있어도 **바로 이어가지 않는다.**
   *
   * 전에는 저장된 판이 있으면 시작 화면을 건너뛰고 곧장 이어갔다. 그런데
   * 판이 도는 중에 다른 탭으로 가면 「그만둘까요」를 묻게 되면서(`LeaveGuard`)
   * 나가는 것이 의도된 행동이 됐다. 의도해서 나간 사람을 다음에 들어올 때
   * 말없이 판 한가운데로 되돌려 놓으면 그게 더 놀랍다.
   *
   * 시작 화면을 한 번 보여주고, 단추만 「이어하기」로 바꾼다. */
  const [started, setStarted] = useState(false)
  /** 두고 온 판이 있나. 시작 화면의 단추 이름이 이걸로 갈린다 */
  const resumable = readSaved(kind) !== null && !started

  const game = useQuery({
    queryKey: ['game', kind, round],
    queryFn: async () => {
      // 이어할 판이 있으면 새로 만들지 않는다. 「한 판 더」는 round 를 올려서 온다
      const keep = round === 0 ? readSaved(kind) : null
      if (keep) return keep

      const started = await request(`/game/${kind}/start`, StartSchema, { method: 'POST' })
      writeSaved(kind, started)
      return started
    },
    enabled: started,
    ...ONCE,
  })

  const gameId = game.data?.gameId
  const total = game.data?.total ?? 0

  const quiz = useQuery({
    queryKey: ['game', kind, round, gameId, step],
    queryFn: () => request(`/game/${kind}/${gameId}/quiz`, quizSchema),
    enabled: gameId !== undefined && total > 0 && !finished,
    /* 다음 문제를 받아오는 동안 방금 본 결과를 그대로 둔다. 스켈레톤으로
       한 번 깜빡이면 방금 뭘 틀렸는지 읽던 줄이 사라진다.

       **문제 번호만 바뀐 경우로 한정한다.** 판이 바뀌었는데 지난 문제를
       들고 있으면 새 판 화면에 남의 문제가 그려진다. */
    placeholderData: (prev, prevQuery) => {
      const k = prevQuery?.queryKey
      return k && k[2] === round && k[3] === gameId ? prev : undefined
    },
    ...ONCE,
  })

  /** 지금 화면에 있는 문제의 식별자. 채점 결과를 여기에 묶어 둔다 */
  const quizId = (quiz.data as unknown as { quizId?: string } | undefined)?.quizId

  const grade = useMutation({
    mutationFn: (choiceId: string) =>
      request(`/game/${kind}/${gameId}/answer`, answerSchema, {
        method: 'POST',
        body: { workId: choiceId },
      }),
    onSuccess: (a, choiceId) => {
      if (quizId) setGraded({ quizId, picked: choiceId, data: a })
      setTally(a)
      // 번 만큼 잔액이 늘었다. 네브바가 같이 바뀌어야 한다
      void qc.invalidateQueries({ queryKey: meQueryKey })
    },
  })

  /** 지금 화면에 있는 문제의 결과만 보여준다. 다음 문제가 오면 null 이 된다 */
  const current = graded && graded.quizId === quizId ? graded : null
  const answer = current?.data ?? null

  /* 서버가 「끝난 게임입니다」로 닫았는데 **성적을 들고 있지 않은** 경우.
   *
   * 끝까지 풀고 「결과 보기」를 안 누른 채 나갔다가 돌아오면 이렇게 된다 —
   * 저장된 판 번호는 남아 있고(그 버튼을 눌러야 지운다) 서버 쪽 판은 이미
   * 끝나 있다.
   *
   * **여기서 결과 화면을 그리면 0점이라고 거짓말을 한다.** 맞힌 수와 번
   * 토큰은 페이지가 들고 있던 값이라 다시 들어오면 비어 있는데, 화면은
   * 그걸 그대로 `0 / 5`·`+0 T` 로 그린다. 실제로는 3개를 맞히고 15 T 를
   * 벌었을 수도 있다(토큰은 문제마다 바로 적립되므로 지갑에는 들어 있다).
   *
   * 모르는 값을 지어내지 않는다. 저장된 판을 버리고 시작 화면으로 돌린다.
   *
   * 🟡 제대로 된 답은 **서버에 그 판의 성적을 물어보는 것**이다. 그 창구가
   *    아직 없다 — BE 요청 건(2026-09-19). 생기면 여기서 받아서 보여준다. */
  const staleGame = quiz.isError && tally === null

  useEffect(() => {
    if (!staleGame) return
    writeSaved(kind, null)
    setStarted(false)
    /* ⚠ **저장소만 비우면 모자란다.** 판 번호는 `['game', kind, round]`
       쿼리에도 들어 있고 그쪽은 `staleTime: Infinity` 라 안 지워진다.
       그대로 두면 다시 「시작하기」를 눌러도 같은 번호를 캐시에서 꺼내
       또 끝난 게임을 받고 곧바로 여기로 돌아온다 — 버튼이 먹통이 된다.
       번호를 올리면 열쇠가 바뀌어 새 판을 만든다 */
    setRound((r) => r + 1)
  }, [staleGame, kind])

  const stage: Stage = !started
    ? 'ready'
    : finished
      ? 'done'
      : game.isError || grade.isError
        ? 'error'
        : game.isPending
          ? 'loading'
          : // 낼 문제가 없는 경우가 있다 — 공개된 프롬프트가 모자라면 그렇다
            total === 0
            ? 'empty'
            : answer
              ? 'revealed'
              : staleGame
                ? // 끝난 판인데 성적을 모른다. 위 효과가 시작 화면으로 돌린다
                  'ready'
                : // 서버가 「끝난 게임입니다」로 닫았고 성적은 들고 있다
                  quiz.isError
                  ? 'done'
                  : quiz.data
                    ? 'asking'
                    : 'loading'

  /* 화면의 버튼이 열려 있는 조건과 **똑같이** 막는다. 여기서만 따로
     판단하면 버튼은 눌리는데 아무 일도 안 일어나는 상태가 생긴다 */
  const pick = useCallback(
    (choiceId: string) => {
      if (!gameId || !quizId || answer || grade.isPending) return
      grade.mutate(choiceId)
    },
    [gameId, quizId, answer, grade],
  )

  /* 다음 문제가 오기 전까지는 방금 본 결과가 그대로 있다. 그 사이에 또
     누르면 문제 번호만 앞질러 달려서 서버와 어긋난다 */
  const busy = quiz.isFetching || grade.isPending

  /** 결과는 문제 번호에 묶여 있다. 번호만 올리면 저절로 지워진다 */
  const next = useCallback(() => {
    if (busy) return
    if (tally?.done) {
      // 끝난 판을 기억하고 있으면 다음에 들어왔을 때 404 를 받는다
      writeSaved(kind, null)
      setFinished(true)
      return
    }
    setStep((s) => s + 1)
  }, [busy, tally, kind])

  /* 「한 판 더」.
   *
   * **곧바로 새 판을 열지 않고 시작 화면으로 돌린다.** 판을 여는 순간 서버에
   * 게임이 하나 만들어지는데, 결과를 보고 단추를 누른 사람이 그걸 원한 건지는
   * 아직 모른다 — 몇 문제인지·얼마를 버는지 다시 보고 누르는 게 순서다.
   * 들어오자마자 판을 안 여는 것과 같은 이유다. */
  const restart = useCallback(() => {
    writeSaved(kind, null)
    setStarted(false)
    setGraded(null)
    setTally(null)
    setStep(0)
    setFinished(false)
    // 열쇠를 바꿔야 `queryFn` 이 저장된 판을 안 보고 새로 만든다
    setRound((r) => r + 1)
  }, [kind])

  return {
    stage,
    quiz: quiz.data ?? null,
    answer,
    pickedId: current?.picked ?? null,
    correctCount: tally?.correctCount ?? 0,
    earned: tally?.totalEarned ?? 0,
    total,
    /** 두고 온 판이 있으면 그 판을, 없으면 새 판을 연다 */
    resumable,
    begin: () => setStarted(true),
    busy,
    pick,
    next,
    leave: () => setStarted(false),
    restart,
  }
}
