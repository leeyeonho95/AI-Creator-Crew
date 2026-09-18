import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { MyWorkListSchema, WorkReportSchema, type MyWorkFilter } from '@/shared/api/schema'
import { z } from 'zod'

export type MyWorksTab = 'submitted' | 'archive'

/** 한 쪽에 몇 개. 내 작품은 훑어보는 목록이라 24는 너무 길다 */
export const MY_WORKS_SIZE = 10

export interface MyWorksQuery {
  tab: MyWorksTab
  page: number
  filter: MyWorkFilter
  styleId: string | null
}

/** 내 작품. 탭 두 개 — 출품한 것과 스튜디오 보관함. SC-15
 *
 *  **번호 페이지라 커서를 안 쓴다.** 쪽을 넘길 때 목록이 통째로 사라졌다
 *  다시 나타나면 눈이 튀므로, 새 쪽이 올 때까지 이전 쪽을 그대로 둔다. */
export function useMyWorks({ tab, page, filter, styleId }: MyWorksQuery) {
  return useQuery({
    queryKey: ['me', 'works', tab, page, filter, styleId],
    queryFn: () =>
      request('/users/me/works', MyWorkListSchema, {
        query: {
          tab,
          page,
          size: MY_WORKS_SIZE,
          filter: filter === 'all' ? undefined : filter,
          style: styleId ?? undefined,
        },
      }),
    placeholderData: keepPreviousData,
  })
}

export function useToggleHidden() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ workId, isHidden }: { workId: string; isHidden: boolean }) =>
      request(`/users/me/works/${workId}/hidden`, z.object({ isHidden: z.boolean() }), {
        method: 'POST',
        body: { isHidden },
      }),
    onSuccess: () => void qc.invalidateQueries({ queryKey: ['me', 'works'] }),
  })
}

/** SC-16 작품 성적 리포트. 집계는 서버가 한다 */
export function useWorkReport(workId: string | undefined) {
  return useQuery({
    queryKey: ['me', 'works', workId, 'report'],
    queryFn: () => request(`/users/me/works/${workId}/report`, WorkReportSchema),
    enabled: workId !== undefined,
  })
}
