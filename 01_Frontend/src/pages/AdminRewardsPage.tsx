import { useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { Pagination } from '@/shared/ui/Pagination'
import { ApiError } from '@/shared/api/client'
import { NO_VALUE } from '@/shared/lib/glyph'
import { REWARD_PAGE_SIZE, useAdminRewards, useRetryReward } from '@/features/admin/api/queries'
import {
  RewardClaimStatusSchema,
  RewardKindSchema,
  type AdminRewardClaim,
  type RewardClaimStatus,
  type RewardKind,
} from '@/shared/api/schema'

/* 보상 청구 운영(결정 #33).
 *
 * 투표·게임 보상은 청구마다 결과 상태가 있다. 일시 장애는 재전송 worker 가 알아서 다시 보낸다 —
 * 여기서 누를 일이 아니다. **FAILED 만 사람이 본다**: 영구 거절이거나 재시도 한도(약 24시간)를
 * 넘긴 것이다. 원인을 고친 뒤 「다시 보내기」를 누르면 **같은 청구 번호로** 보낸다. 새 번호를
 * 만들지 않으므로 두 번 지급되지 않고, 이미 Blockchain 에 접수돼 있으면 서버가 보내지 않고
 * 전달로 닫는다.
 *
 * 제재 보류·지갑 없음·비활성은 다시 보낼 대상이 아니다. 상태별로 보기만 한다.
 */

const KIND_LABEL: Record<RewardKind, string> = { SESSION: '투표', GAME: '안목 게임' }

const STATUS_LABEL: Record<RewardClaimStatus, string> = {
  FAILED: '실패',
  PENDING: '보내는 중',
  DELIVERED: '전달됨',
  WITHHELD_SANCTION: '제재 보류',
  WALLET_NOT_LINKED: '지갑 없음',
  INACTIVE_MEMBER: '비활성 회원',
}

export default function AdminRewardsPage() {
  const [params, setParams] = useSearchParams()
  const kind = RewardKindSchema.safeParse(params.get('kind')).data ?? 'SESSION'
  const status = RewardClaimStatusSchema.safeParse(params.get('status')).data ?? 'FAILED'
  const page = Math.max(1, Number(params.get('page') ?? 1) || 1)
  const rewards = useAdminRewards(kind, status, page)
  const retry = useRetryReward()

  const set = (key: string, value: string | null) => {
    const next = new URLSearchParams(params)
    if (value) next.set(key, value)
    else next.delete(key)
    if (key !== 'page') next.delete('page')
    setParams(next, { replace: true })
  }

  return (
    <div className="space-y-4">
      <div className="space-y-1">
        <h1 className="font-display text-2xl text-ink">보상 청구</h1>
        <p className="text-sm text-ink-2">
          일시 장애는 자동으로 다시 보냅니다. <strong className="text-ink">실패</strong>만 원인을
          확인한 뒤 다시 보내세요. 같은 청구 번호로 보내므로 두 번 지급되지 않습니다
        </p>
      </div>

      <div className="flex flex-wrap items-center gap-2">
        {RewardKindSchema.options.map((k) => (
          <Chip key={k} selected={kind === k} onClick={() => set('kind', k)}>
            {KIND_LABEL[k]}
          </Chip>
        ))}
        <span className="mx-1 h-4 w-px bg-line-2" aria-hidden />
        {RewardClaimStatusSchema.options.map((s) => (
          <Chip key={s} selected={status === s} onClick={() => set('status', s)}>
            {STATUS_LABEL[s]}
          </Chip>
        ))}
        <p className="ml-auto font-mono text-sm tabular-nums text-mute">
          {rewards.data?.total ?? 0}건
        </p>
      </div>

      {retry.isSuccess && (
        <p role="status" className="text-sm text-ink-2">
          {retry.data.result === 'REQUEUED'
            ? `청구 ${retry.data.claimId} 을 다시 보냈습니다. 재전송 worker 가 곧 처리합니다`
            : `청구 ${retry.data.claimId} 은 이미 Blockchain 에 접수돼 있어(${retry.data.blockchainStatus ?? '상태 모름'}) 전달로 닫았습니다`}
        </p>
      )}
      {retry.isError && (
        <p role="alert" className="text-sm text-accent">
          {retryError(retry.error)}
        </p>
      )}

      {rewards.isPending ? (
        <div className="h-64 animate-pulse rounded-sm bg-surface" />
      ) : rewards.isError || !rewards.data ? (
        <p className="text-ink-2">
          {rewards.error instanceof ApiError && rewards.error.status === 503
            ? '평가 서비스가 응답하지 않습니다. 잠시 뒤 다시 열어 주세요'
            : '불러오지 못했습니다'}
        </p>
      ) : rewards.data.items.length === 0 ? (
        <p className="text-sm text-mute">해당하는 청구가 없습니다</p>
      ) : (
        <>
          <div className="overflow-x-auto rounded-sm border border-line-2 bg-surface">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-line-2 text-left text-xs uppercase text-ink-2">
                  <th className="px-3 py-2 font-normal">청구</th>
                  <th className="px-3 py-2 text-right font-normal">회원</th>
                  <th className="px-3 py-2 text-right font-normal">보상</th>
                  <th className="px-3 py-2 text-right font-normal">시도</th>
                  <th className="px-3 py-2 font-normal">마지막 오류</th>
                  <th className="px-3 py-2 text-right font-normal">닫힌 시각</th>
                  <th className="px-3 py-2 text-right font-normal"> </th>
                </tr>
              </thead>
              <tbody>
                {rewards.data.items.map((claim) => (
                  <ClaimRow
                    key={`${claim.kind}-${claim.claimId}`}
                    claim={claim}
                    busy={retry.isPending && retry.variables?.claimId === claim.claimId}
                    onRetry={() => retry.mutate({ kind: claim.kind, claimId: claim.claimId })}
                  />
                ))}
              </tbody>
            </table>
          </div>
          <Pagination
            page={page}
            total={rewards.data.total}
            size={REWARD_PAGE_SIZE}
            onChange={(n) => set('page', n <= 1 ? null : String(n))}
          />
        </>
      )}
    </div>
  )
}

function ClaimRow({
  claim,
  busy,
  onRetry,
}: {
  claim: AdminRewardClaim
  busy: boolean
  onRetry: () => void
}) {
  return (
    <tr className="border-b border-line-2/60 align-top">
      <td className="px-3 py-1.5 font-mono text-xs text-ink">
        {KIND_LABEL[claim.kind]} #{claim.claimId}
      </td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">{claim.userId}</td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">{claim.amount} T</td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">{claim.attempts}</td>
      <td className="max-w-[18rem] break-words px-3 py-1.5 font-mono text-xs text-mute">
        {claim.lastError ?? NO_VALUE}
      </td>
      <td className="px-3 py-1.5 text-right font-mono text-xs text-mute">
        {claim.closedAt ? new Date(claim.closedAt).toLocaleString('ko-KR') : NO_VALUE}
      </td>
      <td className="px-3 py-1.5 text-right">
        {claim.status === 'FAILED' && (
          <Button size="sm" variant="ghost" onClick={onRetry} disabled={busy}>
            다시 보내기
          </Button>
        )}
      </td>
    </tr>
  )
}

function retryError(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 409)
      return '실패한 청구만 다시 보낼 수 있습니다. 목록을 새로 고쳐 상태를 확인해 주세요'
    if (error.status === 503)
      return 'Blockchain 서비스를 확인할 수 없어 보내지 않았습니다. 잠시 뒤 다시 눌러 주세요'
    if (error.status === 404) return '청구를 찾을 수 없습니다'
  }
  return '다시 보내지 못했습니다'
}
