import { useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { TokenBalanceSchema, type TokenBalance } from '@/shared/api/schema'
import { useSession } from '@/features/account/model/session'

/** 캐시 키. 생성이 토큰을 잡으면 `useGenerate` 가 이 자리를 직접 고쳐 쓴다 */
export const balanceQueryKey = ['tokens', 'balance'] as const

/** 온체인 토큰 잔액.
 *
 *  **`/api/users/me` 에 얹지 않고 따로 부른다.** 그 경로는 모든 화면이 세션 판정에
 *  쓰는데, 거기에 체인을 물리면 RPC 가 흔들릴 때 전원이 로그아웃된다
 *  (`docs/API_연결_계획.md` §2.3). 그래서 잔액만 이 경로로 뺐다.
 *
 *  **체인 값이라 오래 들고 있지 않는다.** 투표로 벌거나 지갑에서 직접 보내면 서버를
 *  거치지 않고 바뀐다. 30초면 화면을 다시 열었을 때 맞는 값이 보인다.
 *
 *  **재시도하지 않는다.** 실패는 대개 RPC 장애(503)라 몇 번을 더 물어도 같다.
 *  화면이 「확인할 수 없습니다 · 다시 시도」를 그려 사람이 누르게 한다. */
export function useTokenBalance() {
  const { isLoggedIn } = useSession()

  return useQuery<TokenBalance>({
    queryKey: balanceQueryKey,
    queryFn: () => request('/tokens/balance', TokenBalanceSchema),
    // 비로그인은 401 이다. 물어볼 이유가 없다
    enabled: isLoggedIn,
    staleTime: 30 * 1000,
    retry: false,
  })
}
