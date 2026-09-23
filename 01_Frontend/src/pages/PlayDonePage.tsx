import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { WorkCard } from '@/shared/ui/WorkCard'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { usePlayStore } from '@/features/vote/model/playStore'
import { finishPlay, settlePicks, useStartPlay } from '@/features/vote/api/queries'
import { useStyles } from '@/features/gallery/api/queries'
import { useMyTokens } from '@/features/wallet/api/balance'
import type { PlayResult } from '@/shared/api/schema'

/* SC-08 투표 결과.
 *
 * **우승작이 없다.** 토너먼트가 아니기 때문이다.
 * 대신 고른 것들의 모음이 결과물이다 — 미술관에서 마음에 든 그림을 모아 온 것과 같다.
 *
 * **안목 일치도를 표시하지 않는다.** 「전체 결과와 몇 개 일치」를 보여주면
 * 다음부터 자기 취향이 아니라 남들이 뭘 고를지를 찍게 된다.
 */

/* 왜 토큰이 안 들어왔나. **서버는 코드를 준다** — 그대로 찍으면 결과 화면에
   `REWARD_NOT_CONNECTED` 가 뜬다. 실제로 그렇게 나왔다.
   여섯 코드는 BE 가 확정해서 알려줬다(2026-09-18). 정상이면 null 이다.

   **할 일이 있는 것과 없는 것을 가른다.** 지갑을 안 붙였으면 붙이면 되고,
   한도를 넘겼으면 내일 오면 된다 — 사용자가 움직일 수 있는 건 그렇게 적는다.
   서버 쪽 사정(연결 전·처리 중·실패)은 **비난하지 않고 사실만** 적는다.
   투표는 이미 반영됐다는 것을 같이 말해야 헛수고로 안 느낀다.

   모르는 코드는 무난한 한 줄로 받는다 — 새 코드가 생겨도 영문이 안 뜬다 */
const WITHHELD: Record<string, string> = {
  REWARD_NOT_CONNECTED: '토큰 지급이 아직 연결 전입니다. 투표는 반영됐습니다',
  WALLET_NOT_LINKED: '지갑을 연결하면 토큰을 받을 수 있습니다',
  REWARD_PENDING: '토큰을 보내는 중입니다. 잠시 뒤 잔액에 들어옵니다',
  DAILY_REWARD_CAP_EXCEEDED: '오늘 받을 수 있는 토큰을 다 받았습니다. 투표는 반영됐습니다',
  REWARD_FAILED: '토큰을 보내지 못했습니다. 투표는 반영됐습니다',
  REWARD_STATUS_UNKNOWN: '토큰 지급 결과를 아직 확인하지 못했습니다',
}

function withheldText(reason: string): string {
  return WITHHELD[reason] ?? '이번에는 토큰이 지급되지 않았습니다'
}

