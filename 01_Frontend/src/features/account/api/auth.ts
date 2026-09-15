import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { API_BASE, request } from '@/shared/api/client'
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

/* 싸피·구글·카카오로 계속하기.
 *
 * **호출이 아니라 이동이다.** 서버가 `GET /api/auth/{provider}/login` 에서
 * 제공자로 리다이렉트하고, 콜백을 처리한 뒤 우리 주소로 돌려보낸다.
 * fetch 로 부르면 리다이렉트를 따라가 버려서 로그인 창이 안 뜬다.
 *
 * 돌아올 때 쿼리가 붙는다.
 *   성공  ?result=success&provider=ssafy|google|kakao
 *   실패  ?result=failure&provider=…&reason={코드}
 *
 * **그 쿼리를 믿고 로그인 처리하지 않는다.** 주소창은 누구나 고칠 수 있다.
 * 안내만 띄우고 실제 판정은 /users/me 로 다시 확인한다. MR !23 계약 */

/** 제공자에게 보낸다. 이 함수는 돌아오지 않는다 */
export function startOAuth(provider: OAuthProvider) {
  window.location.assign(`${API_BASE}/auth/${provider}/login`)
}

/** 돌아온 직후의 결과. 주소에서 읽고 바로 지운다 */
export interface OAuthReturn {
  ok: boolean
  provider: string | null
  reason: string | null
}

/* 한 번만 읽고 결과를 기억한다.
 *
 * 주소를 지우는 부수효과가 있어서 두 번째 호출은 아무것도 못 찾는다.
 * 기억해두면 렌더 중에 불러도 안전하고 StrictMode 의 두 번 실행도 견딘다. */
let cached: OAuthReturn | null | undefined

export function readOAuthReturn(): OAuthReturn | null {
  if (cached !== undefined) return cached

  const q = new URLSearchParams(window.location.search)
  const result = q.get('result')
  if (result !== 'success' && result !== 'failure') {
    cached = null
    return null
  }

  const out: OAuthReturn = {
    ok: result === 'success',
    provider: q.get('provider'),
    reason: q.get('reason'),
  }

  // 새로고침하면 또 뜬다. 흔적을 지운다 — 코드·state 도 주소에 남기지 않는다
  for (const k of ['result', 'provider', 'reason', 'code', 'state']) q.delete(k)
  const rest = q.toString()
  window.history.replaceState({}, '', window.location.pathname + (rest ? `?${rest}` : ''))

  cached = out
  return out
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
