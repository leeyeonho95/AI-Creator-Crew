import { Link, NavLink } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH } from '@/shared/config/routes'

/* 안목 게임 두 판의 공통 껍데기.
 *
 * 진행·연속 정답·맞힌 수를 위에 둔다. 게임이라 **얼마나 왔는지**가 먼저다.
 */

/** 두 게임을 오가는 탭.
 *
 *  네브바에는 「게임」 항목이 하나뿐이라 이게 없으면 프롬프트 게임에
 *  닿을 길이 사실상 없다. 판이 끝난 화면에서도 보여야 한다. */
export function GameTabs() {
  const tab = ({ isActive }: { isActive: boolean }) =>
    `rounded-sm px-3 py-1.5 text-sm transition ${
      isActive ? 'bg-sunken text-ink' : 'text-mute hover:text-ink-2'
    }`

  return (
    <nav className="flex gap-1">
      <NavLink to={PATH.GAME_RATING} className={tab}>
        레이팅 맞히기
      </NavLink>
      <NavLink to={PATH.GAME_PROMPT} className={tab}>
        프롬프트 맞히기
      </NavLink>
    </nav>
  )
}

export function GameHeader({
  title,
  index,
  total,
  correctCount,
  earned,
  streak,
}: {
  title: string
  index: number
  total: number
  correctCount: number
  earned: number
  streak?: number
}) {
  return (
    <div className="flex flex-wrap items-center gap-x-5 gap-y-1">
      <h1 className="font-display text-2xl text-ink">{title}</h1>
      <p className="font-mono text-sm tabular-nums text-ink-2">
        {total}문제 중 {index}번째
      </p>
      <p className="font-mono text-sm tabular-nums text-mute">
        {correctCount}개 맞힘
        {streak !== undefined && streak >= 2 && (
          <span className="ml-2 text-accent">{streak}연속</span>
        )}
      </p>
      <p className="ml-auto font-mono text-sm tabular-nums text-ok">+{earned} T</p>
    </div>
  )
}

/** 진행 막대. 지금 몇 번째인지 눈으로 보인다 */
export function GameProgress({ index, total }: { index: number; total: number }) {
  return (
    <div className="flex gap-1">
      {Array.from({ length: total }, (_, i) => (
        <span
          key={i}
          className={`h-1 flex-1 rounded-full ${i < index ? 'bg-accent' : 'bg-sunken'}`}
        />
      ))}
    </div>
  )
}

/** 끝났을 때. **다시 하기를 크게 둔다** — 게임은 한 판 더가 기본 동작이다 */
export function GameDone({
  correctCount,
  total,
  earned,
  onRestart,
}: {
  correctCount: number
  total: number
  earned: number
  onRestart: () => void
}) {
  return (
    <div className="rounded-sm border border-line-2 bg-surface px-6 py-10 text-center">
      <p className="font-mono text-3xl tabular-nums text-ink">
        {correctCount} / {total}
      </p>
      <p className="mt-2 font-mono text-sm text-ok">+{earned} T</p>
      <p className="mt-3 text-sm text-ink-2">토큰은 투표와 합산해 하루 한도까지 쌓입니다</p>
      <div className="mt-5 flex justify-center gap-2">
        <Button onClick={onRestart}>한 판 더</Button>
        <Link to={PATH.PLAY}>
          <Button variant="ghost">투표하러 가기</Button>
        </Link>
      </div>
    </div>
  )
}

/** 시작 화면.
 *
 *  **들어오자마자 판을 열지 않는다.** 몇 문제이고 얼마를 버는지 보고 누르는
 *  게 순서다 — 투표(`/play`)도 그렇게 되어 있다. 그리고 판을 열면 서버에
 *  게임이 하나 만들어지므로, 지나가다 들른 사람 몫까지 만들 이유가 없다. */
export function GameStart({
  title,
  lead,
  rules,
  onBegin,
}: {
  title: string
  lead: string
  rules: Array<[string, string]>
  onBegin: () => void
}) {
  return (
    <div className="space-y-5 rounded-sm border border-line-2 bg-surface px-6 py-6">
      <div className="space-y-1.5">
        <h1 className="font-display text-2xl text-ink">{title}</h1>
        <p className="text-sm text-ink-2">{lead}</p>
      </div>

      <dl className="grid gap-x-6 gap-y-2 sm:grid-cols-2">
        {rules.map(([k, v]) => (
          <div key={k} className="flex gap-3">
            <dt className="w-20 shrink-0 text-xs uppercase text-ink-2">{k}</dt>
            <dd className="text-sm text-ink-2">{v}</dd>
          </div>
        ))}
      </dl>

      <Button onClick={onBegin}>시작하기</Button>
    </div>
  )
}

/** 낼 문제가 없다. 빈 화면으로 끝내지 않고 **다른 게임으로 보낸다** —
 *  여기서 막히면 게임 자체를 접는다 */
export function GameEmpty({ hint, other = PATH.GAME_RATING }: { hint: string; other?: string }) {
  return (
    <EmptyState
      title="지금은 낼 문제가 없습니다"
      hint={hint}
      action={
        <Link to={other}>
          <Button size="sm">다른 게임 하기</Button>
        </Link>
      }
    />
  )
}

export function GameError({ onRetry }: { onRetry: () => void }) {
  return (
    <div className="space-y-2 rounded-sm border border-line-2 bg-surface px-6 py-10 text-center">
      <p className="text-ink-2">게임을 불러오지 못했습니다</p>
      <Button variant="ghost" size="sm" onClick={onRetry}>
        다시 시도
      </Button>
    </div>
  )
}

export function GameSkeleton() {
  return (
    <div className="space-y-4">
      <div className="h-8 animate-pulse rounded-sm bg-sunken" />
      <div className="h-80 animate-pulse rounded-sm bg-sunken" />
    </div>
  )
}
