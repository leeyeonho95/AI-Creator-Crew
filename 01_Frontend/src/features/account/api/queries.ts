import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  MyProfileSchema,
  PublicProfileSchema,
  SettingsSchema,
  WalletSchema,
  type LedgerReason,
  type Settings,
} from '@/shared/api/schema'
import { meQueryKey } from '../model/session'

/** SC-24 내 프로필 */
export function useMyProfile() {
  return useQuery({
    queryKey: ['me', 'profile'],
    queryFn: () => request('/me/profile', MyProfileSchema),
  })
}

/** SC-25 공개 프로필. **로그인 없이 열린다** — 밖에 보내는 포트폴리오다 */
export function usePublicProfile(handle: string | undefined) {
  return useQuery({
    queryKey: ['users', handle],
    queryFn: () => request(`/users/${handle}`, PublicProfileSchema),
    enabled: handle !== undefined,
  })
}

/** 한 쪽에 몇 줄. 내 작품과 같은 값으로 맞춘다 */
export const WALLET_SIZE = 10

/** SC-26 토큰 내역 */
export function useWallet(page: number, reason: LedgerReason | null) {
  return useQuery({
    queryKey: ['me', 'wallet', page, reason],
    queryFn: () =>
      request('/me/wallet', WalletSchema, {
        query: { page, size: WALLET_SIZE, reason: reason ?? undefined },
      }),
    // 쪽을 넘길 때 목록이 통째로 사라졌다 다시 나타나면 눈이 튄다
    placeholderData: keepPreviousData,
  })
}

/** SC-27 내 정보 */
export function useSettings() {
  return useQuery({
    queryKey: ['me', 'settings'],
    queryFn: () => request('/me/settings', SettingsSchema),
  })
}

export function useUpdateSettings() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (patch: Partial<Settings>) =>
      request('/me/settings', SettingsSchema, { method: 'PATCH', body: patch }),
    onSuccess: (next) => {
      qc.setQueryData(['me', 'settings'], next)
      // 닉네임이 바뀌면 네브바와 계정 메뉴도 같이 바뀌어야 한다
      void qc.invalidateQueries({ queryKey: meQueryKey })
      void qc.invalidateQueries({ queryKey: ['me', 'profile'] })
    },
  })
}
