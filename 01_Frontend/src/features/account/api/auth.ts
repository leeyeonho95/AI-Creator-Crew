import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { request } from '@/shared/api/client'
import { AuthResultSchema, AvailabilityCheckSchema } from '@/shared/api/schema'
import type { OAuthProvider } from '@/shared/api/schema'
import { meQueryKey } from '../model/session'
import { ENTRANCE_SEEN_KEY } from '@/features/landing/ui/Entrance'

/** 아이디·닉네임 중복 확인. 입력 중에 부르므로 디바운스는 부르는 쪽에서 한다 */
export function useNameCheck(kind: 'id' | 'nickname', value: string, enabled: boolean) {
  return useQuery({
    queryKey: ['auth', 'check', kind, value],
    queryFn: () =>
      request(`/auth/check-${kind === 'id' ? 'id' : 'nickname'}`, AvailabilityCheckSchema, {
        query: { value },
      }),
    enabled: enabled && value.length > 0,
    staleTime: 30 * 1000,
  })
}

export function useSignup() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { handle: string; password: string; nickname: string }) =>
      request('/auth/signup', AuthResultSchema, { method: 'POST', body }),
    // 가입 즉시 로그인 상태가 된다. 세션 캐시를 응답으로 바로 채운다
    onSuccess: (r) => qc.setQueryData(meQueryKey, r.me),
  })
}

export function useLogin() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (body: { handle: string; password: string; remember: boolean }) =>
      request('/auth/login', AuthResultSchema, { method: 'POST', body }),
    onSuccess: (r) => qc.setQueryData(meQueryKey, r.me),
  })
}

/** 싸피·구글·카카오로 계속하기.
 *
 *  **실서버에서는 이 자리가 리다이렉트다.** 브라우저를 제공자에게 보내고
 *  콜백에서 코드를 받아 서버가 세션을 만든다. 여기서 토큰을 받아 들고 있으면
 *  안 된다 — 프론트가 access token 을 만지는 순간 XSS 한 방에 계정이 넘어간다.
 *  BE 가 붙기 전까지는 목이 곧바로 로그인 상태를 내려준다. */
export function useOAuth() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (provider: OAuthProvider) =>
      request(`/auth/oauth/${provider}`, AuthResultSchema, { method: 'POST' }),
    onSuccess: (r) => qc.setQueryData(meQueryKey, r.me),
  })
}

/** 로그아웃.
 *
 *  **캐시를 통째로 비운다.** `me` 만 지우면 내 작품·지갑·받은 요청함이
 *  캐시에 남아서, 다음 사람이 같은 브라우저로 들어오면 남의 것이 한 번
 *  스쳐 보인다. 공용 PC 에서 실제로 일어난다.
 *
 *  **입장 기록도 지운다.** 미술관을 나갔으니 다음에 들어올 때 또 문을
 *  지나는 게 맞다. 안 지우면 로그아웃해도 랜딩이 전시장부터 뜬다. */
export function useLogout() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => request('/auth/logout', z.void(), { method: 'POST' }),
    onSuccess: () => {
      qc.setQueryData(meQueryKey, null)
      qc.clear()
      try {
        globalThis.sessionStorage?.removeItem(ENTRANCE_SEEN_KEY)
      } catch {
        // 저장소가 막혀 있으면 입장 연출만 한 번 건너뛴다
      }
    },
  })
}
