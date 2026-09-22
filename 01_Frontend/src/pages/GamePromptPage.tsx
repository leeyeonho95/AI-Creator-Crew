import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { useQuizGame } from '@/features/game/model/useQuizGame'
import { clipPrompt, visibleClues } from '@/features/game/model/promptQuiz'
import {
  GameDone,
  GameEmpty,
  GameError,
  GameTabs,
  GameSkeleton,
  GameStart,
} from '@/features/game/ui/GameShell'
import { GameHud } from '@/features/game/ui/GameHud'
import { LeaveGuard } from '@/features/game/ui/LeaveGuard'
import { MissionCard } from '@/features/game/ui/MissionCard'
import { ChoiceGrid } from '@/features/game/ui/ChoiceGrid'
import { GameReveal } from '@/features/game/ui/GameReveal'
import {
  PromptAnswerSchema,
  PromptQuizSchema,
  type PromptAnswer,
  type PromptQuiz,
} from '@/shared/api/schema'

/* SC-10 안목 게임 · 이 프롬프트의 결과는.
 *
 * **놀면서 프롬프트와 결과물의 대응 감각을 기른다.** 초보가 가장 알고
 * 싶어하는 것이다.
 *
 * **단서 표시가 이 게임의 값이다.** 오답일 때 정답만 알려주면 그냥 찍기
 * 게임이 된다. 어느 단어가 결정적이었는지를 짚어줘야 학습이 된다. §8.4
 *
 * **비공개 프롬프트는 출제하지 않는다.** 게임으로 흘리면 창작자가 공개를
 * 꺼리게 된다. 서버가 공개된 것만 낸다.
 *
 * ── 시험지가 아니라 게임으로 보여야 한다 (2026-09-18 브리핑) ──
 *
 * 전에는 제목 줄 · 회색 지문 상자 · 네모 넷 · 결과 상자였다. 내용은 게임인데
 * 생김새가 문서라 「문제를 푸는 화면」으로 읽혔다.
 *
 * 세 가지로 바꾼다.
 *
 *   위    ROUND · 진행 막대 · SCORE 배지 (`GameHud`)
 *   가운데 지문을 카드로 세운다 (`MissionCard`)
 *   아래  사진 넉 장 (`ChoiceGrid`) — 넓은 화면에서는 한 줄, 좁으면 2×2
 *
 * **색을 새로 만들지 않았다.** 이 사이트는 색을 작품에만 주기로 했고
 * (`tokens.css`), 게임 탭이라고 네온을 칠하면 여기만 다른 사이트가 된다 —
 * 그 방향으로 두 번 갔다가 두 번 물렸다. 게임 느낌은 **배지·진행 막대·
 * 정답 연출·점수 움직임**이 만든다. 모서리를 굴리는 것까지가 이 화면의
 * 예외다.
 *
 * ⚠ 한 화면에 들어와야 한다. 1440×900 에서 HUD → 지문 → 사진 넷 →
 *   다음 문제까지 스크롤 없이 보이도록 사진 칸 높이를 화면에서 뽑는다.
 */

