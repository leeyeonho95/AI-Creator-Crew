import { useCallback, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { z } from 'zod'
import { request } from '@/shared/api/client'
import type { Address, Hex } from 'viem'
import { CHAIN_RPC_URL, CREW_TOKEN_ADDRESS, PAID_UNLOCK_ADDRESS } from '@/shared/config/chain'
import {
  buildApproveTransaction,
  buildPurchaseTransaction,
  findProvider,
  isUserRejectedError,
  readAllowance,
  readPromptListing,
  waitForReceipt,
} from '@/shared/lib/wallet'
import { useWallet } from '@/features/wallet/model/useWallet'

/* 프롬프트 열람권 구매 (-239, 2026-09-16).
 *
 * **서버를 거치지 않는다.** 사용자가 MetaMask 로 PaidUnlock 을 직접 부르고,
 * 토큰이 창작자에게 바로 간다. 우리 서버는 나중에 "샀나?" 를 체인에 물어보고
 * 프롬프트 본문을 내려줄 뿐이다.
 *
 * 그래서 이 훅이 하는 일은 서명 두 번과 **확정 대기**다.
 */

/** 단계. 화면이 지금 무엇을 기다리는지 말해주기 위해 쪼갠다 */
export type PurchasePhase =
  | 'idle'
  | 'wallet' // 지갑 연결
  | 'chain' // 싸피 체인으로 전환
  | 'approving' // 1차 서명 — 승인
  | 'purchasing' // 2차 서명 — 구매
  | 'confirming' // 블록에 실릴 때까지 기다림
  | 'done'
  | 'failed'

/** 등록 안 된 프롬프트. `prompts[workId].creator` 가 이 값이면 `purchase` 가 되돌려진다 */
const ZERO_ADDRESS = '0x0000000000000000000000000000000000000000'

/** 영수증을 기다리는 최대 시간. 블록이 10초라 넉넉히 둔다 */
const CONFIRM_TIMEOUT_MS = 60_000
const POLL_INTERVAL_MS = 2_000

export interface PurchasePromptResult {
  phase: PurchasePhase
  error: string | null
  /** 확정된 구매 트랜잭션. 문의가 오면 이걸로 찾는다 */
  txHash: Hex | null
  purchase: (workId: string, price: string) => Promise<void>
  reset: () => void
}

export function usePurchasePrompt(): PurchasePromptResult {
  const wallet = useWallet()
  const qc = useQueryClient()
  const [phase, setPhase] = useState<PurchasePhase>('idle')
  const [error, setError] = useState<string | null>(null)
  const [txHash, setTxHash] = useState<Hex | null>(null)

  const reset = useCallback(() => {
    setPhase('idle')
    setError(null)
    setTxHash(null)
  }, [])

  const purchase = useCallback(
    async (workId: string, price: string) => {
      setError(null)
      setTxHash(null)

      if (!CREW_TOKEN_ADDRESS || !PAID_UNLOCK_ADDRESS) {
        setPhase('failed')
        setError('컨트랙트 주소가 설정되지 않았습니다. 관리자에게 문의해주세요')
        return
      }

      try {
        setPhase('wallet')
        const from = await wallet.connect()

        setPhase('chain')
        await wallet.ensureSsafyChain()

        const provider = findProvider()
        if (!provider) throw new Error('지갑을 찾을 수 없습니다')

        /* **서명을 청하기 전에 체인 등록을 본다.**
         *
         * 우리 DB 의 「판매 중」과 체인은 별개다. 창작자가 `listPrompt` 를 올리지
         * 않았으면 `purchase` 가 `NotListed` 로 되돌린다. 그걸 모르고 승인부터
         * 받으면 사용자는 팝업을 넘기고 가스를 태운 끝에 「트랜잭션 실패」만 본다 —
         * 2026-09-23 에 실제로 그랬다. 읽기는 공짜이므로 먼저 확인한다.
         *
         * RPC 가 대답을 못 하면(null) 막지 않고 그냥 진행한다 */
        const listing = await readPromptListing(CHAIN_RPC_URL, PAID_UNLOCK_ADDRESS, workId)
        if (listing && listing.creator === ZERO_ADDRESS) {
          throw new Error('창작자가 아직 프롬프트를 판매 등록하지 않았습니다')
        }

        /* 이미 승인해 둔 금액이 충분하면 1차 서명을 건너뛴다.
           1차만 하고 2차에서 거부했다가 다시 누르는 경우가 실제로 있다 */
        const allowance = await readAllowance(
          CHAIN_RPC_URL,
          CREW_TOKEN_ADDRESS,
          from,
          PAID_UNLOCK_ADDRESS,
        )

        /* 여기서만 숫자로 바꾼다. `readAllowance` 가 CREW 단위 숫자를 주기 때문이다.
           체인에 실제로 보내는 값은 위·아래 모두 문자열 그대로다.
           이 비교가 어긋나도 승인 창이 한 번 더 뜨거나 트랜잭션이 되돌려질 뿐,
           금액이 잘못 나가지 않는다. */
        if (allowance < Number(price)) {
          setPhase('approving')
          await provider.request({
            method: 'eth_sendTransaction',
            params: [buildApproveTransaction(CREW_TOKEN_ADDRESS, from, PAID_UNLOCK_ADDRESS, price)],
          })
        }

        setPhase('purchasing')
        const hash = (await provider.request({
          method: 'eth_sendTransaction',
          params: [buildPurchaseTransaction(PAID_UNLOCK_ADDRESS, from, workId)],
        })) as Hex
        setTxHash(hash)

        /* **확정을 기다린다.** 블록이 10초라 바로 재조회하면 서버가 아직
           hasAccess=false 를 본다 — "돈은 나갔는데 프롬프트가 안 보인다" 가 된다 */
        setPhase('confirming')
        await waitForReceipt(CHAIN_RPC_URL, hash, {
          timeoutMs: CONFIRM_TIMEOUT_MS,
          intervalMs: POLL_INTERVAL_MS,
          revertMessage: '구매가 체인에서 거부됐습니다',
        })

        /* **샀다고 서버에 알린다.** 구매는 체인으로 직행하므로 서버에는 흔적이 없다.
           이걸 안 부르면 (1) 본문을 안 내려주고 (2) 토큰 내역에도 안 뜬다 —
           2026-09-23 에 둘 다 그랬다. 서버가 체인의 `hasAccess` 로 확인하고 적는다 */
        await request(`/works/${workId}/prompt-unlock`, z.unknown(), {
          method: 'POST',
          body: { txHash: hash },
        })

        // 이제 본문이 딸려온다
        await qc.invalidateQueries({ queryKey: ['work', workId] })
        setPhase('done')
      } catch (e) {
        setPhase('failed')
        setError(messageOf(e))
      }
    },
    [wallet, qc],
  )

  return { phase, error, txHash, purchase, reset }
}

function messageOf(e: unknown): string {
  if (isUserRejectedError(e)) return '지갑에서 취소했습니다'
  if (e instanceof Error) return e.message
  return '구매하지 못했습니다'
}

/** 훅 밖에서도 쓰는 타입. 화면이 provider 를 직접 만질 일은 없다 */
export type { Address }
