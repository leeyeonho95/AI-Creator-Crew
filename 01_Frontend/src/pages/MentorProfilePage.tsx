import { Link, useParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { TierBadge } from '@/shared/ui/TierBadge'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMentorProfile } from '@/features/mentor/api/queries'
import { AskForm } from '@/features/mentor/ui/AskForm'
import type { MentorAnswerPreview, MentorCredential } from '@/shared/api/schema'

/* SC-19 멘토 프로필.
 *
 * **자격을 숫자로 보여준다.** 「고수입니다」는 아무 말도 아니다. 돈을 내기
 * 전에 사는 사람이 확인해야 하는 건 세 가지다 —
 * 이 사람이 정말 잘하는가, 답을 하긴 하는가, 어떤 식으로 답하는가.
 *
 *   맨 위   대표작 — 무엇을 만드는 사람인지
 *   가운데  근거 — 자격 조건 · 응답 지표 · 과거 답변
 *   맨 아래 요청 — 여기서 바로 보낸다
 *
 * **대표작이 맨 위다.** 목록에서 작품을 뺐기 때문이다. 서른 명을 훑을 때는
 * 56px 썸네일이 판단에 도움이 안 되고 잘리기까지 했다. 대신 한 명을 열면
 * 그때 크게 본다 — 고를 근거를 여기로 미룬 것이지 없앤 게 아니다.
 *
 * **요청 폼을 이 화면에 둔다.** 전에는 찾기 → 프로필 → 요청으로 세 번
 * 넘어갔다. 살지 말지 정한 자리에서 바로 보내는 게 맞다.
 * 폼은 `/mentor/ask` 와 같은 컴포넌트다 — 규칙이 두 벌이 되면 안 된다.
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
    <div className="mx-auto max-w-7xl space-y-6">
      <div className="flex flex-wrap items-center gap-3">
        <BackButton inline />
        <h1 className="font-display text-2xl text-ink">{m.nickname}</h1>
        {m.credentials[0] && <TierBadge tier={m.credentials[0].tier} />}
        <Link
          to={to.publicProfile(m.handle)}
          className="text-xs text-ink-2 underline-offset-2 hover:text-ink hover:underline"
        >
          작품 전체 보기
        </Link>
      </div>

      {/* **대표작이 맨 위다.** 자르지 않는다 — 전에는 aspect-square + object-cover 라
          세로 작품이 정사각으로 잘려 나갔다. 크롭 금지 SC-04
          bestWorks 에는 width·height 가 없어서 비율을 미리 알 수 없다.
          그래서 칸 높이만 고정하고 그 안에서 제 비율로 눕힌다 */}
      <Section title="대표작">
        <ul className="grid gap-3 sm:grid-cols-3">
          {/* **세 장까지만.** 서버가 여섯 장을 줘서 대표작만으로 화면 두 개를
              먹고 있었다. 자격 점수 자체가 「상위 3작 평균」이라 그 셋이 곧
              근거다 — 나머지는 「작품 전체 보기」로 간다 */}
          {m.bestWorks.slice(0, 3).map((w) => (
            <li key={w.workId}>
              <Link to={to.work(w.workId)} className="group block">
                <div className="flex h-72 items-center justify-center bg-sunken">
                  <img
                    src={w.thumbUrl}
                    alt={`작품 ${w.workId}`}
                    className="max-h-full max-w-full object-contain transition group-hover:opacity-90"
                  />
                </div>
                <p className="mt-1.5 font-mono text-sm tabular-nums text-ink-2">
                  {w.rating.toLocaleString()}
                </p>
              </Link>
            </li>
          ))}
        </ul>
      </Section>

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-2">
        <div className="space-y-6">
          <Section title="멘토 자격">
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
          </Section>
        </div>

        <Section title="과거 답변">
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

      {/* 살지 말지 정한 자리에서 바로 보낸다 */}
      <section className="border-t border-line pt-6">
        <div className="flex flex-wrap items-baseline gap-3 pb-4">
          <h2 className="font-display text-xl text-ink">멘토링 요청</h2>
          <p className="font-mono text-lg tabular-nums text-ink">{m.price} T</p>
        </div>

        {m.acceptingToday ? (
          <AskForm mentor={m} />
        ) : (
          /* 폼을 그려놓고 버튼만 막으면 다 쓰고 나서야 못 보내는 걸 안다.
             오늘 못 받으면 폼 자체를 안 연다 */
          <p className="text-sm text-ink-2">
            오늘 받을 수 있는 수를 넘겼습니다. 내일 다시 열립니다
          </p>
        )}
      </section>
    </div>
  )
}

/** 자격 한 줄. **조건을 그대로 읽히게 쓴다.**
 *
 *  자격은 지난 배지에서 나지만 지금 등수도 같이 적는다 — 돈을 내는 쪽이
 *  보는 건 「작년에 잘했나」가 아니라 「지금 잘하나」다. */
function Credential({ row, name }: { row: MentorCredential; name: string }) {
  return (
    <div className="rounded-sm border border-line-2 bg-surface px-3 py-2">
      <div className="flex items-center gap-3">
        <span className="min-w-0 flex-1 truncate text-sm text-ink">{name}</span>
        <TierBadge tier={row.tier} />
        <span className="font-mono text-xs tabular-nums text-mute">
          배지 {row.badges.length} · 지금 {row.total}명 중 {row.rank}위
        </span>
        <span className="font-mono text-sm tabular-nums text-ink-2">
          {row.score.toLocaleString()}
        </span>
      </div>

      {/* 어느 달에 받았는지가 곧 근거다. 「배지 5개」만 쓰면 언제 것인지
          몰라서 3년 전 것과 지난달 것이 같아 보인다 */}
      {row.badges.length > 0 && (
        <ul className="mt-1.5 flex flex-wrap gap-x-2 gap-y-0.5">
          {row.badges.map((b) => (
            <li
              key={b.month}
              className="font-mono text-xs tabular-nums text-mute"
              title={`${b.total}명 중 ${b.rank}위`}
            >
              {b.month.replace('-', '.')}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

function AnswerPreview({ answer, name }: { answer: MentorAnswerPreview; name: string }) {
  return (
    <div className="space-y-1 rounded-sm border border-line-2 bg-surface px-3 py-2">
      <div className="flex items-baseline gap-2">
        <span className="font-mono text-xs text-mute">{name}</span>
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
      <p className="text-xs uppercase text-ink-2">{label}</p>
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
      <h2 className="text-xs uppercase text-ink-2">{title}</h2>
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
