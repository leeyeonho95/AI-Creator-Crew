import { create } from 'zustand'
import { persist } from 'zustand/middleware'
import type { Pair, PlayResult, PlaySession } from '@/shared/api/schema'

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

  /** 정산 결과.
   *
   *  결과 화면에서 작품을 눌러 상세로 갔다가 뒤로 오면 이 화면이 다시 마운트된다.
   *  세션은 이미 정산돼 없으므로, 이걸 안 들고 있으면 「세션 없음」으로 보고
   *  시작 화면으로 튕겨버린다. 실제로 그 버그가 있었다. */
  result: PlayResult | null
  /** 방금 무엇을 했는지. 「한 판 더」가 같은 조건으로 다시 시작하는 데 쓴다 */
  lastSession: PlaySession | null

  start: (session: PlaySession) => void
  enqueue: (pairs: Pair[]) => void
  advance: () => void
  addPending: (p: PendingPick) => void
  clearPending: () => void
  /** 정산이 끝났다. 세션은 지우고 결과는 남긴다 */
  finish: (result: PlayResult) => void
  reset: () => void
}

/** 세션 관련 상태를 비운 값. 매번 새 배열을 줘야 하므로 함수다 */
function empty() {
  return {
    session: null,
    queue: [] as Pair[],
    donePairs: 0,
    pending: [] as PendingPick[],
    result: null,
  }
}

export const usePlayStore = create<PlayState>()(
  persist(
    (set) => ({
      ...empty(),
      lastSession: null,
      shownAt: Date.now(),

      start: (session) => set({ ...empty(), session, lastSession: session, shownAt: Date.now() }),

      enqueue: (pairs) => set((s) => ({ queue: [...s.queue, ...pairs] })),

      advance: () =>
        set((s) => ({
          queue: s.queue.slice(1),
          donePairs: s.donePairs + 1,
          shownAt: Date.now(),
        })),

      addPending: (p) => set((s) => ({ pending: [...s.pending, p] })),
      clearPending: () => set({ pending: [] }),

      finish: (result) => set({ session: null, queue: [], pending: [], result }),

      reset: () => set({ ...empty(), lastSession: null, shownAt: Date.now() }),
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
