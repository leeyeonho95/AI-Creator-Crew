/* 사진 보기 넉 장.
 *
 * **사진 전체가 버튼이다.** 옆에 라디오 버튼이나 「이걸 고르기」 버튼을 두면
 * 그 순간 객관식 시험지가 된다. 모서리에 A·B·C·D 만 붙이고 나머지는 사진에
 * 내준다 — 화면에서 제일 큰 비중을 사진이 가져가야 한다.
 *
 * ── 넓은 화면에서는 한 줄 (2026-09-19) ───────────────────
 *
 * 2 × 2 였다. 그런데 넷을 두 줄로 쌓으면 **세로를 두 배로 먹는다.** 세로는
 * 화면이 정해져 있으니 그만큼 한 칸이 작아졌다 — 1440×790 에서 241×152 밖에
 * 안 나왔다. 견주라고 내놓은 그림이 엄지손톱만 했다.
 *
 * 한 줄로 펴면 세로를 한 칸만 쓴다. 남는 세로가 전부 칸 크기로 가서 같은
 * 화면에서 313×235 가 된다. **가로로 넓은 화면을 가로로 쓰는 것뿐이다.**
 *
 * 1280 아래로는 그대로 2 × 2 다. 좁은 화면에서 넷을 한 줄에 세우면 한 칸이
 * 폭에 눌려서 오히려 더 작아진다 — 1024 에서 재보면 한 줄이 228, 두 줄이
 * 371 이다. ⚠ 이 경계는 `GamePromptPage` 의 `ROW_AT` 과 같아야 한다.
 * 갈라지면 폭 계산이 실제 배열과 어긋나서 아래가 잘린다.
 *
 * ── 칸은 4:3, 그림은 채운다 ──────────────────────────────
 *
 * 칸은 넷 다 같은 크기라 크기로 정답을 짐작할 수 없다. 그림은 `cover` 로
 * 칸을 채운다(브리핑).
 *
 * **한 줄일 때는 비율을 안 쓴다** — 판이 높이를 직접 준다(`xl:h-full`).
 * 폭은 지면이 정해버리므로, 비율까지 고정하면 남는 세로가 통째로 빈다.
 * 두 줄일 때만 16:10 이 높이를 정한다.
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
    <ul className="grid grid-cols-2 gap-3 sm:gap-4 xl:h-full xl:grid-cols-4">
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
              {/* 두 줄일 때는 비율이 높이를 정한다. **한 줄일 때는 판이
                  높이를 준다** — 남는 세로를 칸이 받아 간다 */}
              <span className="block aspect-[16/10] w-full xl:aspect-auto xl:h-full">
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
