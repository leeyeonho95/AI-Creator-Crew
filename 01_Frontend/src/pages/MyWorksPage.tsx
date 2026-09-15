import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Pagination } from '@/shared/ui/Pagination'
import { PATH, to } from '@/shared/config/routes'
import { MEASURING_THRESHOLD } from '@/shared/lib/rating'
import { useStyles } from '@/features/gallery/api/queries'
import { MY_WORKS_SIZE, useMyWorks, useToggleHidden } from '@/features/me/api/queries'
import { useSubmitWork } from '@/features/studio/api/mutations'
import { useMyWorksFilter } from '@/features/me/model/useMyWorksFilter'
import type { MyWorkFilter, MyWorkRow, WorkStatus } from '@/shared/api/schema'
import { PageMast } from '@/shared/ui/PageMast'

/* SC-15 내 작품.
 *
 * **탭 두 개** — 출품한 작품과 스튜디오 보관함.
 * 만든 걸 전부 리그에 올리게 강제하지 않기로 했으므로, 안 올린 것도 볼 곳이
 * 있어야 한다. 없으면 보관이 곧 버리는 것이 된다. §8.5 SC-13
 *
 * **경기가 모자라면 레이팅 대신 「측정 중」이다.** 첫인상이 「3전 3패」면
 * 그날로 떠난다. 명세 §7.4
 *
 * 목록이 길어지므로 상태·스타일로 거르고 번호 쪽으로 넘긴다.
 */

const TABS: Array<{ key: 'submitted' | 'archive'; label: string }> = [
  { key: 'submitted', label: '출품한 작품' },
  { key: 'archive', label: '보관함' },
]

const FILTERS: Array<{ key: MyWorkFilter; label: string }> = [
  { key: 'all', label: '전체' },
  { key: 'ranked', label: '랭킹 등재' },
  { key: 'measuring', label: '측정 중' },
  { key: 'review', label: '검수 중' },
  { key: 'hidden', label: '숨김' },
]

const STATUS: Record<WorkStatus, { label: string; tone: string } | null> = {
  // 통과한 것에는 배지를 안 단다. 대부분이 통과라 전부 배지면 아무것도 안 보인다
  approved: null,
  analyzing: { label: '분류 중', tone: 'bg-sunken text-ink-2' },
  review: { label: '검수 중', tone: 'bg-sunken text-ink-2' },
  blocked: { label: '차단됨', tone: 'bg-accent-soft text-accent' },
}

export default function MyWorksPage() {
  const f = useMyWorksFilter()
  const works = useMyWorks({ tab: f.tab, page: f.page, filter: f.filter, styleId: f.styleId })
  const styles = useStyles()
  const hide = useToggleHidden()
  const submit = useSubmitWork()

  const rows = works.data?.items ?? []
  const total = works.data?.total ?? 0
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id
  // 보관함에는 필터가 없다. 거기서 「필터를 푸세요」라고 하면 풀 게 없다
  const filtered = f.tab === 'submitted' && (f.filter !== 'all' || f.styleId !== null)

  return (
    <div className="mx-auto max-w-3xl">
      <PageMast
        eyebrow="내 것"
        title="내 작품"
        lead="올린 것과 만든 것이 여기 모입니다. 성적은 20경기부터 나옵니다"
      />

      <div className="flex gap-6 border-b border-line pt-5">
        {TABS.map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => f.setTab(t.key)}
            aria-pressed={f.tab === t.key}
            className={[
              '-mb-px border-b-2 px-1 pb-3 text-sm transition',
              f.tab === t.key
                ? 'border-accent text-ink'
                : 'border-transparent text-ink-2 hover:text-ink',
            ].join(' ')}
          >
            {t.label}
          </button>
        ))}
      </div>

      {/* 보관함은 아직 출품하지 않은 것이라 상태가 하나뿐이다. 거를 게 없다 */}
      {f.tab === 'submitted' && (
        <div className="space-y-2">
          <div className="flex flex-wrap gap-2">
            {FILTERS.map((x) => (
              <Chip key={x.key} selected={f.filter === x.key} onClick={() => f.setFilter(x.key)}>
                {x.label}
              </Chip>
            ))}
          </div>
          <div className="flex flex-wrap gap-2">
            <Chip selected={f.styleId === null} onClick={() => f.setStyle(null)}>
              모든 스타일
            </Chip>
            {styles.data?.map((s) => (
              <Chip
                key={s.id}
                selected={f.styleId === s.id}
                onClick={() => f.setStyle(f.styleId === s.id ? null : s.id)}
              >
                {s.name}
              </Chip>
            ))}
          </div>
        </div>
      )}

      {works.isPending ? (
        <div className="space-y-2">
          {[0, 1, 2, 3].map((i) => (
            <div key={i} className="h-20 animate-pulse rounded-sm bg-sunken" />
          ))}
        </div>
      ) : rows.length === 0 ? (
        <Empty tab={f.tab} filtered={filtered} onReset={() => f.setFilter('all')} />
      ) : (
        <>
          <p className="font-mono text-xs text-mute">{total}작</p>

          {/* 이전 쪽을 남겨둔 채 새 쪽을 가져오는 중이다. 그대로 두면 쪽 번호는
              바뀌었는데 내용은 그대로라 눌린 게 안 먹은 것처럼 보인다 */}
          <ul
            aria-busy={works.isPlaceholderData}
            className={`divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface transition-opacity ${
              works.isPlaceholderData ? 'opacity-50' : ''
            }`}
          >
            {rows.map((w) => (
              <Row
                key={w.workId}
                work={w}
                tab={f.tab}
                styleName={nameOf(w.styleId)}
                busy={hide.isPending || submit.isPending}
                onToggleHidden={() => hide.mutate({ workId: w.workId, isHidden: !w.isHidden })}
                onSubmit={() => submit.mutate(w.workId)}
              />
            ))}
          </ul>

          <Pagination page={f.page} total={total} size={MY_WORKS_SIZE} onChange={f.setPage} />
        </>
      )}
    </div>
  )
}

