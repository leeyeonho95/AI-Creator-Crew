import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { TierBadge } from '@/shared/ui/TierBadge'
import { PATH, to } from '@/shared/config/routes'
import { isNotFound } from '@/shared/api/client'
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
  /* 보내기 단추가 설 자리. **폼이 여기에 꽂아 넣는다**(`createPortal`).
     단추는 질문 길이·연락처·잔액을 다 알아야 눌릴지 정해지는데 그게 전부
     폼 안에 있다. 상태를 페이지로 끌어올리면 폼이 통째로 여기로 올라온다 —
     자리만 빌려주는 게 싸다 */
  const [actionSlot, setActionSlot] = useState<HTMLElement | null>(null)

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

  /* 404 만 「멘토가 아니다」로 읽는다. 서버가 넘어진 것까지 자격 문제로
     말하면, 멀쩡한 멘토를 두고 자격이 닫혔다고 알리는 꼴이 된다 */
  if (mentor.isError && !isNotFound(mentor.error)) {
    return (
      <Shell>
        <BackButton />
        <ErrorState
          title="멘토를 불러오지 못했습니다"
          hint="잠시 뒤에 다시 시도해주세요"
          onRetry={() => void mentor.refetch()}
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

        {/* 보내기는 제목 줄 오른쪽 끝이다. 폼 안에 두었더니 그쪽 열만
            아래로 밀려서 두 열의 첫 줄이 어긋났다 */}
        <div ref={setActionSlot} className="ml-auto flex items-center gap-3" />
      </div>

      {/* 멘토를 못 불러온 동안에는 폼을 그리지 않는다.
          가격도 스타일 목록도 멘토에게서 오므로 빈 폼은 거짓말이 된다 */}
      {m && <AskForm mentor={m} actionSlot={actionSlot} />}
    </Shell>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  /* 제목 줄과 폼 사이는 좁게. 이 화면은 제목이 짧고 바로 고르기 시작하는
     자리라, 20px 을 띄우면 위가 비어 보인다 */
  return <div className="mx-auto max-w-6xl space-y-3">{children}</div>
}
