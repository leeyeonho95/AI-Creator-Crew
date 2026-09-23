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
/* 랜딩 띠와 게임 시작 화면이 쓰는 미리보기 여덟 장.
 *
 * **`rating` 을 먼저 묻고, 비면 최신으로 떨어뜨린다.**
 *
 * `sort=rating` 은 레이팅이 붙은 작품만 준다. 그런데 작품이 올라와도 투표가 한 번도 안 돌면
 * 레이팅이 없어서 0건이다 — 실제로 작품 24장이 들어간 배포에서 랜딩과 게임 시작 화면의 액자가
 * 통째로 비어 있었다 (2026-09-22).
 *
 * 이 자리는 「1등부터 8등」이 아니라 「괜찮은 그림 여덟 장」이면 된다. 순위가 생기기 전에는
 * 최신이 그 일을 한다. 투표가 돌기 시작하면 저절로 레이팅 순으로 바뀐다.
 *
 * 두 화면이 같은 열쇠를 쓰므로 한 번만 받는다. */
export function useWorkPreview() {
  return useQuery({
    queryKey: ['works', 'preview'],
    queryFn: async () => {
      const top = await request('/works', WorkPageSchema, { query: { sort: 'rating', limit: 8 } })
      if (top.items.length > 0) return top
      return request('/works', WorkPageSchema, { query: { sort: 'recent', limit: 8 } })
    },
    staleTime: 5 * 60 * 1000,
  })
}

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