/** 빈 상태는 세 가지다 — 아직 없는 것과, 걸러서 없는 것은 할 말이 다르다 */
function Empty({
  tab,
  filtered,
  onReset,
}: {
  tab: 'submitted' | 'archive'
  filtered: boolean
  onReset: () => void
}) {
  if (filtered) {
    return (
      <EmptyState
        title="조건에 맞는 작품이 없습니다"
        hint="필터를 풀면 전체 목록이 나옵니다"
        action={
          <Button size="sm" variant="ghost" onClick={onReset}>
            필터 풀기
          </Button>
        }
      />
    )
  }

  return (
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
  )
}

function Row({
  work,
  tab,
  styleName,
  busy,
  onToggleHidden,
  onSubmit,
}: {
  work: MyWorkRow
  tab: 'submitted' | 'archive'
  styleName: string
  busy: boolean
  onToggleHidden: () => void
  onSubmit: () => void
}) {
  const badge = STATUS[work.status]
  // 보관함 작품은 리그에 올라간 적이 없다. 「측정 중」이 아니라 아직 안 낸 것이다
  const kept = tab === 'archive'
  const measuring = !kept && work.rating === null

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
            <span className={`rounded-sm px-1.5 py-0.5 text-xs ${badge.tone}`}>{badge.label}</span>
          )}
          {work.isHidden && (
            <span className="rounded-sm bg-sunken px-1.5 py-0.5 text-xs text-mute">숨김</span>
          )}
        </div>

        {/* 경기가 모자라면 숫자 대신 얼마나 남았는지를 말한다 */}
        {kept ? (
          <p className="mt-0.5 text-xs text-mute">
            아직 출품하지 않았습니다 · 출품해야 경기가 시작됩니다
          </p>
        ) : measuring ? (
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

        {/* 숨김이 무엇을 멈추는지 적어둔다. 「숨기기」만 두면 갤러리에서만
            감춘다고 오해한다. 실제로는 리그 참여도 멈춘다 §9 작품 상태 */}
        {work.isHidden && (
          <p className="mt-0.5 text-xs text-mute">남에게 안 보이고 투표에도 안 나옵니다</p>
        )}
      </div>

      <div className="flex shrink-0 items-center gap-1">
        {/* 보관함에서 할 수 있는 일은 출품뿐이다. 이미 비공개라 숨길 것도,
            경기가 없으니 볼 성적도 없다 */}
        {kept ? (
          <Button size="sm" onClick={onSubmit} disabled={busy}>
            출품하기
          </Button>
        ) : (
          <>
            {/* 리포트는 분석할 표본이 있어야 의미가 있다 */}
            {!measuring && (
              <Link to={to.workReport(work.workId)}>
                <Button variant="ghost" size="sm">
                  성적
                </Button>
              </Link>
            )}
            <Button
              variant="ghost"
              size="sm"
              onClick={onToggleHidden}
              disabled={busy}
              title={
                work.isHidden
                  ? '다시 공개하고 투표에 내보냅니다'
                  : '남에게 안 보이고 투표에도 안 나옵니다. 기록과 레이팅은 남습니다'
              }
            >
              {work.isHidden ? '다시 보이기' : '숨기기'}
            </Button>
          </>
        )}
      </div>
    </li>
  )
}
