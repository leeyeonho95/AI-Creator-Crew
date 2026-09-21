import { useState } from 'react'
import { useBlocker } from 'react-router'
import { Confirm } from '@/shared/ui/Confirm'

/* 판이 도는 중에 다른 탭을 누르면 한 번 묻는다.
 *
 * ── 왜 필요한가 ──────────────────────────────────────────
 *
 * 게임에는 「그만하기」가 없다. 나가는 길이 네브바뿐인데, 누르면 아무 말
 * 없이 판이 접힌다. 다섯 문제 중 셋을 푼 사람에게는 사고다.
 *
 * ── 판은 버리지 않는다 ───────────────────────────────────
 *
 * **나가도 판은 남는다.** 판 번호가 세션 저장소에 있고 커서는 서버가 쥐고
 * 있어서, 돌아오면 시작 화면의 단추가 「이어하기」로 바뀐다. 그래서 묻는
 * 말도 「사라집니다」가 아니라 「이어서 할 수 있습니다」다 — 없는 손해를
 * 말하면 그 다음부터 확인창을 안 읽는다.
 *
 * ⚠ 막는 것은 **앱 안에서의 이동**뿐이다. 새로고침·탭 닫기는 `beforeunload`
 *   가 필요한데, 그건 브라우저가 문구를 못 바꾸게 막아놔서 「변경사항이
 *   저장되지 않을 수 있습니다」 같은 남의 말이 뜬다. 안 쓴다.
 *
 * ⚠ 「정답 작품 보기」는 `target="_blank"` 라 이동이 아니다. 안 걸린다.
 */
export function LeaveGuard({ active, onLeave }: { active: boolean; onLeave: () => void }) {
  const [asking, setAsking] = useState(false)
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      active && currentLocation.pathname !== nextLocation.pathname,
  )

  return (
    <>
      <button
        type="button"
        onClick={() => setAsking(true)}
        className="shrink-0 rounded-[10px] border border-line-2 bg-surface px-3 py-2 text-sm text-ink-2 transition-colors hover:border-ink-2 hover:text-ink"
      >
        게임 나가기
      </button>

      <Confirm
        open={asking || blocker.state === 'blocked'}
        title="게임을 그만할까요?"
        confirmLabel="그만두기"
        cancelLabel="계속 게임하기"
        confirmVariant="danger"
        onConfirm={() => {
          if (asking) {
            setAsking(false)
            onLeave()
            return
          }
          blocker.proceed?.()
        }}
        onCancel={() => {
          setAsking(false)
          blocker.reset?.()
        }}
      >
        지금까지 진행한 판은 그대로 저장됩니다. 다시 들어오면 이어서 할 수 있습니다.
      </Confirm>
    </>
  )
}
