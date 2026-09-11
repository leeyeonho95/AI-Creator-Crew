import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { PATH, to } from '@/shared/config/routes'
import { useMyWorks } from '@/features/me/api/queries'
import { MentorTabs } from '@/features/mentor/ui/MentorTabs'

/* SC-23 AI 멘토링.
 *
 * 🟡 **전체 미결 · 후순위.** 명세에도 방향만 적혀 있다.
 *
 * **가짜 대화창을 만들지 않는다.** 지금 만들면 데이터가 없어서 「대비를
 * 올려보세요」 같은 일반론만 나온다. 그건 있는 것보다 나쁘다 —
 * 한 번 써보고 쓸모없다고 판단하면 진짜로 붙었을 때 다시 안 온다.
 *
 * 대신 **지금 있는 것으로 답이 되는 곳을 가리킨다.** 작품 성적 리포트(SC-16)는
 * 이미 「어떤 그림에 약한가」를 경기 데이터로 답하고 있고, 멘토링(SC-18)은
 * 사람이 답한다. AI 멘토링이 노리는 자리는 그 사이다.
 *
 * 발표에서는 확장 방향으로 말한다.
 */

export default function MentorAiPage() {
  // 리포트를 볼 수 있는 작품이 있으면 바로 보낸다. 없으면 그 사실을 말한다
  const mine = useMyWorks({ tab: 'submitted', page: 1, filter: 'ranked', styleId: null })
  const first = mine.data?.items[0]

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <MentorTabs />

      <div className="flex flex-wrap items-baseline gap-3">
        <h1 className="text-lg text-ink">AI 멘토링</h1>
        <span className="rounded-full border border-line-2 px-2 py-0.5 font-mono text-[11px] text-mute">
          준비 중
        </span>
      </div>

      <div className="space-y-3 rounded-sm border border-line-2 bg-surface px-5 py-4">
        <p className="text-sm leading-relaxed text-ink">
          내 작품과 질문을 넣으면 즉각 피드백을 받는 화면입니다. 근거는 사이트에 쌓인 경기 데이터와
          공개 멘토링 아카이브입니다.
        </p>
        <p className="text-sm leading-relaxed text-ink-2">
          <strong className="text-ink">아직 열지 않았습니다.</strong> 경기 기록과 공개 아카이브가
          모자라서, 지금 답하면 어느 작품에나 들어맞는 일반론밖에 안 나옵니다. 그런 답은 없는 것보다
          나쁩니다 — 한 번 써보고 쓸모없다고 판단하면 제대로 붙었을 때 다시 오지 않습니다.
        </p>
      </div>

      <section className="space-y-2">
        <h2 className="font-mono text-[11px] tracking-widest text-mute">지금 답이 되는 곳</h2>

        <div className="grid gap-3 sm:grid-cols-2">
          <Card
            title="작품 성적 리포트"
            body="어떤 그림에 약한지를 경기 데이터로 답합니다. 추측이 아니라 실제 전적입니다"
            action={
              first ? (
                <Link to={to.workReport(first.workId)}>
                  <Button size="sm">내 작품 리포트</Button>
                </Link>
              ) : (
                <Link to={PATH.ME_WORKS}>
                  <Button size="sm" variant="ghost">
                    내 작품
                  </Button>
                </Link>
              )
            }
            note={first ? undefined : '20경기를 채운 작품이 생기면 열립니다'}
          />

          <Card
            title="멘토링"
            body="사람이 답합니다. 왜 그렇게 고쳐야 하는지까지 오는 건 아직 이쪽뿐입니다"
            action={
              <Link to={PATH.MENTOR}>
                <Button size="sm">멘토 찾기</Button>
              </Link>
            }
          />
        </div>
      </section>
    </div>
  )
}

function Card({
  title,
  body,
  action,
  note,
}: {
  title: string
  body: string
  action: React.ReactNode
  note?: string
}) {
  return (
    <div className="flex flex-col gap-2 rounded-sm border border-line-2 px-4 py-3">
      <p className="text-ink">{title}</p>
      <p className="flex-1 text-sm text-ink-2">{body}</p>
      <div>{action}</div>
      {note && <p className="text-xs text-mute">{note}</p>}
    </div>
  )
}
