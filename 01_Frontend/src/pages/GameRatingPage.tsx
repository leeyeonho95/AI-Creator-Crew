import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { PATH, to } from '@/shared/config/routes'
import { clampedRatio, commonArea, fitToArea } from '@/shared/lib/fitArea'
import { FRAME_CHROME } from '@/shared/ui/Frame'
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
import { LeaveGuard } from '@/features/game/ui/LeaveGuard'
import { GameReveal } from '@/features/game/ui/GameReveal'
import { VersusBoard } from '@/features/game/ui/VersusBoard'
import {
  RatingAnswerSchema,
  RatingQuizSchema,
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
 * ── 대결로 보여야 한다 (2026-09-18 브리핑) ───────────────
 *
 * 전에는 제목 줄·회색 난이도 한 줄·네모 둘이었다. 내용은 대결인데 생김새가
 * 비교표라 「두 장 중 고르는 설문」으로 읽혔다.
 *
 *   위    ROUND · 진행 막대 · SCORE — **옆 탭과 같은 부품**(`GameHud`)
 *   가운데 작품 A ↔ VS ↔ 작품 B (`VersusBoard`)
 *   아래  결과 — **옆 탭과 같은 부품**(`GameReveal`)
 *
 * 게임 부품을 공유하는 것이 이 화면의 요점이다. 플레이 방식만 다른 같은
 * 서비스여야 한다 — 각자 만들면 한 탭은 「맞혔습니다」, 다른 탭은 「정답!」이
 * 된다. 실제로 그랬다.
 *
 * 미술관 분위기는 그대로다. 작품은 `Frame` 에 걸리고 배경은 회벽이며 네온은
 * 없다. 게임이라는 신호는 HUD·VS 배지·점수 공개 연출까지다.
 */

export default function GameRatingPage() {
  const game = useQuizGame<RatingQuiz, RatingAnswer>({
    kind: 'rating',
    quizSchema: RatingQuizSchema,
    answerSchema: RatingAnswerSchema,
  })

  if (game.stage === 'ready') {
    return (
      <Shell>
        <GameStart resumable={game.resumable} current="rating" onBegin={game.begin} />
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

      <div key={q.quizId} className="arc-swap space-y-4 short:space-y-2">
        {/* **카드로 세우지 않는다.** 대결이 주인공이라 물음은 한 줄이면 된다 —
            옆 탭은 지문 자체가 문제라 카드가 필요했지만 여기는 아니다 */}
        {/* **한 줄만 남긴다.** 밑에 「작품을 눌러 고르세요 · 쉬움 · 맞히면 2 T」
            를 달아놨는데, 사진 두 장이 마주 보고 있으면 눌러서 고르는 화면인
            것은 설명 없이 보인다. 난이도와 보상은 시작 화면에 이미 적혀 있다 */}
        <h2 className="text-center font-display text-xl text-ink sm:text-2xl short:text-lg">
          어떤 작품이 더 높은 점수를 받았을까요?
        </h2>

        <Arena quiz={q} answer={a} onPick={game.pick} pickedId={game.pickedId} />
      </div>

      {/* 결과 줄 자리를 **미리 비운다.** 나중에 끼어들면 액자가 밀려 올라가고,
          그만큼을 미리 빼고 재지 않으면 답한 순간 화면이 넘친다 */}
      <div className="min-h-[5.5rem]">
        {a && (
          <GameReveal
            correct={a.correct}
            last={q.index >= q.total}
            nextLabel="다음 대결 →"
            onNext={game.next}
            busy={game.busy}
            meta={
              <>
                <p className="font-mono text-xs text-mute">
                  점수 차 {a.gap.toLocaleString()}
                  {a.earned > 0 && <span className="ml-2 font-bold text-ok">+{a.earned} T</span>}
                  {a.streak >= 2 && <span className="ml-2 text-accent">{a.streak}연속</span>}
                </p>

                {/* 게임이 탐색으로 이어진다. 마음에 든 그림을 바로 볼 수 있어야 한다 */}
                <span className="flex gap-3 text-xs">
                  {q.works.map((w, i) => (
                    <Link
                      key={w.workId}
                      to={to.work(w.workId)}
                      target="_blank"
                      rel="noreferrer"
                      className="text-ink-2 underline-offset-2 hover:text-ink hover:underline"
                    >
                      {i === 0 ? 'A' : 'B'} 작품 보기
                    </Link>
                  ))}
                </span>
              </>
            }
          />
        )}
      </div>

      {/* HUD 배지는 계기판이라 읽어주는 기계에 안 잡힌다. 여기서 한 줄로 말한다 */}
      <p className="sr-only" aria-live="polite">
        {q.total}문제 중 {q.index}번째
      </p>
    </Shell>
  )
}

/* 두 칸의 한 변을 화면에서 뽑는다.
 *
 * 폭으로 한 번, 남은 세로로 한 번 깎는다 — 둘 중 작은 쪽이다. 세로를 안 보면
 * 낮은 화면에서 액자가 화면 밖으로 나가고, **나간 쪽을 못 보면 고를 수가 없다.**
 *
 * ⚠ `ResizeObserver` 만으로는 모자란다. 그건 상자 폭만 보므로 창을 세로로만
 *   줄일 때를 놓친다. `resize` 도 같이 듣는다.
 */
/** VS 배지(44px)와 양옆 틈(18px씩). 여기서 뺀 나머지를 두 액자가 나눠 갖는다 */
const VS_GUTTER = 80
/* 액자 아래에 서는 것 — 점수 줄 · 틈 · 결과 줄 자리 · 바닥.
 *
 * **세로가 짧으면 위아래를 조인다**(`short:`). 조인 만큼 액자가 커진다 —
 * 이 화면은 세로에 걸려 있어서, 세로를 1px 벌면 가로도 같이 벌린다. */
const belowFrames = (short: boolean) => (short ? 180 : 196)

function Arena({
  quiz,
  answer,
  pickedId,
  onPick,
}: {
  quiz: RatingQuiz
  answer: RatingAnswer | null
  pickedId: string | null
  onPick: (id: string) => void
}) {
  const box = useRef<HTMLDivElement>(null)
  /* 한 작품에게 주어진 **자리**. 여기서 공통 면적을 뽑는다.
   *
   * ── 정사각으로 재던 것을 직사각으로 (2026-09-19) ────────
   *
   * 전에는 한 변(`side`) 하나로 재서 `side × side` 상자에 맞췄다. 그런데
   * 실제로 남는 자리는 정사각이 아니다 — 1440×790 에서 가로는 656,
   * 세로는 346 이었다. 좁은 쪽에 맞춰 정사각을 잡으니 **가로로 남는
   * 310 을 통째로 버렸고**, 게다가 면적을 맞추느라 한 장이 더 줄어서
   * 액자 아래로 240px 이 비었다.
   *
   * 지금은 가로·세로를 따로 잰다. `commonArea` 는 원래 직사각 상자를
   * 받는다 — 정사각을 넘기고 있던 쪽이 잘못이었다. */
  const [slot, setSlot] = useState({ w: 360, h: 360 })

  /* 채점이 오기 전에 눌린 것을 붙잡아 둔다. `pickedId` 는 서버가 답한 뒤에야
     채워져서, 기다리는 동안 「내 선택」을 못 보여준다 */
  const [myPick, setMyPick] = useState<string | null>(null)
  useEffect(() => setMyPick(null), [quiz.quizId])

  useEffect(() => {
    const el = box.current
    if (!el) return
    const measure = () => {
      const rect = el.getBoundingClientRect()
      /* **좁으면 위아래로 쌓인다.** 그때 폭을 둘로 나누면 액자가 150px 이
         되어 무슨 그림인지 안 보인다 — 쌓였으면 폭을 통째로 쓴다.
         640 은 `VersusBoard` 의 `sm:` 과 같은 경계다. 갈라지면 한쪽만
         고쳐져서 조용히 어긋난다 */
      const stacked = window.innerWidth < 640
      // 가로로 설 때는 VS 배지와 양옆 틈을 빼고 둘로 나눈다
      const w = stacked ? rect.width : (rect.width - VS_GUTTER) / 2
      /* 아래에 점수 자리와 결과 줄이 선다. 쌓인 화면은 어차피 굴려서 보므로
         세로를 안 깎는다 — 깎으면 둘 다 작아지기만 한다 */
      const h = stacked ? w : window.innerHeight - rect.top - belowFrames(window.innerHeight <= 880)
      const cap = (v: number) => Math.max(150, Math.min(v, 820))
      setSlot({ w: cap(w), h: cap(h) })
    }
    measure()
    const ro = new ResizeObserver(measure)
    ro.observe(el)
    window.addEventListener('resize', measure)
    return () => {
      ro.disconnect()
      window.removeEventListener('resize', measure)
    }
  }, [])

  /* 두 작품의 **공통 면적**을 구하고 각자 제 비율로 그 면적을 채운다.
     액자는 이 크기 그대로 짜인다 — 매트가 남지 않는다.

     ⚠ 액자에는 몰딩과 매트 두께가 붙는다(`FRAME_CHROME`). 그림 크기에서
       그만큼 빼야 **액자 바깥 치수**가 화면에 들어온다 */
  const [x, y] = quiz.works
  const chrome = window.innerWidth >= 640 ? FRAME_CHROME.wall.sm : FRAME_CHROME.wall.base
  const area = commonArea(x, y, {
    width: Math.max(80, slot.w - chrome),
    height: Math.max(80, slot.h - chrome),
  })
  const sizes = quiz.works.map((w) => {
    const fit = fitToArea({ width: 1000, height: 1000 / clampedRatio(w) }, area)
    return { width: fit.width + chrome, height: fit.height + chrome }
  })

  return (
    <div ref={box}>
      <VersusBoard
        works={quiz.works}
        sizes={sizes}
        myPick={pickedId ?? myPick}
        scores={answer?.ratings ?? null}
        winnerId={answer?.winnerId ?? null}
        earned={answer?.earned ?? 0}
        onPick={(id) => {
          setMyPick(id)
          onPick(id)
        }}
      />
    </div>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return (
    /* **폭을 안 묶는다.** 옆 탭은 넉 장을 2×2 로 쌓아서 1100 이면 충분하지만
       여기는 두 장이 가로로 서고 가운데 VS 자리까지 쓴다 — 묶는 만큼 그대로
       액자가 작아진다. 바깥 레이아웃이 이미 1440 에서 자르고 있으므로
       (`ServiceLayout`) 여기서 또 자를 이유가 없다 */
    <div className="w-full space-y-4 short:space-y-2">
      <GameTabs />
      {children}
    </div>
  )
}