export default function GamePromptPage() {
  const game = useQuizGame<PromptQuiz, PromptAnswer>({
    kind: 'prompt',
    quizSchema: PromptQuizSchema,
    answerSchema: PromptAnswerSchema,
  })

  if (game.stage === 'ready') {
    return (
      <Shell>
        <GameStart resumable={game.resumable} current="prompt" onBegin={game.begin} />
      </Shell>
    )
  }
  if (game.stage === 'error')
    return (
      <Shell>
        <GameError onRetry={game.restart} />
      </Shell>
    )
  if (game.stage === 'empty') {
    return (
      <Shell>
        <GameEmpty hint="프롬프트를 공개한 작품이 모이면 출제됩니다" />
      </Shell>
    )
  }
  if (game.stage === 'done') {
    return (
      <Shell>
        <GameDone
          correctCount={game.correctCount}
          total={game.total}
          earned={game.earned}
          onRestart={game.restart}
        />
      </Shell>
    )
  }
  if (game.stage === 'loading' || !game.quiz)
    return (
      <Shell>
        <GameSkeleton />
      </Shell>
    )

  const q = game.quiz
  const a = game.answer

  /* 지문은 300자까지만, 단서는 그 지문에 실제로 들어 있는 것만.
     둘이 같은 글을 봐야 칠한 낱말과 단서 칸이 어긋나지 않는다 */
  const shownPrompt = clipPrompt(q.prompt)
  const clues = visibleClues(shownPrompt, a?.clues ?? [])

  return (
    <Shell>
      {/* 판 폭을 **화면 높이에서 되짚는다.**
       *
       * 넉 장을 2×2 로 16:10 에 담으면 판 전체가 가로세로 약 1.6 이다. 그래서
       * 남는 세로에 1.6 을 곱하면 그 세로에 딱 맞는 가로가 나온다. 그 폭으로
       * HUD·지문·사진·결과가 함께 선다.
       *
       * `min(100%, …)` 이라 세로가 넉넉한 화면에서는 폭을 다 쓰고, 낮은
       * 화면에서는 판이 통째로 작아진다 — 어느 쪽이든 한 화면에 들어온다.
       *
       * ⚠ **판이 도는 동안에만 건다.** 껍데기에 걸었더니 시작 화면까지 같이
       *   눌려서, 1440 짜리 화면에서 소개 지면이 658px 로 접히고 작품 넉 장이
       *   세로로 쌓였다. 시작 화면은 제 폭을 쓴다 */}
      <div className="mx-auto w-full space-y-3">
        <GameHud
          index={q.index}
          total={q.total}
          score={game.earned}
          action={
            <LeaveGuard
              active={game.stage === 'asking' || game.stage === 'revealed'}
              onLeave={game.leave}
            />
          }
        />

        {/* **문제마다 다시 그린다.** `key` 가 바뀌면서 짧게 올라온다 —
          화면을 새로 고치지 않고도 문제가 갈린 것이 보인다 */}
        <div key={q.quizId} className="arc-swap space-y-3">
          <MissionCard index={q.index}>
            <Highlight text={shownPrompt} clues={clues} />
          </MissionCard>

          <Board dep={q.quizId}>
            <ChoiceGrid
              choices={q.choices}
              answerId={a?.answerId ?? null}
              pickedId={game.pickedId}
              earned={a?.earned ?? 0}
              onPick={game.pick}
            />
          </Board>
        </div>

        {/* 고르기 전에는 없다. 고른 뒤에 아래에서 올라온다.
          **자리는 미리 비워둔다** — 결과 줄이 나타나면서 사진 넉 장을
          밀어 올리면 방금 무엇을 눌렀는지 눈이 놓친다 */}
        <div className="min-h-[7.5rem] xl:min-h-[5.5rem]">
          {a && <Reveal quiz={q} answer={a} clues={clues} onNext={game.next} busy={game.busy} />}
        </div>

        {/* 총 문제 수와 현재 번호. HUD 배지가 숫자를 말하지만 그건 계기판이라
          읽어주는 기계에는 안 잡힌다. 여기서 한 줄로 말해준다 */}
        <p className="sr-only" aria-live="polite">
          {q.total}문제 중 {q.index}번째
        </p>
      </div>
    </Shell>
  )
}

