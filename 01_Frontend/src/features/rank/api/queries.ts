import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  CreatorRankPageSchema,
  MonthlyCreatorRankPageSchema,
  MonthlyRankPageSchema,
  MyRankSchema,
  RankPageSchema,
} from '@/shared/api/schema'

/* 랭킹 조회.
 *
 * 두 탭이 같은 모양이라 훅도 같은 모양으로 둔다.
 *
 * **스타일이 정해지기 전에는 조회하지 않는다.** 스타일 목록이 도착해야 첫
 * 스타일을 알 수 있는데, 그동안 `style` 없이 부르면 스타일 구분 없는 집계를
 * 한 번 받아왔다가 곧바로 버린다. 화면도 그만큼 깜빡인다.
 */

export function useWorkRank(styleId: string | null) {
  return useInfiniteQuery({
    queryKey: ['rank', 'works', styleId],
    initialPageParam: null as string | null,
    queryFn: ({ pageParam }) =>
      request('/rankings/works', RankPageSchema, {
        query: { style: styleId ?? undefined, cursor: pageParam ?? undefined },
      }),
    getNextPageParam: (last) => last.nextCursor,
    enabled: styleId !== null,
  })
}

export function useCreatorRank(styleId: string | null) {
  return useInfiniteQuery({
    queryKey: ['rank', 'users', styleId],
    initialPageParam: null as string | null,
    queryFn: ({ pageParam }) =>
      request('/rankings/creators', CreatorRankPageSchema, {
        query: { style: styleId ?? undefined, cursor: pageParam ?? undefined },
      }),
    getNextPageParam: (last) => last.nextCursor,
    enabled: styleId !== null,
  })
}

/* 월별. 주소만 다르고 모양은 누적과 같다.
   **캐시 키를 확실히 가른다** — 같은 키를 쓰면 누적에서 월별로 넘어갈 때
   모양이 다른 행이 잠깐 그려진다 */

export function useMonthlyWorkRank(styleId: string | null) {
  return useInfiniteQuery({
    queryKey: ['rank', 'monthly', 'works', styleId],
    initialPageParam: null as string | null,
    queryFn: ({ pageParam }) =>
      request('/rankings/monthly/works', MonthlyRankPageSchema, {
        query: { style: styleId ?? undefined, cursor: pageParam ?? undefined },
      }),
    getNextPageParam: (last) => last.nextCursor,
    enabled: styleId !== null,
  })
}

export function useMonthlyCreatorRank(styleId: string | null) {
  return useInfiniteQuery({
    queryKey: ['rank', 'monthly', 'users', styleId],
    initialPageParam: null as string | null,
    queryFn: ({ pageParam }) =>
      request('/rankings/monthly/creators', MonthlyCreatorRankPageSchema, {
        query: { style: styleId ?? undefined, cursor: pageParam ?? undefined },
      }),
    getNextPageParam: (last) => last.nextCursor,
    enabled: styleId !== null,
  })
}

/** 내 위치. 스타일을 바꾸면 같이 바뀐다 */
export function useMyRank(styleId: string | null) {
  return useQuery({
    queryKey: ['rank', 'me', styleId],
    queryFn: () =>
      request('/rankings/me', MyRankSchema, { query: { style: styleId ?? undefined } }),
    enabled: styleId !== null,
  })
}
