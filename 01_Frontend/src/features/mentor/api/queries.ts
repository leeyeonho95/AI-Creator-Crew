import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import type { Address, Hex } from 'viem'
import { ApiError, request } from '@/shared/api/client'
import { CHAIN_RPC_URL, CREW_TOKEN_ADDRESS, MENTORING_ESCROW_ADDRESS } from '@/shared/config/chain'
import {
  buildApproveTransaction,
  buildMentoringDeclineTransaction,
  buildMentoringRequestTransaction,
  findProvider,
  readAllowance,
  readMentorConfig,
  waitForReceipt,
} from '@/shared/lib/wallet'
import { useWallet } from '@/features/wallet/model/useWallet'
import { meQueryKey } from '@/features/account/model/session'
import {
  MentorAskResultSchema,
  MentorInboxSchema,
  MentorListSchema,
  MentorProfileSchema,
  MentoringStatusSchema,
  MentoringThreadSchema,
  type MentorSort,
} from '@/shared/api/schema'

/* 멘토링 §8.7.
 *
 * **돈이 움직이는 화면이다.** 요청하면 토큰이 예치되고, 답변이 끝나야
 * 멘토에게 넘어간다. 그래서 요청·답변·거절 뒤에는 잔액을 반드시 다시 읽는다 —
 * 네브바 숫자가 안 맞으면 「돈이 어디 갔지」가 된다.
 */

export const mentorKeys = {
  list: (styleId: string | null, sort: MentorSort) => ['mentors', styleId, sort] as const,
  profile: (userId: string | undefined) => ['mentors', userId] as const,
  inbox: ['mentorings', 'inbox'] as const,
  mine: ['mentorings', 'mine'] as const,
  thread: (id: string | undefined) => ['mentorings', id] as const,
}

/** SC-18 멘토 찾기 */
export function useMentorList(styleId: string | null, sort: MentorSort) {
  return useQuery({
    queryKey: mentorKeys.list(styleId, sort),
    queryFn: () =>
      request('/mentors', MentorListSchema, {
        query: { style: styleId ?? undefined, sort },
      }),
  })
}

/** SC-19 멘토 프로필 */
export function useMentorProfile(userId: string | undefined) {
  return useQuery({
    queryKey: mentorKeys.profile(userId),
    queryFn: () => request(`/mentors/${userId}`, MentorProfileSchema),
    enabled: userId !== undefined,
  })
}

const MyMentoringsSchema = z.object({
  items: z.array(
    z.object({
      threadId: z.string(),
      status: MentoringStatusSchema,
      mentorNickname: z.string(),
      styleId: z.string(),
      price: z.number(),
      minutesLeft: z.number().nullable(),
    }),
  ),
})
export type MyMentoring = z.infer<typeof MyMentoringsSchema>['items'][number]

/** 내가 보낸 요청. 멘토 찾기 옆에 붙는다 — **예치한 토큰이 어디 있는지**가
 *  목록을 다시 볼 때마다 보여야 한다 */
export function useMyMentorings() {
  return useQuery({
    queryKey: mentorKeys.mine,
    queryFn: () => request('/mentorings/mine', MyMentoringsSchema),
  })
}

/* SC-20 요청 보내기.
 *
 * **서명이 두 번이다.** 예치는 서버가 대신 못 한다 —
 * `MentoringEscrow.request()` 가 `_pull(msg.sender, price)` 로 **호출자의** 토큰을
 * 끌어가기 때문에, 릴레이어가 부르면 릴레이어 돈이 나간다.
 *
 *   1차  CrewToken.approve(에스크로, 단가)   승인이 없으면 transferFrom 이 revert
 *   2차  MentoringEscrow.request(멘토, 화풍)  여기서 토큰이 잠긴다
 *   3차  POST /mentorings { …, txHash }      서버가 영수증을 확인하고 요청을 세운다
 *
 * **금액을 안 넘긴다.** 컨트랙트가 호출 시점의 멘토 설정값으로 잠그고 이벤트에
 * 박는다. 화면이 금액을 정하면 멘토가 값을 바꾼 사이 어긋난다.
 *
 * 프롬프트 구매(`usePurchasePrompt`)와 같은 형태다.
 */
export interface AskMentorInput {
  mentorId: string
  /** 예치를 걸 상대. 없으면 요청 자체를 만들 수 없다 */
  mentorWalletAddress: string | null
  workId: string | null
  question: string
  styleId: string
  /** 표시 단가. 승인 금액을 정하는 데만 쓴다 — 실제로 잠기는 값은 컨트랙트가 정한다 */
  price: number
}

