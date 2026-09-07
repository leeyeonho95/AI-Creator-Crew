import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  StyleListSchema,
  TagSuggestionListSchema,
  WorkDetailSchema,
  WorkPageSchema,
} from '@/shared/api/schema'
import type { GalleryParams } from '../model/useGalleryParams'

/** 스타일 8종. 필터 칩과 작품 수. 자주 안 바뀌므로 오래 들고 있는다. */
export function useStyles() {
  return useQuery({
    queryKey: ['styles'],
    queryFn: () => request('/styles', StyleListSchema),
    staleTime: 10 * 60 * 1000,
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
