import { Frame } from '@/shared/ui/Frame'
import { useCountUp } from '../model/useCountUp'

/* 두 작품이 맞붙는 자리.
 *
 * **작품 A ↔ VS ↔ 작품 B.** 이 구도가 보이면 설명을 안 읽어도 무엇을 하는
 * 화면인지 안다. 그래서 가로 배치가 이 화면의 전부다 — 세로로 쌓는 것은
 * 좌우로 둘 수 없을 만큼 좁을 때뿐이다.
 *
 * ── 미술관 안의 대결이다 ─────────────────────────────────
 *
 * 불꽃도 번개도 네온도 안 쓴다. 두 점을 **액자에 걸고**(`Frame`) 가운데에
 * 절제된 VS 배지를 세운다. 게임이라는 신호는 HUD·VS·결과 연출이 내고,
 * 벽과 액자는 갤러리 그대로다. 옆 탭(프롬프트 맞히기)과 같은 규칙이다.
 *
 * ── 액자가 작품을 감싼다 ─────────────────────────────────
 *
 * **표시 면적은 둘이 같다.** 면적이 다르면 큰 쪽이 유리해지고, 그건 보는
 * 눈이 아니라 화면이 만든 차이다 (`commonArea`·`fitToArea`, 투표 화면과
 * 같은 계산). 잘라서 채우지도 않는다 — 어느 쪽이 나은지 고르는 화면에서
 * 잘린 그림으로 고르게 하면 안 된다. 크롭 금지 SC-04
 *
 * **액자는 그 작품 크기에 맞춰 짠다.** 한동안 정사각 액자에 작품을
 * `contain` 으로 넣었는데, 가로 작품이 오면 위아래로 매트가 한 뼘씩 남아서
 * 「액자에 안 맞는」 그림이 됐다. 액자를 작품에 맞추면 남는 자리가 없다.
 *
 * 그래서 액자 두 개는 **모양이 다르다.** 면적은 같다 — 벽에 걸린 진짜
 * 액자들이 그런 것처럼. 크기가 승패에 섞이지 않으면서 매트도 안 빈다.
 */

export interface VersusWork {
  workId: string
  mediumUrl: string
  width: number
  height: number
}

/** 화면에 걸릴 크기. 부르는 쪽이 두 작품의 공통 면적으로 계산해 넘긴다 */
export interface VersusSize {
  width: number
  height: number
}

/** A·B. 작품 번호 대신 자리를 부른다 — 「작품 1224」는 고를 때 아무 도움이 안 된다 */
const MARK = ['A', 'B']

export function VersusBoard({
  works,
  /** 작품별 걸릴 크기. `works` 와 같은 순서다 */
  sizes,
  /** 내가 누른 것. 채점이 오기 전에도 바로 표시한다 */
  myPick,
  /** 채점 결과. 오기 전에는 null — **점수를 미리 보여주면 게임이 아니다** */
  scores,
  winnerId,
  earned,
  onPick,
}: {
  works: VersusWork[]
  sizes: VersusSize[]
  myPick: string | null
  scores: Record<string, number> | null
  winnerId: string | null
  earned: number
  onPick: (workId: string) => void
}) {
  const done = scores !== null

  return (
    <div className="flex flex-col items-stretch justify-center gap-3 sm:flex-row sm:items-center sm:gap-6">
      {works.map((w, i) => (
        <div key={w.workId} className="contents">
          {/* 가운데 VS. **두 칸 사이에 끼워 넣는다** — 액자 위에 얹으면
              작품을 가린다. 좁은 폭에서는 위아래 사이로 내려간다 */}
          {i === 1 && <VersusMark />}

          <Side
            work={w}
            mark={MARK[i] ?? ''}
            size={sizes[i] ?? { width: 240, height: 240 }}
            mine={myPick === w.workId}
            won={done && winnerId === w.workId}
            done={done}
            score={scores?.[w.workId] ?? null}
            earned={myPick === w.workId && winnerId === w.workId ? earned : 0}
            onPick={onPick}
          />
        </div>
      ))}
    </div>
  )
}

function VersusMark() {
  return (
    <div className="flex shrink-0 items-center justify-center gap-3 sm:flex-col" aria-hidden="true">
      <span className="h-px w-10 bg-line-2 sm:h-10 sm:w-px" />
      <span className="flex size-11 items-center justify-center rounded-full border border-line-2 bg-surface font-display text-base leading-none text-ink-2 shadow-[0_1px_4px_rgba(46,37,33,0.08)]">
        VS
      </span>
      <span className="h-px w-10 bg-line-2 sm:h-10 sm:w-px" />
    </div>
  )
}

