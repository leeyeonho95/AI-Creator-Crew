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
/* 두 게임의 소개 문구.
 *
 * **한군데 모아둔다.** 전에는 각 페이지가 제 소개를 따로 들고 있었고
 * 껍데기 폭도 각자 정했다(max-w-4xl / max-w-3xl). 그래서 탭을 옮길 때마다
 * 같은 자리의 카드가 폭이 달라져 화면이 덜컥거렸다. */
export const GAMES = {
  rating: {
    path: PATH.GAME_RATING,
    label: '레이팅 맞히기',
    title: '어느 쪽이 레이팅이 높을까',
    lead: '두 작품 중 블라인드 평가에서 더 높은 쪽을 고릅니다. 작품이 없어도 보는 눈으로 토큰을 법니다.',
    rules: [
      ['문제', '7문제'],
      ['보상', '레이팅 차가 작을수록 많이 — 2 · 5 · 9 T'],
      ['출제', '경기 20회를 채워 레이팅이 확정된 작품만'],
      ['한도', '일일 보상은 투표와 합산합니다'],
    ] as Array<[string, string]>,
  },
  prompt: {
    path: PATH.GAME_PROMPT,
    label: '프롬프트 맞히기',
    title: '이 프롬프트의 결과는',
    lead: '프롬프트를 읽고 그 결과물을 네 장 중에서 고릅니다. 프롬프트와 그림의 대응 감각이 붙습니다.',
    rules: [
      ['문제', '5문제'],
      ['보상', '맞히면 5 T'],
      ['보기', '정답 1장 + 같은 스타일 3장'],
      ['출제', '프롬프트를 공개한 작품만'],
    ] as Array<[string, string]>,
  },
} as const

export type GameKey = keyof typeof GAMES

/* 시작 화면.
 *
 * **두 판을 나란히 놓는다.** 전에는 고른 게임 하나만 작은 카드로 띄워서
 * 1440×900 화면의 아래 삼분의 이가 그냥 비어 있었고, 옆 게임은 탭을
 * 눌러봐야 뭔지 알 수 있었다. 둘을 같이 보여주면 빈 자리도 차고
 * 무엇을 고르는 건지도 읽힌다.
 *
 * 지금 있는 판이 왼쪽에서 넓게, 다른 판은 오른쪽에 좁게 선다.
 * 오른쪽은 시작 버튼이 아니라 **건너가는 링크**다 — 거기서 다시 시작을
 * 누르게 된다. 한 화면에서 두 게임을 동시에 돌릴 수는 없다.
 */
export function GameStart({ current, onBegin }: { current: GameKey; onBegin: () => void }) {
  const here = GAMES[current]
  const there = GAMES[current === 'rating' ? 'prompt' : 'rating']

  return (
    /* 위에 붙여두면 아래가 텅 빈다. 남는 세로를 위아래로 나눠 가진다 */
    <div className="flex min-h-[calc(100dvh-13rem)] items-center">
      <div className="grid w-full gap-px bg-line sm:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)]">
        <section className="bg-bg px-8 py-9">
          <h1 className="font-display text-2xl leading-tight text-ink sm:text-3xl">{here.title}</h1>
          <p className="mt-3 max-w-xl text-sm leading-relaxed text-ink-2">{here.lead}</p>

          {/* **한 열로 세운다.** 두 열로 접었더니 칸이 좁아서
              「2 · 5 · 9 T」와 출제 조건이 중간에서 줄바꿈됐다.
              규칙은 넷뿐이라 세로로 세워도 길지 않다 */}
          <dl className="mt-7 space-y-2.5">
            {here.rules.map(([k, v]) => (
              <div key={k} className="flex gap-4">
                <dt className="w-14 shrink-0 text-xs uppercase text-ink-2">{k}</dt>
                <dd className="text-sm text-ink-2">{v}</dd>
              </div>
            ))}
          </dl>

          <div className="mt-8">
            <Button onClick={onBegin}>시작하기</Button>
          </div>
        </section>

        {/* 다른 판. 여기 있다는 것만 알리면 된다 */}
        <aside className="flex flex-col justify-center bg-bg px-8 py-9">
          <p className="text-xs uppercase text-mute">다른 게임</p>
          <h2 className="mt-2 font-display text-xl leading-tight text-ink">{there.title}</h2>
          <p className="mt-3 text-sm leading-relaxed text-ink-2">{there.lead}</p>
          <Link
            to={there.path}
            className="mt-6 self-start border-b border-line-2 pb-0.5 text-sm text-ink-2 transition hover:border-ink hover:text-ink"
          >
            {there.label}로 →
          </Link>
        </aside>
      </div>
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
