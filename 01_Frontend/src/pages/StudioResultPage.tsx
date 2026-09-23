import { Link, useSearchParams } from 'react-router'
import { BackButton } from '@/shared/ui/BackButton'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { PATH, to } from '@/shared/config/routes'
import { useCreations } from '@/features/studio/api/mutations'

/* SC-13 생성 결과 — 지난 생성 하나를 여는 딥링크.
 *
 * 평소 흐름은 여기로 오지 않는다. 만들기 화면 오른쪽에 결과가 바로 나오고,
 * 프롬프트를 고쳐 다시 만드는 리듬이 거기서 끊기면 안 되기 때문이다.
 * 이 주소는 「오늘 만든 것」에서 하나를 골라 크게 볼 때만 쓴다.
 */

export default function StudioResultPage() {
  const [params] = useSearchParams()
  const workId = params.get('work')
  const creations = useCreations()

  const item = creations.data?.find((c) => c.workId === workId)

  if (creations.isPending) {
    return <div className="mx-auto h-96 max-w-3xl animate-pulse rounded-sm bg-sunken" />
  }

  if (creations.isError) {
    return (
      <ErrorState
        title="생성 기록을 불러오지 못했습니다"
        hint="잠시 뒤에 다시 시도해주세요"
        onRetry={() => void creations.refetch()}
      />
    )
  }

  if (!item) {
    return (
      <EmptyState
        title="찾을 수 없는 생성 기록입니다"
        hint="오늘 만든 것에서 다시 골라주세요"
        action={
          <Link to={PATH.STUDIO}>
            <Button size="sm">스튜디오로</Button>
          </Link>
        }
      />
    )
  }

  return (
    /* 한 장을 크게 보러 오는 화면이라 작품 상세와 같은 모양으로 둔다 —
       왼쪽에 그림, 오른쪽에 프롬프트와 다음 행동. 768px 에 묶여 있을 때는
       만든 그림이 화면의 사분의 일밖에 안 됐다 */
    <div>
      <BackButton />

      <div className="grid gap-8 lg:grid-cols-[minmax(0,1.9fr)_minmax(0,1fr)]">
        <img
          src={item.mediumUrl}
          alt={item.prompt}
          width={item.width}
          height={item.height}
          style={{ aspectRatio: `${item.width} / ${item.height}` }}
          className="max-h-[calc(100dvh-11rem)] w-auto max-w-full self-start justify-self-start rounded-sm bg-sunken object-contain"
        />

        <div>
          <dl className="space-y-4">
            <div>
              <dt className="text-xs uppercase text-ink-2">프롬프트</dt>
              <dd className="mt-1 whitespace-pre-wrap text-sm leading-relaxed text-ink">
                {item.prompt}
              </dd>
            </div>

            <div className="flex gap-8">
              <div>
                <dt className="text-xs uppercase text-ink-2">모델</dt>
                <dd className="mt-1 text-sm text-ink-2">{item.modelName}</dd>
              </div>
              <div>
                <dt className="text-xs uppercase text-ink-2">만든 때</dt>
                <dd className="mt-1 font-mono text-sm text-ink-2">
                  {new Date(item.createdAt).toLocaleString('ko-KR')}
                </dd>
              </div>
            </div>
          </dl>

          <div className="mt-7 flex gap-2 border-t border-line pt-6">
            {item.submitted ? (
              <Link to={to.work(item.workId)}>
                <Button variant="ghost">작품 보기</Button>
              </Link>
            ) : (
              /* 확인 화면을 건너뛰고 적는 칸으로 바로 간다. 올리기를 누른 순간
                 「올릴 건가요」는 이미 답한 질문이다 (2026-09-23 피드백) */
              <Link to={`${PATH.UPLOAD_REVIEW}?work=${item.workId}`}>
                <Button>올리기</Button>
              </Link>
            )}
            <Link to={PATH.STUDIO}>
              <Button variant="ghost">또 만들기</Button>
            </Link>
          </div>
        </div>
      </div>
    </div>
  )
}
