import { useState } from 'react'
import { Button } from '@/shared/ui/Button'
import { MENTORING_ESCROW_ADDRESS } from '@/shared/config/chain'
import { buildMentoringSetConfigTransaction, findProvider } from '@/shared/lib/wallet'
import { useWallet } from '@/features/wallet/model/useWallet'
import { useMyProfile } from '@/features/account/api/queries'
import { useStyles } from '@/features/gallery/api/queries'

/* 멘토 설정을 체인에 올린다.
 *
 * **이게 없으면 예치가 한 건도 성립하지 않는다.** `MentoringEscrow.configs` 의
 * 기본값이 `active = false` 라, 멘토가 한 번도 안 올리면 그 멘토에게 오는 모든
 * 요청이 `MentorInactive` 로 되돌려진다 — 멘티가 승인까지 서명하고 나서 죽는다.
 *
 * ── 왜 버튼인가 ───────────────────────────────────────────
 *
 * 위 스위치·숫자는 누르는 순간 저장된다(이 화면의 규칙). 그런데 여기에 같은
 * 규칙을 쓰면 **값을 만질 때마다 지갑 창이 뜬다.** 단가를 120 에서 190 으로
 * 올리는 동안 창이 세 번 뜨는 꼴이다.
 *
 * 그래서 DB 는 즉시 저장하되 체인은 **한 번에 모아 올린다.** 둘이 다를 수 있다는
 * 것이 이 칸의 존재 이유이기도 하다 — 위 숫자는 화면에 보이는 값이고, 실제로
 * 돈이 잠기는 값은 체인에 있는 것이다.
 *
 * ── 화풍마다 따로다 ──────────────────────────────────────
 *
 * 컨트랙트가 `configs[mentor][styleId]` 로 잡아서 한 번에 여러 화풍을 켤 수 없다.
 * 자격이 있는 화풍 수만큼 서명한다. 대부분 한두 개다.
 */

/** 컨트랙트가 막는 범위. 넘기면 `InvalidPrice`·`InvalidDailyCap` 으로 되돌려진다 */
const MIN_PRICE = 1
const MAX_PRICE = 1000
const MIN_DAILY_CAP = 1
const MAX_DAILY_CAP = 10

export function MentorChainConfig({
  price,
  dailyLimit,
  active,
}: {
  price: number
  dailyLimit: number
  active: boolean
}) {
  const wallet = useWallet()
  const profile = useMyProfile()
  const styles = useStyles()

  const [phase, setPhase] = useState<'idle' | 'signing' | 'done'>('idle')
  const [done, setDone] = useState(0)
  const [error, setError] = useState<string | null>(null)

  /* 가르칠 수 있는 화풍 = 성적이 있는 화풍. 자격 없는 화풍을 켜봐야
     그 화풍으로 오는 요청이 없다 */
  const styleIds = profile.data?.standings.map((s) => s.styleId) ?? []
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  const outOfRange =
    price < MIN_PRICE ||
    price > MAX_PRICE ||
    dailyLimit < MIN_DAILY_CAP ||
    dailyLimit > MAX_DAILY_CAP

  async function push() {
    setError(null)
    if (!MENTORING_ESCROW_ADDRESS) {
      setError('컨트랙트 주소가 설정되지 않았습니다. 관리자에게 문의해주세요')
      return
    }
    setPhase('signing')
    setDone(0)
    try {
      const from = await wallet.connect()
      await wallet.ensureSsafyChain()

      const provider = findProvider()
      if (!provider) throw new Error('지갑을 찾을 수 없습니다')

      for (const styleId of styleIds) {
        await provider.request({
          method: 'eth_sendTransaction',
          params: [
            buildMentoringSetConfigTransaction(
              MENTORING_ESCROW_ADDRESS,
              from,
              Number(styleId),
              String(price),
              dailyLimit,
              active,
            ),
          ],
        })
        setDone((n) => n + 1)
      }
      setPhase('done')
    } catch {
      setPhase('idle')
      setError('올리지 못했습니다. 다시 시도해주세요')
    }
  }

  return (
    <div className="space-y-2 px-3 py-2.5">
      <p className="text-sm text-ink-2">
        위 값은 화면에 보이는 값입니다.{' '}
        <span className="text-ink">실제로 토큰이 잠기는 값은 체인에 올려야 정해집니다.</span> 한
        번도 안 올리면 요청이 들어와도 예치 단계에서 되돌려집니다.
      </p>

      {styleIds.length === 0 ? (
        // 자격 화풍이 없으면 올릴 것도 없다. 버튼만 두면 눌러도 아무 일이 없다
        <p className="text-xs text-mute">
          아직 자격이 있는 화풍이 없습니다. 한 화풍에서 20경기를 채운 작품이 3장 있어야 합니다
        </p>
      ) : (
        <>
          <p className="font-mono text-xs text-mute">
            {styleIds.map(nameOf).join(' · ')} · 화풍마다 한 번씩 서명합니다
          </p>
          <Button
            variant="ghost"
            size="sm"
            disabled={phase === 'signing' || outOfRange}
            onClick={() => void push()}
          >
            {phase === 'signing'
              ? `올리는 중 ${done}/${styleIds.length}`
              : phase === 'done'
                ? '올렸습니다'
                : '체인에 반영'}
          </Button>
        </>
      )}

      {/* **아직 안 정한 것과 잘못 적은 것을 가른다.** 자격이 열리면 단가가 0(미정)이라
          전에는 열리자마자 빨간 경고가 떴다 — 아무것도 안 했는데 틀렸다는 소리다 */}
      {price < MIN_PRICE ? (
        <p className="text-xs text-ink-2">
          단가를 정해야 요청을 받을 수 있습니다. {MIN_PRICE}~{MAX_PRICE} T 사이로 적어주세요
        </p>
      ) : (
        outOfRange && (
          <p className="text-xs text-accent">
            컨트랙트가 받는 범위는 단가 {MIN_PRICE}~{MAX_PRICE} T · 하루 {MIN_DAILY_CAP}~
            {MAX_DAILY_CAP}건입니다
          </p>
        )
      )}
      {error && (
        <p role="alert" className="text-xs text-accent">
          {error}
        </p>
      )}
      {/* 블록 탐색기가 없는 체인이라 사용자가 스스로 확인할 방법이 없다.
          올린 뒤 무엇이 달라지는지 한 줄로 말해준다 */}
      {phase === 'done' && (
        <p className="text-xs text-ok">이제 이 화풍으로 멘토링 요청을 받을 수 있습니다</p>
      )}
    </div>
  )
}