/* 사진 판의 폭.
 *
 * ── 좁히면 지문이 길어진다 (2026-09-19) ──────────────────
 *
 * 전에는 **판 전체**(HUD·지문·사진·결과 줄)를 `--board-w` 로 묶었다.
 * 그랬더니 노트북 화면에서 판이 483px 로 좁아졌고, 그 폭에서 80자 지문이
 * 네 줄(199px)로 늘어났다. 지문이 길어지니 사진에 줄 세로가 더 줄고,
 * 사진은 230×143 까지 작아졌는데 **그러고도 아래가 56px 잘렸다.**
 *
 * 지금은 **사진 판만** 묶는다. 지문과 결과 줄은 지면 폭을 그대로 쓴다 —
 * 같은 글이 한 줄에 들어가므로 세로를 훨씬 덜 먹고, 남은 세로가 전부
 * 사진으로 간다. 같은 화면에서 사진이 오히려 커진다.
 *
 * 넉 장을 2×2 로 16:10 에 담으면 판의 가로세로가 약 1.6 이다. 그래서 남는
 * 세로에 1.6 을 곱하면 그 세로에 맞는 가로가 나온다.
 *
 * ⚠ 지문 높이는 문제마다 다르다(65~80자). `dep` 이 바뀌면 다시 잰다 —
 *   `ResizeObserver` 는 제 상자 크기만 보므로 위에 있는 지문이 한 줄
 *   늘어난 것은 못 잡는다. */
/** 결과 줄을 비워둘 자리.
 *
 *  **좁으면 한 줄 더 먹는다** — 단서 문장이 판정·버튼과 같은 줄에 못 서고
 *  아래로 접힌다. 자리를 넓은 화면 기준으로만 잡아두면 좁은 창에서 그 한
 *  줄만큼 아래가 잘린다. `min-h` 와 이 값이 **같이** 움직여야 한다. */
const REVEAL_SLOT = { row: 88, wrap: 120 }
/** 사진 판 아래에 서는 것 — 틈(12)과 결과 줄 자리와 바닥 여백(44) */
const belowBoard = (row: boolean) => 12 + (row ? REVEAL_SLOT.row : REVEAL_SLOT.wrap) + 44
/** 보기 사이의 틈. `ChoiceGrid` 의 `sm:gap-4` 와 같은 값이어야 한다.
 *
 *  **이 틈은 세로에는 들어가지만 칸 비율에는 안 들어간다.** 그래서 폭을
 *  그냥 `남은세로 × 비율` 로 잡으면 틈 몫만큼 아래가 잘린다. 실제로 7px 이
 *  남았다. 틈을 따로 떼고 계산한다. */
const GRID_GAP = 16
/** 두 줄일 때 칸의 가로세로. `ChoiceGrid` 의 `aspect-[16/10]` 과 같아야 한다 */
const CELL_RATIO = 1.6
/** 넉 장이 한 줄로 서는 경계. `ChoiceGrid` 의 `xl:grid-cols-4` 와 같아야 한다 */
const ROW_AT = 1280

