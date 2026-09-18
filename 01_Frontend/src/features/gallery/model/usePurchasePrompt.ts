import { useCallback, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import type { Address, Hex } from 'viem'
import { parseUnits } from 'viem'
import { CHAIN_RPC_URL, CREW_TOKEN_ADDRESS, PAID_UNLOCK_ADDRESS } from '@/shared/config/chain'
import {
  buildApproveTransaction,
  buildPurchaseTransaction,
  CREW_DECIMALS,
  findProvider,
  isUserRejectedError,
  readAllowance,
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

/** 영수증을 기다리는 최대 시간. 블록이 10초라 넉넉히 둔다 */
const CONFIRM_TIMEOUT_MS = 60_000
const POLL_INTERVAL_MS = 2_000

export interface PurchasePromptResult {
  phase: PurchasePhase
  error: string | null
  /** 확정된 구매 트랜잭션. 문의가 오면 이걸로 찾는다 */
  txHash: Hex | null
  /** `price` 는 문자열이다. 서버가 BigDecimal 을 문자열로 내린다 */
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

        /* 이미 승인해 둔 금액이 충분하면 1차 서명을 건너뛴다.
           1차만 하고 2차에서 거부했다가 다시 누르는 경우가 실제로 있다 */
        const allowance = await readAllowance(
          CHAIN_RPC_URL,
          CREW_TOKEN_ADDRESS,
          from,
          PAID_UNLOCK_ADDRESS,
        )

        /* wei 끼리 견준다. 사람 단위 실수로 바꿔 비교하면 18자리가 깎여서
           1 wei 모자란 승인을 「충분」으로 볼 수 있다 */
        if (allowance < parseUnits(price, CREW_DECIMALS)) {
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
        await waitForReceipt(hash)

        // 서버가 체인을 다시 보게 한다. 이제 본문이 딸려온다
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

/** 영수증이 나올 때까지 폴링한다.
 *
 *  이 체인에는 블록 탐색기가 없어서 사용자가 스스로 확인할 방법이 없다.
 *  화면이 대신 기다려줘야 한다. */
async function waitForReceipt(hash: Hex): Promise<void> {
  const deadline = Date.now() + CONFIRM_TIMEOUT_MS

  while (Date.now() < deadline) {
    const res = await fetch(CHAIN_RPC_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        jsonrpc: '2.0',
        id: 1,
        method: 'eth_getTransactionReceipt',
        params: [hash],
      }),
    })
    const json = (await res.json()) as { result?: { status?: Hex } | null }

    if (json.result) {
      // status 0x0 은 revert 다. 토큰은 안 나갔지만 구매도 안 됐다
      if (json.result.status === '0x0') throw new Error('구매가 체인에서 거부됐습니다')
      return
    }

    await new Promise((r) => setTimeout(r, POLL_INTERVAL_MS))
  }

  /* 시간이 지나도 영수증이 없으면 **실패로 단정하지 않는다.** 늦게 실릴 수도
     있어서, 다시 사라고 하면 이중 결제가 된다. 새로고침을 안내한다 */
  throw new Error('처리가 길어지고 있습니다. 잠시 후 새로고침해 확인해주세요')
}

function messageOf(e: unknown): string {
  if (isUserRejectedError(e)) return '지갑에서 취소했습니다'
  if (e instanceof Error) return e.message
  return '구매하지 못했습니다'
}

/** 훅 밖에서도 쓰는 타입. 화면이 provider 를 직접 만질 일은 없다 */
export type { Address }
