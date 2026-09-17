import { Link, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { EmptyState } from '@/shared/ui/EmptyState'
import { TierBadge } from '@/shared/ui/TierBadge'
import { PATH, to } from '@/shared/config/routes'
import { useMentorProfile } from '@/features/mentor/api/queries'
import { AskForm } from '@/features/mentor/ui/AskForm'

/* SC-20 멘토링 요청 — 사람을 찍어 들어오는 자리.
 *
 * **이 주소는 멘토 목록만의 것이 아니다.** 네 곳에서 들어온다 —
 * 멘토 프로필, 공개 프로필, 작품 상세, 그리고 성적 리포트의 「천적」.
 * 마지막 것이 특히 그렇다. 나를 계속 이긴 사람에게 **지금** 묻는 게 값이라
 * 목록으로 돌아가 다시 찾게 만들면 그 순간이 사라진다.
 *
 * 그래서 프로필에 요청 폼을 넣으면서도 이 주소를 남겼다.
 * 폼 자체는 AskForm 하나를 같이 쓴다 — 연락처 판정과 예치 규칙이
 * 두 벌이 되면 한쪽만 고쳐지고, 그때 어긋나는 건 돈이 오가는 규칙이다.
 *
 *   왼쪽   내 작품 — 무엇에 대해 묻는지
 *   오른쪽 스타일과 질문
 *
 * **멘토 카드를 왼쪽에서 뺐다.** 닉네임·응답률·가격을 20rem 짜리 칸에
 * 세워 뒀는데, 사람은 이미 골라서 들어온 자리라 다시 읽을 것이 없었다.
 * 그 폭이 통째로 놀고 있어서 정작 고를 작품이 오른쪽 끝에 밀려 작았다.
 * 누구에게 보내는지는 제목 줄에 한 줄로 적고, 가격은 보내기 버튼이 말한다.
 */

export default function MentorAskPage() {
  const [params] = useSearchParams()
  const mentorId = params.get('to')
  const mentor = useMentorProfile(mentorId ?? undefined)

  if (!mentorId) {
    return (
      <Shell>
        <BackButton />
        <EmptyState
          title="누구에게 물어볼지 고르지 않았습니다"
          hint="멘토 목록에서 사람을 고른 다음 요청할 수 있습니다"
          action={
            <Link to={PATH.MENTOR}>
              <Button size="sm">멘토 찾기</Button>
            </Link>
          }
        />
      </Shell>
    )
  }

  if (mentor.isError) {
    return (
      <Shell>
        <BackButton />
        <EmptyState title="멘토가 아닙니다" hint="자격이 닫혔거나 없는 사람입니다" />
      </Shell>
    )
  }

  const m = mentor.data

  return (
    <Shell>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <BackButton inline />
        <h1 className="font-display text-2xl text-ink">멘토링 요청</h1>

        {/* 누구에게 보내는지. 눌러서 프로필로 돌아갈 수 있다 */}
        {m && (
          <>
            <Link
              to={to.mentorProfile(m.userId)}
              className="text-sm text-ink-2 underline-offset-4 transition hover:text-ink hover:underline"
            >
              {m.nickname}
            </Link>
            {m.credentials[0] && <TierBadge tier={m.credentials[0].tier} />}
            <span className="font-mono text-xs tabular-nums text-mute">
              응답률 {Math.round(m.responseRate * 100)}%
              {m.responseHours !== null && ` · 평균 ${m.responseHours}시간`}
            </span>
          </>
        )}
      </div>

      {/* 멘토를 못 불러온 동안에는 폼을 그리지 않는다.
          가격도 스타일 목록도 멘토에게서 오므로 빈 폼은 거짓말이 된다 */}
      {m && <AskForm mentor={m} />}
    </Shell>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return <div className="mx-auto max-w-6xl space-y-5">{children}</div>
}
