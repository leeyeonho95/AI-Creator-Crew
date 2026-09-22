import { useCountUp } from '../model/useCountUp'

/* 게임 화면 맨 위 띠 — ROUND · 진행 · SCORE.
 *
 * **여기가 「게임을 하고 있다」를 만드는 자리다.** 아래는 사진이 주인공이라
 * 장식을 걷어내야 하는데, 그러면 화면이 문서로 읽힌다. 그 몫을 이 띠가 진다.
 *
 * 셋을 한 줄에 배지로 세운다. 글자를 나열하면 그냥 설명문이 된다 —
 * 테를 두르고 숫자만 크게 키우면 계기판으로 읽힌다.
 *
 * ── SCORE 는 지어내지 않는다 ──────────────────────────────
 *
 * 시안은 `SCORE 1,250` 에 `+100` 이었지만, 이 게임이 실제로 쌓는 것은
 * **번 토큰**이다. 보기 좋으라고 100점씩 주는 가짜 점수를 따로 두면
 * 화면의 숫자와 지갑의 숫자가 달라진다. 서버가 주는 값을 그대로 쓴다.
 */

/** 배지 하나. 라벨은 작게 위, 숫자는 크게 아래 */
function Badge({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex items-baseline gap-2 rounded-[10px] border border-line-2 bg-surface px-3 py-1.5 shadow-[0_1px_2px_rgba(46,37,33,0.06)]">
      <span className="font-mono text-[0.625rem] uppercase tracking-[0.12em] text-mute">
        {label}
      </span>
      <span className="font-mono text-lg font-bold leading-none tabular-nums text-ink">
        {children}
      </span>
    </div>
  )
}

export function GameHud({
  index,
  total,
  score,
  action,
}: {
  /** 지금 몇 번째 문제인가. 1 부터 */
  index: number
  total: number
  /** 이번 판에서 번 토큰 누계 */
  score: number
  /** 진행 중 판에서 빠져나가는 동작 */
  action?: React.ReactNode
}) {
  const shown = useCountUp(score)

  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
      <Badge label="Round">
        {String(index).padStart(2, '0')}
        <span className="text-mute"> / {String(total).padStart(2, '0')}</span>
      </Badge>

      {/* 진행 막대. **칸을 나누지 않고 하나로 채운다** — 문제 수가 판마다
          다른데 칸으로 쪼개면 5문제일 때 칸이 손가락만큼 넓어진다.

          좁은 폭에서는 아래로 내려 한 줄을 통째로 쓴다. 배지 둘 사이에
          끼워두면 40px 짜리 막대가 되어 진행을 못 읽는다 */}
      <div
        className="order-last h-2.5 w-full min-w-0 overflow-hidden rounded-full bg-sunken ring-1 ring-inset ring-line sm:order-none sm:w-auto sm:flex-1"
        role="progressbar"
        aria-valuenow={index - 1}
        aria-valuemin={0}
        aria-valuemax={total}
        aria-label="진행"
      >
        <div
          className="h-full rounded-full bg-accent transition-[width] duration-500 ease-out"
          style={{ width: `${total > 0 ? ((index - 1) / total) * 100 : 0}%` }}
        />
      </div>

      <Badge label="Score">
        {shown.toLocaleString()}
        <span className="text-mute"> T</span>
      </Badge>

      {action}
    </div>
  )
}
