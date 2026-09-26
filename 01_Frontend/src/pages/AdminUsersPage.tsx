import { useState } from 'react'
import { useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { useAdminUsers, useSanctionUser } from '@/features/admin/api/queries'
import type { AdminUser, AdminUserStatus } from '@/shared/api/schema'
import { NO_VALUE, orDash } from '@/shared/lib/glyph'
import { ApiError } from '@/shared/api/client'
import { PartialNotice } from '@/shared/ui/PartialNotice'

/* SC-31 유저 관리.
 *
 * **판정 근거를 문장으로 보여준다.** 「검토 대상」이라는 라벨만으로는 판단을
 * 못 한다. 숫자를 나열하는 것도 판단이 아니다 — 무엇이 왜 이상한지를
 * 서버가 문장으로 만들어 보낸다.
 *
 * **제재해도 집계는 고치지 않는다.** 그런 버튼을 만들지 않는다. 컨트랙트에
 * 함수가 없으므로 화면에도 없어야 한다. 이 원칙이 깨지면 「우리도 못 고칩니다」가
 * 거짓말이 된다. 제재는 **앞으로를 막는 것**이다.
 *
 *   왼쪽   표 — 훑어보고 고른다
 *   오른쪽 상세 — 근거 문장과 처리
 */

const FILTERS = [
  ['all', '전체'],
  ['review', '검토 대상'],
  ['blocked', '보상 차감 중'],
  ['suspended', '제재 중'],
] as const

const STATUS_LABEL: Record<AdminUserStatus, string> = {
  NORMAL: '정상',
  REVIEW: '검토 대상',
  REWARD_BLOCKED: '보상 차감',
  SUSPENDED: '정지',
}

export default function AdminUsersPage() {
  const [params, setParams] = useSearchParams()
  const q = params.get('q') ?? ''
  const filter = params.get('filter') ?? 'all'

  const users = useAdminUsers(q, filter)
  const [picked, setPicked] = useState<string | null>(null)

  const items = users.data?.items ?? []
  const current = items.find((u) => u.handle === picked) ?? items[0]

  const set = (key: string, value: string) => {
    const next = new URLSearchParams(params)
    if (value) next.set(key, value)
    else next.delete(key)
    setParams(next, { replace: true })
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="font-display text-2xl text-ink">유저 관리</h1>

        <input
          value={q}
          onChange={(e) => set('q', e.target.value)}
          aria-label="닉네임 또는 아이디 검색"
          placeholder="닉네임 또는 아이디"
          className="w-56 rounded-sm border border-line-2 bg-surface px-3 py-1.5 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
        />

        <div className="flex gap-1">
          {FILTERS.map(([k, label]) => (
            <button
              key={k}
              type="button"
              onClick={() => set('filter', k)}
              className={`rounded-sm px-3 py-1.5 text-sm transition ${
                filter === k ? 'bg-surface text-ink' : 'text-mute hover:text-ink-2'
              }`}
            >
              {label}
            </button>
          ))}
        </div>

        <p className="ml-auto font-mono text-sm tabular-nums text-mute">
          {users.data?.total ?? 0}명
        </p>
      </div>

      <PartialNotice unavailable={users.data?.unavailable} what="회원 지표 일부" />

      <div className="grid gap-x-6 gap-y-4 lg:grid-cols-[1fr_24rem]">
        <div className="overflow-x-auto rounded-sm border border-line-2 bg-surface">
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-line-2 text-left text-xs uppercase text-ink-2">
                <th className="px-3 py-2 font-normal">닉네임</th>
                <th className="px-3 py-2 text-right font-normal">가입</th>
                <th className="px-3 py-2 text-right font-normal">작품</th>
                <th className="px-3 py-2 text-right font-normal">투표</th>
                <th className="px-3 py-2 text-right font-normal">골드 통과율</th>
                <th className="px-3 py-2 text-right font-normal">상태</th>
              </tr>
            </thead>
            <tbody>
              {items.map((u) => (
                <UserRow
                  key={u.handle}
                  user={u}
                  active={current?.handle === u.handle}
                  onPick={() => setPicked(u.handle)}
                />
              ))}
            </tbody>
          </table>

          {users.data && items.length === 0 && (
            <p className="px-3 py-8 text-center text-sm text-mute">해당하는 유저가 없습니다</p>
          )}
        </div>

        {current && <Detail key={current.handle} user={current} />}
      </div>
    </div>
  )
}

function UserRow({
  user,
  active,
  onPick,
}: {
  user: AdminUser
  active: boolean
  onPick: () => void
}) {
  const flagged = user.status !== 'NORMAL'
  const lowPass = user.goldPassRate !== null && user.goldPassRate < 0.6

  return (
    <tr
      onClick={onPick}
      className={`cursor-pointer border-b border-line-2/60 transition ${
        active ? 'bg-sunken' : 'hover:bg-sunken/60'
      }`}
    >
      <td className="px-3 py-1.5 text-ink">{user.nickname}</td>
      <td className="px-3 py-1.5 text-right font-mono text-xs tabular-nums text-mute">
        {user.joinedAt.slice(2, 10).replace(/-/g, '.')}
      </td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">
        {orDash(user.works)}
      </td>
      <td className="px-3 py-1.5 text-right font-mono tabular-nums text-ink-2">
        {orDash(user.votes)}
      </td>
      <td
        className={`px-3 py-1.5 text-right font-mono tabular-nums ${
          lowPass ? 'text-accent' : 'text-ink-2'
        }`}
      >
        {user.goldPassRate === null ? NO_VALUE : `${Math.round(user.goldPassRate * 100)}%`}
      </td>
      <td
        className={`px-3 py-1.5 text-right font-mono text-xs ${
          flagged ? 'text-accent' : 'text-mute'
        }`}
      >
        {STATUS_LABEL[user.status]}
      </td>
    </tr>
  )
}

function Detail({ user }: { user: AdminUser }) {
  const sanction = useSanctionUser()

  const act = (status: AdminUserStatus) => sanction.mutate({ handle: user.handle, status })

  return (
    <div className="space-y-4 rounded-sm border border-line-2 bg-surface px-4 py-3">
      <div className="flex items-baseline gap-2">
        <p className="text-ink">{user.nickname}</p>
        <p className="font-mono text-xs text-mute">@{user.handle}</p>
      </div>

      <div className="grid grid-cols-2 gap-2">
        <Stat label="투표" value={orDash(user.votes)} />
        <Stat
          label="쌍당 평균"
          value={user.secPerPair === null ? NO_VALUE : `${user.secPerPair.toFixed(1)}초`}
        />
      </div>

      {/* 라벨만으로는 판단을 못 한다. 근거가 문장으로 와야 한다 */}
      {user.note && (
        <div className="space-y-1">
          <h2 className="text-xs uppercase text-ink-2">판정 근거</h2>
          <p className="rounded-sm border border-line-2 px-3 py-2 text-sm leading-relaxed text-ink">
            {user.note}
          </p>
        </div>
      )}

      <div className="space-y-2 border-t border-line-2 pt-3">
        <h2 className="text-xs uppercase text-ink-2">처리</h2>

        <div className="flex flex-wrap gap-2">
          <Button
            size="sm"
            variant={user.status === 'REWARD_BLOCKED' ? 'primary' : 'ghost'}
            onClick={() => act(user.status === 'REWARD_BLOCKED' ? 'NORMAL' : 'REWARD_BLOCKED')}
            disabled={sanction.isPending}
          >
            {user.status === 'REWARD_BLOCKED' ? '보상 차감 해제' : '보상 차감'}
          </Button>
          <Button
            size="sm"
            variant={user.status === 'SUSPENDED' ? 'primary' : 'ghost'}
            onClick={() => act(user.status === 'SUSPENDED' ? 'NORMAL' : 'SUSPENDED')}
            disabled={sanction.isPending}
          >
            {user.status === 'SUSPENDED' ? '정지 해제' : '계정 정지'}
          </Button>
        </div>

        {/* 이 문장이 화면에 있어야 「집계 되돌리기」 버튼을 요구받지 않는다 */}
        <p className="text-xs text-mute">
          제재는 앞으로를 막습니다.{' '}
          <strong className="text-ink-2">이미 쌓인 집계는 고치지 않습니다</strong>. 컨트랙트에 그런
          함수가 없고, 있으면 「우리도 못 고칩니다」가 거짓말이 됩니다
        </p>

        {sanction.isError && (
          <p role="alert" className="text-sm text-accent">
            {sanction.error instanceof ApiError && sanction.error.code === 'SELF_SANCTION_FORBIDDEN'
              ? '자기 자신에게는 제재를 적용할 수 없습니다. 다른 관리자에게 요청해 주세요'
              : '처리하지 못했습니다'}
          </p>
        )}
        {/* 제재는 됐는데 작품·투표 수 조각만 못 받은 경우. 바뀐 한 줄의 응답에도 unavailable 이 온다 */}
        {sanction.data && sanction.data.unavailable.length > 0 && (
          <p role="status" className="text-xs text-ink-2">
            처리했습니다. 작품·투표 수 일부는 지금 확인하지 못했습니다
          </p>
        )}
      </div>
    </div>
  )
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-sm border border-line-2 px-3 py-2">
      <p className="text-xs uppercase text-ink-2">{label}</p>
      <p className="font-mono text-base tabular-nums text-ink">{value}</p>
    </div>
  )
}
