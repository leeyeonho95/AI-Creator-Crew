import { Link } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useAdminDashboard } from '@/features/admin/api/queries'
import type { AbuseSuspect, AdminStyleStat } from '@/shared/api/schema'
import { PartialNotice } from '@/shared/ui/PartialNotice'
import { orDash } from '@/shared/lib/glyph'

/* SC-29 운영 대시보드.
 *
 * **대기열을 비우러 오는 화면이다.** 지표를 위에 놓으면 매일 보기 좋은
 * 화면이 되지만 아무도 대기열을 안 비운다. 처리할 것을 맨 위에 크게 둔다.
 *
 * **분류 정확도를 여기 두는 이유** — AI 판정이 나빠지면 레이팅이 엉뚱한
 * 스타일에 쌓이고, **그건 되돌릴 수 없다.** 시즌이 봉인되면 컨트랙트에
 * 박힌다. 상시 감시가 필요하다.
 *
 * 신고는 별도 화면을 두지 않는다. 여기서 검수 대기·이의신청과 같이 본다. §7.3
 */

/** 정확도가 이 아래로 떨어지면 색으로 말한다. 숫자만 보면 안 걸린다 */
const ACCURACY_FLOOR = 0.85

export default function AdminDashboardPage() {
  const dash = useAdminDashboard()
  const styles = useStyles({ includeInactive: true })

  if (dash.isPending) {
    return (
      <div className="space-y-4">
        <div className="h-24 animate-pulse rounded-sm bg-surface" />
        <div className="h-80 animate-pulse rounded-sm bg-surface" />
      </div>
    )
  }

  if (dash.isError || !dash.data) {
    return <p className="text-ink-2">대시보드를 불러오지 못했습니다</p>
  }

  const d = dash.data
  const styleName = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id
  /* 분석 결과가 없는 화풍(accuracy === null)은 「가장 나쁜」 후보가 아니다.
     모르는 것을 0 으로 치면 아직 한 장도 분석 안 한 화풍이 늘 1등으로 올라온다 */
  const worst = d.styles
    .filter((s): s is AdminStyleStat & { accuracy: number } => s.accuracy !== null)
    .sort((a, b) => a.accuracy - b.accuracy)[0]

  return (
    <div className="space-y-6">
      <PartialNotice unavailable={d.unavailable} what="대시보드 일부" />
      {/* 맨 위, 가장 크게. 이 화면의 목적이다 */}
      <section className="space-y-2">
        <h1 className="text-xs uppercase text-ink-2">지금 처리해야 할 것</h1>
        <div className="grid gap-3 sm:grid-cols-3">
          <Queue label="검수 대기" count={d.queue.review} to={PATH.ADMIN_WORKS} />
          <Queue label="이의신청" count={d.queue.appeals} to={`${PATH.ADMIN_WORKS}?tab=appeal`} />
          <Queue label="신고" count={d.queue.reports} to={`${PATH.ADMIN_WORKS}?tab=pending`} />
        </div>
      </section>

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-2">
        <div className="space-y-6">
          <Section title="오늘">
            <div className="grid grid-cols-4 gap-3">
              <Stat label="신규 가입" value={d.today.signups} />
              <Stat label="업로드" value={d.today.uploads} />
              <Stat label="투표 세션" value={d.today.sessions} />
              <Stat label="생성 호출" value={d.today.generates} />
            </div>
          </Section>

          <Section title="시즌">
            <div className="flex flex-wrap items-baseline gap-4 rounded-sm border border-line-2 bg-surface px-4 py-3">
              <p className="font-mono text-lg tabular-nums text-ink">시즌 {d.season.no}</p>
              <p className="font-mono text-sm tabular-nums text-ink-2">
                마감까지 {d.season.daysLeft}일
              </p>
              <p className="font-mono text-xs text-mute">
                봉인 {new Date(d.season.sealAt).toLocaleString('ko-KR')}
              </p>
            </div>
          </Section>

          <Section title="어뷰징 의심">
            {d.abuse.length === 0 ? (
              <p className="text-sm text-mute">지금은 없습니다</p>
            ) : (
              <ul className="space-y-1.5">
                {d.abuse.map((a) => (
                  <li key={a.handle}>
                    <Suspect row={a} />
                  </li>
                ))}
              </ul>
            )}
          </Section>
        </div>

        <Section
          title="스타일별 현황"
          hint={
            worst && worst.accuracy < ACCURACY_FLOOR
              ? `${styleName(worst.styleId)} 분류 정확도가 ${Math.round(worst.accuracy * 100)}% 입니다. 레이팅이 엉뚱한 스타일에 쌓이면 되돌릴 수 없습니다`
              : '분류 정확도가 떨어지면 레이팅이 엉뚱한 스타일에 쌓인다'
          }
        >
          <table className="w-full text-sm">
            <thead>
              <tr className="border-b border-line-2 text-left text-xs uppercase text-ink-2">
                <th className="py-1.5 font-normal">스타일</th>
                <th className="py-1.5 text-right font-normal">작품</th>
                <th className="py-1.5 text-right font-normal">경기</th>
                <th className="py-1.5 text-right font-normal">평균</th>
                <th className="py-1.5 text-right font-normal">분류 정확도</th>
              </tr>
            </thead>
            <tbody>
              {d.styles.map((s) => (
                <StyleRow key={s.styleId} row={s} name={styleName(s.styleId)} />
              ))}
            </tbody>
          </table>
        </Section>
      </div>
    </div>
  )
}

