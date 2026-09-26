import { NO_VALUE } from '@/shared/lib/glyph'
import { useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Pagination } from '@/shared/ui/Pagination'
import { WALLET_SIZE, useWallet } from '@/features/account/api/queries'
import { LedgerReasonSchema, type LedgerReason, type LedgerRow } from '@/shared/api/schema'
import { PageMast } from '@/shared/ui/PageMast'
import { WalletStatus } from '@/features/wallet/ui/WalletStatus'
import { PartialNotice } from '@/shared/ui/PartialNotice'
import { ApiError } from '@/shared/api/client'

/* SC-26 토큰 내역.
 *
 * 잔액, 획득과 사용 내역, 사유별 필터.
 *
 * **사유를 코드가 아니라 한 일로 적는다.** `VOTE_SESSION` 이 아니라
 * 「투표 완주」다. 코드는 서버와 프론트가 맞추는 값이지 사용자에게 보일
 * 말이 아니다.
 *
 * **체인 기록이 있으면 링크를 건다.** 지갑 연결 전 기록은 오프체인 원장에만
 * 있어서 해시가 없다 — 그때는 「체인 기록 없음」이라고 적는다. 블록체인 협의 B-2
 */

const REASON: Record<LedgerReason, { label: string; group: 'earn' | 'spend' }> = {
  SIGNUP: { label: '가입 보상', group: 'earn' },
  VOTE_SESSION: { label: '투표 완주', group: 'earn' },
  GAME: { label: '안목 게임', group: 'earn' },
  STUDIO_GENERATE: { label: '작품 생성', group: 'spend' },
  MENTORING_PAY: { label: '멘토링 요청', group: 'spend' },
  MENTORING_EARN: { label: '멘토링 답변', group: 'earn' },
  PROMPT_BUY: { label: '프롬프트 구매', group: 'spend' },
  PROMPT_SELL: { label: '프롬프트 판매', group: 'earn' },
}

const FILTERS = LedgerReasonSchema.options

/** 쪽으로 볼 수 있는 최근 내역 수. 서버가 `page×size>1000` 을 400 으로 거절한다(API 문서 §2.11) */
const WALLET_MAX_ROWS = 1000

/** 부분 응답 안내에 쓰는 이름. 서버는 빠진 사유 코드와 해시 조회 실패(`CHAIN_HASH`)를 보낸다 */
const PART_LABEL: Record<string, string> = {
  ...Object.fromEntries(Object.entries(REASON).map(([code, meta]) => [code, meta.label])),
  CHAIN_HASH: '체인 기록 해시',
}

/* **싸피 체인에는 블록 탐색기가 없다.** 허가형 Besu 라 Etherscan 같은 게 없어서
 * 「체인에서 보기」 링크를 걸 곳이 없다. 03_Chain/README
 *
 * 대신 해시를 그대로 보여주고 복사하게 둔다. RPC 로 직접 조회할 수 있는 값이고,
 * 검증 화면이 그 경로를 쓴다. 죽은 링크를 거는 것보다 낫다. */

