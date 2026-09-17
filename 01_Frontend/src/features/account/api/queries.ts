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

/* 프로필 사진.
 *
 * **설정 전체를 돌려받는다.** 주소만 받아서 PATCH 를 한 번 더 치면 그 사이에
 * 화면이 옛 사진을 들고 있는 구간이 생긴다. 한 번에 끝낸다.
 *
 * 지우기는 따로 엔드포인트를 안 만든다 — 설정 PATCH 에 null 을 넣으면 된다.
 */
export function useUploadProfileImage() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (file: File) => {
      const form = new FormData()
      form.append('file', file)
      return request('/me/profile-image', SettingsSchema, { method: 'POST', body: form })
    },
    onSuccess: (next) => applySettings(qc, next),
  })
}

export function useRemoveProfileImage() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () =>
      request('/me/settings', SettingsSchema, {
        method: 'PATCH',
        body: { profileImage: null },
      }),
    onSuccess: (next) => applySettings(qc, next),
  })
}

/** 설정이 바뀌면 같이 바뀌어야 하는 것들. 네브바 아바타·내 프로필이 여기 붙는다 */
function applySettings(qc: ReturnType<typeof useQueryClient>, next: Settings) {
  qc.setQueryData(['me', 'settings'], next)
  void qc.invalidateQueries({ queryKey: meQueryKey })
  void qc.invalidateQueries({ queryKey: ['me', 'profile'] })
}

export function useUpdateSettings() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (patch: Partial<Settings>) =>
      request('/me/settings', SettingsSchema, { method: 'PATCH', body: patch }),
    // 닉네임이 바뀌면 네브바와 계정 메뉴도 같이 바뀌어야 한다
    onSuccess: (next) => applySettings(qc, next),
  })
}
