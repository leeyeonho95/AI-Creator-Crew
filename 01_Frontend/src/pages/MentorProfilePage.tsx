import { Link, useParams } from 'react-router'
import { Hint } from '@/shared/ui/Hint'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { TierBadge } from '@/shared/ui/TierBadge'
import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { isNotFound } from '@/shared/api/client'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMentorProfile } from '@/features/mentor/api/queries'
import { Avatar } from '@/features/account/ui/Avatar'
import { WorkSlider } from '@/features/account/ui/WorkSlider'
import type { MentorAnswerPreview, MentorCredential, MentorProfile } from '@/shared/api/schema'
import { NO_VALUE } from '@/shared/lib/glyph'

/* SC-19 멘토 프로필.
 *
 * **자격을 숫자로 보여준다.** 「고수입니다」는 아무 말도 아니다. 돈을 내기
 * 전에 사는 사람이 확인해야 하는 건 세 가지다 —
 * 이 사람이 정말 잘하는가, 답을 하긴 하는가, 어떤 식으로 답하는가.
 *
 * ── 사람은 왼쪽 기둥에, 작품은 지면에 ────────────────────
 *
 * 두 칸을 반씩 나눠 쓰고 있었다. 그래서 **대표작이 화면의 4분의 1**에
 * 96px 정사각 여섯 칸으로 들어갔다 — 그림으로 먹고사는 사람을 소개하는
 * 화면인데 그림이 제일 작았다.
 *
 * 저장소 프로필 화면들이 쓰는 모양으로 바꾼다. 왼쪽에 **안 움직이는 좁은
 * 기둥** 하나 — 사진 · 이름 · 배지 · 값 · 요청 단추. 여기 있는 것은 전부
 * 「이 사람이 누구고 얼마인가」라서 스크롤을 따라다녀야 한다.
 * 오른쪽 넓은 쪽이 **증거**다 — 대표작이 맨 위에 크게 걸리고,
 * 그 밑에 자격과 과거 답변이 온다.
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

  /* **없는 사람과 못 불러온 것을 가른다.** 둘 다 「멘토가 아닙니다」로 덮고 있었는데,
     서버가 400 을 주는 버그가 그 문구 뒤에 숨어서 한참 안 보였다 — 목록에 뜬 사람을
     눌렀는데 멘토가 아니라니 데이터 탓으로 읽힌다. 다시 시도할 길도 없었다 */
  if (profile.isError || !profile.data) {
    const missing = isNotFound(profile.error)
    return (
      <div className="mx-auto max-w-5xl space-y-4">
        <BackButton />
        {missing ? (
          <EmptyState
            title="멘토가 아닙니다"
            hint="멘토 자격은 스타일별 성적이 조건을 넘으면 자동으로 열립니다"
            action={
              <Link to={PATH.MENTOR}>
                <Button size="sm">멘토 찾기</Button>
              </Link>
            }
          />
        ) : (
          <ErrorState
            title="멘토 정보를 불러오지 못했습니다"
            hint="잠시 뒤에 다시 시도해주세요"
            onRetry={() => void profile.refetch()}
          />
        )}
      </div>
    )
  }

  const m = profile.data
  /** 단가를 정했는가. 0 은 「공짜」가 아니라 「아직 안 정함」이다 */
  const priced = m.price >= 1

  /** 왜 못 누르는지. 누를 수 있으면 null 이고, 그때는 물음표에 예치 안내만 담긴다 */
  const blockedReason = !priced
    ? '이 멘토는 아직 단가를 정하지 않았습니다. 정해야 요청을 받을 수 있습니다'
    : !m.walletAddress
      ? '이 멘토는 아직 지갑을 연결하지 않았습니다. 예치할 곳이 없어 요청을 만들 수 없습니다'
      : !m.acceptingToday
        ? '오늘 받을 수 있는 수를 넘겼습니다. 내일 다시 열립니다'
        : null

  return (
    <div className="mx-auto max-w-6xl space-y-4">
      <BackButton inline />

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-[17rem_minmax(0,1fr)]">
        {/* 왼쪽 기둥. 스크롤을 따라다닌다 — 대표작을 넘겨 보는 동안에도
            누구에게 얼마를 내는지가 화면에 남아야 한다 */}
        <aside className="space-y-4 lg:sticky lg:top-6 lg:self-start">
          <div className="flex flex-col items-start gap-3">
            <Avatar src={m.profileImage} name={m.nickname} size="lg" />
            <div className="min-w-0">
              <h1 className="font-display text-2xl text-ink">{m.nickname}</h1>
              <p className="font-mono text-xs text-mute">@{m.handle}</p>
            </div>
          </div>

          <Badges credentials={m.credentials} styleName={styleName} />

          <div className="space-y-2 border-t border-line pt-4">
            {/* **0 T 는 공짜가 아니라 「미정」이다.** 자격이 계산으로 열려서 단가를
                한 번도 안 적은 멘토가 여기 선다 */}
            {/* **설명은 물음표 안에 접는다.** 예치 규칙과 못 누르는 이유를 회색 두
                줄로 깔아 뒀었는데, 「유저 입장에서 이렇게까지 보일 필요는 없다」는
                피드백을 받았다 (2026-09-23). 지우지는 않는다 — 처음 온 사람은
                「요청 불가」만 보고 왜인지 모른다 */}
            <p className="flex items-center gap-2 font-mono text-2xl tabular-nums text-ink">
              {priced ? `${m.price} T` : '단가 미정'}
              {/* **위로 연다.** `below` 로 뒀더니 바로 아래 「멘토링 요청」 버튼을 덮었다 —
                  설명을 읽으려다 요청을 누르게 된다. 위에는 배지 줄이라 가려도 괜찮다 */}
              <Hint label="멘토링 요청 안내">
                <span className="block">
                  요청 시 예치됩니다. 거절되거나 72시간이 지나면 돌아옵니다
                </span>
                {blockedReason && <span className="mt-1.5 block text-mute">{blockedReason}</span>}
              </Hint>
            </p>
            {/* **지갑이 없으면 예치할 곳이 없다.** 전에는 여기까지 열어 두고 질문을
                다 쓴 뒤 요청을 누르는 순간에야 막았다 — 헛걸음이 한 화면 더 길다 */}
            <Link to={to.mentorAsk(m.userId)} className="block">
              <Button block disabled={!m.acceptingToday || !m.walletAddress || !priced}>
                {!m.walletAddress || !priced
                  ? '요청 불가'
                  : m.acceptingToday
                    ? '멘토링 요청'
                    : '오늘 마감'}
              </Button>
            </Link>
          </div>

          <dl className="space-y-1.5 border-t border-line pt-4">
            <Fact k="응답률" v={`${Math.round(m.responseRate * 100)}%`} />
            {/* 서버가 avg() 를 그대로 준다. 안 자르면 「3.4166666666666665시간」이 찍힌다 */}
            <Fact k="평균 응답" v={m.responseHours === null ? NO_VALUE : hours(m.responseHours)} />
            <Fact k="답변" v={`${m.answered}건`} />
          </dl>

          <Link
            to={to.publicProfile(m.userId)}
            className="block text-sm text-ink-2 underline-offset-2 hover:text-ink hover:underline"
          >
            작품 전체 보기
          </Link>
        </aside>

        <div className="space-y-6">
          <Section title="대표작" hint="가르치는 스타일에서만 고릅니다">
            {/* **자격과 대표작은 따로 논다.** 자격은 창작자 랭킹과 같은 규칙이라 숨긴
                작품도 세지만(RTG-05), 남에게 보여주는 자리에는 숨긴 것을 걸 수 없다.
                그래서 「3작」이라고 적힌 사람의 대표작이 비어 있을 수 있다 —
                제목만 남겨 두면 안 뜬 것처럼 보인다 */}
            {m.bestWorks.length === 0 ? (
              <p className="text-sm text-mute">
                공개된 대표작이 없습니다. 자격에 든 작품을 멘토가 숨겨 두었습니다
              </p>
            ) : (
              <WorkSlider works={m.bestWorks} styleName={styleName} label="대표작" />
            )}
          </Section>

          <Section
            title="멘토 자격"
            hint={`최근 ${m.badgeWindow}시즌 중 배지 ${m.badgesRequired}개 이상 · 배지는 시즌 상위 10%`}
          >
            <ul className="space-y-1.5">
              {m.credentials.map((c) => (
                <li key={c.styleId}>
                  <Credential row={c} name={styleName(c.styleId)} />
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

/** 사진 밑에 걸리는 배지 줄.
 *
 *  지금은 **스타일별 티어**를 건다. 시즌 배지(상위 10%)는 아직 서버가
 *  안 내려주는데, 오면 여기 같은 줄에 붙는다 — 자리를 그래서 줄로 잡았다 */
function Badges({
  credentials,
  styleName,
}: {
  credentials: MentorProfile['credentials']
  styleName: (id: string) => string
}) {
  if (credentials.length === 0) return null
  return (
    <ul className="flex flex-wrap gap-1.5">
      {credentials.map((c) => (
        <li
          key={c.styleId}
          className="flex items-center gap-1.5 rounded-sm border border-line-2 bg-surface px-2 py-1"
          title={`${styleName(c.styleId)} · 배지 ${c.badges}개`}
        >
          <TierBadge tier={c.tier} />
          <span className="text-xs text-ink-2">{styleName(c.styleId)}</span>
        </li>
      ))}
    </ul>
  )
}

/** 평균 응답 시간. 한 시간이 안 되면 분으로 말한다 — 「0.4시간」은 읽고 나서 다시 계산해야 한다 */
function hours(value: number) {
  if (value < 1) return `${Math.max(1, Math.round(value * 60))}분`
  return `${Math.round(value * 10) / 10}시간`
}

function Fact({ k, v }: { k: string; v: string }) {
  return (
    <div className="flex items-baseline justify-between gap-3">
      <dt className="text-sm text-ink-2">{k}</dt>
      <dd className="font-mono text-sm tabular-nums text-ink">{v}</dd>
    </div>
  )
}

/** 자격 한 줄. **조건을 그대로 읽히게 쓴다** — 「3작 · 배지 4개」 */
function Credential({ row, name }: { row: MentorCredential; name: string }) {
  return (
    <div className="flex items-center gap-3 rounded-sm border border-line-2 bg-surface px-3 py-2">
      <span className="min-w-0 flex-1 truncate text-sm text-ink">{name}</span>
      <TierBadge tier={row.tier} />
      <span className="font-mono text-xs tabular-nums text-mute">
        {row.works}작 · 배지 {row.badges}개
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
        <span className="font-mono text-xs text-mute">{name}</span>
        {answer.helpful === true && <span className="text-xs text-ok">도움이 됐다고 함</span>}
      </div>
      <p className="text-sm text-ink">{answer.question}</p>
      <p className="text-sm text-ink-2">{answer.excerpt}</p>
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
    <div className="mx-auto grid max-w-6xl gap-8 lg:grid-cols-[17rem_minmax(0,1fr)]">
      <div className="h-80 animate-pulse rounded-sm bg-sunken" />
      {/* 오른쪽은 대표작이 먼저다. 뼈대도 그 비율이어야 덜컥이지 않는다 */}
      <div className="space-y-4">
        <div className="aspect-[4/3] max-h-[68vh] animate-pulse rounded-sm bg-sunken" />
        <div className="h-40 animate-pulse rounded-sm bg-sunken" />
      </div>
    </div>
  )
}
