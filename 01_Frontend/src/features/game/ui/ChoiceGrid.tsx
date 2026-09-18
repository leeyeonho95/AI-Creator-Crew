/* 사진 보기 넉 장. 2 × 2.
 *
 * **사진 전체가 버튼이다.** 옆에 라디오 버튼이나 「이걸 고르기」 버튼을 두면
 * 그 순간 객관식 시험지가 된다. 모서리에 A·B·C·D 만 붙이고 나머지는 사진에
 * 내준다 — 화면에서 제일 큰 비중을 사진이 가져가야 한다.
 *
 * ── 자르지 않는다 ────────────────────────────────────────
 *
 * 시안은 `object-fit: cover` 였는데 여기서는 **`contain` 이다.** 잘라내면
 * 지문과 맞춰볼 단서가 잘린 자리에 있을 수 있고, 그러면 문제 자체가
 * 성립하지 않는다. 칸은 넷 다 같은 비율(4:3)이고 그림만 제 비율로 들어간다.
 *
 * ── 상태 넷 ──────────────────────────────────────────────
 *
 * ── 넷이 한 화면에 들어와야 한다 ─────────────────────────
 *
 * 비율(4:3)로 두면 1100px 폭에서 한 줄이 400px 이라 두 줄이 화면을 넘긴다.
 * 넷을 **견주는** 화면이라 스크롤이 생기는 순간 게임이 아니라 목록이 된다.
 *
 * 그래서 넓은 화면에서는 **높이를 화면이 정한다.** 남는 세로를 두 줄이
 * 나눠 갖는다 — 화면이 길면 4:3 에 가까워지고 짧으면 납작해진다. 그림은
 * `object-contain` 이라 어느 쪽이든 잘리지 않는다.
 *
 * ── 상태 넷 ──────────────────────────────────────────────
 *
 *   고르기 전   hover 로 살짝 뜬다
 *   정답        테를 두르고 ✓ 와 +N 이 뜬다
 *   내가 틀림   짧게 흔들고 흐려진다. **빨갛게 도배하지 않는다**
 *   나머지      조용히 물러난다
 */

export interface Choice {
  workId: string
  thumbUrl: string
}

const MARK = ['A', 'B', 'C', 'D']

export function ChoiceGrid({
  choices,
  /** 정답 작품. 채점 전에는 null */
  answerId,
  /** 내가 고른 것. 채점 전에는 null */
  pickedId,
  /** 맞혔을 때 사진 위로 떠오를 값. 0 이면 안 띄운다 */
  earned,
  onPick,
}: {
  choices: Choice[]
  answerId: string | null
  pickedId: string | null
  earned: number
  onPick: (workId: string) => void
}) {
  const done = answerId !== null

  return (
    <ul className="grid grid-cols-2 gap-3 sm:gap-4">
      {choices.map((c, i) => {
        const right = done && c.workId === answerId
        const mine = c.workId === pickedId
        const missed = done && mine && !right
        const faded = done && !right && !mine

        return (
          <li key={c.workId} className="relative min-h-0">
            <button
              type="button"
              onClick={() => onPick(c.workId)}
              disabled={done}
              aria-label={`${MARK[i]} 고르기`}
              className={[
                'group relative block h-full w-full overflow-hidden rounded-[14px] border-2 bg-sunken transition duration-200 ease-out',
                'focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ink focus-visible:ring-offset-2',
                done ? 'cursor-default' : 'cursor-pointer',
                // 고르기 전에만 뜬다. 채점 뒤에 움직이면 결과를 읽는 데 방해된다
                !done
                  ? 'border-line-2 shadow-[0_1px_6px_rgba(46,37,33,0.08)] hover:-translate-y-1 hover:scale-[1.02] hover:border-ink hover:shadow-[0_10px_28px_rgba(46,37,33,0.20)]'
                  : '',
                right
                  ? 'border-ok shadow-[0_0_0_4px_var(--color-ok-bg),0_10px_28px_rgba(46,37,33,0.18)]'
                  : '',
                missed ? 'border-alert/60' : '',
                faded ? 'border-line opacity-40' : '',
                right ? 'arc-pop' : '',
                missed ? 'arc-shake' : '',
              ].join(' ')}
            >
              {/* 비율이 높이를 정한다. 폭은 격자가 준다 */}
              <span className="block aspect-[16/10] w-full">
                <img
                  src={c.thumbUrl}
                  alt=""
                  loading="lazy"
                  className="size-full object-cover transition-transform duration-300 ease-out group-hover:scale-[1.03]"
                />
              </span>

              {/* A·B·C·D. 고를 때 눈이 가는 자리이자 결과를 말하는 자리다 */}
              <span
                className={[
                  'absolute left-3 top-3 flex size-7 items-center justify-center rounded-lg font-mono text-sm font-bold leading-none transition duration-200',
                  right
                    ? 'bg-ok text-white'
                    : missed
                      ? 'bg-alert/80 text-white'
                      : faded
                        ? 'bg-surface/80 text-mute'
                        : 'bg-ink/80 text-bg group-hover:bg-ink group-hover:scale-110',
                ].join(' ')}
              >
                {MARK[i]}
              </span>

              {/* 정답 표시. **내가 틀렸어도 정답 쪽에 붙는다** — 어느 것이
                  맞았는지 모른 채 넘어가면 다음에도 같은 걸 고른다 */}
              {right && (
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
            </button>

            {/* 번 만큼 위로 떠오른다. **버튼 밖에 둔다** — 안에 넣으면
                `overflow-hidden` 에 잘려서 카드 안에서만 움직인다 */}
            {right && mine && earned > 0 && (
              <span
                aria-hidden="true"
                className="arc-float pointer-events-none absolute left-1/2 top-0 font-mono text-lg font-bold text-ok drop-shadow-[0_1px_2px_rgba(255,255,255,0.9)]"
              >
                +{earned} T
              </span>
            )}
          </li>
        )
      })}
    </ul>
  )
}
