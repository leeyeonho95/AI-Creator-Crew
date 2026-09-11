import { Link, useParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { TierBadge } from '@/shared/ui/TierBadge'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { RANKING_THRESHOLD } from '@/shared/lib/rating'
import { useStyles } from '@/features/gallery/api/queries'
import { useMentorProfile } from '@/features/mentor/api/queries'
import type { MentorAnswerPreview, MentorCredential } from '@/shared/api/schema'

/* SC-19 멘토 프로필.
 *
 * **자격을 숫자로 보여준다.** 「고수입니다」는 아무 말도 아니다. 돈을 내기
 * 전에 사는 사람이 확인해야 하는 건 세 가지다 —
 * 이 사람이 정말 잘하는가, 답을 하긴 하는가, 어떤 식으로 답하는가.
 *
 *   왼쪽   근거 — 자격 조건 · 스타일별 성적 · 응답 지표 · 가격과 요청
 *   오른쪽 증거 — 대표작 · 과거 답변
 *
 * **과거 답변이 가장 설득력 있는 칸이다.** 레이팅은 그림 실력이지
 * 가르치는 실력이 아니다. 둘은 같지 않다.
 */

export default function MentorProfilePage() {
  const { userId } = useParams()
  const profile = useMentorProfile(userId)
  const styles = useStyles()

  const styleName = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  if (profile.isPending) return <Skeleton />

  if (profile.isError || !profile.data) {
    return (
      <div className="mx-auto max-w-5xl space-y-4">
        <BackButton />
        <EmptyState
          title="멘토가 아닙니다"
          hint="멘토 자격은 스타일별 성적이 조건을 넘으면 자동으로 열립니다"
          action={
            <Link to={PATH.MENTOR}>
              <Button size="sm">멘토 찾기</Button>
            </Link>
          }
        />
      </div>
    )
  }

  const m = profile.data

  return (
    <div className="mx-auto max-w-5xl space-y-4">
      <div className="flex flex-wrap items-center gap-3">
        <BackButton inline />
        <h1 className="text-lg text-ink">{m.nickname}</h1>
        {m.credentials[0] && <TierBadge tier={m.credentials[0].tier} />}
        <Link
          to={to.publicProfile(m.handle)}
          className="text-xs text-ink-2 underline-offset-2 hover:text-ink hover:underline"
        >
          작품 전체 보기
        </Link>
      </div>

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-2">
        <div className="space-y-6">
          <Section
            title="멘토 자격"
            hint={`기준 레이팅 ${m.threshold} · 각 작품 ${RANKING_THRESHOLD}경기 이상`}
          >
            <ul className="space-y-1.5">
              {m.credentials.map((c) => (
                <li key={c.styleId}>
                  <Credential row={c} name={styleName(c.styleId)} />
                </li>
              ))}
            </ul>
          </Section>

          <Section title="응답">
            <div className="grid grid-cols-3 gap-3">
              <Stat label="응답률" value={`${Math.round(m.responseRate * 100)}%`} />
              <Stat
                label="평균 응답"
                value={m.responseHours === null ? '—' : `${m.responseHours}시간`}
              />
              <Stat label="답변" value={`${m.answered}건`} />
            </div>
            {/* 거절이 응답률을 깎지 않는다는 걸 사는 쪽도 알아야 한다.
                모르면 「거절당했는데 응답률이 왜 그대로지」가 된다 */}
            <p className="text-xs text-mute">거절도 응답으로 셉니다. 방치만 응답률을 깎습니다</p>
          </Section>

          <Section title="요청">
            <div className="flex flex-wrap items-center gap-3 rounded-sm border border-line-2 bg-surface px-4 py-3">
              <p className="font-mono text-lg tabular-nums text-ink">{m.price} T</p>
              <p className="text-xs text-ink-2">
                요청 시 예치됩니다. 거절되거나 72시간이 지나면 돌아옵니다
              </p>
              <span className="ml-auto">
                <Link to={to.mentorAsk(m.handle)}>
                  <Button disabled={!m.acceptingToday}>
                    {m.acceptingToday ? '멘토링 요청' : '오늘 마감'}
                  </Button>
                </Link>
              </span>
            </div>
            {!m.acceptingToday && (
              <p className="text-xs text-mute">
                오늘 받을 수 있는 수를 넘겼습니다. 내일 다시 열립니다
              </p>
            )}
          </Section>
        </div>

        <div className="space-y-6">
          <Section title="대표작" hint="가르치는 스타일에서만 고릅니다">
            <ul className="grid grid-cols-3 gap-1.5">
              {m.bestWorks.map((w) => (
                <li key={w.workId}>
                  <Link to={to.work(w.workId)} className="block">
                    <img
                      src={w.thumbUrl}
                      alt={`작품 ${w.workId}`}
                      className="aspect-square w-full rounded-sm bg-sunken object-cover transition hover:opacity-90"
                    />
                    <p className="mt-1 font-mono text-[11px] tabular-nums text-mute">
                      {w.rating.toLocaleString()}
                    </p>
                  </Link>
                </li>
              ))}
            </ul>
          </Section>

          <Section title="과거 답변" hint="요청자가 공개에 동의한 것만 보입니다">
            {m.answers.length === 0 ? (
              <p className="text-sm text-mute">아직 공개된 답변이 없습니다</p>
            ) : (
              <ul className="space-y-2">
                {m.answers.map((a) => (
                  <li key={a.threadId}>
                    <AnswerPreview answer={a} name={styleName(a.styleId)} />
                  </li>
                ))}
              </ul>
            )}
          </Section>
        </div>
      </div>
    </div>
  )
}

/** 자격 한 줄. **조건을 그대로 읽히게 쓴다** — 「3작 중 2작이 기준 이상」 */
function Credential({ row, name }: { row: MentorCredential; name: string }) {
  return (
    <div className="flex items-center gap-3 rounded-sm border border-line-2 bg-surface px-3 py-2">
      <span className="min-w-0 flex-1 truncate text-sm text-ink">{name}</span>
      <TierBadge tier={row.tier} />
      <span className="font-mono text-xs tabular-nums text-mute">
        {row.works}작 중 {row.qualified}작 기준 이상
      </span>
      <span className="font-mono text-sm tabular-nums text-ink-2">
        {row.score.toLocaleString()}
      </span>
    </div>
  )
}

function AnswerPreview({ answer, name }: { answer: MentorAnswerPreview; name: string }) {
  return (
    <div className="space-y-1 rounded-sm border border-line-2 bg-surface px-3 py-2">
      <div className="flex items-baseline gap-2">
        <span className="font-mono text-[11px] text-mute">{name}</span>
        {answer.helpful === true && <span className="text-xs text-ok">도움이 됐다고 함</span>}
      </div>
      <p className="text-sm text-ink">{answer.question}</p>
      <p className="text-sm text-ink-2">{answer.excerpt}</p>
    </div>
  )
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-sm border border-line-2 bg-surface px-3 py-2">
      <p className="font-mono text-[11px] tracking-widest text-mute">{label}</p>
      <p className="font-mono text-base tabular-nums text-ink">{value}</p>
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
      <h2 className="font-mono text-[11px] tracking-widest text-mute">{title}</h2>
      {hint && <p className="text-xs text-ink-2">{hint}</p>}
      {children}
    </section>
  )
}

function Skeleton() {
  return (
    <div className="mx-auto grid max-w-5xl gap-8 lg:grid-cols-2">
      <div className="h-80 animate-pulse rounded-sm bg-sunken" />
      <div className="h-80 animate-pulse rounded-sm bg-sunken" />
    </div>
  )
}
