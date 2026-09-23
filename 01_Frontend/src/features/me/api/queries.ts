import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  MyWorkListSchema,
  WorkPatchSchema,
  WorkReportSchema,
  type MyWorkFilter,
} from '@/shared/api/schema'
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

/* 숨김·재공개. WRK-12
 *
 * **두 화면이 같이 쓴다** — 내 작품 목록(SC-15)과 작품 상세(SC-05). 상세에도
 * 같은 버튼이 있는데 거기 것은 핸들러가 아예 없어서 눌러도 아무 일이 없었다.
 *
 * 그래서 목록만 비우면 모자란다. 상세에서 숨기면 `['work', id]` 가 그대로
 * 남아서 버튼 이름이 「숨김」에 머물고, 다시 누르면 같은 값을 또 보낸다 —
 * 서버는 멱등이라 성공하지만 화면은 계속 안 바뀐 것으로 보인다. */
export function useToggleHidden() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ workId, isHidden }: { workId: string; isHidden: boolean }) =>
      request(`/users/me/works/${workId}/hidden`, z.object({ isHidden: z.boolean() }), {
        method: 'POST',
        body: { isHidden },
      }),
    onSuccess: (_data, { workId }) => {
      void qc.invalidateQueries({ queryKey: ['me', 'works'] })
      void qc.invalidateQueries({ queryKey: ['work', workId] })
      // 숨긴 작품은 공개 갤러리에서 빠진다. 안 비우면 목록에 그대로 남는다
      void qc.invalidateQueries({ queryKey: ['works'] })
    },
  })
}

/** 보낸 것만 바뀐다. 빠진 키는 서버가 건드리지 않는다 — 계약은
 *  `02_Backend/docs/features/artwork/work-actions.md` */
export interface WorkPatchInput {
  workId: string
  /** 비우려면 빈 문자열. `undefined` 는 「건드리지 말라」다 */
  description?: string
  /** 전부 지우려면 `[]` */
  hashtags?: string[]
  /** 요청은 **대문자**다. 응답만 소문자로 온다 */
  promptVisibility?: 'PUBLIC' | 'FOR_SALE' | 'PRIVATE'
  /** 판매일 때만. 정밀도 때문에 문자열이다 */
  promptPriceRaw?: string
}

/* 출품한 작품의 메타데이터 수정. WRK-08 해시태그 · WRK-09 설명 · WRK-13 프롬프트 공개 범위
 *
 * **작품 상세(SC-05)의 「수정」이 이걸 부른다.** 전에는 그 버튼에 핸들러가 없었고
 * 서버에도 경로가 없었다 — 둘을 같이 붙였다.
 *
 * 숨김과 같은 캐시를 비운다. 태그가 바뀌면 갤러리 검색 결과가 달라지고, 설명·공개
 * 범위가 바뀌면 상세가 달라진다. */
export function useUpdateWork() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: ({ workId, ...body }: WorkPatchInput) =>
      request(`/users/me/works/${workId}`, WorkPatchSchema, { method: 'PATCH', body }),
    onSuccess: (_data, { workId }) => {
      void qc.invalidateQueries({ queryKey: ['work', workId] })
      void qc.invalidateQueries({ queryKey: ['me', 'works'] })
      void qc.invalidateQueries({ queryKey: ['works'] })
      // 태그를 고치면 「함께 쓰인 태그」 제안도 달라진다. GAL-04
      void qc.invalidateQueries({ queryKey: ['tags', 'suggest'] })
    },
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