export function useAskMentor() {
  const qc = useQueryClient()
  const wallet = useWallet()

  return useMutation({
    mutationFn: async (input: AskMentorInput) => {
      if (!CREW_TOKEN_ADDRESS || !MENTORING_ESCROW_ADDRESS) {
        throw new Error('컨트랙트 주소가 설정되지 않았습니다. 관리자에게 문의해주세요')
      }
      if (!input.mentorWalletAddress) {
        throw new Error('이 멘토는 아직 지갑을 연결하지 않았습니다')
      }

      const from = await wallet.connect()
      await wallet.ensureSsafyChain()

      const provider = findProvider()
      if (!provider) throw new Error('지갑을 찾을 수 없습니다')

      /* **서명을 청하기 전에 멘토 설정을 본다.**
       *
       * `configs` 기본값이 `active = false` 라, 멘토가 한 번도 설정을 안 올렸으면
       * `request` 가 `MentorInactive` 로 되돌린다. 그걸 모르고 승인부터 받으면
       * 사용자는 팝업을 두 번 넘기고 가스를 태운 끝에 「트랜잭션 실패」만 본다 —
       * 2026-09-23 에 실제로 그랬고, 화면에는 서버 409 만 떠서 원인도 안 보였다.
       *
       * 읽기는 공짜다. RPC 가 대답을 못 하면(null) 막지 않고 그냥 진행한다 */
      const config = await readMentorConfig(
        CHAIN_RPC_URL,
        MENTORING_ESCROW_ADDRESS,
        input.mentorWalletAddress as Address,
        Number(input.styleId),
      )
      if (config && !config.active) {
        throw new Error('이 멘토는 아직 이 화풍의 예치 설정을 올리지 않았습니다')
      }

      /* 이미 승인해 둔 금액이 충분하면 1차를 건너뛴다. 1차만 하고 2차에서 거부했다가
         다시 누르는 경우가 실제로 있다 — 그때 또 승인을 요구하면 창이 두 번 뜬다 */
      const allowance = await readAllowance(
        CHAIN_RPC_URL,
        CREW_TOKEN_ADDRESS,
        from,
        MENTORING_ESCROW_ADDRESS,
      )
      if (allowance < input.price) {
        await provider.request({
          method: 'eth_sendTransaction',
          params: [
            buildApproveTransaction(
              CREW_TOKEN_ADDRESS,
              from,
              MENTORING_ESCROW_ADDRESS,
              String(input.price),
            ),
          ],
        })
      }

      const txHash = (await provider.request({
        method: 'eth_sendTransaction',
        params: [
          buildMentoringRequestTransaction(
            MENTORING_ESCROW_ADDRESS,
            from,
            input.mentorWalletAddress as Address,
            Number(input.styleId),
          ),
        ],
      })) as Hex

      /* **블록에 실릴 때까지 기다린다.**
       *
       * 서버는 영수증을 못 찾으면 409 로 되돌린다(`MentoringAskService.verifyEscrow`).
       * 보내자마자 부르면 블록이 10초인 이 체인에서는 그게 거의 항상이라,
       * 멘토링 요청이 통째로 막혀 있었다. 프롬프트 구매는 진작 이렇게 기다린다 */
      await waitForReceipt(CHAIN_RPC_URL, txHash, {
        revertMessage: '예치가 체인에서 거부됐습니다. 멘토 설정이나 잔액을 확인해주세요',
      })

      return postAsk(input, txHash)
    },
    onSuccess: () => {
      // 토큰이 빠져나갔다. 네브바와 내 요청 목록이 같이 바뀐다
      void qc.invalidateQueries({ queryKey: meQueryKey })
      void qc.invalidateQueries({ queryKey: mentorKeys.mine })
    },
  })
}

/** 예치가 끝났다고 서버에 알린다.
 *
 *  **같은 해시로 다시 부른다.** 영수증을 기다려도 서버 쪽 노드가 조금 늦으면
 *  409 가 난다. 그때 버튼을 다시 누르게 하면 **새 트랜잭션이 나가서 30 T 가 두 번
 *  예치된다** — 되돌릴 수 없는 돈이다. 서버는 같은 해시를 멱등으로 받게 돼 있으므로
 *  (`findByEscrowTxHash` 가 있으면 그 스레드를 그대로 돌려준다) 해시를 들고 다시 묻는다. */
