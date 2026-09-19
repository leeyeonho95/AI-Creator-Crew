import { Link, NavLink } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Frame } from '@/shared/ui/Frame'
import { PATH } from '@/shared/config/routes'
import { request } from '@/shared/api/client'
import { RankPageSchema, type RankRow } from '@/shared/api/schema'

/* 안목 게임 두 판의 공통 껍데기.
 *
 * 진행·연속 정답·맞힌 수를 위에 둔다. 게임이라 **얼마나 왔는지**가 먼저다.
 */

/** 두 게임을 오가는 탭.
 *
 *  네브바에는 「게임」 항목이 하나뿐이라 이게 없으면 프롬프트 게임에
 *  닿을 길이 사실상 없다. 판이 끝난 화면에서도 보여야 한다. */
export function GameTabs() {
  /* 고른 쪽이 확실히 눌려 보여야 한다. 전에는 배경만 아주 옅게 달라서
     어느 게임에 와 있는지 한눈에 안 들어왔다 — 굵기까지 같이 바꾼다 */
  const tab = ({ isActive }: { isActive: boolean }) =>
    `rounded-[6px] px-3.5 py-1.5 text-sm transition ${
      isActive
        ? 'bg-sunken font-bold text-ink shadow-[inset_0_0_0_1px_var(--color-line)]'
        : 'text-mute hover:bg-sunken/60 hover:text-ink-2'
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
/** 규칙 한 칸. `strong` 은 숫자처럼 눈에 먼저 걸려야 하는 값이다 */
export interface GameRule {
  key: string
  value: string
  strong?: string
}

export const GAMES = {
  rating: {
    path: PATH.GAME_RATING,
    label: '레이팅 맞히기',
    eyebrow: 'RATING GAME',
    title: '어느 쪽이 레이팅이 높을까',
    lead: '두 작품 중 블라인드 평가에서 더 높은 쪽을 고릅니다. 작품이 없어도 보는 눈으로 토큰을 법니다.',
    /** 시작 버튼 밑 한 줄 */
    nudge: '작품을 보고, 당신의 안목을 시험해보세요',
    rules: [
      { key: '문제', value: '7문제' },
      /* **한 줄로 붙여놨더니 안 읽혔다.** 「레이팅 차가 작을수록 많이 —
         2 · 5 · 9 T」는 규칙과 숫자가 한 덩어리라 둘 다 놓친다. 말은 말대로
         두고 숫자만 따로 세운다 */
      { key: '보상', value: '레이팅 차가 적을수록 더 많은 토큰', strong: '2 · 5 · 9 T' },
      { key: '출제', value: '경기 20회를 채워 레이팅이 확정된 작품만' },
      { key: '한도', value: '일일 보상은 투표와 합산합니다' },
    ] as GameRule[],
  },
  prompt: {
    path: PATH.GAME_PROMPT,
    label: '프롬프트 맞히기',
    eyebrow: 'PROMPT GAME',
    title: '이 프롬프트의 결과는',
    lead: '프롬프트를 읽고 그 결과물을 네 장 중에서 고릅니다. 프롬프트와 그림의 대응 감각이 붙습니다.',
    nudge: '설명 한 줄로 그림을 알아볼 수 있을까요',
    rules: [
      { key: '문제', value: '5문제' },
      { key: '보상', value: '맞히면', strong: '5 T' },
      { key: '보기', value: '정답 1장 + 같은 스타일 3장' },
      { key: '출제', value: '프롬프트를 공개한 작품만' },
    ] as GameRule[],
  },
} as const

export type GameKey = keyof typeof GAMES

/* 시작 화면.
 *
 * **들어오자마자 판을 열지 않는다.** 몇 문제이고 얼마를 버는지 보고 누르는
 * 게 순서다 — 투표(`/play`)도 그렇게 되어 있다. 그리고 판을 열면 서버에
 * 게임이 하나 만들어지므로, 지나가다 들른 사람 몫까지 만들 이유가 없다.
 *
 * ── 글자만 있으면 게임으로 안 보인다 (2026-09-18) ────────
 *
 * 제목·설명·규칙 넷을 세로로 세워놓은 화면이었다. 가운데가 텅 비고 무엇을
 * 하는 게임인지는 눌러봐야 알 수 있었다. 「시작하기」도 규칙 목록 밑에
 * 조용히 서 있어서 안 보였다.
 *
 * 왼쪽을 **게임 한 편을 소개하는 지면**으로 다시 짰다.
 *
 *   눈썹(RATING GAME) → 큰 제목 → 설명 → **작품 두 장** → 규칙 넉 장 → 시작
 *
 * 작품을 실제로 걸어두는 것이 핵심이다. 그림 두 장이 나란히 있으면 견주는
 * 게임이라는 것이 설명 없이 읽힌다.
 *
 * ── 탭이 탭처럼 움직인다 ─────────────────────────────────
 *
 * 전에는 **지금 게임이 왼쪽에서 넓게, 다른 게임이 오른쪽에서 좁게** 섰다.
 * 탭을 옮기면 두 칸의 폭이 서로 바뀌어서, 자리가 바뀌는 게 아니라 화면이
 * 통째로 다시 짜이는 것처럼 보였다.
 *
 * 지금은 **자리가 고정이다.** 왼쪽은 언제나 지금 고른 게임, 오른쪽은 언제나
 * 미리보기다. 탭을 옮기면 안에 든 내용만 갈린다.
 *
 * ⚠ 오른쪽에 「다른 게임」 소개(GAME INFO)를 달아뒀다가 걷어냈다(2026-09-19).
 *   위 탭이 이미 두 게임을 오가는 길이라 같은 말을 두 번 하고 있었다.
 *   건너가는 길이 사라진 게 아니다 — 탭이 그 일을 한다.
 */
export function GameStart({ current, onBegin }: { current: GameKey; onBegin: () => void }) {
  const here = GAMES[current]

  /* 걸어둘 작품. **랜딩이 쓰는 것과 같은 열쇠다** — 이미 받아둔 게 있으면
     그대로 쓴다. 없으면 자리만 비워두고 화면은 그대로 선다 */
  const top = useQuery({
    queryKey: ['rank', 'preview'],
    queryFn: () => request('/rankings/works', RankPageSchema, { query: { limit: 8 } }),
    staleTime: 5 * 60 * 1000,
  })
  const shown = (top.data?.items ?? []).slice(0, 4)

  return (
    /* **남는 세로를 위아래로 나눠 가진다.** 위에 붙여두면 1080 짜리 화면에서
       아래 600px 이 그냥 빈다 — 의도한 여백이 아니라 남은 자리로 보인다 */
    <div className="flex min-h-[calc(100dvh-11.75rem)] items-center">
      <div className="grid w-full gap-px bg-line lg:grid-cols-[minmax(0,1.85fr)_minmax(0,1fr)]">
        <section className="bg-bg px-8 py-6 lg:px-10 short:py-4">
          <p className="font-mono text-xs uppercase tracking-[0.22em] text-mute">{here.eyebrow}</p>

          {/* 제목이 이 지면에서 제일 크다. 눈이 여기서 출발한다 */}
          <h1 className="mt-3 font-display text-3xl leading-tight text-ink sm:text-4xl lg:text-[2.75rem]">
            {here.title}
          </h1>
          <p className="mt-4 max-w-2xl break-keep text-sm leading-relaxed text-ink-2 sm:text-base short:mt-3">
            {here.lead}
          </p>

          <Hanging works={shown} pairs={current === 'rating'} />

          {/* 규칙 넉 장. **세로 목록을 가로로 폈다** — 넷이 나란히 서면
            「짧은 값 넷」으로 읽히고, 세로로 쌓으면 읽어야 할 글이 된다 */}
          <dl className="mt-7 grid grid-cols-2 gap-3 lg:grid-cols-4 short:mt-4">
            {here.rules.map((r) => (
              <div
                key={r.key}
                className="rounded-[10px] border border-line bg-surface px-4 py-3.5 shadow-[0_1px_2px_rgba(46,37,33,0.04)] short:py-2.5"
              >
                <dt className="flex items-center gap-1.5 text-xs uppercase text-ink-2">
                  <RuleIcon name={r.key} />
                  {r.key}
                </dt>
                <dd className="mt-2 break-keep text-sm leading-snug text-ink short:mt-1">
                  {r.value}
                  {r.strong && (
                    <span className="ml-1 whitespace-nowrap font-mono font-bold text-accent">
                      {r.strong}
                    </span>
                  )}
                </dd>
              </div>
            ))}
          </dl>

          {/* **`Button` 을 안 쓴다.** 그쪽은 `className` 을 막아두었고(본문 버튼을
            제멋대로 키우지 못하게 한 것이다) 여기는 지면 하나의 목적지라
            크기가 달라야 한다 */}
          <div className="mt-7 flex flex-col items-center gap-2.5 short:mt-4 short:gap-1.5">
            <button
              type="button"
              onClick={onBegin}
              className="group inline-flex h-16 w-full max-w-[22rem] short:h-14 items-center justify-center gap-2 rounded-[10px] bg-accent text-base font-bold text-accent-fg shadow-[0_2px_10px_rgba(46,37,33,0.18)] transition duration-200 ease-out hover:-translate-y-0.5 hover:brightness-110 hover:shadow-[0_8px_22px_rgba(46,37,33,0.24)] active:translate-y-0"
            >
              시작하기
              <span
                aria-hidden="true"
                className="transition-transform duration-200 group-hover:translate-x-1"
              >
                →
              </span>
            </button>
            <p className="text-xs text-mute">{here.nudge}</p>
          </div>
        </section>

        <aside className="space-y-6 bg-bg px-8 py-6 short:space-y-4 short:py-4">
          <div>
            <p className="font-mono text-xs uppercase tracking-[0.22em] text-mute">Game preview</p>
            <Preview works={shown} pairs={current === 'rating'} />
          </div>

          {/* 도록 구석의 인용문. 장식이라 작게 둔다 */}
          <p className="border-t border-line pt-7 font-display text-sm leading-relaxed text-mute">
            좋은 작품을 보는 눈이
            <br />
            좋은 창작의 시작입니다.
          </p>
        </aside>
      </div>
    </div>
  )
}

/** 규칙 칸의 작은 표식. 글자만 넷이면 어느 칸이 무엇인지 눈이 못 가른다 */
function RuleIcon({ name }: { name: string }) {
  const d =
    name === '보상'
      ? 'M6 4h12v3a6 6 0 0 1-12 0V4Zm0 2H3v1a3 3 0 0 0 3 3m12-4h3v1a3 3 0 0 1-3 3M9 20h6m-3-3v3'
      : name === '출제'
        ? 'M4 5h16v11H4zM4 20h16'
        : name === '한도'
          ? 'M12 3l7 3v5c0 4-3 7-7 8-4-1-7-4-7-8V6l7-3Z'
          : 'M6 3h9l3 3v15H6zM9 9h6M9 13h6M9 17h4'
  return (
    <svg width="14" height="14" viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d={d}
        stroke="currentColor"
        strokeWidth="1.6"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  )
}

/* 벽에 걸어둔 작품.
 *
 * **이 화면에서 제일 중요한 장치다.** 그림 두 장이 나란히 있으면 견주는
 * 게임이라는 것이 설명 없이 읽힌다. 프롬프트 게임은 넉 장을 늘어놓는다 —
 * 거기는 넷 중에서 고르는 게임이다.
 *
 * 살짝 기울여 둔다. 자로 잰 듯 붙여놓으면 전시가 아니라 표로 보인다.
 * 2도를 넘기면 장난스러워진다.
 */
function Hanging({ works, pairs }: { works: RankRow[]; pairs: boolean }) {
  const shown = works.slice(0, pairs ? 2 : 4)
  if (shown.length === 0) return <div className="mt-8 h-40 short:mt-5 short:h-28" />

  const tilt = pairs ? ['-2deg', '2deg'] : ['-1.5deg', '1deg', '-1deg', '1.5deg']

  return (
    <div className="mt-8 short:mt-5">
      <div className="flex flex-wrap items-end justify-center gap-5 sm:gap-7">
        {shown.map((w, i) => (
          <figure
            key={w.workId}
            /* 넉 장일 때는 줄여야 한 줄에 선다. 3+1 로 접히면 전시가 아니라
               흘러넘친 목록으로 보인다 */
            /* 액자 폭을 변수로 뺀다. **세로가 짧으면 액자부터 줄인다** —
               글자를 줄이는 것보다 이쪽이 먼저다. 변수로 두는 이유는
               `short:sm:` 처럼 겹쳐 쓰면 어느 규칙이 이기는지가 순서에
               달리기 때문이다. 변수는 한 겹이라 그런 일이 없다 */
            className={`shrink-0 sm:w-[var(--art)] ${
              pairs
                ? 'w-[8.5rem] [--art:12.5rem] short:[--art:10rem]'
                : 'w-[6.5rem] [--art:10rem] short:[--art:8.25rem]'
            }`}
            style={{ transform: `rotate(${tilt[i] ?? '0deg'})` }}
          >
            <Frame size="wall" className="aspect-square w-full">
              <img src={w.thumbUrl} alt="" className="size-full object-contain" />
            </Frame>
            <figcaption className="mt-2 text-center font-display text-xs italic text-mute short:mt-1">
              Artwork {String.fromCharCode(65 + i)}
            </figcaption>
          </figure>
        ))}
      </div>

      <p className="mt-4 text-center font-display text-sm text-ink-2 short:mt-2">당신의 선택은?</p>
    </div>
  )
}

/* 실제 화면을 줄여서 한 장. **눌러도 아무 일도 안 일어난다** — 무엇을 보게
 * 되는지만 알려주는 그림이다. 점수 자리는 물음표로 둔다. 고르기 전에는
 * 점수를 모른다는 것이 이 게임의 전부라서, 그걸 미리보기에서도 보여준다.
 */
function Preview({ works, pairs }: { works: RankRow[]; pairs: boolean }) {
  const shown = works.slice(0, pairs ? 2 : 4)

  return (
    <div
      aria-hidden="true"
      className="mt-3 rounded-[14px] border border-line-2 bg-surface p-4 shadow-[0_1px_8px_rgba(46,37,33,0.06)]"
    >
      <p className="text-center text-xs text-ink-2">
        {pairs ? '어느 작품이 레이팅이 높을까요?' : '이 설명으로 만든 그림은?'}
      </p>

      <div className={`mt-3 ${pairs ? 'flex items-center gap-2' : 'grid grid-cols-2 gap-2'}`}>
        {shown.map((w, i) => (
          <div key={w.workId} className="contents">
            {pairs && i === 1 && (
              <span className="flex size-7 shrink-0 items-center justify-center rounded-full border border-line-2 bg-bg font-display text-[0.625rem] text-ink-2">
                VS
              </span>
            )}
            <div className="min-w-0 flex-1">
              <div className="aspect-[4/3] overflow-hidden rounded-sm bg-sunken">
                <img src={w.thumbUrl} alt="" className="size-full object-cover" />
              </div>
              <p className="mt-1.5 text-center font-mono text-xs text-mute">? 점</p>
            </div>
          </div>
        ))}

        {shown.length === 0 && <div className="h-24 flex-1 rounded-sm bg-sunken" />}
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
