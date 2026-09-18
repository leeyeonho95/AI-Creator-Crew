import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { useQuizGame } from '@/features/game/model/useQuizGame'
import {
  GameDone,
  GameEmpty,
  GameError,
  GameTabs,
  GameSkeleton,
  GameStart,
} from '@/features/game/ui/GameShell'
import { GameHud } from '@/features/game/ui/GameHud'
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
 *   아래  사진 넉 장을 2×2 로 크게 (`ChoiceGrid`)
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
        <GameStart current="prompt" onBegin={game.begin} />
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
      <div
        className="mx-auto w-full space-y-3 sm:max-w-[var(--board-w)]"
        style={{ '--board-w': 'min(100%, calc((100dvh - 30.5rem) * 1.6))' } as React.CSSProperties}
      >
        <GameHud index={q.index} total={q.total} score={game.earned} />

        {/* **문제마다 다시 그린다.** `key` 가 바뀌면서 짧게 올라온다 —
          화면을 새로 고치지 않고도 문제가 갈린 것이 보인다 */}
        <div key={q.quizId} className="arc-swap space-y-3">
          <MissionCard index={q.index}>
            <Highlight text={q.prompt} clues={a?.clues ?? []} />
          </MissionCard>

          <ChoiceGrid
            choices={q.choices}
            answerId={a?.answerId ?? null}
            pickedId={game.pickedId}
            earned={a?.earned ?? 0}
            onPick={game.pick}
          />
        </div>

        {/* 고르기 전에는 없다. 고른 뒤에 아래에서 올라온다.
          **자리는 미리 비워둔다** — 결과 줄이 나타나면서 사진 넉 장을
          밀어 올리면 방금 무엇을 눌렀는지 눈이 놓친다 */}
        <div className="min-h-[4.75rem]">
          {a && <Reveal quiz={q} answer={a} onNext={game.next} busy={game.busy} />}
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
  onNext,
  busy,
}: {
  quiz: PromptQuiz
  answer: PromptAnswer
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
        /* 정답만 알려주면 찍기 게임이 된다. 무엇이 단서였는지를 말한다 */
        answer.clues.length > 0 ? (
          <p className="text-sm text-ink-2">
            위 프롬프트에서{' '}
            {answer.clues.map((c, i) => (
              <span key={c}>
                {i > 0 && ', '}
                <code className="rounded-sm bg-sunken px-1 font-mono text-xs text-ink">{c}</code>
              </span>
            ))}{' '}
            가 단서였습니다
          </p>
        ) : null
      }
    />
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return (
    <div className="w-full space-y-3">
      <GameTabs />
      {children}
    </div>
  )
}
