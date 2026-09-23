import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { usePlayStore } from '@/features/vote/model/playStore'
import { PLAY_MODE_LABEL, pairsLabel } from '@/features/vote/model/labels'
import { useStyles } from '@/features/gallery/api/queries'
import { fetchPairs, sendPick } from '@/features/vote/api/queries'
import { VoteArena } from '@/features/vote/ui/VoteArena'
import { Confirm } from '@/shared/ui/Confirm'
import { createPortal } from 'react-dom'
import { useFocusHeaderSlot } from '@/app/layouts/FocusLayout'

/* SC-07 투표 진행.
 *
 * 화면에 두 장과 진행률뿐이다. 받을 토큰·**지금까지 고른 것**·남은 시간을 뺐다.
 * 토큰을 보여주면 보상을 세면서 고르고, 고른 작품을 보여주면 이전 선택과
 * 맞추려는 압력이 생긴다. 둘 다 판단을 흐린다.
 *
 * **시작할 때 고른 조건은 다르다.** 「사실적 · 최신 · 10쌍」은 지금 무엇을
 * 보고 있는지지 판단 재료가 아니다. 몰입 레이아웃이라 네브바가 없어서
 * 이게 없으면 어떤 판을 돌리는 중인지 화면 어디에도 안 남는다.
 *
 * **되돌리기가 없다.** 결과를 보고 고칠 수 있으면 데이터가 오염된다.
 */

/* 큐가 이만큼 남으면 더 받는다.
 *
 * 연타(30ms 간격)에 큐가 바닥나 **선택이 통째로 사라지는 걸** 확인했다.
 * 큐가 비면 화면에 쌍이 없어서 키 입력이 그냥 버려진다.
 *
 * **임계값이 왕복 지연을 덮어야 한다.** 빠르게 누르면 왕복 한 번 사이에 여러 쌍이
 * 나간다. 그래서 큐가 바닥나기 전에 미리 채워야 한다.
 *
 * 다만 **얼마나 쥘 수 있는지는 서버가 정한다.** BE 는 한 요청에 최대 3쌍을 준다(`play.max-prefetch`). 그래서 큐는 3을 못 넘는다 —
 * 임계값을 6으로 두면 `queue.length > 6` 이 영영 참이 안 되어 **고를 때마다, 그리고
 * 받아올 때마다 다시 받으러 간다.** 받아온 것은 아직 안 고른 쌍이라 이미 큐에 있고,
 * 그걸 「새것 0」으로 읽어 `dry` 를 켰다. 그래서 네 번쯤 고르면 판이 꺼졌다.
 *
 * 임계값을 서버 상한 바로 아래(2)로 둔다. 한 쌍을 고르면 바로 채워서 손에 늘 3쌍이
 * 있고, 채운 직후에는 `queue.length > 2` 라 다시 묻지 않는다. */
const PREFETCH_AT = 2
const BATCH = 5

