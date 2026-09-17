import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { request } from '@/shared/api/client'
import { meQueryKey } from '@/features/account/model/session'
import {
  MentorAskResultSchema,
  MentorInboxSchema,
  MentorListSchema,
  MentorProfileSchema,
  MentoringStatusSchema,
  MentoringThreadSchema,
  type MentorSort,
} from '@/shared/api/schema'

/* 멘토링 §8.7.
 *
 * **돈이 움직이는 화면이다.** 요청하면 토큰이 예치되고, 답변이 끝나야
 * 멘토에게 넘어간다. 그래서 요청·답변·거절 뒤에는 잔액을 반드시 다시 읽는다 —
 * 네브바 숫자가 안 맞으면 「돈이 어디 갔지」가 된다.
 */

export const mentorKeys = {
  list: (styleId: string | null, sort: MentorSort) => ['mentors', styleId, sort] as const,
  profile: (userId: string | undefined) => ['mentors', userId] as const,
  inbox: ['mentorings', 'inbox'] as const,
  mine: ['mentorings', 'mine'] as const,
  thread: (id: string | undefined) => ['mentorings', id] as const,
}

/** SC-18 멘토 찾기 */
export function useMentorList(styleId: string | null, sort: MentorSort) {
  return useQuery({
    queryKey: mentorKeys.list(styleId, sort),
    queryFn: () =>
      request('/mentors', MentorListSchema, {
        query: { style: styleId ?? undefined, sort },
      }),
  })
}

/** SC-19 멘토 프로필 */
export function useMentorProfile(userId: string | undefined) {
  return useQuery({
    queryKey: mentorKeys.profile(userId),
    queryFn: () => request(`/mentors/${userId}`, MentorProfileSchema),
    enabled: userId !== undefined,
  })
}

const MyMentoringsSchema = z.object({
  items: z.array(
    z.object({
      threadId: z.string(),
      status: MentoringStatusSchema,
      mentorNickname: z.string(),
      styleId: z.string(),
      price: z.number(),
      minutesLeft: z.number().nullable(),
    }),
  ),
})
export type MyMentoring = z.infer<typeof MyMentoringsSchema>['items'][number]

/** 내가 보낸 요청. 멘토 찾기 옆에 붙는다 — **예치한 토큰이 어디 있는지**가
 *  목록을 다시 볼 때마다 보여야 한다 */
export function useMyMentorings() {
  return useQuery({
    queryKey: mentorKeys.mine,
    queryFn: () => request('/mentorings/mine', MyMentoringsSchema),
  })
}

/** SC-20 요청 보내기 */
export function useAskMentor() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (input: {
      mentorId: string
      workId: string | null
      question: string
      styleId: string
    }) => request('/mentorings', MentorAskResultSchema, { method: 'POST', body: input }),
    onSuccess: () => {
      // 토큰이 빠져나갔다. 네브바와 내 요청 목록이 같이 바뀐다
      void qc.invalidateQueries({ queryKey: meQueryKey })
      void qc.invalidateQueries({ queryKey: mentorKeys.mine })
    },
  })
}

/** SC-21 받은 요청함 */
export function useMentorInbox() {
  return useQuery({
    queryKey: mentorKeys.inbox,
    queryFn: () => request('/mentorings/inbox', MentorInboxSchema),
  })
}

/** SC-22 대화 */
export function useMentoringThread(id: string | undefined) {
  return useQuery({
    queryKey: mentorKeys.thread(id),
    queryFn: () => request(`/mentorings/${id}`, MentoringThreadSchema),
    enabled: id !== undefined,
  })
}

function useThreadMutation<V>(
  path: (id: string) => string,
  body: (v: V) => Record<string, unknown>,
  id: string,
) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (v: V) =>
      request(path(id), MentoringThreadSchema, { method: 'POST', body: body(v) }),
    onSuccess: (t) => {
      qc.setQueryData(mentorKeys.thread(id), t)
      void qc.invalidateQueries({ queryKey: mentorKeys.inbox })
      void qc.invalidateQueries({ queryKey: mentorKeys.mine })
      void qc.invalidateQueries({ queryKey: meQueryKey })
    },
  })
}

/** 수락·거절. **거절이 응답률을 깎지 않는다** — 깎으면 멘토가 거절 대신
 *  방치하게 되고, 그게 요청자에게 더 나쁘다 */
export function useRespondToRequest(id: string) {
  return useThreadMutation<boolean>(
    (i) => `/mentorings/${i}/respond`,
    (accept) => ({ accept }),
    id,
  )
}

export function useAnswerThread(id: string) {
  return useThreadMutation<string>(
    (i) => `/mentorings/${i}/answer`,
    (text) => ({ text }),
    id,
  )
}

export function useRateThread(id: string) {
  return useThreadMutation<boolean>(
    (i) => `/mentorings/${i}/rate`,
    (helpful) => ({ helpful }),
    id,
  )
}

export function useArchiveThread(id: string) {
  return useThreadMutation<boolean>(
    (i) => `/mentorings/${i}/archive`,
    (archived) => ({ archived }),
    id,
  )
}
