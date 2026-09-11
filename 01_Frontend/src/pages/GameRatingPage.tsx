import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { PATH, to } from '@/shared/config/routes'
import { clampedRatio, commonArea, fitToArea } from '@/shared/lib/fitArea'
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
  RatingAnswerSchema,
  RatingQuizSchema,
  type GameDifficulty,
  type RatingAnswer,
  type RatingQuiz,
} from '@/shared/api/schema'

/* SC-09 안목 게임 · 어느 쪽이 레이팅이 높을까.
 *
 * **작품으로 순위에 못 올라도 보는 눈으로 토큰을 벌 경로를 준다.**
 *
 * **진행 중인 투표를 맞히는 게임이 아니다.** 확정된 과거 레이팅만 쓴다.
 * 「지금 투표 중인 쌍을 맞혀라」로 만들면 사람들이 자기 취향이 아니라
 * 다수를 찍기 시작해 데이터가 오염된다. SC-08 에서 안목을 뺀 것과 같은 이유다.
 *
 * **두 작품의 표시 면적을 같게 둔다.** 투표 화면과 같은 규칙이다 — 면적이
 * 다르면 큰 쪽이 유리해지고, 그건 보는 눈이 아니라 화면이 만든 차이다.
 */

const LEVEL: Record<GameDifficulty, string> = {
  easy: '쉬움',
  normal: '보통',
  hard: '어려움',
}

export default function GameRatingPage() {
  const game = useQuizGame<RatingQuiz, RatingAnswer>({
    kind: 'rating',
    quizSchema: RatingQuizSchema,
    answerSchema: RatingAnswerSchema,
  })

  if (game.stage === 'ready') {
    return (
      <Shell>
        <GameStart
          title="어느 쪽이 레이팅이 높을까"
          lead="두 작품 중 블라인드 평가에서 더 높은 쪽을 고릅니다. 작품이 없어도 보는 눈으로 토큰을 법니다."
          rules={[
            ['문제', '7문제'],
            ['보상', '레이팅 차가 작을수록 많이 — 2 · 5 · 9 T'],
            ['출제', '경기 20회를 채워 레이팅이 확정된 작품만'],
            ['한도', '일일 보상은 투표와 합산합니다'],
          ]}
          onBegin={game.begin}
        />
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
        <GameEmpty hint="충분히 겨룬 작품이 쌓이면 출제됩니다" other={PATH.GAME_PROMPT} />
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
        title="어느 쪽이 레이팅이 높을까"
        index={q.index}
        total={q.total}
        correctCount={game.correctCount}
        earned={game.earned}
        streak={a?.streak}
      />
      <GameProgress index={q.index - 1} total={q.total} />

      <p className="font-mono text-xs text-mute">
        {LEVEL[q.difficulty]} · 맞히면 {q.reward} T
      </p>

      <Arena quiz={q} answer={a} onPick={(id) => game.pick(id)} />

      {a && <Reveal quiz={q} answer={a} onNext={game.next} busy={game.busy} />}
    </Shell>
  )
}

/** 두 장을 같은 면적으로 놓는다. 투표 화면과 같은 계산이다 */
function Arena({
  quiz,
  answer,
  onPick,
}: {
  quiz: RatingQuiz
  answer: RatingAnswer | null
  onPick: (id: string) => void
}) {
  const box = useRef<HTMLDivElement>(null)
  const [half, setHalf] = useState({ width: 420, height: 420 })

  useEffect(() => {
    const el = box.current
    if (!el) return
    const measure = () => {
      const rect = el.getBoundingClientRect()
      // 가운데 여백을 뺀 한 칸의 크기. 화면 높이도 넘지 않게 잡는다
      const width = Math.max(160, (rect.width - 24) / 2)
      const usable = window.innerHeight - rect.top - 220
      setHalf({ width, height: Math.max(160, Math.min(usable, width / 0.5)) })
    }
    measure()
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    return () => ro.disconnect()
  }, [])

  const [x, y] = quiz.works
  const area = commonArea(x, y, half)

  return (
    <div ref={box} className="flex items-center justify-center gap-6">
      {quiz.works.map((w) => {
        const size = fitToArea({ width: 1000, height: 1000 / clampedRatio(w) }, area)
        const picked = answer && answer.winnerId === w.workId
        const wrong = answer && answer.winnerId !== w.workId

        return (
          <div key={w.workId} className="flex flex-col items-center gap-2">
            <button
              type="button"
              onClick={() => onPick(w.workId)}
              disabled={answer !== null}
              aria-label={`작품 ${w.workId} 고르기`}
              className={[
                'overflow-hidden rounded-sm bg-sunken transition',
                answer === null ? 'hover:opacity-90' : '',
                picked ? 'ring-2 ring-ok' : '',
                wrong ? 'opacity-45' : '',
              ].join(' ')}
              style={{ width: size.width, height: size.height }}
            >
              <img
                src={w.mediumUrl}
                alt=""
                className="size-full object-cover"
                width={w.width}
                height={w.height}
              />
            </button>

            {/* 정답을 공개한 뒤에만 레이팅을 보여준다 */}
            {answer && (
              <p className="font-mono text-sm tabular-nums text-ink">
                {answer.ratings[w.workId]?.toLocaleString()}
              </p>
            )}
          </div>
        )
      })}
    </div>
  )
}

function Reveal({
  quiz,
  answer,
  onNext,
  busy,
}: {
  quiz: RatingQuiz
  answer: RatingAnswer
  onNext: () => void
  busy: boolean
}) {
  return (
    <div className="flex flex-wrap items-center gap-4 rounded-sm border border-line-2 bg-surface px-4 py-3">
      <p className={`text-sm ${answer.correct ? 'text-ok' : 'text-accent'}`}>
        {answer.correct ? '맞혔습니다' : '아쉽습니다'}
      </p>
      <p className="font-mono text-xs text-mute">
        점수 차 {answer.gap.toLocaleString()}
        {answer.earned > 0 && <span className="ml-2 text-ok">+{answer.earned} T</span>}
      </p>

      {/* 게임이 탐색으로 이어진다. 마음에 든 그림을 바로 볼 수 있어야 한다 */}
      <span className="flex gap-3 text-xs">
        {quiz.works.map((w) => (
          <Link
            key={w.workId}
            to={to.work(w.workId)}
            target="_blank"
            rel="noreferrer"
            className="text-ink-2 underline-offset-2 hover:text-ink hover:underline"
          >
            작품 {w.workId} 보기
          </Link>
        ))}
      </span>

      <span className="ml-auto">
        <Button onClick={onNext} disabled={busy}>
          {quiz.index >= quiz.total ? '결과 보기' : '다음 문제'}
        </Button>
      </span>
    </div>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return (
    <div className="mx-auto max-w-4xl space-y-4">
      <GameTabs />
      {children}
    </div>
  )
}
