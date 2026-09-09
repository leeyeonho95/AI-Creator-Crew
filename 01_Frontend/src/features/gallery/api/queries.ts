import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  StyleListSchema,
  TagSuggestionListSchema,
  WorkDetailSchema,
  WorkPageSchema,
} from '@/shared/api/schema'
import type { GalleryParams } from '../model/useGalleryParams'

/** 스타일 8종. 필터 칩과 작품 수. 자주 안 바뀌므로 오래 들고 있는다.
 *
 *  비활성 스타일은 목록에서 숨긴다. 신규 배정만 막는 것이라
 *  기존 작품·레이팅·봉인된 시즌은 그대로 살아 있고 직접 URL 접근도 된다.
 *  블록체인 스펙 v9 §3-2 (ADM-08) */
export function useStyles({ includeInactive = false } = {}) {
  return useQuery({
    queryKey: ['styles'],
    queryFn: () => request('/styles', StyleListSchema),
    staleTime: 10 * 60 * 1000,
    select: (rows) => (includeInactive ? rows : rows.filter((s) => s.isActive)),
  })
}

/** 갤러리 목록.
 *
 *  커서 페이지네이션이라 무한 스크롤 중에 새 작품이 올라와도
 *  이미 본 항목이 밀리거나 중복되지 않는다. BE 협의 §2-4 */
export function useWorks({ styleId, tags, sort }: GalleryParams) {
  return useInfiniteQuery({
    queryKey: ['works', { styleId, tags: tags.join(','), sort }],
    initialPageParam: null as string | null,
    queryFn: ({ pageParam }) =>
      request('/works', WorkPageSchema, {
        query: {
          style: styleId ?? undefined,
          tags: tags.length > 0 ? tags.join(',') : undefined,
          sort,
          cursor: pageParam ?? undefined,
        },
      }),
    getNextPageParam: (last) => last.nextCursor,
  })
}

/** 지금 고른 태그와 **함께 쓰인** 태그. 탐색이 끊기지 않게 하는 장치다. SC-04 */
export function useTagSuggestions(tags: string[]) {
  return useQuery({
    queryKey: ['tags', 'suggest', tags.join(',')],
    queryFn: () =>
      request('/tags/suggest', TagSuggestionListSchema, {
        query: { with: tags.length > 0 ? tags.join(',') : undefined },
      }),
    staleTime: 60 * 1000,
  })
}

export function useWorkDetail(id: string | undefined) {
  return useQuery({
    queryKey: ['work', id],
    queryFn: () => request(`/works/${id}`, WorkDetailSchema),
    enabled: !!id,
  })
}
