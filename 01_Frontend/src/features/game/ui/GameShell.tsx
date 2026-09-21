import { Link, NavLink } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Frame } from '@/shared/ui/Frame'
import { PATH } from '@/shared/config/routes'
import { request } from '@/shared/api/client'
import { WorkPageSchema, type WorkCard } from '@/shared/api/schema'

/* 안목 게임 두 판의 공통 껍데기.
 *
 * 진행·연속 정답·맞힌 수를 위에 둔다. 게임이라 **얼마나 왔는지**가 먼저다.
 */

/** 두 게임을 오가는 탭.
 *
 *  네브바에는 「게임」 항목이 하나뿐이라 이게 없으면 프롬프트 게임에
 *  닿을 길이 사실상 없다. 판이 끝난 화면에서도 보여야 한다. */
export function GameTabs() {
  /* **한 덩어리 스위치로 만든다.** 전에는 네모 단추 둘이 왼쪽에 붙어 있었고
     고른 쪽은 배경만 아주 옅게 달라서, 어느 게임에 와 있는지도 둘이 한 쌍
     이라는 것도 한눈에 안 들어왔다. 지금은 테두리 하나로 둘을 묶고 고른
     쪽만 강조색으로 채운다 — 가운데에 세워 이 지면의 첫 줄로 쓴다 */
  const tab = ({ isActive }: { isActive: boolean }) =>
    `rounded-full px-5 py-2 text-sm transition ${
      isActive
        ? 'bg-accent font-bold text-accent-fg shadow-[0_1px_4px_rgba(46,37,33,0.16)]'
        : 'text-mute hover:text-ink-2'
    }`

  return (
    <div className="flex justify-center">
      <nav className="inline-flex gap-1 rounded-full border border-line bg-surface p-1">
        <NavLink to={PATH.GAME_RATING} className={tab}>
          대중의 픽은?
        </NavLink>
        <NavLink to={PATH.GAME_PROMPT} className={tab}>
          프롬프트 맞히기
        </NavLink>
      </nav>
    </div>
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

/* 두 게임의 소개 문구.
 *
 * **한군데 모아둔다.** 전에는 각 페이지가 제 소개를 따로 들고 있었고
 * 껍데기 폭도 각자 정했다(max-w-4xl / max-w-3xl). 그래서 탭을 옮길 때마다
 * 같은 자리의 카드가 폭이 달라져 화면이 덜컥거렸다. */
/** 규칙 한 칸.
 *
 *  `key` 는 **화면에 안 나온다** — 어떤 표식을 붙일지 고르는 열쇠이고,
 *  읽어주는 기계에만 들린다. 눈에 먼저 걸려야 하는 것은 `value`(값)이고
 *  `note` 는 그 값이 무슨 뜻인지 받쳐주는 한 줄이다.
 *
 *  ⚠ 전에는 「문제 / 7문제」처럼 **이름이 굵고 값이 아래**였다. 넷을 나란히
 *    세우면 「문제·보상·출제·한도」 넉 자만 읽히고 정작 숫자는 안 읽혔다. */
export interface GameRule {
  key: string
  value: string
  note: string
}

export const GAMES = {
  rating: {
    path: PATH.GAME_RATING,
    label: '대중의 픽은?',
    eyebrow: 'RATING GAME',
    title: '어느쪽이 더 많은 선택을 받았을까',
    lead: '두 작품 중 블라인드 평가에서 더 높은 쪽을 고릅니다. 작품이 없어도 보는 눈으로 토큰을 법니다.',
    /** 시작 버튼 밑 한 줄 */
    nudge: '작품을 보고, 당신의 안목을 시험해보세요',
    /** 한 판의 문제 수. 시작 화면의 `1 / n` 에 쓴다 */
    total: 7,
    rules: [
      { key: '문제', value: '7문제', note: '한 판이면 금방 끝납니다' },
      /* **한 줄로 붙여놨더니 안 읽혔다.** 「레이팅 차가 작을수록 많이 —
         2 · 5 · 9 T」는 규칙과 숫자가 한 덩어리라 둘 다 놓친다. 숫자를
         앞세우고 말은 밑줄로 내린다 */
      { key: '보상', value: '2 · 5 · 9 T', note: '레이팅 차가 적을수록 많이' },
      { key: '출제', value: '경기 20회 이상', note: '레이팅이 확정된 작품만' },
      { key: '한도', value: '투표와 합산', note: '하루 한도까지 쌓입니다' },
    ] as GameRule[],
  },
  prompt: {
    path: PATH.GAME_PROMPT,
    label: '프롬프트 맞히기',
    eyebrow: 'PROMPT GAME',
    title: '이 프롬프트의 결과는',
    lead: '프롬프트를 읽고 그 결과물을 네 장 중에서 고릅니다. 프롬프트와 그림의 대응 감각이 붙습니다.',
    nudge: '설명 한 줄로 그림을 알아볼 수 있을까요',
    total: 5,
    rules: [
      { key: '문제', value: '5문제', note: '한 판이면 금방 끝납니다' },
      { key: '보상', value: '5 T', note: '맞힐 때마다' },
      { key: '보기', value: '네 장 중 하나', note: '정답 1장 + 같은 스타일 3장' },
      { key: '출제', value: '프롬프트 공개작', note: '올린 사람이 공개한 것만' },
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
 * 왼쪽을 **게임 한 편을 소개하는 지면**으로 다시 짰다. 작품을 실제로
 * 걸어두는 것이 핵심이다 — 그림 두 장이 나란히 있으면 견주는 게임이라는
 * 것이 설명 없이 읽힌다.
 *
 * ── 한가운데로 세웠다 (2026-09-21) ───────────────────────
 *
 *   탭(스위치) → 눈썹 → 큰 제목 → 설명 → `1 / n` → 작품 ↔ VS ↔ 작품
 *   → **시작하기** → 규칙 넉 장
 *
 * 바뀐 것 둘.
 *
 * 1. 왼쪽 정렬을 버리고 **한 축으로 모았다.** 글은 왼쪽 끝에서 시작하는데
 *    작품과 단추는 가운데 있어서, 눈이 위에서 아래로 내려오다 한 번 꺾였다.
 * 2. **규칙을 시작하기 밑으로 내렸다.** 규칙 넉 장이 단추 위에 있으면
 *    목적지 앞에 읽을거리가 한 겹 끼어든다. 지금은 눌러서 시작하는 게
 *    먼저고, 규칙은 「더 알고 싶으면」 자리인 아래에 깔린다.
 *
 * ⚠ 오른쪽에 「다른 게임」 소개(GAME INFO)를 달아뒀다가 걷어냈다(2026-09-19).
 *   위 탭이 이미 두 게임을 오가는 길이라 같은 말을 두 번 하고 있었다.
 */
export function GameStart({
  current,
  onBegin,
  resumable,
}: {
  current: GameKey
  onBegin: () => void
  /** 두고 온 판이 있다. 단추 이름과 밑줄만 바뀐다 */
  resumable?: boolean
}) {
  const here = GAMES[current]

  /* 걸어둘 작품.
   *
   * ⛔ **`/rankings/works` 를 쓰면 안 된다.** 그쪽은 `style` 이 **필수**다
   *   (`RankingController` 의 `@RequestParam long style`). 화풍을 안 주면
   *   배포에서 400 이 나고 작품이 한 장도 안 온다 — 2026-09-21 에 실제로
   *   랜딩 전시 줄과 게임 시작 화면이 그래서 비어 있었다.
   *
   *   빠뜨린 게 아니라 **순위가 화풍 안에서만 존재해서** 그렇다. 레이팅은
   *   같은 화풍끼리 붙인 경기로만 계산되므로, 화풍을 가로지르는 순위는
   *   뜻이 없다. 서버가 요구하는 게 맞다.
   *
   * 이 자리는 「1등부터 8등」이 아니라 **「괜찮은 그림 여덟 장」**이면 된다.
   * 갤러리 목록이 그 일을 한다 — `style` 은 선택이고 `sort` 는
   * `recent`(기본)·`rating` 둘이다. **랜딩과 같은 열쇠라 한 번만 받는다.** */
  const top = useQuery({
    queryKey: ['works', 'preview'],
    queryFn: () => request('/works', WorkPageSchema, { query: { sort: 'rating', limit: 8 } }),
    staleTime: 5 * 60 * 1000,
  })
  const shown = (top.data?.items ?? []).slice(0, 4)

  return (
    /* **위아래를 고정하고 가운데가 늘어난다.**
     *
     * 전에는 `items-center` 로 지면을 통째로 가운데 두었다. 그런데 두 게임의
     * 지면 높이가 다르다 — 레이팅 623, 프롬프트 546(설명이 한 줄 짧고 액자가
     * 작다). 가운데 정렬이면 짧은 쪽이 아래로 내려가서, **탭을 옮길 때마다
     * 제목이 32px 씩 튀었다.**
     *
     * 지금은 지면이 남는 세로를 다 차지하고, 그 안에서 작품 줄만 늘어난다.
     * 눈썹·제목은 늘 같은 자리에서 시작하고 시작하기 단추도 늘 같은 자리에
     * 있다. 남는 자리는 작품 둘레로 간다 — 아래가 뭉텅 비지 않는다 */
    /* ⚠ 빼는 값(12.125rem = 194px)은 **이 지면 위아래에 이미 서 있는 것**이다
       — 네브바 · 탭 스위치 · 그 사이 틈(162) + 본문 아래 여백(32). 탭을
       알약으로 바꾸면서 14px 높아졌는데 이 숫자를 안 고쳤더니 1920×1000 에서
       딱 6px 이 넘쳤다. **탭 높이를 건드리면 여기도 같이 재야 한다** */
    <div className="flex min-h-[calc(100dvh-12.125rem)] items-stretch">
      {/* **한 단이다.** 오른쪽에 미리보기 칸을 두었었는데, 실제 판이 바로
          아래 「시작하기」 뒤에 있으니 줄여 그린 그림을 따로 볼 이유가 없었다.
          빼고 나니 좁은 창(1280 아래)에서 아래가 잘리던 것도 같이 없어졌다 */}
      <div className="mx-auto flex w-full max-w-5xl flex-col">
        <section className="flex flex-1 flex-col items-center px-8 py-6 text-center lg:px-10 short:py-4">
          <p className="font-mono text-xs uppercase tracking-[0.22em] text-mute">{here.eyebrow}</p>

          {/* 제목이 이 지면에서 제일 크다. 눈이 여기서 출발한다 */}
          <h1 className="mt-3 font-display text-3xl leading-tight text-ink sm:text-4xl lg:text-[2.75rem]">
            {here.title}
          </h1>
          <p className="mt-4 max-w-2xl break-keep text-sm leading-relaxed text-ink-2 sm:text-base short:mt-3">
            {here.lead}
          </p>

          {/* 몇 판짜리인지. **숫자 하나가 규칙 한 줄보다 빨리 읽힌다.**
              작품을 못 받아왔을 때도 이건 남아야 한다 — 그래서 `Hanging`
              밖이다 */}
          <span className="mt-5 rounded-full bg-sunken px-3 py-1 font-mono text-xs tabular-nums text-ink-2 short:mt-3">
            1 / {here.total}
          </span>

          <Hanging works={shown} pairs={current === 'rating'} />

          {/* **`Button` 을 안 쓴다.** 그쪽은 `className` 을 막아두었고(본문 버튼을
            제멋대로 키우지 못하게 한 것이다) 여기는 지면 하나의 목적지라
            크기가 달라야 한다 */}
          <div className="mt-6 flex w-full flex-col items-center gap-2.5 short:mt-4 short:gap-1.5">
            <button
              type="button"
              onClick={onBegin}
              className="group inline-flex h-16 w-full max-w-[26rem] short:h-14 items-center justify-center gap-2 rounded-[10px] bg-accent text-base font-bold text-accent-fg shadow-[0_2px_10px_rgba(46,37,33,0.18)] transition duration-200 ease-out hover:-translate-y-0.5 hover:brightness-110 hover:shadow-[0_8px_22px_rgba(46,37,33,0.24)] active:translate-y-0"
            >
              {resumable ? '이어하기' : '시작하기'}
              <span
                aria-hidden="true"
                className="transition-transform duration-200 group-hover:translate-x-1"
              >
                →
              </span>
            </button>
            <p className="text-xs text-mute">
              {resumable ? '두고 온 판이 있습니다. 풀던 문제부터 이어갑니다' : here.nudge}
            </p>
          </div>

          {/* 규칙 넉 장. **세로 목록을 가로로 폈다** — 넷이 나란히 서면
            「짧은 값 넷」으로 읽히고, 세로로 쌓으면 읽어야 할 글이 된다.
            칸 안은 왼쪽 정렬이다. 두 줄짜리 글을 가운데 맞추면 줄 시작이
            들쭉날쭉해져서 넷이 한 줄로 안 읽힌다 */}
          <dl className="mt-7 grid w-full grid-cols-2 gap-3 lg:grid-cols-4 short:mt-4">
            {here.rules.map((r) => (
              <div
                key={r.key}
                className="flex items-center gap-3 rounded-[10px] border border-line bg-surface px-4 py-3 text-left shadow-[0_1px_2px_rgba(46,37,33,0.04)] short:py-2.5"
              >
                <span className="shrink-0 text-mute">
                  <RuleIcon name={r.key} />
                </span>
                <div className="min-w-0">
                  <dt className="sr-only">{r.key}</dt>
                  <dd>
                    <span className="block break-keep text-sm font-bold leading-snug text-ink">
                      {r.value}
                    </span>
                    <span className="mt-0.5 block break-keep text-xs leading-snug text-mute">
                      {r.note}
                    </span>
                  </dd>
                </div>
              </div>
            ))}
          </dl>
        </section>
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
        ? 'M4 20h16M7 20v-6M12 20V8M17 20v-9'
        : name === '한도'
          ? 'M12 3l7 3v5c0 4-3 7-7 8-4-1-7-4-7-8V6l7-3Z'
          : name === '보기'
            ? 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z'
            : 'M6 3h9l3 3v15H6zM9 9h6M9 13h6M9 17h4'
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" aria-hidden="true">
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
 *
 * ── 두 탭의 **그림 덩어리 폭**을 맞춘다 (2026-09-21) ──────
 *
 * 탭을 번갈아 누르면 두 화면이 안 맞아 보였다. 글줄·칩·단추·규칙은 전부
 * 같은 자리인데(1440 에서 눈썹 170 · 제목 202 · 칩 308 · 단추 574 로 동일)
 * **그림이 차지하는 가로 폭만 반쪽**이었다 — 프롬프트는 넉 장이 724px 를
 * 채우고 레이팅은 두 장이 548px 에 그쳤다. 그래서 레이팅 쪽만 가운데가
 * 휑했다.
 *
 * 정사각으로는 못 맞춘다. 두 장으로 724 를 채우려면 한 변이 276 이어야
 * 하는데, 세로로 쓸 수 있는 자리가 206 뿐이라 화면 밖으로 나간다.
 *
 * **그래서 두 장짜리만 가로 액자(3:2)로 건다.** 같은 높이에서 1.5배 넓다.
 *
 *   레이팅  2 × 276 + VS 116 + 틈 56 = 724
 *   프롬프트 4 × 160 + 틈 84        = 724
 *
 * 액자 폭 17.25rem·13.75rem 은 위 식을 뒤집어 푼 값이다. **넉 장 쪽 크기나
 * VS 폭을 건드리면 여기도 다시 풀어야 한다.**
 *
 * ⚠ 액자 모양이 탭마다 다른 것은 의도다. 두 장은 나란히 견주는 그림이고
 *   넉 장은 늘어놓고 고르는 그림이라, 애초에 같은 모양일 이유가 없다.
 *   `Frame` 은 비율이 다른 작품을 매트로 받아내게 되어 있다.
 *
 * ⚠ 밑에 「당신의 선택은?」 한 줄이 있었는데 걷어냈다(2026-09-21). 바로
 *   아래 「시작하기」가 그 말을 이미 하고 있었고, 두 액자 사이에 VS 를
 *   세우면서 **묻는 그림**이 글자 없이도 읽히게 됐다.
 */
function Hanging({ works, pairs }: { works: WorkCard[]; pairs: boolean }) {
  const shown = works.slice(0, pairs ? 2 : 4)
  if (shown.length === 0) return <div className="mt-5 h-40 flex-1 short:mt-3 short:h-28" />

  const tilt = pairs ? ['-2deg', '2deg'] : ['-1.5deg', '1deg', '-1deg', '1.5deg']

  return (
    /* `flex-1` — **남는 세로를 여기서 먹는다.** 위아래가 고정이라 두 게임의
       높이 차이가 전부 이 칸의 둘레 여백으로 흡수된다 */
    <div className="mt-4 flex flex-1 flex-col items-center justify-center short:mt-1">
      <div className="flex flex-wrap items-center justify-center gap-5 sm:gap-7">
        {shown.map((w, i) => (
          <div key={w.workId} className="contents">
            {/* 두 장짜리는 사이에 VS 를 끼운다. 액자 **위에** 얹으면 작품을
                가리므로 칸과 칸 사이에 넣는다 (`VersusBoard` 와 같은 규칙) */}
            {pairs && i === 1 && <VersusMark />}

            <figure
              /* 넉 장일 때는 줄여야 한 줄에 선다. 3+1 로 접히면 전시가 아니라
                 흘러넘친 목록으로 보인다 */
              /* 액자 폭을 변수로 뺀다. **세로가 짧으면 액자부터 줄인다** —
                 글자를 줄이는 것보다 이쪽이 먼저다. 변수로 두는 이유는
                 `short:sm:` 처럼 겹쳐 쓰면 어느 규칙이 이기는지가 순서에
                 달리기 때문이다. 변수는 한 겹이라 그런 일이 없다 */
              /* `min()` 은 **가로 안전장치**다. 폭이 좁아지면 두 장이 아래로
                 접히는데, 접히면 VS 가 A 밑에 깔려 대결로 안 읽힌다.
                 19rem = 바깥 여백 48 + 지면 여백 64 + VS 116 + 틈 56 + 세로
                 막대 몫 20. **`100vw` 는 세로 막대를 포함한다** — 그래서
                 딱 맞게 빼면 막대가 생기는 순간 접힌다 */
              className={`shrink-0 sm:w-[var(--art)] ${
                pairs
                  ? 'w-[8.5rem] [--art:min(17.25rem,calc((100vw-19rem)/2))] short:[--art:min(13.75rem,calc((100vw-19rem)/2))]'
                  : 'w-[6.5rem] [--art:10rem] short:[--art:8.25rem]'
              }`}
              style={{ transform: `rotate(${tilt[i] ?? '0deg'})` }}
            >
              <Frame size="wall" className={`w-full ${pairs ? 'aspect-[3/2]' : 'aspect-square'}`}>
                <img src={w.thumbUrl} alt="" className="size-full object-contain" />
              </Frame>
              <figcaption className="mt-2 h-5 text-center font-display text-xs italic text-mute short:mt-1">
                Artwork {String.fromCharCode(65 + i)}
              </figcaption>
            </figure>
          </div>
        ))}
      </div>
    </div>
  )
}

/** 액자 사이의 VS.
 *
 *  `mb` 로 **설명줄(`figcaption`) 높이만큼 들어 올린다.** 그러지 않으면
 *  줄 전체의 한가운데에 서서 액자보다 한 뼘 내려앉는다 — 눈은 액자의
 *  한가운데를 기준으로 본다. 설명줄은 `h-5`(1.25rem) 로 고정해 뒀고
 *  그 위 틈이 `mt-2`(0.5rem), 좁은 화면에서는 `mt-1`(0.25rem)이다. */
function VersusMark() {
  return (
    <div
      /* 위아래로 쌓인 좁은 화면에서는 들어 올릴 이유가 없다 — 그때는 두
         액자 사이의 틈에 그냥 놓인다 */
      className="flex shrink-0 items-center justify-center gap-3 sm:mb-7"
      aria-hidden="true"
    >
      <span className="h-px w-6 bg-line-2" />
      <span className="flex size-11 items-center justify-center rounded-full bg-sunken font-display text-base leading-none text-ink-2">
        VS
      </span>
      <span className="h-px w-6 bg-line-2" />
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
