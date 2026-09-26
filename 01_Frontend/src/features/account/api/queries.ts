import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import {
  MeSchema,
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
    queryFn: () => request('/users/me/profile', MyProfileSchema),
  })
}

/** SC-25 공개 프로필. **로그인 없이 열린다** — 밖에 보내는 포트폴리오다 */
export function usePublicProfile(userId: string | undefined) {
  return useQuery({
    queryKey: ['users', userId],
    queryFn: () => request(`/users/${userId}`, PublicProfileSchema),
    enabled: userId !== undefined,
  })
}

/** 한 쪽에 몇 줄. 내 작품과 같은 값으로 맞춘다 */
export const WALLET_SIZE = 10

/** SC-26 토큰 내역 */
export function useWallet(page: number, reason: LedgerReason | null) {
  return useQuery({
    queryKey: ['me', 'wallet', page, reason],
    queryFn: () =>
      request('/users/me/wallet', WalletSchema, {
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
    queryFn: () => request('/users/me/settings', SettingsSchema),
  })
}

/* 프로필 사진.
 *
 * **설정 전체를 돌려받는다.** 주소만 받아서 PATCH 를 한 번 더 치면 그 사이에
 * 화면이 옛 사진을 들고 있는 구간이 생긴다. 한 번에 끝낸다.
 *
 * **지우기는 따로 엔드포인트다.** 설정 PATCH 에 null 을 넣는 방법을 쓰려 했는데
 * 서버가 그걸 표현할 수 없다 — 거기서 null 은 「안 바꾼다」는 뜻이라 「비운다」와
 * 구분되지 않는다. 스위치 하나만 바꿔 보내도 이 칸은 늘 null 로 가므로, 그걸
 * 지우기로 읽으면 토글을 누를 때마다 사진이 날아간다. Jackson 으로는 「키 없음」과
 * 「명시적 null」을 가를 수 없다.
 */
export function useUploadProfileImage() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (file: File) => {
      const form = new FormData()
      form.append('file', file)
      return request('/users/me/profile-image', SettingsSchema, { method: 'POST', body: form })
    },
    onSuccess: (next) => applySettings(qc, next),
  })
}

export function useRemoveProfileImage() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: () => request('/users/me/profile-image', SettingsSchema, { method: 'DELETE' }),
    onSuccess: (next) => applySettings(qc, next),
  })
}

/** 설정이 바뀌면 같이 바뀌어야 하는 것들. 네브바 아바타·내 프로필이 여기 붙는다 */
function applySettings(qc: ReturnType<typeof useQueryClient>, next: Settings) {
  qc.setQueryData(['me', 'settings'], next)
  void qc.invalidateQueries({ queryKey: meQueryKey })
  void qc.invalidateQueries({ queryKey: ['me', 'profile'] })
}

/* 닉네임만 **실제 서버**로 나간다.
 *
 * 나머지 설정(공개 범위·알림·멘토 단가…)은 아직 백엔드에 없어서 `/me/settings`
 * 목에 남아 있는데, **닉네임은 `PATCH /api/users/me` 로 이미 구현돼 있다.**
 * 한 덩어리로 묶어 보내면 구현된 것까지 목으로 흘러가 실서버에서 조용히
 * 안 바뀐다.
 *
 * 응답은 설정이 아니라 `CurrentUserResponse`(`/api/users/me` 와 같은 모양)다.
 * 그래서 세션 캐시를 응답으로 바로 채우고 설정 캐시는 닉네임만 고친다.
 *
 * 중복이면 `409 NICKNAME_ALREADY_EXISTS` 다. `CODE_MAP` 이 이것을
 * `VALIDATION_ERROR` 로 옮기므로, 구분이 필요하면 `serverCode` 를 본다.
 * 길이는 2~12자(`UpdateNicknameRequest`).
 *
 * `02_Backend/docs/api-specification.md` 2.3 */
export function useUpdateNickname() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (nickname: string) =>
      request('/users/me', MeSchema, { method: 'PATCH', body: { nickname } }),
    onSuccess: (me) => {
      qc.setQueryData(meQueryKey, me)
      qc.setQueryData(['me', 'settings'], (prev: Settings | undefined) =>
        prev ? { ...prev, nickname: me.nickname } : prev,
      )
      void qc.invalidateQueries({ queryKey: ['me', 'profile'] })
    },
  })
}

export function useUpdateSettings() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (patch: Partial<Settings>) =>
      request('/users/me/settings', SettingsSchema, { method: 'PATCH', body: patch }),
    // 닉네임이 바뀌면 네브바와 계정 메뉴도 같이 바뀌어야 한다
    onSuccess: (next) => applySettings(qc, next),
  })
}
