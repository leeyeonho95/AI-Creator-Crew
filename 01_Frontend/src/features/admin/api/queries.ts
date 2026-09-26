import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { request } from '@/shared/api/client'
import {
  AdminDashboardSchema,
  AdminRewardPageSchema,
  AdminStyleStatSchema,
  AdminStylesSchema,
  AdminUserListSchema,
  AdminUserSchema,
  ReviewItemSchema,
  ReviewQueueSchema,
  RewardRetrySchema,
  type AdminUserStatus,
  type RewardClaimStatus,
  type RewardKind,
  type RejectReason,
  type ReviewTab,
} from '@/shared/api/schema'

/* 운영 §8.10.
 *
 * **집계를 고치는 훅이 없다.** 컨트랙트에 그런 함수가 없으므로 여기에도
 * 없어야 한다. 이 원칙이 깨지면 「우리도 못 고칩니다」가 거짓말이 된다.
 */

export const adminKeys = {
  dashboard: ['admin', 'dashboard'] as const,
  works: (tab: ReviewTab) => ['admin', 'works', tab] as const,
  users: (q: string, filter: string) => ['admin', 'users', q, filter] as const,
  styles: ['admin', 'styles'] as const,
  rewards: (kind: RewardKind, status: RewardClaimStatus, page: number) =>
    ['admin', 'rewards', kind, status, page] as const,
}

export function useAdminDashboard() {
  return useQuery({
    queryKey: adminKeys.dashboard,
    queryFn: () => request('/admin/dashboard', AdminDashboardSchema),
  })
}

export function useReviewQueue(tab: ReviewTab) {
  return useQuery({
    queryKey: adminKeys.works(tab),
    queryFn: () => request('/admin/works', ReviewQueueSchema, { query: { tab } }),
    // 탭을 옮길 때 목록이 통째로 사라졌다 나타나면 눈이 튄다
    placeholderData: keepPreviousData,
  })
}

export function useDecideReview() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (v: {
      workId: string
      approved: boolean
      reason: RejectReason | null
      note: string
    }) =>
      request(`/admin/works/${v.workId}/decide`, ReviewItemSchema, {
        method: 'POST',
        body: { approved: v.approved, reason: v.reason, note: v.note },
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['admin', 'works'] })
      // 대기열 숫자가 줄었다. 대시보드가 같이 바뀌어야 한다
      void qc.invalidateQueries({ queryKey: adminKeys.dashboard })
    },
  })
}

export function useAdminUsers(q: string, filter: string) {
  return useQuery({
    queryKey: adminKeys.users(q, filter),
    queryFn: () => request('/admin/users', AdminUserListSchema, { query: { q, filter } }),
    placeholderData: keepPreviousData,
  })
}

/** 제재. **앞으로를 막는 것이지 지난 집계를 고치는 것이 아니다** */
export function useSanctionUser() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (v: { handle: string; status: AdminUserStatus }) =>
      request(`/admin/users/${v.handle}/sanction`, AdminUserSchema, {
        method: 'POST',
        body: { status: v.status },
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['admin', 'users'] })
      void qc.invalidateQueries({ queryKey: adminKeys.dashboard })
    },
  })
}

export function useAdminStyles() {
  return useQuery({
    queryKey: adminKeys.styles,
    queryFn: () => request('/admin/styles', AdminStylesSchema),
  })
}

function useStyleMutation<V, R>(fn: (v: V) => Promise<R>) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: fn,
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: adminKeys.styles })
      void qc.invalidateQueries({ queryKey: adminKeys.dashboard })
      // 스타일 목록은 서비스 전역이 쓴다
      void qc.invalidateQueries({ queryKey: ['styles'] })
    },
  })
}

/** 비활성만 있다. **삭제는 없다** — 그 스타일에 쌓인 레이팅이 갈 곳이 없다 */
export function useSetStyleActive() {
  return useStyleMutation((v: { styleId: string; isActive: boolean }) =>
    request(`/admin/styles/${v.styleId}/active`, AdminStyleStatSchema, {
      method: 'POST',
      body: { isActive: v.isActive },
    }),
  )
}

export function useAddStyle() {
  return useStyleMutation((name: string) =>
    request('/admin/styles', AdminStyleStatSchema, { method: 'POST', body: { name } }),
  )
}

const ResolveSchema = z.object({ appealId: z.string(), accepted: z.boolean() })

/** 인용하면 스타일이 바뀐다. **변경 횟수를 소모하지 않는다** */
export function useResolveStyleAppeal() {
  return useStyleMutation((v: { appealId: string; accept: boolean }) =>
    request(`/admin/style-appeals/${v.appealId}`, ResolveSchema, {
      method: 'POST',
      body: { accept: v.accept },
    }),
  )
}

/** 한 쪽에 몇 건. 서버 상한은 100 이다 */
export const REWARD_PAGE_SIZE = 20

/** 보상 청구 상태별 목록(결정 #33). 기본은 재처리 대상인 FAILED */
export function useAdminRewards(kind: RewardKind, status: RewardClaimStatus, page: number) {
  return useQuery({
    queryKey: adminKeys.rewards(kind, status, page),
    queryFn: () =>
      request('/admin/rewards', AdminRewardPageSchema, {
        query: { kind: kind.toLowerCase(), status, page, size: REWARD_PAGE_SIZE },
      }),
    placeholderData: keepPreviousData,
  })
}

/** FAILED 청구를 같은 청구 번호로 다시 보낸다. 이미 Blockchain 에 있으면 서버가 보내지 않고 전달로 닫는다 */
export function useRetryReward() {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (v: { kind: RewardKind; claimId: number }) =>
      request(`/admin/rewards/${v.kind.toLowerCase()}/${v.claimId}/retry`, RewardRetrySchema, {
        method: 'POST',
      }),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['admin', 'rewards'] })
    },
  })
}
