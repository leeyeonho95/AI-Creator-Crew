import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { ExhibitHead } from '@/shared/ui/Exhibit'
import { PATH } from '@/shared/config/routes'
import { SentRequests } from '@/features/mentor/ui/SentRequests'
import { useMyMentorings } from '@/features/mentor/api/queries'

/* 내가 보낸 멘토링 요청.
 *
 * **받은 요청함 밑에 얹어 뒀었다.** 「내가 보낸 요청」을 누르면
 * `/mentor/inbox` 로 갔고, 거기 첫 화면은 **멘토가 받은 요청**이라
 * 자기 요청을 보러 온 사람이 남의 받은 편지함을 열게 됐다. 멘토가
 * 아니면 「아직 받은 요청이 없습니다」만 보고 되돌아 나왔다.
 *
 * 보내는 쪽과 받는 쪽은 하는 일이 다르다. 주소를 갈랐다.
 *
 *   /mentor/sent    내가 보낸 것 — 기다리는 쪽
 *   /mentor/inbox   내가 받은 것 — 답하는 쪽, 72시간 시계가 돈다
 *
 * **예치한 토큰이 어디 있는지가 이 화면의 존재 이유다.** 보낸 뒤로
 * 화면 어디에도 안 보이면 「돈이 어디 갔지」가 된다.
 */

export default function MentorSentPage() {
  const mine = useMyMentorings()
  const items = mine.data?.items ?? []

  return (
    <div className="mx-auto max-w-3xl space-y-5">
      <div className="flex flex-wrap items-center gap-3">
        <BackButton inline />
        <ExhibitHead title="보낸 요청" />
      </div>

      {mine.isPending ? (
        <div className="h-48 animate-pulse rounded-sm bg-sunken" />
      ) : mine.isError ? (
        <ErrorState
          title="보낸 요청을 불러오지 못했습니다"
          hint="잠시 뒤에 다시 시도해주세요"
          onRetry={() => void mine.refetch()}
        />
      ) : items.length === 0 ? (
        <EmptyState
          title="아직 보낸 요청이 없습니다"
          hint="멘토를 골라 작품과 함께 물어볼 수 있습니다"
          action={
            <Link to={PATH.MENTOR}>
              <Button size="sm">멘토 찾기</Button>
            </Link>
          }
        />
      ) : (
        <SentRequests />
      )}
    </div>
  )
}