export default function PlayRunPage() {
  const navigate = useNavigate()
  const {
    session,
    queue,
    donePairs,
    shownAt,
    exhausted,
    enqueue,
    advance,
    addPending,
    syncDone,
    markExhausted,
  } = usePlayStore()
  const styles = useStyles()
  const headerSlot = useFocusHeaderSlot()

  const fetching = useRef(false)
  /** 새것이 하나도 안 온 시점의 `donePairs`. 같은 자리에서 또 묻지 않으려고 든다 */
  const barrenAt = useRef<number | null>(null)
  /* 후보가 바닥났다. **이게 없으면 화면이 영원히 「가져오는 중」에 선다** —
     빈 배열을 받으면 큐도 그대로라 효과가 다시 돌 계기가 없다.
     명세도 「빈 배열을 받으면 finish 를 호출한다」고 적어둔 자리다(api.md 2.4) */
  const [dry, setDry] = useState(false)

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
    /* **새것이 하나도 안 왔던 자리면 다시 묻지 않는다.** 서버는 아직 안 고른 쌍을
       또 준다. 한 쌍도 안 고른 채로 다시 물으면 같은 답이 오고, 그걸 「없다」로
       읽으면 멀쩡한 판이 끝난다. 사용자가 한 쌍이라도 고르면 그때 다시 묻는다 */
    if (barrenAt.current === donePairs) return

    fetching.current = true
    /* **어느 세션에 요청한 것인지 붙잡아 둔다.**
     *
     * 그만두고 새 판을 시작하면 앞 세션의 응답이 뒤늦게 도착한다. 그대로
     * 담으면 **남의 세션 쌍이 새 큐에 섞이고**, 그걸 고르면 서버가
     * `INVALID_PAIR_SELECTION` 을 낸다. 지금 세션이 아니면 버린다. */
    const sid = session.sessionId
    fetchPairs(sid, BATCH)
      // **플래그를 enqueue 보다 먼저 내린다.**
      // finally 에 두면 enqueue 가 일으킨 리렌더로 이 효과가 다시 도는 시점에
      // 아직 true 라서 그냥 빠져나간다. 플래그는 상태가 아니라 다시 돌 계기가
      // 없고, 결국 한 배치를 받은 뒤로는 다음 선택 전까지 더 받지 않는다.
      // 임계값을 아무리 올려도 큐가 한 배치에서 안 자라던 이유다.
      .then((r) => {
        fetching.current = false
        if (usePlayStore.getState().session?.sessionId !== sid) return

        if (r.pairs.length === 0) {
          setDry(true)
          return
        }
        /* **「손에 든 것」과 「이미 고른 것」을 가른다.**
         *
         * 서버는 아직 안 고른 쌍을 다시 준다(api.md 2.4, 새로고침 복원). 그래서
         * 큐에 있는 것을 되받는 일은 정상이다 — 전에는 이걸 「더 없음」으로 읽고
         * `dry` 를 켰고, **네 번쯤 고르면 판이 꺼졌다.**
         *
         * 반대로 **이미 고른 쌍만** 돌아오면 서버가 새로 뽑을 게 없다는 뜻이라
         * 진짜 끝이다. 여기서 안 끝내면 화면이 「가져오는 중」에 영영 선다. */
        const alreadyPicked = new Set(usePlayStore.getState().seen)
        if (r.pairs.every((p) => alreadyPicked.has(p.pairId))) {
          setDry(true)
          return
        }
        if (enqueue(r.pairs) === 0) barrenAt.current = donePairs
        else barrenAt.current = null
      })
      .catch(() => {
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

  /* 목표를 채웠거나, 더 뽑을 게 없는데 손에 든 것도 없으면 끝이다.
     한 쌍도 안 골랐으면 결과 화면이 빈 채로 뜨므로 시작 화면으로 돌린다 */
  const finished = (target !== null && donePairs >= target) || (dry && queue.length === 0)

  useEffect(() => {
    if (!finished) return
    /* 목표를 채워서 끝난 건지, 볼 게 떨어져서 끝난 건지 남긴다. 결과 화면이
       그 이유를 한 줄 적는다 — 안 적으면 「갑자기 꺼졌다」로 읽힌다 */
    /* **이미 켰으면 다시 켜지 않는다.** `set` 은 값이 같아도 새 상태 객체를 만들어
       구독자를 깨운다. 그러면 이 효과가 다시 돌고 또 켜서 렌더가 돈다 */
    if (dry && !exhausted && (target === null || donePairs < target)) markExhausted()
    navigate(donePairs > 0 ? PATH.PLAY_DONE : PATH.PLAY, { replace: true })
  }, [finished, dry, exhausted, target, donePairs, markExhausted, navigate])

  const pick = useCallback(
    (winnerId: string) => {
      if (!session || !pair) return
      const elapsedMs = Date.now() - shownAt

      // 화면을 먼저 넘긴다. 서버 응답을 기다리면 200ms 를 못 지킨다
      advance()

      sendPick(session.sessionId, { pairId: pair.pairId, winnerId, elapsedMs })
        .then((ack) => {
          /* **서버가 센 수로 맞춘다.** 우리는 응답을 안 기다리고 먼저 올리는데,
             멱등 처리된 선택이나 버려진 쌍이 있으면 우리 쪽이 앞선다.
             그대로 두면 목표를 채웠다고 믿고 세션을 일찍 끝낸다 */
          if (usePlayStore.getState().session?.sessionId === session.sessionId) {
            syncDone(ack.donePairs)
          }
        })
        .catch(() => {
          // 끊겨도 투표는 이어진다. 복구되면 일괄 전송한다
          addPending({ pairId: pair.pairId, winnerId, elapsedMs })
        })
    },
    [session, pair, shownAt, advance, addPending, syncDone],
  )

  /* 그만두기 확인.
   *
   * **`window.confirm` 이었다.** 브라우저 기본 창이라 지면과 따로 놀고,
   * 주소가 먼저 뜨는 데다 서체·색이 하나도 안 맞았다. 확인창 부품이
   * 이미 있어서(`shared/ui/Confirm`) 그걸 쓴다 — 멘토링 보내기와 같은 창이다. */
  const [quitting, setQuitting] = useState(false)

  function leave() {
    setQuitting(false)
    void navigate(donePairs > 0 ? PATH.PLAY_DONE : PATH.PLAY, { replace: true })
  }

  if (!session) return null

  /* 머리 줄에 들어갈 것. 자리는 둘 중 하나고 내용은 하나다 */
  const meta = (
    <>
      {/* 시작에서 고른 것. 몇 쌍인지가 여기 있으므로 진행은 「n번째」면 된다 */}
      <span className="min-w-0 truncate font-mono text-sm text-ink-2">
        {session && (
          <span className="text-mute">
            {styles.data?.find((s) => s.id === session.styleId)?.name ?? ''} ·{' '}
            {PLAY_MODE_LABEL[session.mode]} · {pairsLabel(session.targetPairs)}
          </span>
        )}
        <span className="ml-3">{donePairs + 1}번째</span>
      </span>
      {/* 중요한 탈출구다. mute(3.2:1) 로 두면 AA 미달이고 눈에도 안 띈다 */}
      <button
        onClick={() => setQuitting(true)}
        className="ml-auto shrink-0 text-sm text-ink-2 underline-offset-4 hover:underline"
      >
        그만하기
      </button>
    </>
  )

  return (
    // 아레나를 수직 가운데 정렬하지 않는다.
    // 높이를 재려면 위치가 필요한데 가운데 정렬은 높이에 따라 위치가 변해서
    // 서로 물린다. 첫 측정값에 갇혀 이미지가 화면의 1/3 밖에 못 썼다
    <div>
      {/* 진행 상황과 탈출구는 **레이아웃 머리 줄에 꽂는다.**
          여기에 그리면 줄이 하나 더 생겨 그만큼 그림이 작아진다.

          슬롯이 없으면 제자리에 그린다 — 레이아웃 밖에서도 화면은 서야 한다.
          같은 마크업을 두 벌 쓰지 않으려고 내용은 위에서 한 번만 만든다 */}
      {headerSlot ? (
        createPortal(meta, headerSlot)
      ) : (
        <div className="mb-2 flex items-baseline gap-4">{meta}</div>
      )}

      <div className="mb-5">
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

      {/* 고른 것이 날아가는지가 제일 궁금한 자리다. 그것부터 말한다 */}
      <Confirm
        open={quitting}
        title="투표를 그만할까요?"
        confirmLabel="그만하기"
        cancelLabel="계속 투표하기"
        confirmVariant="danger"
        onConfirm={leave}
        onCancel={() => setQuitting(false)}
      >
        {/* ⚠ **보상 얘기를 여기 쓰지 않는다.** 투표 중에는 받을 토큰을
            보여주지 않는 게 규칙이다(SC-07 블라인드) — 닫힌 확인창이라도
            글자는 지면에 남아 있다 */}
        {donePairs > 0
          ? `지금까지 고른 ${donePairs}쌍은 그대로 반영됩니다.`
          : '아직 완료한 투표가 없어 반영되는 결과가 없습니다.'}
      </Confirm>
    </div>
  )
}
