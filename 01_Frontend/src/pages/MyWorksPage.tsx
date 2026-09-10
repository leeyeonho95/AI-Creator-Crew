import { useState } from 'react'
import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { MEASURING_THRESHOLD } from '@/shared/lib/rating'
import { useStyles } from '@/features/gallery/api/queries'
import { useMyWorks, useToggleHidden, type MyWorksTab } from '@/features/me/api/queries'
import type { MyWorkRow, WorkStatus } from '@/shared/api/schema'

/* SC-15 내 작품.
 *
 * **탭 두 개** — 출품한 작품과 스튜디오 보관함.
 * 만든 걸 전부 리그에 올리게 강제하지 않기로 했으므로, 안 올린 것도 볼 곳이
 * 있어야 한다. 없으면 보관이 곧 버리는 것이 된다. §8.5 SC-13
 *
 * **경기가 모자라면 레이팅 대신 「측정 중」이다.** 첫인상이 「3전 3패」면
 * 그날로 떠난다. 명세 §7.4
 */

const TABS: Array<{ key: MyWorksTab; label: string }> = [
  { key: 'submitted', label: '출품한 작품' },
  { key: 'archive', label: '보관함' },
]

const STATUS: Record<WorkStatus, { label: string; tone: string } | null> = {
  // 통과한 것에는 배지를 안 단다. 대부분이 통과라 전부 배지면 아무것도 안 보인다
  approved: null,
  analyzing: { label: '분류 중', tone: 'bg-sunken text-ink-2' },
  review: { label: '검수 중', tone: 'bg-sunken text-ink-2' },
  blocked: { label: '차단됨', tone: 'bg-accent-soft text-accent' },
}

export default function MyWorksPage() {
  const [tab, setTab] = useState<MyWorksTab>('submitted')
  const works = useMyWorks(tab)
  const styles = useStyles()
  const hide = useToggleHidden()

  const rows = works.data?.pages.flatMap((p) => p.items) ?? []
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  return (
    <div className="mx-auto max-w-3xl space-y-5">
      <div className="flex gap-6 border-b border-line">
        {TABS.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => setTab(t.key)}
            aria-pressed={tab === t.key}
            className={[
              '-mb-px border-b-2 px-1 pb-3 text-sm transition',
              tab === t.key
                ? 'border-accent text-ink'
                : 'border-transparent text-ink-2 hover:text-ink',
            ].join(' ')}
          >
            {t.label}
          </button>
        ))}
      </div>

      {works.isPending ? (
        <div className="space-y-2">
          {[0, 1, 2, 3].map((i) => (
            <div key={i} className="h-20 animate-pulse rounded-sm bg-sunken" />
          ))}
        </div>
      ) : rows.length === 0 ? (
        <EmptyState
          title={tab === 'submitted' ? '아직 출품한 작품이 없습니다' : '보관함이 비어 있습니다'}
          hint={
            tab === 'submitted'
              ? '스튜디오에서 만들거나 올린 뒤 출품하면 여기 쌓입니다'
              : '만들고 출품하지 않은 작품이 여기 남습니다'
          }
          action={
            <Link to={PATH.STUDIO}>
              <Button size="sm">스튜디오로</Button>
            </Link>
          }
        />
      ) : (
        <ul className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
          {rows.map((w) => (
            <Row
              key={w.workId}
              work={w}
              styleName={nameOf(w.styleId)}
              busy={hide.isPending}
              onToggleHidden={() => hide.mutate({ workId: w.workId, isHidden: !w.isHidden })}
            />
          ))}
        </ul>
      )}

      {works.hasNextPage && (
        <button
          type="button"
          onClick={() => void works.fetchNextPage()}
          disabled={works.isFetchingNextPage}
          className="w-full rounded-sm border border-line-2 bg-surface py-2.5 text-sm text-ink-2 transition hover:border-ink-2 hover:text-ink disabled:opacity-50"
        >
          {works.isFetchingNextPage ? '불러오는 중' : '더 보기'}
        </button>
      )}
    </div>
  )
}

function Row({
  work,
  styleName,
  busy,
  onToggleHidden,
}: {
  work: MyWorkRow
  styleName: string
  busy: boolean
  onToggleHidden: () => void
}) {
  const badge = STATUS[work.status]
  const measuring = work.rating === null

  return (
    <li className="flex items-center gap-3 px-4 py-3">
      <Link to={to.work(work.workId)} className="shrink-0">
        <img
          src={work.thumbUrl}
          alt={`작품 ${work.workId}`}
          className={`size-14 rounded-sm bg-sunken object-cover ${work.isHidden ? 'opacity-40' : ''}`}
          loading="lazy"
        />
      </Link>

      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-sm text-ink">{styleName}</span>
          {badge && (
            <span className={`rounded-sm px-1.5 py-0.5 text-[11px] ${badge.tone}`}>
              {badge.label}
            </span>
          )}
          {work.isHidden && (
            <span className="rounded-sm bg-sunken px-1.5 py-0.5 text-[11px] text-mute">숨김</span>
          )}
        </div>

        {/* 경기가 모자라면 숫자 대신 얼마나 남았는지를 말한다 */}
        {measuring ? (
          <p className="mt-0.5 font-mono text-xs text-mute">
            측정 중 · {MEASURING_THRESHOLD}경기 중 {work.matchCount}경기
          </p>
        ) : (
          <p className="mt-0.5 flex flex-wrap gap-x-3 font-mono text-xs text-ink-2">
            <span className="text-ink">{work.rating!.toLocaleString()}</span>
            <span className="text-mute">{work.matchCount}경기</span>
            {work.styleRank !== null && <span className="text-mute">{work.styleRank}위</span>}
          </p>
        )}
      </div>

      <div className="flex shrink-0 items-center gap-1">
        {/* 리포트는 분석할 표본이 있어야 의미가 있다 */}
        {!measuring && (
          <Link to={to.workReport(work.workId)}>
            <Button variant="ghost" size="sm">
              성적
            </Button>
          </Link>
        )}
        <Button variant="ghost" size="sm" onClick={onToggleHidden} disabled={busy}>
          {work.isHidden ? '다시 보이기' : '숨기기'}
        </Button>
      </div>
    </li>
  )
}