/** 0이면 눌러도 볼 것이 없다. 그래도 링크는 남긴다 — 숫자만 보이면
 *  어디로 가야 처리하는지 모른다 */
function Queue({ label, count, to }: { label: string; count: number | null; to: string }) {
  /* 모르는 건수는 0 이 아니다. 강조하지 않고 `—` 로 둔다 — 「대기 0건」으로 읽혀 대기열을 안 비우면 안 된다 */
  const waiting = count !== null && count > 0
  return (
    <Link
      to={to}
      className={`flex items-baseline gap-3 rounded-sm border px-4 py-3 transition ${
        waiting ? 'border-accent bg-surface' : 'border-line-2 bg-surface hover:border-ink-2'
      }`}
    >
      <span className={`font-mono text-3xl tabular-nums ${waiting ? 'text-ink' : 'text-mute'}`}>
        {orDash(count, String)}
      </span>
      <span className="text-sm text-ink-2">{label}</span>
    </Link>
  )
}

function StyleRow({ row, name }: { row: AdminStyleStat; name: string }) {
  const low = row.accuracy !== null && row.accuracy < ACCURACY_FLOOR

  return (
    <tr className="border-b border-line-2/60">
      <td className="py-1.5 text-ink">
        {name}
        {!row.isActive && <span className="ml-2 font-mono text-xs text-mute">비활성</span>}
      </td>
      <td className="py-1.5 text-right font-mono tabular-nums text-ink-2">{row.works}</td>
      <td className="py-1.5 text-right font-mono tabular-nums text-ink-2">{orDash(row.matches)}</td>
      <td className="py-1.5 text-right font-mono tabular-nums text-ink-2">
        {orDash(row.avgRating)}
      </td>
      <td
        className={`py-1.5 text-right font-mono tabular-nums ${low ? 'text-accent' : 'text-ink-2'}`}
      >
        {row.accuracy === null ? '-' : `${Math.round(row.accuracy * 100)}%`}
        {row.appeals > 0 && <span className="ml-2 text-mute">이의 {row.appeals}</span>}
      </td>
    </tr>
  )
}

const STATUS_LABEL: Record<AbuseSuspect['status'], string> = {
  REVIEW: '검토 대상',
  REWARD_BLOCKED: '보상 차감 중',
  SUSPENDED: '정지',
}

function Suspect({ row }: { row: AbuseSuspect }) {
  return (
    <Link
      to={`${PATH.ADMIN_USERS}?q=${encodeURIComponent(row.handle)}`}
      className="block space-y-0.5 rounded-sm border border-line-2 bg-surface px-3 py-2 transition hover:border-ink-2"
    >
      <div className="flex items-baseline gap-2">
        <span className="text-sm text-ink">{row.nickname}</span>
        <span className="font-mono text-xs text-accent">{STATUS_LABEL[row.status]}</span>
      </div>
      <p className="text-xs text-ink-2">{row.reason}</p>
    </Link>
  )
}

function Stat({ label, value }: { label: string; value: number | null }) {
  return (
    <div className="rounded-sm border border-line-2 bg-surface px-3 py-2">
      <p className="text-xs uppercase text-ink-2">{label}</p>
      <p className="font-mono text-xl tabular-nums text-ink">{orDash(value)}</p>
    </div>
  )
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
      <h2 className="text-xs uppercase text-ink-2">{title}</h2>
      {hint && <p className="text-xs text-ink-2">{hint}</p>}
      {children}
    </section>
  )
}
