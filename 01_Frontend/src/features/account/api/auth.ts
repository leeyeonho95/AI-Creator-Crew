import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { AuthResultSchema, AvailabilityCheckSchema } from '@/shared/api/schema'
import { meQueryKey } from '../model/session'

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
