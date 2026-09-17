import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { to } from '@/shared/config/routes'
import { useQuizGame } from '@/features/game/model/useQuizGame'
import {
  GameDone,
  GameEmpty,
  GameError,
  GameHeader,
  GameTabs,
  GameProgress,
  GameSkeleton,
  GameStart,
} from '@/features/game/ui/GameShell'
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
      <GameHeader
        title="이 프롬프트의 결과는"
        index={q.index}
        total={q.total}
        correctCount={game.correctCount}
        earned={game.earned}
      />
      <GameProgress index={q.index - 1} total={q.total} />

      {/* 원문 그대로. 모노스페이스로 둔다 — 프롬프트는 코드에 가깝다 */}
      <p className="rounded-sm border border-line-2 bg-surface px-4 py-3 font-mono text-sm leading-relaxed text-ink">
        <Highlight text={q.prompt} clues={a?.clues ?? []} />
      </p>

      <ul className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        {q.choices.map((c) => {
          const right = a && a.answerId === c.workId
          const wrong = a && a.answerId !== c.workId
          return (
            <li key={c.workId}>
              <button
                type="button"
                onClick={() => game.pick(c.workId)}
                disabled={a !== null}
                aria-label={`작품 ${c.workId} 고르기`}
                className={[
                  'flex aspect-square w-full items-center justify-center overflow-hidden rounded-sm bg-sunken transition',
                  a === null ? 'hover:opacity-90' : '',
                  right ? 'ring-2 ring-ok' : '',
                  wrong ? 'opacity-40' : '',
                ].join(' ')}
              >
                {/* **자르지 않는다.** object-cover 로 정사각에 맞추고 있었는데,
                    프롬프트와 맞춰볼 단서가 잘려 나간 자리에 있으면 문제 자체가
                    성립하지 않는다. 칸은 넷 다 정사각이고 그림만 제 비율이다.
                    보기에는 width/height 가 안 와서 면적까지는 못 맞춘다 —
                    여기는 둘을 견주는 화면이 아니라 상관없다 */}
                <img src={c.thumbUrl} alt="" className="max-h-full max-w-full object-contain" />
              </button>
            </li>
          )
        })}
      </ul>

      {a && <Reveal quiz={q} answer={a} onNext={game.next} busy={game.busy} />}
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
    <div className="space-y-2 rounded-sm border border-line-2 bg-surface px-4 py-3">
      <div className="flex flex-wrap items-center gap-4">
        <p className={`text-sm ${answer.correct ? 'text-ok' : 'text-accent'}`}>
          {answer.correct ? '맞혔습니다' : '아쉽습니다'}
        </p>
        <p className="font-mono text-xs text-mute">
          전체 정답률 {Math.round(answer.accuracy * 100)}%
          {answer.earned > 0 && <span className="ml-2 text-ok">+{answer.earned} T</span>}
        </p>
        <Link
          to={to.work(answer.answerId)}
          target="_blank"
          rel="noreferrer"
          className="text-xs text-ink-2 underline-offset-2 hover:text-ink hover:underline"
        >
          정답 작품 보기
        </Link>
        <span className="ml-auto">
          <Button onClick={onNext} disabled={busy}>
            {quiz.index >= quiz.total ? '결과 보기' : '다음 문제'}
          </Button>
        </span>
      </div>

      {/* 정답만 알려주면 찍기 게임이 된다. 무엇이 단서였는지를 말한다 */}
      {answer.clues.length > 0 && (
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
      )}
    </div>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return (
    <div className="mx-auto max-w-5xl space-y-4">
      <GameTabs />
      {children}
    </div>
  )
}
