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
  /** 이 세션에서 한 번이라도 손에 쥔 `pairId`.
   *
   *  **큐에서 빠져나간 뒤에도 남는다.** 서버는 아직 소비되지 않은 쌍을
   *  `next` 에서 계속 다시 준다(새로고침 복원 기능이다). 큐만 보고 거르면
   *  방금 고른 쌍이 다음 `next` 에 다시 실려 들어온다 */
  seen: string[]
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
  /** 목표를 못 채우고 **후보가 바닥나서** 끝났나. 결과 화면이 이유를 한 줄 적는다 */
  exhausted: boolean
  /** 방금 무엇을 했는지. 「한 판 더」가 같은 조건으로 다시 시작하는 데 쓴다 */
  lastSession: PlaySession | null

  start: (session: PlaySession) => void
  /** 새로 담은 쌍 수를 돌려준다. 0 이면 서버가 **줄 게 없다**는 뜻이다 */
  enqueue: (pairs: Pair[]) => number
  advance: () => void
  /** 서버가 센 수로 맞춘다. `pick` 응답의 `donePairs` 가 정본이다 */
  syncDone: (donePairs: number) => void
  addPending: (p: PendingPick) => void
  clearPending: () => void
  /** 정산이 끝났다. 세션은 지우고 결과는 남긴다 */
  finish: (result: PlayResult) => void
  markExhausted: () => void
  reset: () => void
}

/** 세션 관련 상태를 비운 값. 매번 새 배열을 줘야 하므로 함수다 */
function empty() {
  return {
    session: null,
    queue: [] as Pair[],
    seen: [] as string[],
    donePairs: 0,
    pending: [] as PendingPick[],
    result: null,
    exhausted: false,
  }
}

export const usePlayStore = create<PlayState>()(
  persist(
    (set) => ({
      ...empty(),
      lastSession: null,
      shownAt: Date.now(),

      start: (session) => set({ ...empty(), session, lastSession: session, shownAt: Date.now() }),

      /* **같은 쌍을 두 번 담지 않는다.**
       *
       * 서버는 아직 소비 안 된 쌍을 `next` 에서 **다시 준다** — 새로고침해도
       * 같은 화면이 나오게 하려는 기능이다(api.md 2.4). 그걸 새 쌍으로 알고
       * 쌓으면 큐에 같은 `pairId` 가 여러 벌 들어가고, 사용자는 같은 쌍을
       * 반복해서 고르게 된다. 서버는 그 두 번째부터를 **멱등 처리**해서
       * `donePairs` 를 안 올리므로 화면 숫자만 혼자 올라간다.
       *
       * 실제로 여덟 번 눌렀는데 서버에는 세 쌍만 남았다. */
      enqueue: (pairs) => {
        let added = 0
        set((s) => {
          const known = new Set([...s.seen, ...s.queue.map((p) => p.pairId)])
          const fresh = pairs.filter((p) => !known.has(p.pairId))
          added = fresh.length
          if (fresh.length === 0) return s
          return { queue: [...s.queue, ...fresh] }
        })
        return added
      },

      advance: () =>
        set((s) => {
          const gone = s.queue[0]
          return {
            queue: s.queue.slice(1),
            seen: gone ? [...s.seen, gone.pairId] : s.seen,
            donePairs: s.donePairs + 1,
            shownAt: Date.now(),
          }
        }),

      /* 화면은 응답을 안 기다리고 먼저 넘어간다(200ms 규칙). 그래서 세는 것도
         먼저 올리는데, **정본은 서버다.** 멱등 처리된 선택이나 버려진 쌍이
         있으면 우리 쪽이 앞서 있고, 그대로 두면 목표 쌍 수를 채웠다고 믿고
         일찍 끝낸다. `pick` 응답이 올 때마다 맞춘다 */
      syncDone: (donePairs) => set({ donePairs }),

      addPending: (p) => set((s) => ({ pending: [...s.pending, p] })),
      clearPending: () => set({ pending: [] }),

      finish: (result) => set({ session: null, queue: [], pending: [], result }),

      /* 목표를 못 채우고 끝난 판. **아무 말 없이 결과로 넘어가면 「갑자기 꺼졌다」로
         읽힌다** — 실제로 그렇게 보였다. 왜 끝났는지 결과 화면이 적는다 */
      markExhausted: () => set({ exhausted: true }),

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
