import { useCallback, useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { ApiError } from '@/shared/api/client'
import { meQueryKey } from '@/features/account/model/session'
import { useWallet, WalletRejected, type Wallet } from '@/features/wallet/model/useWallet'
import {
  fetchSignPayload,
  pollJob,
  relay,
  startGenerate,
  type GenerateInput,
} from '../api/mutations'
import type { GenerateJob } from '@/shared/api/schema'

/* 생성 한 판.
 *
 * **단계가 순서대로 있고, 각 단계가 어디서 막혔는지 화면이 안다.**
 * 지갑 연결·서명·홀드·생성이 한 덩어리로 섞이면 「생성 실패」 하나로만 보이고
 * 사용자는 무엇을 고쳐야 할지 모른다.
 *
 *   지갑 확인 → 체인 확인 → 서명 payload → 서명 → 릴레이 → 홀드+생성 → 폴링
 *
 * 서명은 **쓰는 쪽에만** 붙는다. 버는 쪽(세션 보상)은 오라클이 대신 호출한다.
 * 블록체인 2차 회신 B-1·B-2·B-3
 */

export type Phase =
  'idle' | 'wallet' | 'chain' | 'signing' | 'relaying' | 'holding' | 'running' | 'done' | 'failed'

const PHASE_LABEL: Record<Phase, string> = {
  idle: '',
  wallet: '지갑 연결을 기다리는 중',
  chain: 'Sepolia 로 전환하는 중',
  signing: '지갑에서 서명을 기다리는 중',
  relaying: '거래를 보내는 중',
  holding: '토큰을 잡아두는 중',
  running: '만드는 중',
  done: '',
  failed: '',
}

/** 2초 간격, 120초 상한. BE 협의 2-12 */
const POLL_MS = 2000
const POLL_MAX_MS = 120_000

export interface GenerateState {
  phase: Phase
  label: string
  progress: number
  etaSec: number | null
  error: string | null
  result: Extract<GenerateJob, { status: 'done' }> | null
  wallet: Wallet
  /** amount 는 이번에 승인할 토큰 수. **본문이 아니라 서명에만 들어간다** —
   *  서버는 모델 단가를 자기가 알고 있고, 클라이언트가 보낸 금액을 믿으면 안 된다 */
  run: (input: GenerateInput, amount: number) => Promise<void>
  reset: () => void
}

export function useGenerate(): GenerateState {
  const qc = useQueryClient()
  const wallet = useWallet()

  const [phase, setPhase] = useState<Phase>('idle')
  const [progress, setProgress] = useState(0)
  const [etaSec, setEtaSec] = useState<number | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [result, setResult] = useState<Extract<GenerateJob, { status: 'done' }> | null>(null)

  const alive = useRef(true)

  const reset = useCallback(() => {
    setPhase('idle')
    setProgress(0)
    setEtaSec(null)
    setError(null)
    setResult(null)
  }, [])

  const run = useCallback(
    async (input: GenerateInput, amount: number) => {
      alive.current = true
      setError(null)
      setResult(null)

      try {
        // 1. 지갑 — 여기서 처음 연결한다. 가입 때가 아니다
        setPhase('wallet')
        if (!wallet.installed) throw new Error('지갑이 필요합니다')
        if (!wallet.address) await wallet.connect()

        // 2. 체인 — 다른 체인에서 서명하면 chainId 불일치로 검증이 실패한다
        setPhase('chain')
        if (!wallet.onSepolia) await wallet.ensureSepolia()

        // 3~5. 쓰는 행위라 서명이 필요하다.
        //      payload 는 서버가 완성해서 준다 — 우리가 조립하지 않는다
        setPhase('signing')
        const payload = await fetchSignPayload('STUDIO_GENERATE', amount)
        const signature = await wallet.signTypedData(payload)

        setPhase('relaying')
        await relay('STUDIO_GENERATE', payload.message, signature)

        // 6. 홀드. 서버가 잡은 금액과 잔액을 받는다 — 프론트가 빼지 않는다
        setPhase('holding')
        const ack = await startGenerate(input)
        qc.setQueryData(meQueryKey, (prev: unknown) =>
          prev && typeof prev === 'object' ? { ...prev, tokenBalance: ack.balanceAfterHold } : prev,
        )

        // 7. 폴링
        setPhase('running')
        setProgress(0)
        const until = Date.now() + POLL_MAX_MS

        for (;;) {
          if (!alive.current) return
          const s = await pollJob(ack.jobId)

          if (s.status === 'done') {
            setResult(s)
            setPhase('done')
            void qc.invalidateQueries({ queryKey: ['studio', 'creations'] })
            void qc.invalidateQueries({ queryKey: meQueryKey })
            return
          }
          if (s.status === 'failed') {
            // 사용자가 제일 먼저 묻는 게 「토큰은 돌려받나」다. 그것부터 말한다
            throw new Error(
              s.refunded ? '만들지 못했습니다. 토큰은 돌려드렸습니다' : '만들지 못했습니다',
            )
          }

          setProgress(s.progress)
          setEtaSec(s.etaSec)

          if (Date.now() > until) {
            throw new Error('시간이 너무 오래 걸립니다. 토큰은 곧 돌아옵니다')
          }
          await new Promise((r) => setTimeout(r, POLL_MS))
        }
      } catch (e) {
        setPhase('failed')
        setError(messageOf(e))
        void qc.invalidateQueries({ queryKey: meQueryKey })
      }
    },
    [wallet, qc],
  )

  return {
    phase,
    label: PHASE_LABEL[phase],
    progress,
    etaSec,
    error,
    result,
    wallet,
    run,
    reset,
  }
}

/** 실패를 사용자 말로 옮긴다.
 *
 *  **서버 message 를 그대로 뿌리지 않는다.** 프록시가 죽으면 「Bad Gateway」가,
 *  스택이 새면 영어 예외가 화면에 올라온다. 사용자가 할 수 있는 일을 말해야 한다.
 *  아는 코드만 문장으로 옮기고 나머지는 한 문장으로 덮는다. client.ts §2-5 */
const GENERIC = '지금은 만들 수 없습니다. 잠시 후 다시 시도해주세요'

function messageOf(e: unknown): string {
  if (e instanceof WalletRejected) return '지갑에서 취소했습니다'

  if (e instanceof ApiError) {
    switch (e.code) {
      case 'INSUFFICIENT_TOKEN': {
        const d = e.detail as { required?: number; balance?: number } | undefined
        // 「부족합니다」로 끝내면 얼마를 더 벌어야 하는지 모른다
        if (d?.required !== undefined && d.balance !== undefined) {
          return `토큰이 ${d.required - d.balance} 개 모자랍니다`
        }
        return '토큰이 모자랍니다'
      }
      case 'DAILY_QUOTA_EXCEEDED':
        return '오늘 만들 수 있는 양을 다 썼습니다'
      case 'UNAUTHORIZED':
        return '다시 로그인해주세요'
      case 'VALIDATION_ERROR':
        return '설정을 다시 확인해주세요'
      default:
        return GENERIC
    }
  }

  // 지갑 미설치처럼 우리가 던진 것만 그대로 쓴다.
  // 그 밖의 예외는 사용자가 읽을 문장이 아니다
  if (e instanceof Error && OURS.has(e.message)) return e.message
  return GENERIC
}

/** 이 훅이 스스로 던지는 문장. 이것만 화면에 그대로 올린다 */
const OURS = new Set([
  '지갑이 필요합니다',
  '지갑을 찾을 수 없습니다',
  '만들지 못했습니다. 토큰은 돌려드렸습니다',
  '만들지 못했습니다',
  '시간이 너무 오래 걸립니다. 토큰은 곧 돌아옵니다',
])
