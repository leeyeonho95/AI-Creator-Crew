import { useCallback, useEffect, useRef } from 'react'
import { useNavigate } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { usePlayStore } from '@/features/vote/model/playStore'
import { fetchPairs, sendPick } from '@/features/vote/api/queries'
import { VoteArena } from '@/features/vote/ui/VoteArena'

/* SC-07 투표 진행.
 *
 * 화면에 두 장과 진행률뿐이다. 받을 토큰·고른 것·남은 시간을 전부 뺐다.
 * 토큰을 보여주면 보상을 세면서 고르고, 고른 것을 보여주면 이전 선택과
 * 맞추려는 압력이 생긴다. 둘 다 판단을 흐린다.
 *
 * **되돌리기가 없다.** 결과를 보고 고칠 수 있으면 데이터가 오염된다.
 */

/* 큐가 이만큼 남으면 더 받는다.
 *
 * 3연타(30ms 간격)에 큐가 바닥나 **선택이 통째로 사라지는 걸** 확인했다.
 * 큐가 비면 화면에 쌍이 없어서 키 입력이 그냥 버려진다.
 * 왕복 지연을 200ms 로 잡아도 3쌍 분량의 여유가 남게 키운다. */
const PREFETCH_AT = 3
const BATCH = 5

export default function PlayRunPage() {
  const navigate = useNavigate()
  const { session, queue, donePairs, shownAt, enqueue, advance, addPending } = usePlayStore()

  const fetching = useRef(false)

  const target = session?.targetPairs ?? null
  const pair = queue[0]

  // 세션 없이 직접 들어온 경우
  useEffect(() => {
    if (!session) navigate(PATH.PLAY, { replace: true })
  }, [session, navigate])

  // 큐가 마르기 전에 미리 받는다. 바닥나고 나서 부르면 사용자가 기다린다
  useEffect(() => {
    if (!session || fetching.current) return
    if (queue.length > PREFETCH_AT) return
    if (target !== null && donePairs + queue.length >= target) return

    fetching.current = true
    fetchPairs(session.sessionId, BATCH)
      .then((r) => enqueue(r.pairs))
      .catch(() => {})
      .finally(() => {
        fetching.current = false
      })
  }, [session, queue.length, donePairs, target, enqueue])

  // 다음 쌍 이미지를 미리 받아둔다. 전환 때 흰 칸이 보이면 안 된다
  useEffect(() => {
    const next = queue[1]
    if (!next) return
    for (const url of [next.a.mediumUrl, next.b.mediumUrl]) {
      const img = new Image()
      img.src = url
    }
  }, [queue])

  const finished = target !== null && donePairs >= target

  useEffect(() => {
    if (finished) navigate(PATH.PLAY_DONE, { replace: true })
  }, [finished, navigate])

  const pick = useCallback(
    (winnerId: string) => {
      if (!session || !pair) return
      const elapsedMs = Date.now() - shownAt

      // 화면을 먼저 넘긴다. 서버 응답을 기다리면 200ms 를 못 지킨다
      advance()

      sendPick(session.sessionId, { pairId: pair.pairId, winnerId, elapsedMs }).catch(() => {
        // 끊겨도 투표는 이어진다. 복구되면 일괄 전송한다
        addPending({ pairId: pair.pairId, winnerId, elapsedMs })
      })
    },
    [session, pair, shownAt, advance, addPending],
  )

  function quit() {
    const msg =
      donePairs > 0 ? `지금까지 고른 ${donePairs}쌍은 반영됩니다. 그만할까요?` : '그만할까요?'
    if (!window.confirm(msg)) return
    navigate(donePairs > 0 ? PATH.PLAY_DONE : PATH.PLAY, { replace: true })
  }

  if (!session) return null

  return (
    // 아레나를 수직 가운데 정렬하지 않는다.
    // 높이를 재려면 위치가 필요한데 가운데 정렬은 높이에 따라 위치가 변해서
    // 서로 물린다. 첫 측정값에 갇혀 이미지가 화면의 1/3 밖에 못 썼다
    <div>
      <div className="mb-5">
        <div className="mb-2 flex items-baseline justify-between">
          <span className="font-mono text-sm text-ink-2">
            {donePairs + 1}번째{target !== null && ` · ${target}쌍 중`}
          </span>
          {/* 중요한 탈출구다. mute(3.2:1) 로 두면 AA 미달이고 눈에도 안 띈다 */}
          <button onClick={quit} className="text-sm text-ink-2 underline-offset-4 hover:underline">
            그만하기
          </button>
        </div>
        {/* 트랙을 sunken 으로 두면 크림 배경과 1.06:1 이라 아예 안 보인다 */}
        <div className="h-[3px] w-full overflow-hidden rounded-full bg-line-2">
          <div
            className="h-full bg-accent transition-[width] duration-200"
            style={{ width: target !== null ? `${(donePairs / target) * 100}%` : '0%' }}
          />
        </div>
      </div>

      {pair ? (
        <VoteArena pair={pair} onPick={pick} />
      ) : (
        <p className="py-24 text-center font-mono text-xs text-mute">다음 쌍을 가져오는 중</p>
      )}
    </div>
  )
}
