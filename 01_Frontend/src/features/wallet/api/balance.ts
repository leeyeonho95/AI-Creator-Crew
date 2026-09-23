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

/** 화면이 쓰는 토큰 세 값. **표시는 `balance`, 판단은 `available`.**
 *
 *  사이트 안에서 토큰 숫자가 서로 달라 보이던 이유가 둘이었다(2026-09-23).
 *
 *  **① 출처가 셋이었다.** 네브바·계정 메뉴는 `/api/tokens/balance`, 내 프로필은
 *  `/api/users/me/profile` 의 `tokenBalance`, 스튜디오는 또 `/api/tokens/balance`
 *  를 따로 불렀다. 값은 결국 같은 체인 `balanceOf` 인데 캐시가 따로 놀아서
 *  화면마다 다른 시점의 숫자가 남았다. 이제 전부 이 훅 하나를 본다.
 *
 *  **② 어떤 곳은 `balance`, 어떤 곳은 `available` 을 그렸다.** 둘은 홀드만큼
 *  다르다. 네브바에 131 T 가 떠 있는데 멘토링이 「30 T 모자랍니다」라고 한 것이
 *  그 증상이다. 그래서 **보여주는 숫자는 `balance` 하나로 통일**했다 —
 *  메타마스크·체인·토큰 내역과 같은 수여야 사람이 대조할 수 있다.
 *
 *  `available` 은 **막을지 말지를 정할 때만** 쓴다. 그때는 홀드 때문이라고
 *  화면이 말해줘야 한다. 숫자가 다른 데는 이유가 있고, 그 이유를 감추면
 *  「왜 못 쓰냐」가 된다. */
export function useMyTokens() {
  const query = useTokenBalance()
  return {
    query,
    /** 체인 잔액. **화면에 적는 숫자는 늘 이것이다.** 모르면 null */
    balance: query.data?.balance ?? null,
    /** 생성 중이라 잡혀 있는 몫. 0 이면 balance 와 available 이 같다 */
    held: query.data?.held ?? 0,
    /** 지금 실제로 쓸 수 있는 몫(`balance - held`). **판단에만 쓴다** */
    available: query.data?.available ?? null,
  }
}
