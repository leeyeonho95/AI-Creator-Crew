import { useCallback, useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { ApiError } from '@/shared/api/client'
import { balanceQueryKey } from '@/features/wallet/api/balance'
import { CHAIN_RPC_URL } from '@/shared/config/chain'
import { waitForReceipt } from '@/shared/lib/wallet'
import {
  useWallet,
  TokenAddressMissingError,
  WalletRejected,
  type Wallet,
} from '@/features/wallet/model/useWallet'
import { pollJob, settleGenerate, startGenerate, type GenerateInput } from '../api/mutations'
import type { GenerateJob, TokenBalance } from '@/shared/api/schema'

/** 로컬에서 **그림만** 확인하려는 우회 (`mocks/realGen.ts` 와 같은 스위치).
 *
 *  `.env.local` 에 `VITE_REAL_GEN` 을 넣으면 지갑 연결과 소각 서명을 건너뛴다.
 *  로컬에는 체인도 서버 장부도 없는데, 1단계에서 「지갑이 필요합니다」로 끝나면
 *  프롬프트를 쳐볼 방법 자체가 없다.
 *
 *  ⚠️ **`mocks/` 에서 가져오지 않는다.** 여기서 그 모듈을 import 하면 목 전체가
 *     화면 코드의 의존이 된다. `import.meta.env.DEV` 는 빌드에서 `false` 로
 *     치환되므로 이 분기는 프로덕션 번들에 아예 안 들어간다.
 *
 *  ⚠️ **테스트에서는 무조건 끈다.** vitest 도 `.env.local` 을 읽는다. 빼먹었더니
 *     지갑·소각 단계가 통째로 사라져서 그걸 검사하는 테스트 10개가 죽었다 —
 *     내 노트북에서만 깨지는 테스트가 된다 (`coach/api/index.ts` 가 같은 이유로
 *     `IN_TEST` 를 둔다) */
const REAL_GEN =
  import.meta.env.MODE !== 'test' && import.meta.env.DEV && Boolean(import.meta.env.VITE_REAL_GEN)

/* 생성 한 판.
 *
 * **단계가 순서대로 있고, 각 단계가 어디서 막혔는지 화면이 안다.**
 * 지갑 연결·홀드·생성·소각이 한 덩어리로 섞이면 「생성 실패」 하나로만 보이고
 * 사용자는 무엇을 고쳐야 할지 모른다.
 *
 *   지갑 확인 → 체인 확인 → 홀드+생성 → 폴링 → 소각 → 확정
 *
 * **차감이 생성 뒤에 온다.** 순서가 거꾸로처럼 보이지만 기술 스펙 6-3-1 의 결정이다.
 * 먼저 태우면 생성이 실패했을 때 돌려줄 방법이 없다 — `CrewToken` 의 발행 경로는
 * 보상 3종뿐이고 전부 소진 가드가 걸려 있어 환불용 역발행이 불가능하다.
 * 이미지 생성 실패는 흔하고(API 오류·타임아웃·유해성 반려) 서명 거부는 고의여야 한다.
 *
 * 서명은 **쓰는 쪽에만** 붙는다. 버는 쪽(세션 보상)은 오라클이 대신 호출한다.
 * 블록체인 2차 회신 B-1·B-2·B-3
 *
 * **가스 대납은 없다(2026-09-10).** 예전의 `/chain/sign-payload` → `/chain/relay`
 * 경로는 삭제됐고, 사용자가 `CrewToken.spend()` 를 직접 호출한다.
 */

export type Phase =
  'idle' | 'wallet' | 'chain' | 'holding' | 'running' | 'paying' | 'settling' | 'done' | 'failed'

const PHASE_LABEL: Record<Phase, string> = {
  idle: '',
  wallet: '지갑 연결을 기다리는 중',
  chain: 'SSAFY 네트워크로 전환하는 중',
  holding: '토큰을 잡아두는 중',
  running: '만드는 중',
  paying: '지갑에서 서명을 기다리는 중',
  settling: '결제를 확인하는 중',
  done: '',
  failed: '',
}

/** 2초 간격, 120초 상한. BE 협의 2-12 */
/** 확정을 다시 묻는 횟수·간격. 블록이 10초라 세 번이면 30초를 덮는다 */
const SETTLE_TRIES = 4
const SETTLE_INTERVAL_MS = 5_000

const POLL_MS = 2000
const POLL_MAX_MS = 120_000

export interface GenerateState {
  phase: Phase
  label: string
  progress: number
  etaSec: number | null
  error: string | null
  /** 그림은 나왔는데 서버 장부에 결제가 안 붙었다. **`error` 와 다르다** —
   *  생성은 성공했으므로 `result` 도 같이 있다 */
  settleWarning: string | null
  result: Extract<GenerateJob, { status: 'done' }> | null
  /** 한 장을 만드는 데 실제로 걸린 시간(ms). **로컬 확인 경로에서만 찬다.**
   *
   *  모델을 견줄 때 그림만 봐서는 「느리지만 낫다」인지 「빠르고 낫다」인지 못 가른다.
   *  배포에서는 늘 `null` 이라 화면에 아무것도 안 뜬다 */
  elapsedMs: number | null
  wallet: Wallet
  /** 소각할 금액을 받지 않는다. **서버가 홀드한 금액(`holdAmount`)을 그대로 태운다** —
   *  모델 단가는 서버가 알고 있고, 클라이언트가 보낸 금액을 믿으면 안 된다 */
  run: (input: GenerateInput) => Promise<void>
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
  const [elapsedMs, setElapsedMs] = useState<number | null>(null)
  /** 그림은 나왔는데 **서버 장부에 결제가 안 붙은** 경우. 결과는 살리고 이것만 덧붙인다 */
  const [settleWarning, setSettleWarning] = useState<string | null>(null)

  const alive = useRef(true)

  const reset = useCallback(() => {
    setPhase('idle')
    setProgress(0)
    setEtaSec(null)
    setError(null)
    setResult(null)
    setElapsedMs(null)
  }, [])

  const run = useCallback(
    async (input: GenerateInput) => {
      alive.current = true
      setError(null)
      setResult(null)
      setElapsedMs(null)
      const startedAt = Date.now()

      try {
        // 1. 지갑 — 여기서 처음 연결한다. 가입 때가 아니다
        if (!REAL_GEN) {
          setPhase('wallet')
          if (!wallet.installed) throw new Error('지갑이 필요합니다')
          if (!wallet.address) await wallet.connect()

          // 2. 체인 — 다른 체인에 있으면 엉뚱한 컨트랙트로 트랜잭션이 나간다
          setPhase('chain')
          if (!wallet.onSsafyChain) await wallet.ensureSsafyChain()
        }

        // 3. 홀드. 서버가 잡은 금액과 잔액을 받는다 — 프론트가 빼지 않는다
        setPhase('holding')
        const ack = await startGenerate(input)
        /* 서버가 잡은 금액과 남은 잔액을 바로 반영한다. 다시 물어보면 체인을 한 번 더
           읽는데, 방금 서버가 계산해 준 값이 더 정확하다 — 홀드는 DB 에 있고 체인에 없다 */
        qc.setQueryData(balanceQueryKey, (prev: TokenBalance | undefined) =>
          prev
            ? { ...prev, available: ack.balanceAfterHold, held: prev.held + ack.holdAmount }
            : prev,
        )

        // 4. 폴링
        setPhase('running')
        setProgress(0)
        const until = Date.now() + POLL_MAX_MS

        let done: Extract<GenerateJob, { status: 'done' }> | null = null
        for (;;) {
          if (!alive.current) return
          const s = await pollJob(ack.jobId)

          if (s.status === 'done') {
            done = s
            break
          }
          if (s.status === 'failed') {
            // 사용자가 제일 먼저 묻는 게 「토큰은 돌려받나」다. 그것부터 말한다.
            // 여기까지 오면 아직 태우지 않았으므로 홀드 해제로 끝난다(6-3-1 의 4b)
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

        // 5. 소각. 이미지는 이미 나왔고 여기서 실제로 차감된다(6-3-1 의 4a).
        //    금액은 서버가 홀드한 값을 그대로 쓴다 — 화면이 계산하지 않는다
        if (REAL_GEN) {
          // 로컬 확인 경로. 체인도 서버 장부도 없으므로 5·6 은 할 일이 없다
          setElapsedMs(Date.now() - startedAt)
          setResult(done)
          setPhase('done')
          void qc.invalidateQueries({ queryKey: ['studio', 'creations'] })
          return
        }

        setSettleWarning(null)
        setPhase('paying')
        const txHash = await wallet.spend(ack.holdAmount)

        /* 6. 확정. 서버가 pending 홀드를 확정 차감으로 바꾼다.
         *    Spent 이벤트에는 요청 식별자가 없어서(from·amount·reason 뿐) 서버가
         *    스스로 어느 생성 건인지 알 수 없다. jobId 를 우리가 붙여 보낸다.
         *
         * ⚠ **여기서 실패해도 「생성 실패」가 아니다.**
         *
         * 위 5번에서 토큰은 이미 체인에서 태워졌고 그림도 이미 나와 있다.
         * 그런데 이 호출을 `await` 로 그냥 두었더니, 실패하면 catch 로 떨어져
         * `setResult(done)` 에 닿지 못했다 — 화면은 「만들지 못했습니다」라고
         * 하는데 **토큰은 진짜로 빠져나간 뒤**였고 그림은 아예 안 보였다.
         * 사용자 입장에서는 돈만 내고 아무것도 못 받은 것이다.
         *
         * 지금 배포에서 `POST /api/studio/jobs/{id}/settle` 이 **404 다**
         * (서버에 아직 없다). 그래서 소각에 성공하면 매번 이렇게 됐다.
         *
         * 확정은 서버 쪽 장부다. 못 붙여도 사용자가 받을 것은 다 받았으므로
         * **결과를 먼저 살린다.** 실패는 조용히 넘긴다 — 여기서 할 수 있는
         * 일이 사용자에게 없다. (장부가 안 맞으면 홀드가 30분 뒤 만료된다:
         * `StudioGenerateJob` HOLD_TTL) */
        setPhase('settling')
        try {
          /* **영수증부터 기다린다.** 서버는 영수증이 없으면 `status: 'PENDING'`
             으로 답하는데(`StudioSettleService`), 소각하자마자 부르면 그게 거의
             항상이다. 그런데 화면은 그 값을 **읽지도 않고** 끝냈다 —
             「그림은 나왔는데 토큰이 안 빠져나갔다(체인 기록 없음)」의 정체다.
             장부에 안 붙은 홀드는 30분 뒤 리퍼가 풀어버린다(HOLD_TTL) */
          await waitForReceipt(CHAIN_RPC_URL, txHash, {
            revertMessage: '결제가 체인에서 거부됐습니다',
          })

          /* **CONFIRMED 를 볼 때까지 다시 묻는다.** 우리 노드에 영수증이 보여도
             서버 쪽 노드가 조금 늦을 수 있다. 같은 해시로 다시 묻는 것이라
             두 번 태우지 않는다 */
          let settled = false
          for (let attempt = 0; attempt < SETTLE_TRIES; attempt++) {
            const ackSettle = await settleGenerate(ack.jobId, txHash)
            if (ackSettle.status === 'CONFIRMED') {
              settled = true
              break
            }
            await new Promise((r) => setTimeout(r, SETTLE_INTERVAL_MS))
          }
          if (!settled) {
            setSettleWarning('결제 확정이 늦어지고 있습니다. 잠시 후 잔액을 확인해주세요')
          }
        } catch (e) {
          /* ⚠ **여기서 실패해도 「생성 실패」가 아니다.** 토큰은 이미 체인에서
             태워졌고 그림도 나와 있다. 예전에는 이 예외가 바깥 catch 로 떨어져
             `setResult(done)` 에 닿지 못했다 — 화면은 「만들지 못했습니다」라는데
             돈은 진짜로 나간 뒤였다. 결과를 먼저 살린다.

             다만 **조용히 넘기지는 않는다.** 장부가 안 맞는 것을 사용자가
             알아야 문의라도 할 수 있다 */
          setSettleWarning(e instanceof Error ? e.message : '결제 확정을 확인하지 못했습니다')
        }

        setResult(done)
        setPhase('done')
        void qc.invalidateQueries({ queryKey: ['studio', 'creations'] })
        // 소각까지 끝났다. 낙관적으로 고쳐둔 값 대신 체인의 진짜 잔액을 다시 받는다
        void qc.invalidateQueries({ queryKey: balanceQueryKey })
      } catch (e) {
        /* **왜 실패했는지 콘솔에 남긴다.** 화면 문구는 「만들지 못했습니다」 하나라
           원인이 안 보인다 — 서버가 만들어 놓고도 화면이 못 받는 경우를
           그 문구만으로는 가릴 수 없다 (2026-09-23) */
        if (REAL_GEN) console.error('[gen] 실패', e)
        setPhase('failed')
        setError(messageOf(e))
        /* 실패 지점에 따라 홀드가 남아 있을 수도, 리퍼가 이미 풀었을 수도 있다.
           어느 쪽인지 화면이 알 방법이 없으므로 서버에 다시 묻는다 */
        void qc.invalidateQueries({ queryKey: balanceQueryKey })
      }
    },
    [wallet, qc],
  )

  return {
    phase,
    settleWarning,
    label: PHASE_LABEL[phase],
    progress,
    etaSec,
    error,
    result,
    elapsedMs,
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
  // 이미지는 이미 만들어진 뒤라, 취소하면 홀드가 남아 다음 생성이 막힌다(6-3-1 의 4c).
  // 그 사실을 여기서 말해주지 않으면 사용자는 왜 막혔는지 모른다
  if (e instanceof WalletRejected) {
    return '지갑에서 취소했습니다. 결제가 끝나야 다음 그림을 만들 수 있습니다'
  }
  if (e instanceof TokenAddressMissingError) return GENERIC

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
