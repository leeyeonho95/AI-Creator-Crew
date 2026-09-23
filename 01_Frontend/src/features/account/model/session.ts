import { useQuery } from '@tanstack/react-query'
import { ApiError, request } from '@/shared/api/client'
import { MeSchema, type Me } from '@/shared/api/schema'

/* 로그인 상태의 유일한 출처.
 *
 * 토큰을 직접 들여다보지 않는다. JWT 를 디코딩해서 role 을 읽지도 않는다.
 * 서버가 /api/users/me 로 알려주는 것만 믿는다. MR !23 계약
 */

export const meQueryKey = ['me'] as const

async function fetchMe(): Promise<Me | null> {
  try {
    return await request('/users/me', MeSchema)
  } catch (e) {
    // 비로그인은 에러가 아니라 상태다.
    if (e instanceof ApiError && e.status === 401) return null
    throw e
  }
}

export function useSession() {
  const query = useQuery({
    queryKey: meQueryKey,
    queryFn: fetchMe,
    staleTime: 5 * 60 * 1000,
    retry: false,
  })

  return {
    me: query.data ?? null,
    isLoading: query.isLoading,
    isLoggedIn: query.data != null,
    isAdmin: query.data?.role === 'ADMIN',
  }
}
