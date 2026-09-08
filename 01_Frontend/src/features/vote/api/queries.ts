import { useMutation, useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { z } from 'zod'
import {
  AvailabilitySchema,
  PairBatchSchema,
  PlayResultSchema,
  PlaySessionSchema,
  TodayStatSchema,
  type PlayMode,
} from '@/shared/api/schema'

/** 스타일 8종의 투표 가능 여부를 한 번에. 하나씩 부르면 SC-06 이 8번 호출한다 */
export function useAvailability() {
  return useQuery({
    queryKey: ['play', 'availability'],
    queryFn: () => request('/play/availability', AvailabilitySchema),
    staleTime: 60 * 1000,
  })
}

export function useTodayStat() {
  return useQuery({
    queryKey: ['play', 'today'],
    queryFn: () => request('/play/today', TodayStatSchema),
    staleTime: 30 * 1000,
  })
}

export function useStartPlay() {
  return useMutation({
    mutationFn: (body: { styleId: string; mode: PlayMode; targetPairs: number | null }) =>
      request('/play/start', PlaySessionSchema, { method: 'POST', body }),
  })
}

/** 여러 쌍을 한 번에 받는다.
 *
 *  한 쌍씩 받으면 선택할 때마다 왕복을 기다린다. 명세는 200ms 안에 넘어가라고 한다.
 *  BE 협의 §2-8 */
export function fetchPairs(sessionId: string, count = 3) {
  return request(`/play/${sessionId}/next`, PairBatchSchema, { query: { count } })
}

const PickAckSchema = z.object({ donePairs: z.number() })

export function sendPick(
  sessionId: string,
  body: { pairId: string; winnerId: string; elapsedMs: number },
) {
  return request(`/play/${sessionId}/pick`, PickAckSchema, { method: 'POST', body })
}

export function finishPlay(sessionId: string) {
  return request(`/play/${sessionId}/finish`, PlayResultSchema, { method: 'POST' })
}
