import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { WorkCard } from '@/shared/ui/WorkCard'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { usePlayStore } from '@/features/vote/model/playStore'
import { finishPlay, settlePicks, useStartPlay } from '@/features/vote/api/queries'
import { useStyles } from '@/features/gallery/api/queries'
import type { PlaySession, PlayResult } from '@/shared/api/schema'

/* SC-08 투표 결과.
 *
 * **우승작이 없다.** 토너먼트가 아니기 때문이다.
 * 대신 고른 것들의 모음이 결과물이다 — 미술관에서 마음에 든 그림을 모아 온 것과 같다.
 *
 * **안목 일치도를 표시하지 않는다.** 「전체 결과와 몇 개 일치」를 보여주면
 * 다음부터 자기 취향이 아니라 남들이 뭘 고를지를 찍게 된다.
 */

export default function PlayDonePage() {
  const navigate = useNavigate()
  const { session, donePairs, reset, start } = usePlayStore()
  const styles = useStyles()
  const startPlay = useStartPlay()

  const [result, setResult] = useState<PlayResult | null>(null)
  const [error, setError] = useState(false)
  const called = useRef(false)

  // reset() 이 세션을 지우므로 방금 무엇을 했는지 마운트 시점에 붙잡아둔다.
  // 「한 판 더」가 같은 조건으로 다시 시작하려면 이게 필요하다.
  // ref 에 렌더 중 쓰면 리렌더가 반영을 놓칠 수 있어 lazy state 를 쓴다
  const [last] = useState<PlaySession | null>(() => usePlayStore.getState().session)

  useEffect(() => {
    if (called.current) return
    called.current = true

    if (!session) {
      navigate(PATH.PLAY, { replace: true })
      return
    }
    // 아직 안 닿은 선택을 먼저 보낸다. 안 그러면 마지막 한 표가 정산에서 빠진다
    settlePicks()
      .then(() => finishPlay(session.sessionId))
      .then(setResult)
      .catch(() => setError(true))
      .finally(reset)
  }, [session, navigate, reset])

  /** 같은 스타일·방식으로 바로 이어서 한 판 더. */
  async function again() {
    if (!last) return
    const next = await startPlay.mutateAsync({
      styleId: last.styleId,
      mode: last.mode,
      targetPairs: last.targetPairs ?? 10,
    })
    start(next)
    navigate(PATH.PLAY_RUN, { replace: true })
  }

  if (error) {
    return (
      <EmptyState
        title="결과를 불러오지 못했습니다"
        hint="고른 쌍은 이미 반영되어 있습니다"
        action={
          <Link to={PATH.PLAY}>
            <Button size="sm">투표로 돌아가기</Button>
          </Link>
        }
      />
    )
  }

  if (!result) {
    return <p className="py-20 text-center font-mono text-xs text-mute">정리하는 중</p>
  }

  const styleName = styles.data?.find((s) => s.id === last?.styleId)?.name

  // 고른 것 중 레이팅이 가장 높은 하나. 내 취향과 전체 평가가 만나는 지점이다
  const best = result.picked.reduce<PlayResult['picked'][number] | null>(
    (top, w) => (w.rating !== null && (top === null || w.rating > (top.rating ?? 0)) ? w : top),
    null,
  )
  const mentors = result.picked.filter((w) => w.creatorIsMentor)

  return (
    <div className="mx-auto max-w-4xl space-y-10">
      <header className="text-center">
        <p className="font-mono text-xs tracking-widest text-mute">
          {styleName && <>{styleName} · </>}
          {result.pairsDone || donePairs}쌍 비교
        </p>
        <h1 className="mt-2 text-2xl text-ink">내가 고른 것들</h1>
        {result.withheldReason ? (
          <p className="mt-3 text-sm text-ink-2">{result.withheldReason}</p>
        ) : (
          <p className="mt-3 text-sm text-ink-2">
            <b className="font-mono text-ink">+{result.tokensEarned} T</b>
            <span className="text-mute"> · 잔액 {result.tokenBalance.toLocaleString()} T</span>
          </p>
        )}
      </header>

      {result.picked.length === 0 ? (
        <EmptyState title="고른 작품이 없습니다" hint="한 쌍이라도 고르면 여기에 모입니다" />
      ) : (
        <>
          <div className="columns-2 gap-[13px] sm:columns-3 lg:columns-4">
            {result.picked.map((w) => (
              <Link key={w.workId} to={to.work(w.workId)}>
                <WorkCard
                  thumbUrl={w.thumbUrl}
                  width={w.width}
                  height={w.height}
                  alt={`${w.creatorNickname}의 작품`}
                />
              </Link>
            ))}
          </div>

          {best && (
            <div className="rounded-sm border border-line bg-surface p-5 text-center">
              <p className="font-mono text-[11px] tracking-widest text-mute">
                이 중 레이팅이 가장 높은 작품
              </p>
              <p className="mt-2 text-ink">
                {best.creatorNickname}
                <span className="ml-2 font-mono text-sm text-ink-2">
                  {best.rating?.toLocaleString()}
                </span>
              </p>
            </div>
          )}
        </>
      )}

      <div className="flex flex-wrap justify-center gap-3">
        {/* 같은 스타일로 바로 이어간다. /play 로 되돌려 보내면
            방금 고른 조건을 처음부터 다시 골라야 한다 */}
        <Button onClick={again} disabled={startPlay.isPending || !last}>
          {startPlay.isPending ? '준비 중' : styleName ? `${styleName} 한 판 더` : '한 판 더'}
        </Button>
        <Link to={PATH.PLAY}>
          <Button variant="ghost">다른 스타일 고르기</Button>
        </Link>
      </div>

      {/* 문장을 버튼 라벨에 넣지 않는다. 안내는 안내고 버튼은 버튼이다 */}
      {mentors.length > 0 && (
        <p className="text-center text-sm text-ink-2">
          고른 작품 중 {mentors.length}명이 멘토입니다 ·{' '}
          <Link to={PATH.MENTOR} className="text-accent underline underline-offset-4">
            멘토 찾기
          </Link>
        </p>
      )}
    </div>
  )
}
