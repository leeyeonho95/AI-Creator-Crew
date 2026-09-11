import { useCallback, useState } from 'react'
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

export type Stage = 'loading' | 'asking' | 'revealed' | 'done' | 'empty' | 'error'

export interface QuizGame<Q, A extends GameTally> {
  stage: Stage
  quiz: Q | null
  answer: A | null
  /** 지금까지 맞힌 수 */
  correctCount: number
  earned: number
  total: number
  /** 다음 문제를 받아오는 중. **이때 「다음 문제」를 또 누를 수 있으면 안 된다** */
  busy: boolean
  pick: (choiceId: string) => void
  next: () => void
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
  const [graded, setGraded] = useState<{ quizId: string; data: A } | null>(null)
  /** 맞힌 수·번 토큰은 판 전체 누계다. 문제가 바뀌어도 남는다 */
  const [tally, setTally] = useState<GameTally | null>(null)
  const [finished, setFinished] = useState(false)

  const game = useQuery({
    queryKey: ['game', kind, round],
    queryFn: () => request(`/game/${kind}/start`, StartSchema, { method: 'POST' }),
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
    onSuccess: (a) => {
      if (quizId) setGraded({ quizId, data: a })
      setTally(a)
      // 번 만큼 잔액이 늘었다. 네브바가 같이 바뀌어야 한다
      void qc.invalidateQueries({ queryKey: meQueryKey })
    },
  })

  /** 지금 화면에 있는 문제의 결과만 보여준다. 다음 문제가 오면 null 이 된다 */
  const answer = graded && graded.quizId === quizId ? graded.data : null

  const stage: Stage = finished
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
            : // 서버가 「끝난 게임입니다」로 닫았다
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
      setFinished(true)
      return
    }
    setStep((s) => s + 1)
  }, [busy, tally])

  const restart = useCallback(() => {
    setGraded(null)
    setTally(null)
    setStep(0)
    setFinished(false)
    setRound((r) => r + 1)
  }, [])

  return {
    stage,
    quiz: quiz.data ?? null,
    answer,
    correctCount: tally?.correctCount ?? 0,
    earned: tally?.totalEarned ?? 0,
    total,
    busy,
    pick,
    next,
    restart,
  }
}