function Side({
  work,
  mark,
  size,
  mine,
  won,
  done,
  score,
  earned,
  onPick,
}: {
  work: VersusWork
  mark: string
  size: VersusSize
  mine: boolean
  won: boolean
  done: boolean
  score: number | null
  earned: number
  onPick: (workId: string) => void
}) {
  return (
    <div className="relative flex min-w-0 flex-col items-center gap-2">
      <button
        type="button"
        onClick={() => onPick(work.workId)}
        disabled={done}
        aria-label={`작품 ${work.workId} 고르기`}
        className={[
          'group relative block rounded-[3px] transition duration-200 ease-out',
          'focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ink focus-visible:ring-offset-2',
          done ? 'cursor-default' : 'cursor-pointer hover:-translate-y-1 hover:scale-[1.02]',
          // 진 쪽은 물러난다. 흐리게만 하고 빨갛게 칠하지 않는다
          done && !won ? 'opacity-55' : '',
        ].join(' ')}
      >
        <Frame
          size="wall"
          width={size.width}
          height={size.height}
          lit={won}
          className={
            mine && !done
              ? 'shadow-[0_0_0_2px_var(--color-ink),0_10px_28px_rgba(46,37,33,0.22)]'
              : ''
          }
        >
          {/* 액자가 이미 이 작품 크기다. 남는 자리가 없으니 채우면 된다 */}
          <img
            src={work.mediumUrl}
            alt=""
            width={work.width}
            height={work.height}
            className="size-full object-contain"
          />
        </Frame>

        {/* 자리 이름. 액자 모서리에 걸린다 — 옆 게임의 A·B·C·D 와 같은 자리다 */}
        <span
          className={[
            'absolute left-3 top-3 flex size-7 items-center justify-center rounded-lg font-mono text-sm font-bold leading-none transition duration-200',
            won ? 'bg-ok text-white' : done ? 'bg-surface/80 text-mute' : 'bg-ink/80 text-bg',
          ].join(' ')}
        >
          {mark}
        </span>

        {/* 이긴 쪽에만. **작품을 가리지 않게 모서리로 보낸다** */}
        {won && (
          <span className="absolute right-3 top-3 flex size-7 items-center justify-center rounded-full bg-ok text-white shadow-[0_2px_8px_rgba(46,37,33,0.25)]">
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" aria-hidden="true">
              <path
                d="m5 13 4 4L19 7"
                stroke="currentColor"
                strokeWidth="3"
                strokeLinecap="round"
                strokeLinejoin="round"
              />
            </svg>
          </span>
        )}

        {/* 채점을 기다리는 동안 「내가 이걸 눌렀다」를 붙잡아 둔다.
            누르고 결과가 올 때까지 아무 표시가 없으면 눌렸는지를 모른다 */}
        {mine && !done && (
          <span className="absolute inset-x-0 -top-3 mx-auto w-fit rounded-full bg-ink px-3 py-1 font-mono text-[0.6875rem] font-bold uppercase tracking-[0.1em] text-bg">
            내 선택
          </span>
        )}
      </button>

      {/* 점수 자리. **고르기 전에는 물음표다** — 자리를 비워두면 공개될 때
          액자가 밀려 올라간다 */}
      <div className="relative flex h-9 items-center gap-2 short:h-7">
        {score === null ? (
          <span className="font-mono text-lg leading-none text-mute">???</span>
        ) : (
          <Score value={score} won={won} />
        )}

        {earned > 0 && (
          <span
            aria-hidden="true"
            className="arc-float pointer-events-none absolute left-1/2 top-0 font-mono text-lg font-bold text-ok drop-shadow-[0_1px_2px_rgba(255,255,255,0.9)]"
          >
            +{earned} T
          </span>
        )}
      </div>
    </div>
  )
}

/** 0 에서 굴러 올라온다. SCORE 배지와 같은 리듬이다 */
function Score({ value, won }: { value: number; won: boolean }) {
  const shown = useCountUp(value, 700, 0)
  return (
    <span
      className={`font-mono text-2xl font-bold leading-none tabular-nums ${won ? 'text-ok' : 'text-ink-2'}`}
    >
      {shown.toLocaleString()}
    </span>
  )
}