export default function WalletPage() {
  const [params, setParams] = useSearchParams()

  const reason = LedgerReasonSchema.safeParse(params.get('reason')).data ?? null
  const page = Math.max(1, Number(params.get('page') ?? 1) || 1)
  const wallet = useWallet(page, reason)

  const setReason = (next: LedgerReason | null) => {
    const p = new URLSearchParams(params)
    if (next === null) p.delete('reason')
    else p.set('reason', next)
    // 거른 결과가 한 쪽뿐일 수 있다. 3쪽에 남아 있으면 빈 화면이 된다
    p.delete('page')
    setParams(p, { replace: true })
  }

  const setPage = (n: number) => {
    const p = new URLSearchParams(params)
    if (n <= 1) p.delete('page')
    else p.set('page', String(n))
    setParams(p, { replace: true })
  }

  if (wallet.isPending) return <Skeleton />
  /* 1000건 넘는 쪽은 서버가 400 으로 거절한다. 주소를 손으로 고쳐 들어온 경우다 — 고장이 아니라 한도라고 말한다 */
  if (
    wallet.error instanceof ApiError &&
    wallet.error.status === 400 &&
    wallet.error.serverCode === 'INVALID_REQUEST'
  ) {
    return (
      <Shell>
        <p role="alert" className="text-ink-2">
          토큰 내역은 최근 {WALLET_MAX_ROWS.toLocaleString()}건까지만 쪽으로 볼 수 있습니다.
          앞쪽으로 돌아가거나 사유로 좁혀 보세요
        </p>
        <Button variant="ghost" size="sm" onClick={() => setPage(1)}>
          첫 쪽으로
        </Button>
      </Shell>
    )
  }

  if (wallet.isError || !wallet.data) {
    return (
      <Shell>
        <p className="text-ink-2">토큰 내역을 불러오지 못했습니다</p>
        <Button variant="ghost" size="sm" onClick={() => void wallet.refetch()}>
          다시 불러오기
        </Button>
      </Shell>
    )
  }

  const w = wallet.data

  return (
    <Shell>
      <PageMast title="토큰 내역" lead="주고받은 것이 전부 체인에 남습니다. 지울 수 없습니다" />

      <div className="flex flex-wrap items-end gap-x-8 gap-y-2 border-b border-line py-6">
        <div>
          <p className="text-xs uppercase text-ink-2">잔액</p>
          <p className="font-mono text-2xl tabular-nums text-ink">
            {/* 단위도 숫자와 같은 크기다. 작게 달면 숫자에 딸린 첨자처럼 보여
                「0 T」가 한 덩어리로 안 읽혔다. 구분은 색으로 충분하다 */}
            {/* **모를 때는 0 이라고 하지 않는다.** 지갑을 안 붙이면 서버가 null 을 준다 */}
            {w.balance === null ? NO_VALUE : w.balance.toLocaleString()}{' '}
            <span className="text-ink-2">T</span>
          </p>
        </div>

        {/* **「받은 것 / 쓴 것」을 뺐다** (2026-09-23).
         *
         * 잔액과 **서로 다른 것을 세고 있었다.** 잔액은 체인 실측인데, 받은 것은
         * 청구가 **발급된** 투표·게임의 합이다(`JdbcMyWalletQuery`: `reward_claim_id
         * IS NOT NULL`). 지급이 실패해도 더해진다 — 쿼리 주석이 그렇게 적어 뒀다.
         *
         * 그래서 「받은 것 +170 · 쓴 것 −0」인데 잔액이 131 로 뜨는 일이 실제로
         * 있었다. 나란히 놓인 세 숫자가 서로 안 맞으면 어느 것도 못 믿는다.
         *
         * 아래 목록은 그대로 둔다 — 「무엇을 언제 얼마」는 한 건씩 보는 것이라
         * 합계처럼 어긋나 보이지 않는다. 합계를 되살리려면 BE 가 **확정된 것만**
         * 세도록 먼저 고쳐야 한다. `w.earned`·`w.spent` 는 서버가 계속 준다 */}
      </div>

      {/* 지갑 상태는 잔액 바로 아래다. 「왜 안 되는지」를 여기서 먼저 만난다 */}
      <WalletStatus />

      {/* 한 조각(Studio·Evaluation·Artwork·Mentoring·체인 해시)이 응답하지 않으면 목록이 일부만이다 */}
      <PartialNotice unavailable={w.unavailable} labels={PART_LABEL} what="토큰 내역 일부" />

      <div className="flex flex-wrap gap-2">
        <Chip selected={reason === null} onClick={() => setReason(null)}>
          전체
        </Chip>
        {FILTERS.map((r) => (
          <Chip key={r} selected={reason === r} onClick={() => setReason(r)}>
            {REASON[r].label}
          </Chip>
        ))}
      </div>

      {w.items.length === 0 ? (
        <EmptyState
          title="해당하는 내역이 없습니다"
          hint="필터를 풀면 전체 내역이 나옵니다"
          action={
            <Button size="sm" variant="ghost" onClick={() => setReason(null)}>
              필터 풀기
            </Button>
          }
        />
      ) : (
        <>
          <p className="font-mono text-xs text-mute">
            {w.total}건
            {w.total > WALLET_MAX_ROWS &&
              ` · 최근 ${WALLET_MAX_ROWS.toLocaleString()}건까지 볼 수 있습니다`}
          </p>

          <ul
            aria-busy={wallet.isPlaceholderData}
            className={`divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface transition-opacity ${
              wallet.isPlaceholderData ? 'opacity-50' : ''
            }`}
          >
            {w.items.map((row) => (
              <Row key={row.id} row={row} />
            ))}
          </ul>

          {/* 1000건 넘는 쪽은 서버가 받지 않는다. 쪽 번호를 거기까지만 보인다 */}
          <Pagination
            page={w.page}
            total={Math.min(w.total, WALLET_MAX_ROWS)}
            size={WALLET_SIZE}
            onChange={setPage}
          />
        </>
      )}
    </Shell>
  )
}

function Row({ row }: { row: LedgerRow }) {
  const meta = REASON[row.reason]
  const plus = row.amount > 0

  return (
    <li className="flex items-center gap-3 px-4 py-2.5">
      <div className="min-w-0 flex-1">
        <p className="text-sm text-ink">{meta.label}</p>
        <p className="font-mono text-xs text-mute">
          {new Date(row.at).toLocaleString('ko-KR', {
            month: 'numeric',
            day: 'numeric',
            hour: '2-digit',
            minute: '2-digit',
          })}
          {/* 체인에 올라간 것만 해시가 있다.

              ⚠ **여기에 「적립」이라고 적으면 안 된다.** 이 갈래는 해시가 있느냐
                없느냐지 받았느냐 썼느냐가 아니다. 그런데 「적립」으로 적어둬서
                해시 없는 **차감** 행까지 「적립」으로 찍혔다 - 옆 칸은 -40 인데
                밑에는 적립이라고 쓰여 있었다. 방향은 이미 금액 부호가 말한다 */}
          {row.txHash ? (
            <>
              {' · '}
              <button
                type="button"
                title={row.txHash}
                onClick={() => void navigator.clipboard?.writeText(row.txHash!).catch(() => {})}
                className="font-mono underline-offset-2 hover:text-ink-2 hover:underline"
              >
                체인 기록 {row.txHash.slice(0, 10)}…
              </button>
            </>
          ) : (
            ' · 체인 기록 없음'
          )}
        </p>
      </div>

      <span
        className={`shrink-0 font-mono text-sm tabular-nums ${plus ? 'text-ok' : 'text-accent'}`}
      >
        {plus ? '+' : '−'}
        {Math.abs(row.amount).toLocaleString()}
      </span>
      <span className="w-20 shrink-0 text-right font-mono text-xs tabular-nums text-mute">
        {row.balanceAfter.toLocaleString()}
      </span>
    </li>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return <div className="mx-auto max-w-2xl space-y-4">{children}</div>
}

function Skeleton() {
  return (
    <div className="mx-auto max-w-2xl space-y-4">
      <div className="h-20 animate-pulse rounded-sm bg-sunken" />
      <div className="h-96 animate-pulse rounded-sm bg-sunken" />
    </div>
  )
}
