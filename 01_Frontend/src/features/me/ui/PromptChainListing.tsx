import { useEffect, useState } from 'react'
import { Button } from '@/shared/ui/Button'
import { CHAIN_RPC_URL, PAID_UNLOCK_ADDRESS } from '@/shared/config/chain'
import {
  buildListPromptTransaction,
  findProvider,
  isUserRejectedError,
  readPromptListing,
  waitForReceipt,
} from '@/shared/lib/wallet'
import { useWallet } from '@/features/wallet/model/useWallet'

/* 프롬프트 열람가를 체인에 올린다.
 *
 * ── 왜 필요한가 (2026-09-23) ─────────────────────────────
 *
 * 「판매」로 걸어도 **우리 DB 에만 적힐 뿐 체인은 모른다.** `PaidUnlock.purchase` 는
 * `prompts[workId].creator` 가 비어 있으면 `NotListed` 로 되돌리므로, 등록하지 않으면
 * **그 작품은 아무도 살 수 없다.** 저장소를 뒤져보니 `listPrompt` 를 부르는 코드가
 * 한 군데도 없었다 — 열람하기는 누가 눌러도 100% 실패하는 상태였다.
 *
 * 멘토 설정(`MentorChainConfig`)과 같은 모양이다. DB 는 즉시 저장하고 체인은 버튼으로
 * 따로 올린다 — 값을 만질 때마다 지갑 창이 뜨면 못 쓴다.
 *
 * ── 한 번 올리면 못 바꾼다 ───────────────────────────────
 *
 * 컨트랙트가 `AlreadyListed` 로 막는다. 가격을 고치려면 컨트랙트를 다시 배포해야
 * 한다. 그래서 올리기 전에 확인 문구를 한 줄 세운다.
 */

/** 컨트랙트는 `price != 0` 만 본다. 범위는 **여기가 정한다** — 프롬프트 한 줄이
 *  멘토링 답변(기본 30 T)보다 비싸면 이상하다 (2026-09-23 가상용님 결정) */
export const PROMPT_MIN_PRICE = 1
export const PROMPT_MAX_PRICE = 100
/** 권장 구간. 넘어도 막지는 않고 한 줄 적어준다 */
export const PROMPT_TYPICAL_MIN = 10
export const PROMPT_TYPICAL_MAX = 50
/** 처음 「판매」를 고르면 이 값이 들어간다. 빈 칸이면 서버가 400 을 준다 */
export const PROMPT_DEFAULT_PRICE = 10

const ZERO = '0x0000000000000000000000000000000000000000'

export function PromptChainListing({ workId, price }: { workId: string; price: string }) {
  const wallet = useWallet()
  const [listed, setListed] = useState<{ price: number } | null | 'unknown'>('unknown')
  const [phase, setPhase] = useState<'idle' | 'signing' | 'done'>('idle')
  const [error, setError] = useState<string | null>(null)

  /* 이미 올렸는지 먼저 읽는다. 올린 것을 또 올리면 `AlreadyListed` 로 죽는다 */
  useEffect(() => {
    if (!PAID_UNLOCK_ADDRESS) return
    let alive = true
    void readPromptListing(CHAIN_RPC_URL, PAID_UNLOCK_ADDRESS, workId)
      .then((r) => {
        if (!alive) return
        setListed(r === null ? 'unknown' : r.creator === ZERO ? null : { price: r.price })
      })
      .catch(() => {})
    return () => {
      alive = false
    }
  }, [workId, phase])

  if (!PAID_UNLOCK_ADDRESS) {
    return <p className="text-xs text-mute">열람권 컨트랙트 주소가 설정되지 않았습니다</p>
  }

  const n = Number(price)
  const outOfRange = !Number.isInteger(n) || n < PROMPT_MIN_PRICE || n > PROMPT_MAX_PRICE

  const unlock = PAID_UNLOCK_ADDRESS

  async function push() {
    if (!unlock) return
    setError(null)
    setPhase('signing')
    try {
      const from = await wallet.connect()
      await wallet.ensureSsafyChain()
      const provider = findProvider()
      if (!provider) throw new Error('지갑을 찾을 수 없습니다')

      const hash = (await provider.request({
        method: 'eth_sendTransaction',
        params: [buildListPromptTransaction(unlock, from, workId, price)],
      })) as `0x${string}`

      // 실렸는지 보고 나서 「올렸습니다」라고 해야 한다. 보내자마자 말하면 거짓이 된다
      await waitForReceipt(CHAIN_RPC_URL, hash, {
        revertMessage: '등록이 체인에서 거부됐습니다. 이미 올린 작품일 수 있습니다',
      })
      setPhase('done')
    } catch (e) {
      setPhase('idle')
      setError(
        isUserRejectedError(e)
          ? '지갑에서 취소했습니다'
          : e instanceof Error
            ? e.message
            : '올리지 못했습니다',
      )
    }
  }

  if (listed !== null && listed !== 'unknown') {
    return (
      <p className="text-xs text-mute">
        체인에 <b className="font-mono text-ink-2">{listed.price.toLocaleString()} T</b> 로 올라가
        있습니다. 컨트랙트가 값 바꾸기를 막아서 이 금액은 고칠 수 없습니다
      </p>
    )
  }

  return (
    <div className="space-y-1.5">
      <p className="text-xs text-ink-2">
        아직 체인에 안 올렸습니다. 올리기 전에는 아무도 이 프롬프트를 살 수 없습니다
      </p>
      <Button
        variant="ghost"
        size="sm"
        disabled={phase === 'signing' || outOfRange}
        onClick={() => void push()}
      >
        {phase === 'signing' ? '올리는 중' : '체인에 반영'}
      </Button>
      {outOfRange ? (
        <p className="text-xs text-accent">
          {PROMPT_MIN_PRICE}~{PROMPT_MAX_PRICE} T 사이의 정수로 적어주세요
        </p>
      ) : (
        <p className="text-xs text-mute">
          한 번 올리면 금액을 바꿀 수 없습니다. {PROMPT_TYPICAL_MIN}~{PROMPT_TYPICAL_MAX} T 가
          보통입니다
        </p>
      )}
      {error && <p className="text-xs text-accent">{error}</p>}
    </div>
  )
}
