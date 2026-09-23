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

/** 아직 서버에 안 닿은 선택들.
 *
 *  화면은 응답을 기다리지 않고 다음 쌍으로 넘어간다(200ms 규칙).
 *  그래서 **마지막 선택이 도착하기 전에 finish 가 먼저 갈 수 있다.**
 *  실제로 10쌍을 골랐는데 서버가 9쌍으로 정산하는 걸 확인했다. */
const inFlight = new Set<Promise<unknown>>()

export function sendPick(
  sessionId: string,
  body: { pairId: string; winnerId: string; elapsedMs: number },
) {
  const p = request(`/play/${sessionId}/pick`, PickAckSchema, { method: 'POST', body })
  inFlight.add(p)
  return p.finally(() => inFlight.delete(p))
}

/** 남은 선택이 전부 서버에 닿을 때까지 기다린다. finish 직전에 부른다. */
export async function settlePicks() {
  await Promise.allSettled([...inFlight])
}

export function finishPlay(sessionId: string) {
  return request(`/play/${sessionId}/finish`, PlayResultSchema, { method: 'POST' })
}