function Board({ dep, children }: { dep: string; children: React.ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  /** 폭 상한과, 한 줄로 설 때의 높이. 높이 0 은 「비율에 맡긴다」는 뜻이다 */
  const [fit, setFit] = useState<{ w: number; h: number } | null>(null)

  useEffect(() => {
    const el = box.current
    if (!el) return
    const measure = () => {
      const rect = el.getBoundingClientRect()
      const row = window.innerWidth >= ROW_AT
      const avail = window.innerHeight - rect.top - belowBoard(row)

      if (row) {
        /* 한 줄이면 **폭이 먼저 정해진다** — 지면을 다 쓰고 넷으로 나눈다.
           그러고 남는 세로를 칸 높이로 준다. 비율을 고정해두면 폭에 걸린
           만큼 아래가 통째로 비는데, 그 빈자리는 여백이 아니라 남은 자리로
           보인다. 다만 **정사각보다 세로로 길어지지는 않게** 한다 —
           가로로 넉 장 세워놓고 하나하나가 세로로 길면 줄이 안 읽힌다 */
        const cell = (rect.width - GRID_GAP * 3) / 4
        setFit({ w: rect.width, h: Math.max(140, Math.min(avail, cell)) })
        return
      }

      // 두 줄이면 높이를 둘이 나눠 갖고 그 사이에 틈이 하나 있다
      const byHeight = (avail - GRID_GAP) * CELL_RATIO + GRID_GAP
      setFit({ w: Math.max(280, Math.min(rect.width, byHeight)), h: 0 })
    }
    measure()
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    window.addEventListener('resize', measure)
    return () => {
      ro.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [dep])

  return (
    <div ref={box}>
      {/* 다 재기 전에는 크기를 안 건다. 0 을 걸면 첫 그림이 한 번 찌그러진다 */}
      <div
        className="mx-auto"
        style={fit ? { maxWidth: fit.w, height: fit.h || undefined } : undefined}
      >
        {children}
      </div>
    </div>
  )
}

/** 정답을 공개할 때 단서 단어를 프롬프트 안에서 짚는다.
 *
 *  목록으로 따로 적는 것보다 원문에 표시하는 게 낫다 — 어디에 있던 말인지가
 *  같이 보여야 다음에 알아본다. */
function Highlight({ text, clues }: { text: string; clues: string[] }) {
  if (clues.length === 0) return <>{text}</>

  // 긴 것부터 잘라야 짧은 단서가 긴 단서를 조각내지 않는다
  const sorted = [...clues].sort((a, b) => b.length - a.length)
  const re = new RegExp(`(${sorted.map(escape).join('|')})`, 'gi')

  return (
    <>
      {text.split(re).map((part, i) =>
        clues.some((c) => c.toLowerCase() === part.toLowerCase()) ? (
          <mark key={i} className="rounded-sm bg-accent-soft px-1 text-ink">
            {part}
          </mark>
        ) : (
          <span key={i}>{part}</span>
        ),
      )}
    </>
  )
}

function escape(s: string) {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

function Reveal({
  quiz,
  answer,
  clues,
  onNext,
  busy,
}: {
  quiz: PromptQuiz
  answer: PromptAnswer
  /** **지문에 실제로 있는 것만** 걸러낸 단서. `answer.clues` 를 그대로 쓰면 안 된다 */
  clues: string[]
  onNext: () => void
  busy: boolean
}) {
  return (
    <GameReveal
      correct={answer.correct}
      last={quiz.index >= quiz.total}
      nextLabel="다음 문제 →"
      onNext={onNext}
      busy={busy}
      meta={
        <>
          <p className="font-mono text-xs text-mute">
            전체 정답률 {Math.round(answer.accuracy * 100)}%
            {answer.earned > 0 && (
              <span className="ml-2 font-bold text-ok">+{answer.earned} T</span>
            )}
          </p>
          <Link
            to={to.work(answer.answerId)}
            target="_blank"
            rel="noreferrer"
            className="text-xs text-ink-2 underline-offset-2 hover:text-ink hover:underline"
          >
            정답 작품 보기
          </Link>
        </>
      }
      detail={
        /* 정답만 알려주면 찍기 게임이 된다. 무엇이 단서였는지를 말한다.
         *
         * **지문의 표시와 같은 색을 쓴다.** 위에서 노랗게 물든 낱말이 여기
         * 그대로 다시 나와야 눈이 둘을 잇는다 — 색이 다르면 따로 읽힌다.
         *
         * 「위 프롬프트에서 … 가 단서였습니다」 였는데 문장을 걷어냈다.
         * 읽을 것이 아니라 **짚을 것**이라 낱말만 남기는 편이 빠르다 */
        clues.length > 0 ? (
          <p className="flex flex-wrap items-center gap-1.5">
            <span className="font-mono text-[0.6875rem] uppercase tracking-[0.12em] text-mute">
              단서
            </span>
            {clues.map((c) => (
              <code
                key={c}
                className="rounded-sm bg-accent-soft px-1.5 py-0.5 font-mono text-sm text-ink"
              >
                {c}
              </code>
            ))}
          </p>
        ) : null
      }
    />
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return (
    /* 간격은 **레이팅 쪽과 같아야 한다.** 다르면 탭을 옮길 때 제목이
       그 차이만큼 위아래로 튄다 — 12 와 8 이라 4px 이 튀었다 */
    <div className="w-full space-y-4 short:space-y-2">
      <GameTabs />
      {children}
    </div>
  )
}
