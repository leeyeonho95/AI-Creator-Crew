import { create } from 'zustand'
import { persist } from 'zustand/middleware'
import type { Pair, PlaySession } from '@/shared/api/schema'

/* 투표 세션 상태.
 *
 * sessionStorage 에 붙인다. 새로고침해도 진행 위치가 유지된다. SC-07
 * localStorage 가 아닌 이유는 탭을 닫으면 끝나는 게 맞기 때문이다.
 *
 * **되돌리기가 없다.** 넣으면 결과를 보고 고칠 수 있어 데이터가 오염된다.
 * 그래서 여기에도 undo 가 없다.
 */

interface PendingPick {
  pairId: string
  winnerId: string
  elapsedMs: number
}

interface PlayState {
  session: PlaySession | null
  /** 미리 받아둔 쌍. 큐에서 꺼내 쓰므로 선택할 때 왕복을 기다리지 않는다 */
  queue: Pair[]
  donePairs: number
  /** 전송에 실패한 선택. 복구되면 일괄로 보낸다. SC-07 엣지 */
  pending: PendingPick[]
  /** 현재 쌍이 화면에 뜬 시각. 어뷰징 판정용 소요 시간을 재려고 둔다 */
  shownAt: number

  start: (session: PlaySession) => void
  enqueue: (pairs: Pair[]) => void
  advance: () => void
  addPending: (p: PendingPick) => void
  clearPending: () => void
  reset: () => void
}

export const usePlayStore = create<PlayState>()(
  persist(
    (set) => ({
      session: null,
      queue: [],
      donePairs: 0,
      pending: [],
      shownAt: Date.now(),

      start: (session) =>
        set({ session, queue: [], donePairs: 0, pending: [], shownAt: Date.now() }),

      enqueue: (pairs) => set((s) => ({ queue: [...s.queue, ...pairs] })),

      advance: () =>
        set((s) => ({
          queue: s.queue.slice(1),
          donePairs: s.donePairs + 1,
          shownAt: Date.now(),
        })),

      addPending: (p) => set((s) => ({ pending: [...s.pending, p] })),
      clearPending: () => set({ pending: [] }),

      reset: () =>
        set({ session: null, queue: [], donePairs: 0, pending: [], shownAt: Date.now() }),
    }),
    {
      name: 'acrew-play',
      storage: {
        getItem: (name) => {
          try {
            const raw = sessionStorage.getItem(name)
            return raw ? JSON.parse(raw) : null
          } catch {
            return null
          }
        },
        setItem: (name, value) => {
          try {
            sessionStorage.setItem(name, JSON.stringify(value))
          } catch {
            // 시크릿 모드 등에서 막힐 수 있다. 저장 못 해도 투표는 계속돼야 한다
          }
        },
        removeItem: (name) => {
          try {
            sessionStorage.removeItem(name)
          } catch {
            /* 위와 같다 */
          }
        },
      },
    },
  ),
)
