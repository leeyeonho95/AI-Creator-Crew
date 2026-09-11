import { Link, useParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { to } from '@/shared/config/routes'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { useStyles } from '@/features/gallery/api/queries'
import { useWorkReport } from '@/features/me/api/queries'
import { RatingTrend } from '@/features/me/ui/RatingTrend'
import type { Opponent, Pattern, WorkReport } from '@/shared/api/schema'

/* SC-16 작품 성적 리포트.
 *
 * **이 화면이 서비스의 차별점이다.** 새로 모으는 데이터가 없다 —
 * 경기 기록 하나에서 전부 나온다. §6.7
 *
 * **두 칸으로 나눠 한 화면에 담는다.** 일곱 영역을 세로로 쌓으면 스크롤이
 * 길어져서 아래쪽 절반은 아무도 안 본다.
 *
 *   왼쪽   고칠 수 있는 것 — 추이 · 접전 패배 · 약점 · 강점
 *   오른쪽 참고할 기록     — 천적 · 어디서 졌나 · 상대전적
 *
 * **읽는 순서가 곧 우선순위다.** 왼쪽을 먼저 읽으므로 「고칠 수 있는 것을
 * 위에」(§6.7.6)가 그대로 지켜진다. 완패 목록을 먼저 보여주면 거기서 닫는다.
 *
 * **패배만 나열하지 않는다.** 강점을 같은 화면에 둔다.
 */

export default function WorkReportPage() {
  const { id } = useParams()
  const report = useWorkReport(id)
  const styles = useStyles()

  if (report.isPending) return <Skeleton />

  if (report.isError || !report.data) {
    return (
      <Shell>
        <BackButton />
        <p className="text-ink-2">성적을 불러오지 못했습니다</p>
        <Button variant="ghost" size="sm" onClick={() => void report.refetch()}>
          다시 불러오기
        </Button>
      </Shell>
    )
  }

  const r = report.data
  const styleName = styles.data?.find((s) => s.id === r.styleId)?.name ?? r.styleId

  return (
    <Shell>
      {/* 머리말은 두 칸에 걸친다. 뒤로가기도 같은 줄에 둔다 —
          한 화면에 담아야 하는 화면에서 줄 하나가 아깝다 */}
      <div className="flex flex-wrap items-center gap-3">
        <BackButton inline />
        <Link to={to.work(r.workId)} className="shrink-0">
          <img
            src={r.thumbUrl}
            alt={`작품 ${r.workId}`}
            className="size-14 rounded-sm bg-sunken object-cover"
          />
        </Link>
        <div className="min-w-0">
          <p className="text-sm text-ink-2">{styleName}</p>
          <p className="flex items-baseline gap-3">
            <span className="font-mono text-xl tabular-nums text-ink">
              {r.rating === null ? '측정 중' : r.rating.toLocaleString()}
            </span>
            <span className="font-mono text-xs text-mute">
              {r.matchCount}경기 · {r.wins}승 {r.losses}패
            </span>
          </p>
        </div>

        {/* 20경기로 단정적인 문구를 쓰면 과신이다 */}
        {r.lowSample && (
          <p className="ml-auto rounded-sm bg-sunken px-3 py-1.5 text-xs text-ink-2">
            표본이 적어 참고용입니다 · 50경기부터 안정됩니다
          </p>
        )}
      </div>

      {!r.analyzed ? (
        <NotYet needed={r.matchesNeeded} done={r.matchCount} />
      ) : (
        <div className="grid gap-x-8 gap-y-4 lg:grid-cols-2">
          {/* 왼쪽 — 고칠 수 있는 것 */}
          <div className="space-y-4">
            <Section title="레이팅 추이">
              <RatingTrend points={r.trend} />
            </Section>
            <CloseLosses data={r.closeLosses} />
            <Faced beat={r.beat} lostTo={r.lostTo} />
            <Patterns title="약점" rows={r.weaknesses} kind="weak" />
            <Patterns title="강점" rows={r.strengths} kind="strong" />
          </div>

          {/* 오른쪽 — 참고할 기록 */}
          <div className="space-y-4">
            <Nemeses rows={r.nemeses} />
            <Bands bands={r.bands} losses={r.losses} />
            <Head2Head rows={r.head2head} />
          </div>
        </div>
      )}
    </Shell>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return <div className="mx-auto max-w-5xl space-y-4">{children}</div>
}

function Section({
  title,
  hint,
  children,
}: {
  title: string
  hint?: string
  children: React.ReactNode
}) {
  return (
    <section className="space-y-1.5">
      <h2 className="font-mono text-[11px] tracking-widest text-mute">{title}</h2>
      {hint && <p className="text-sm text-ink-2">{hint}</p>}
      {children}
    </section>
  )
}

/** 경기가 모자라면 분석하지 않는다. 대신 얼마나 남았는지 말한다 */
function NotYet({ needed, done }: { needed: number; done: number }) {
  return (
    <div className="rounded-sm border border-dashed border-line-2 px-6 py-12 text-center">
      <p className="text-ink">분석하려면 경기 {needed}회가 더 필요합니다</p>
      <p className="mt-1 font-mono text-xs text-mute">
        {done} / {RANKING_THRESHOLD}경기
      </p>
      <div className="mx-auto mt-4 h-1 w-48 overflow-hidden rounded-full bg-sunken">
        <div
          className="h-full bg-accent"
          style={{ width: `${Math.round((done / RANKING_THRESHOLD) * 100)}%` }}
        />
      </div>
      <p className="mt-4 text-sm text-ink-2">
        표본이 모자란 상태에서 낸 분석은 틀립니다. 조금만 기다려주세요
      </p>
    </div>
  )
}

/* 접전 패배 — 왼쪽 맨 위다. **고칠 여지가 가장 큰 경기**라서. §6.7.3 */
function CloseLosses({ data }: { data: WorkReport['closeLosses'] }) {
  if (data.count === 0) {
    return (
      <Section title="접전 패배">
        <p className="text-sm text-ink-2">레이팅이 비슷한 상대에게 진 경기가 없습니다</p>
      </Section>
    )
  }

  return (
    <Section
      title="접전 패배"
      // 「다듬으면 뒤집힌다」고 단정할 근거는 없다. 사실만 말한다
      hint={`레이팅이 비슷한 상대에게 ${data.count}번 졌습니다. 실력 차가 아니라 그 한 장에서 갈렸습니다`}
    >
      <ul className="flex flex-wrap gap-2">
        {data.opponents.map((o) => (
          <li key={o.workId}>
            <Link to={to.work(o.workId)}>
              <Thumb opponent={o} size="lg" />
            </Link>
          </li>
        ))}
      </ul>
    </Section>
  )
}

/* 약점과 강점 — 신뢰구간이 평균을 확실히 벗어난 태그만. §6.7.5
 *
 * 대부분의 작품에서 아무것도 안 남는다. **그게 정직한 결과다.**
 * 「특별히 약한 유형이 없습니다」가 거짓 1.4배보다 낫다. */
function Patterns({
  title,
  rows,
  kind,
}: {
  title: string
  rows: Pattern[]
  kind: 'weak' | 'strong'
}) {
  if (rows.length === 0) {
    return (
      <Section title={title}>
        <p className="text-sm text-ink-2">
          {kind === 'weak' ? '특별히 약한 유형이 없습니다' : '특별히 강한 유형이 없습니다'}
        </p>
      </Section>
    )
  }

  return (
    <Section title={title}>
      <ul className="space-y-1.5">
        {rows.map((p) => (
          <li
            key={p.tag}
            className="flex items-center gap-2 rounded-sm border border-line bg-surface px-3 py-1.5"
          >
            <span className="shrink-0 font-mono text-sm text-ink">#{p.tag}</span>
            <span className="min-w-0 truncate text-sm text-ink-2">
              {/* 「68% 집니다」로 쓰면 안 된다 — 원래 상대의 68% 가 그 태그였을 수 있다 */}
              {kind === 'weak'
                ? `평균보다 ${p.lift.toFixed(1)}배 자주 집니다`
                : // 리프트 0 은 그 태그에 한 번도 안 졌다는 뜻이다. 1/0 을 찍으면 안 된다
                  p.lift === 0
                  ? '아직 진 적이 없습니다'
                  : `평균보다 ${(1 / p.lift).toFixed(1)}배 덜 집니다`}
            </span>
            <span className="ml-auto shrink-0 font-mono text-xs text-mute">
              {p.wins}승 {p.losses}패
            </span>
          </li>
        ))}
      </ul>
    </Section>
  )
}

/* 이긴 경기 · 진 경기.
 *
 * **숫자가 못 하는 말을 이미지가 한다.** 태그 통계는 표본이 모자라 대부분
 * 아무 말도 못 하는데, 그때도 창작자는 자기가 어떤 그림에 지고 이겼는지
 * 알고 싶다. 계산이 없으니 거짓말할 여지가 없고, 그림 보는 사람에게는
 * 숫자보다 빠르다.
 *
 * 이긴 쪽을 왼쪽에 둔다. 진 것부터 보여주면 거기서 닫는다. §6.7.6 */
function Faced({ beat, lostTo }: { beat: Opponent[]; lostTo: Opponent[] }) {
  if (beat.length === 0 && lostTo.length === 0) return null

  return (
    <Section title="이런 그림에 이기고 졌습니다">
      <div className="grid grid-cols-2 gap-3">
        <Side label="이긴 상대" rows={beat} tone="text-ok" />
        <Side label="진 상대" rows={lostTo} tone="text-accent" />
      </div>
    </Section>
  )
}

function Side({ label, rows, tone }: { label: string; rows: Opponent[]; tone: string }) {
  return (
    <div className="space-y-1.5">
      <p className={`font-mono text-[11px] ${tone}`}>{label}</p>
      {rows.length === 0 ? (
        <p className="text-xs text-mute">없습니다</p>
      ) : (
        // 한 줄로 둔다. 두 줄이면 약점·강점이 화면 밖으로 밀린다
        <ul className="grid grid-cols-4 gap-1.5">
          {rows.map((o) => (
            <li key={o.workId}>
              <Link to={to.work(o.workId)}>
                <Thumb opponent={o} size="grid" />
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

/* 천적 — 3회 이상 붙은 상대만. 한 번 지고 천적이라 부를 수 없다. §6.7.2 */
function Nemeses({ rows }: { rows: WorkReport['nemeses'] }) {
  // 후보가 없으면 영역을 통째로 숨긴다
  if (rows.length === 0) return null

  return (
    <Section title="천적" hint="세 번 이상 붙어서 많이 진 상대입니다">
      <ul className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
        {rows.map((n) => (
          <li key={n.workId} className="flex items-center gap-2.5 px-3 py-2">
            <Thumb opponent={n} />
            <div className="min-w-0 flex-1">
              <Link to={to.work(n.workId)} className="block truncate text-sm text-ink">
                작품 {n.workId}
              </Link>
              <span className="font-mono text-xs text-mute">{n.creatorNickname}</span>
            </div>
            <span className="shrink-0 whitespace-nowrap font-mono text-xs text-ink-2">
              {n.met}전 {n.lost}패
            </span>
            {/* 분석을 행동으로 잇는다. §6.7.6 */}
            <Link to={to.mentorAsk(n.creatorHandle)} className="shrink-0">
              <Button variant="ghost" size="sm">
                멘토링
              </Button>
            </Link>
          </li>
        ))}
      </ul>
    </Section>
  )
}

/* 상대 레이팅 분포 — 어느 구간에 지는가. §6.7.4 */
function Bands({ bands, losses }: { bands: WorkReport['bands']; losses: number }) {
  if (losses === 0) return null

  const rows = [
    // 주석은 실제로 그런 경기가 있을 때만. 「0패 · 뒤집힌 경기」는 말이 안 된다
    { key: 'below', label: '낮은 상대', n: bands.below, note: bands.below > 0 },
    { key: 'near', label: '비슷한 상대', n: bands.near, note: false },
    { key: 'above', label: '높은 상대', n: bands.above, note: false },
  ] as const

  return (
    <Section
      title="어디서 졌나"
      hint={
        bands.below > 0
          ? '낮은 상대에게 진 경기가 있습니다. 인상이 사람마다 갈린다는 신호입니다'
          : undefined
      }
    >
      <ul className="space-y-1.5">
        {rows.map((b) => (
          <li key={b.key} className="flex items-center gap-2">
            <span className="w-20 shrink-0 text-xs text-ink-2">{b.label}</span>
            <div className="h-3.5 flex-1 overflow-hidden rounded-sm bg-sunken">
              <div
                className={b.key === 'below' ? 'h-full bg-accent' : 'h-full bg-line-2'}
                style={{ width: `${Math.round((b.n / losses) * 100)}%` }}
              />
            </div>
            <span className="w-20 shrink-0 whitespace-nowrap text-right font-mono text-xs text-mute">
              {b.n}패{b.note && ' · 뒤집힘'}
            </span>
          </li>
        ))}
      </ul>
    </Section>
  )
}

/* 상대전적 — 단순 기록이라 맨 아래다.
 *
 * **접는 대신 안에서 스크롤한다.** 한 스타일 안에서만 붙으므로 상대가 30작
 * 가까이 되는데, 「더 보기」로 펴면 화면 밖으로 밀려 나가 두 칸으로 나눈
 * 의미가 없어진다. 높이를 고정하면 화면 안에 머문다. */
function Head2Head({ rows }: { rows: WorkReport['head2head'] }) {
  if (rows.length === 0) return null

  return (
    <Section title="상대전적">
      <div className="max-h-56 overflow-y-auto rounded-sm border border-line bg-surface">
        <ul className="divide-y divide-line">
          {rows.map((o) => (
            <li key={o.workId} className="flex items-center gap-2.5 px-3 py-1.5">
              <Thumb opponent={o} size="xs" />
              <Link to={to.work(o.workId)} className="min-w-0 flex-1 truncate text-sm text-ink">
                작품 {o.workId}
              </Link>
              <span className="shrink-0 whitespace-nowrap font-mono text-xs tabular-nums">
                <span className={o.won > o.lost ? 'text-ok' : 'text-mute'}>{o.won}승</span>
                <span className="text-mute"> {o.lost}패</span>
              </span>
            </li>
          ))}
        </ul>
      </div>
    </Section>
  )
}

/** 숨김 처리된 상대는 썸네일이 없다. 전적은 남기되 자리만 잡아준다 */
function Thumb({
  opponent,
  size = 'sm',
}: {
  opponent: Opponent
  size?: 'xs' | 'sm' | 'lg' | 'grid'
}) {
  // grid 는 칸 너비를 채운다. 고정 크기로 두면 좁은 화면에서 넘친다
  const box =
    size === 'grid'
      ? 'aspect-square w-full'
      : size === 'lg'
        ? 'size-12'
        : size === 'sm'
          ? 'size-9'
          : 'size-7'

  if (opponent.thumbUrl === null) {
    return (
      <div
        className={`${box} shrink-0 rounded-sm bg-sunken`}
        title="숨긴 작품입니다"
        aria-label="숨긴 작품"
      />
    )
  }
  return (
    <img
      src={opponent.thumbUrl}
      alt=""
      className={`${box} shrink-0 rounded-sm bg-sunken object-cover`}
      loading="lazy"
    />
  )
}

function Skeleton() {
  return (
    <div className="mx-auto max-w-5xl space-y-4">
      <div className="h-14 animate-pulse rounded-sm bg-sunken" />
      <div className="grid gap-8 lg:grid-cols-2">
        <div className="h-96 animate-pulse rounded-sm bg-sunken" />
        <div className="h-96 animate-pulse rounded-sm bg-sunken" />
      </div>
    </div>
  )
}