export default function PlayDonePage() {
  const navigate = useNavigate()
  const { session, result, lastSession, exhausted, finish, start } = usePlayStore()
  const styles = useStyles()
  const tokens = useMyTokens()
  const startPlay = useStartPlay()

  const [error, setError] = useState(false)
  const called = useRef(false)

  useEffect(() => {
    if (called.current) return

    // 작품 상세에 갔다 뒤로 오면 이 화면이 다시 마운트된다.
    // 이미 정산된 결과가 있으면 그대로 보여준다 — 다시 정산하면 안 된다
    if (result) return

    called.current = true

    // 결과도 세션도 없으면 직접 주소를 친 것이다
    if (!session) {
      navigate(PATH.PLAY, { replace: true })
      return
    }
    // 아직 안 닿은 선택을 먼저 보낸다. 안 그러면 마지막 한 표가 정산에서 빠진다
    settlePicks()
      .then(() => finishPlay(session.sessionId))
      .then(finish)
      .catch(() => setError(true))
  }, [session, result, navigate, finish])

  /** 같은 스타일·방식으로 바로 이어서 한 판 더. */
  async function again() {
    if (!lastSession) return
    const next = await startPlay.mutateAsync({
      styleId: lastSession.styleId,
      mode: lastSession.mode,
      targetPairs: lastSession.targetPairs ?? 10,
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

  const styleName = styles.data?.find((s) => s.id === lastSession?.styleId)?.name

  // 고른 것 중 레이팅이 가장 높은 하나. 내 취향과 전체 평가가 만나는 지점이다
  const best = result.picked.reduce<PlayResult['picked'][number] | null>(
    (top, w) => (w.rating !== null && (top === null || w.rating > (top.rating ?? 0)) ? w : top),
    null,
  )
  /* **사람 수를 센다.** `filter` 로 작품을 세고 있었다 — 한 창작자의 작품을
     여섯 장 고르면 「6명이 멘토입니다」가 됐다. 실서버에서 그렇게 나왔다 */
  const mentors = new Set(
    result.picked.filter((w) => w.creator.isMentor).map((w) => w.creator.userId),
  )

  // 같은 작품이 여러 쌍에서 뽑힐 수 있다. 격자에 두 번 걸면 오류처럼 보이고
  // React key 도 겹친다. 「고른 것들의 모음」이므로 한 번만 건다
  const gallery = [...new Map(result.picked.map((w) => [w.workId, w])).values()]

  return (
    <div className="mx-auto max-w-4xl space-y-10">
      <header className="text-center">
        {/* 제목 위에 「사실적 · 10쌍 비교」를 얹어뒀었다. 방금 하고 온 일이라
            읽을 필요가 없고, 스타일은 아래 「사실적 한 판 더」에 다시 나온다 */}
        <h1 className="font-display text-3xl text-ink">내가 고른 것들</h1>
        {result.withheldReason ? (
          <p className="mt-3 text-sm text-ink-2">{withheldText(result.withheldReason)}</p>
        ) : (
          <p className="mt-3 text-sm text-ink-2">
            <b className="font-mono text-ink">+{result.tokensEarned} T</b>
            {/* **잔액은 서버가 준 스냅숏을 쓰지 않는다.** `result.tokenBalance` 는
                정산 시점의 값인데, 투표 보상은 청구만 나고 체인에는 나중에 실린다.
                그래서 그 수는 네브바와 자주 어긋났다 — 같은 화면 안에서 두 숫자가
                다르면 어느 쪽도 못 믿는다. 사이트 전체가 보는 값 하나만 적는다 */}
            {tokens.balance !== null && (
              <span className="text-mute"> · 잔액 {tokens.balance.toLocaleString()} T</span>
            )}
          </p>
        )}

        {/* **왜 일찍 끝났는지 말한다.** 한 판에서는 같은 작품을 두 번 안 보여주므로
            후보를 다 보면 목표를 못 채운 채 끝난다. 그걸 안 적으면 화면이 그냥
            넘어가서 「갑자기 꺼졌다」로 읽힌다 — 실제로 그렇게 보였다.

            「상위」는 상위 30%만 겨루게 해서 후보가 3분의 1이라 더 빨리 닿는다 */}
        {exhausted && (
          <p className="mt-2 text-sm text-mute">
            {styleName ? `${styleName}에서 ` : ''}겨룰 수 있는 작품을 다 봤습니다. 한 판에서는 같은
            작품이 두 번 나오지 않습니다. 새로 시작하면 다시 볼 수 있습니다
          </p>
        )}
      </header>

      {result.picked.length === 0 ? (
        <EmptyState title="고른 작품이 없습니다" hint="한 쌍이라도 고르면 여기에 모입니다" />
      ) : (
        <>
          {/* **세로 간격은 카드가 낸다.** `columns` 의 `gap` 은 열 사이만
              벌린다 — 아래위는 0 이라 사진이 이어 붙은 한 장처럼 보였다.
              열을 셋까지만 두는 것도 같은 이유다. 넷이면 한 장이 200px 라
              간격을 벌려봐야 우표 넉 장이다 */}
          <div className="columns-2 gap-6 sm:columns-3">
            {gallery.map((w) => (
              <Link key={w.workId} to={to.work(w.workId)} className="mb-6 block break-inside-avoid">
                <WorkCard
                  thumbUrl={w.thumbUrl}
                  width={w.width}
                  height={w.height}
                  alt={`${w.creator.nickname}의 작품`}
                />
              </Link>
            ))}
          </div>

          {best && (
            <div className="rounded-sm border border-line bg-surface p-5 text-center">
              <p className="text-xs uppercase text-ink-2">이 중 레이팅이 가장 높은 작품</p>
              <p className="mt-2 text-ink">
                {best.creator.nickname}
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
        <Button onClick={again} disabled={startPlay.isPending || !lastSession}>
          {startPlay.isPending ? '준비 중' : styleName ? `${styleName} 한 판 더` : '한 판 더'}
        </Button>
        <Link to={PATH.PLAY}>
          <Button variant="ghost">다른 스타일 고르기</Button>
        </Link>
      </div>

      {/* 문장을 버튼 라벨에 넣지 않는다. 안내는 안내고 버튼은 버튼이다 */}
      {mentors.size > 0 && (
        <p className="text-center text-sm text-ink-2">
          고른 작품 중 {mentors.size}명이 멘토입니다 ·{' '}
          <Link to={PATH.MENTOR} className="text-accent underline underline-offset-4">
            멘토 찾기
          </Link>
        </p>
      )}
    </div>
  )
}