async function postAsk(input: AskMentorInput, txHash: Hex) {
  const body = {
    mentorId: input.mentorId,
    workId: input.workId,
    question: input.question,
    styleId: input.styleId,
    txHash,
  }

  for (let attempt = 0; ; attempt++) {
    try {
      return await request('/mentorings', MentorAskResultSchema, { method: 'POST', body })
    } catch (e) {
      const notYet = e instanceof ApiError && e.status === 409
      if (!notYet || attempt >= 4) throw e
      await new Promise((r) => setTimeout(r, 3_000))
    }
  }
}

/** SC-21 받은 요청함 */
export function useMentorInbox() {
  return useQuery({
    queryKey: mentorKeys.inbox,
    queryFn: () => request('/mentorings/inbox', MentorInboxSchema),
  })
}

/** SC-22 대화 */
export function useMentoringThread(id: string | undefined) {
  return useQuery({
    queryKey: mentorKeys.thread(id),
    queryFn: () => request(`/mentorings/${id}`, MentoringThreadSchema),
    enabled: id !== undefined,
  })
}

function useThreadMutation<V>(
  path: (id: string) => string,
  body: (v: V) => Record<string, unknown>,
  id: string,
) {
  const qc = useQueryClient()
  return useMutation({
    mutationFn: (v: V) =>
      request(path(id), MentoringThreadSchema, { method: 'POST', body: body(v) }),
    onSuccess: (t) => {
      qc.setQueryData(mentorKeys.thread(id), t)
      void qc.invalidateQueries({ queryKey: mentorKeys.inbox })
      void qc.invalidateQueries({ queryKey: mentorKeys.mine })
      void qc.invalidateQueries({ queryKey: meQueryKey })
    },
  })
}

/* 수락·거절.
 *
 * **거절이 응답률을 깎지 않는다** — 깎으면 멘토가 거절 대신 방치하게 되고,
 * 방치는 요청자가 72시간을 기다려야 돈이 돌아온다.
 *
 * ⚠ **거절에는 지갑 서명이 붙는다.** 컨트랙트가 `decline(id)` 를 멘토 본인만
 *   부르게 막는다(`NotMentor`) — 접근제어가 없으면 아무나 남의 요청을 취소시켜
 *   멘토 수입을 막을 수 있다. 그래서 릴레이어가 대신 못 한다.
 *
 *   수락은 체인을 안 건드린다. 토큰은 예치된 채로 있고 넘어가는 것은 답변 때다.
 */
export function useRespondToRequest(id: string) {
  const qc = useQueryClient()
  const wallet = useWallet()

  return useMutation({
    mutationFn: async (input: { accept: boolean; escrowRequestId: string | null }) => {
      let txHash: string | undefined

      if (!input.accept) {
        if (!MENTORING_ESCROW_ADDRESS) {
          throw new Error('컨트랙트 주소가 설정되지 않았습니다. 관리자에게 문의해주세요')
        }
        if (!input.escrowRequestId) {
          throw new Error('예치 번호를 찾을 수 없어 거절할 수 없습니다')
        }
        const from = await wallet.connect()
        await wallet.ensureSsafyChain()

        const provider = findProvider()
        if (!provider) throw new Error('지갑을 찾을 수 없습니다')

        txHash = (await provider.request({
          method: 'eth_sendTransaction',
          params: [
            buildMentoringDeclineTransaction(MENTORING_ESCROW_ADDRESS, from, input.escrowRequestId),
          ],
        })) as string
      }

      return request(`/mentorings/${id}`.concat('/respond'), MentoringThreadSchema, {
        method: 'POST',
        body: { accept: input.accept, txHash },
      })
    },
    onSuccess: (t) => {
      qc.setQueryData(mentorKeys.thread(id), t)
      void qc.invalidateQueries({ queryKey: mentorKeys.inbox })
      void qc.invalidateQueries({ queryKey: mentorKeys.mine })
      void qc.invalidateQueries({ queryKey: meQueryKey })
    },
  })
}

export function useAnswerThread(id: string) {
  return useThreadMutation<string>(
    (i) => `/mentorings/${i}/answer`,
    (text) => ({ text }),
    id,
  )
}

export function useRateThread(id: string) {
  return useThreadMutation<boolean>(
    (i) => `/mentorings/${i}/rate`,
    (helpful) => ({ helpful }),
    id,
  )
}

export function useArchiveThread(id: string) {
  return useThreadMutation<boolean>(
    (i) => `/mentorings/${i}/archive`,
    (archived) => ({ archived }),
    id,
  )
}
