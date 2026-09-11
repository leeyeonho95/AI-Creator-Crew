import { Link, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { TierBadge } from '@/shared/ui/TierBadge'
import { to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMentorList, useMyMentorings, type MyMentoring } from '@/features/mentor/api/queries'
import { MentorTabs } from '@/features/mentor/ui/MentorTabs'
import { MentorSortSchema, type MentorCard, type MentorSort } from '@/shared/api/schema'

/* SC-18 멘토 찾기.
 *
 * **추천을 목록과 섞지 않는다.** 섞으면 왜 위에 있는지가 안 보이고, 그냥
 * 광고로 읽힌다. 「최근 투표에서 4번 고른 창작자」라는 이유를 같이 보여줄
 * 때만 추천이 값을 갖는다 — 이미 그 감각을 좋아한다는 게 데이터로 증명된
 * 상태라 가장 전환율이 높을 경로다.
 *
 * **왼쪽에 조건, 오른쪽에 사람.** 필터를 위에 가로로 깔면 목록이 그만큼
 * 밀려 내려가서 한 화면에 두세 명밖에 안 들어온다.
 *
 * 내가 보낸 요청을 왼쪽 아래에 붙인다. **예치한 토큰이 어디 있는지**는
 * 목록을 다시 열 때마다 보여야 한다. 안 보이면 「돈이 어디 갔지」가 된다.
 */

const SORT_LABEL: Record<MentorSort, string> = {
  rating: '레이팅순',
  response: '응답률순',
  price: '가격순',
}

export default function MentorFindPage() {
  const [params, setParams] = useSearchParams()

  const styleId = params.get('style')
  const parsed = MentorSortSchema.safeParse(params.get('sort'))
  const sort: MentorSort = parsed.success ? parsed.data : 'rating'

  const styles = useStyles()
  const list = useMentorList(styleId, sort)
  const mine = useMyMentorings()

  const set = (key: string, value: string | null) => {
    const next = new URLSearchParams(params)
    if (value === null) next.delete(key)
    else next.set(key, value)
    setParams(next, { replace: true })
  }

  return (
    <div className="mx-auto max-w-5xl space-y-4">
      <MentorTabs />

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-[15rem_1fr]">
        <aside className="space-y-6">
          <div className="space-y-2">
            <h2 className="font-mono text-[11px] tracking-widest text-mute">배우고 싶은 스타일</h2>
            <div className="flex flex-wrap gap-1.5">
              <Chip selected={styleId === null} onClick={() => set('style', null)}>
                전체
              </Chip>
              {styles.data?.map((s) => (
                <Chip key={s.id} selected={styleId === s.id} onClick={() => set('style', s.id)}>
                  {s.name}
                </Chip>
              ))}
            </div>
          </div>

          <div className="space-y-2">
            <h2 className="font-mono text-[11px] tracking-widest text-mute">정렬</h2>
            <div className="flex flex-wrap gap-1.5">
              {MentorSortSchema.options.map((o) => (
                <Chip key={o} selected={sort === o} onClick={() => set('sort', o)}>
                  {SORT_LABEL[o]}
                </Chip>
              ))}
            </div>
          </div>

          <MyRequests items={mine.data?.items ?? []} />
        </aside>

        <div className="space-y-6">
          <div className="flex items-baseline gap-3">
            <h1 className="text-lg text-ink">멘토 찾기</h1>
            <p className="font-mono text-sm tabular-nums text-mute">
              {list.data ? `${list.data.total}명` : ''}
            </p>
          </div>

          {list.isPending && <Skeleton />}

          {list.data && list.data.recommended.length > 0 && (
            <section className="space-y-2">
              <h2 className="font-mono text-[11px] tracking-widest text-mute">추천</h2>
              <ul className="space-y-2">
                {list.data.recommended.map((m) => (
                  <li key={m.userId}>
                    <MentorRow mentor={m} styles={styles.data} />
                  </li>
                ))}
              </ul>
            </section>
          )}

          {list.data && (
            <section className="space-y-2">
              <h2 className="font-mono text-[11px] tracking-widest text-mute">전체</h2>
              {list.data.items.length === 0 ? (
                <EmptyState
                  title="이 스타일에는 아직 멘토가 없습니다"
                  hint="멘토는 해당 스타일에 골드 이상 작품이 쌓이면 자동으로 열립니다"
                  action={
                    <Button size="sm" variant="ghost" onClick={() => set('style', null)}>
                      전체 보기
                    </Button>
                  }
                />
              ) : (
                <ul className="space-y-2">
                  {list.data.items.map((m) => (
                    <li key={m.userId}>
                      <MentorRow mentor={m} styles={styles.data} />
                    </li>
                  ))}
                </ul>
              )}
            </section>
          )}
        </div>
      </div>
    </div>
  )
}

/** 카드 한 장. **대표작이 자격 근거다** — 가르치는 스타일에서만 고른다 */
function MentorRow({
  mentor,
  styles,
}: {
  mentor: MentorCard
  styles: Array<{ id: string; name: string }> | undefined
}) {
  const names = mentor.styleIds
    .map((id) => styles?.find((s) => s.id === id)?.name ?? id)
    .slice(0, 3)

  return (
    <Link
      to={to.mentorProfile(mentor.userId)}
      className="flex gap-4 rounded-sm border border-line-2 bg-surface p-3 transition hover:border-ink-2"
    >
      <div className="flex min-w-0 flex-1 flex-col gap-1.5">
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-ink">{mentor.nickname}</span>
          <TierBadge tier={mentor.topTier} />
          {mentor.pickedByMe !== null && (
            <span className="rounded-full bg-accent-soft px-2 py-0.5 text-xs text-ink">
              최근 투표에서 {mentor.pickedByMe}번 고른 창작자
            </span>
          )}
        </div>

        <p className="truncate text-sm text-ink-2">
          {names.join(' · ')}
          {mentor.styleIds.length > names.length && ` 외 ${mentor.styleIds.length - names.length}`}
        </p>

        <p className="font-mono text-xs tabular-nums text-mute">
          응답률 {Math.round(mentor.responseRate * 100)}%
          {mentor.responseHours !== null && ` · 평균 ${mentor.responseHours}시간`}
          {` · 답변 ${mentor.answered}건`}
        </p>
      </div>

      <div className="flex shrink-0 items-center gap-1">
        {mentor.works.map((w) => (
          <img
            key={w.workId}
            src={w.thumbUrl}
            alt=""
            className="size-14 rounded-sm bg-sunken object-cover"
          />
        ))}
      </div>

      <p className="shrink-0 self-center font-mono text-sm tabular-nums text-ink">
        {mentor.price} T
      </p>
    </Link>
  )
}

const STATUS_LABEL: Record<MyMentoring['status'], string> = {
  PENDING: '답변 대기',
  ACCEPTED: '작성 중',
  ANSWERED: '답변 도착',
  DECLINED: '거절 · 반환됨',
  EXPIRED: '시간 초과 · 반환됨',
}

/** 예치한 토큰이 살아 있는 것만 굵게. **돈이 묶여 있는 쪽이 먼저다** */
function MyRequests({ items }: { items: MyMentoring[] }) {
  if (items.length === 0) return null

  const held = items.filter((m) => m.status === 'PENDING' || m.status === 'ACCEPTED')
  const escrowed = held.reduce((sum, m) => sum + m.price, 0)

  return (
    <div className="space-y-2">
      <h2 className="font-mono text-[11px] tracking-widest text-mute">내가 보낸 요청</h2>

      {escrowed > 0 && (
        <p className="text-xs text-ink-2">
          <span className="font-mono tabular-nums text-ink">{escrowed} T</span> 가 예치되어
          있습니다. 거절되거나 72시간이 지나면 돌아옵니다
        </p>
      )}

      <ul className="space-y-1">
        {items.map((m) => (
          <li key={m.threadId}>
            <Link
              to={to.mentorThread(m.threadId)}
              className="flex items-baseline justify-between gap-2 rounded-sm px-2 py-1.5 text-sm hover:bg-sunken"
            >
              <span className="truncate text-ink-2">{m.mentorNickname}</span>
              <span
                className={`shrink-0 font-mono text-xs ${
                  m.status === 'ANSWERED' ? 'text-ok' : 'text-mute'
                }`}
              >
                {STATUS_LABEL[m.status]}
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  )
}

function Skeleton() {
  return (
    <div className="space-y-2">
      {[0, 1, 2].map((i) => (
        <div key={i} className="h-24 animate-pulse rounded-sm bg-sunken" />
      ))}
    </div>
  )
}
