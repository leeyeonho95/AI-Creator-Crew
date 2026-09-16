import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { request } from '@/shared/api/client'
import {
  AdminDashboardSchema,
  AdminStyleStatSchema,
  AdminStylesSchema,
  AdminUserListSchema,
  AdminUserSchema,
  ReviewItemSchema,
  ReviewQueueSchema,
  type AdminUserStatus,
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

function useStyleMutation<V>(fn: (v: V) => Promise<unknown>) {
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
