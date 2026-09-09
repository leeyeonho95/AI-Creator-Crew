import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { MyWorkPageSchema } from '@/shared/api/schema'
import { z } from 'zod'

export type MyWorksTab = 'submitted' | 'archive'

/** 내 작품. 탭 두 개 — 출품한 것과 스튜디오 보관함. SC-15 */
export function useMyWorks(tab: MyWorksTab) {
  return useInfiniteQuery({
    queryKey: ['me', 'works', tab],
    initialPageParam: null as string | null,
    queryFn: ({ pageParam }) =>
      request('/me/works', MyWorkPageSchema, {
        query: { tab, cursor: pageParam ?? undefined },
      }),
    getNextPageParam: (last) => last.nextCursor,
  })
}

export function useToggleHidden() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ workId, isHidden }: { workId: string; isHidden: boolean }) =>
      request(`/me/works/${workId}/hidden`, z.object({ isHidden: z.boolean() }), {
        method: 'POST',
        body: { isHidden },
      }),
    onSuccess: () => void qc.invalidateQueries({ queryKey: ['me', 'works'] }),
  })
}
