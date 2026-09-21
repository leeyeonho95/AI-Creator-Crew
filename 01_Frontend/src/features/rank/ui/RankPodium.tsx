import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { RankMedal, type MedalRank } from './RankMedal'
import type { RankGridItem } from './RankGrid'
import { ASSET } from '@/shared/config/asset'

/* 1·2·3 위 시상대.
 *
 * **단상은 그림 파일이다.** 메달과 같은 판단이다 — 금속 광택·월계관·왕관을
 * 코드로 흉내 내면 받은 시안과 다른 물건이 된다. 받은 그림을 쓰고 그 위에
 * 작품만 얹는다. 등수 숫자도 단상에 이미 찍혀 있어서 따로 안 적는다.
 *
 * ── 좌표는 그림에서 실측한 값이다 ─────────────────────────
 *
 * 원본에서 투명한 가장자리를 잘라 2042×350 으로 만들고, 단 세 개의 **윗면 y**
 * 와 **가로 중심·폭**을 픽셀로 쟀다. 전부 백분율이라 그림이 어떤 크기로
 * 늘어나도 같은 자리에 붙는다.
 *
 *   `<img>` 가 `w-full` 이라 높이는 폭/5.834 로 따라온다. 액자는 그 상자에
 *   `absolute` 로 걸고 `bottom` 을 윗면 위치로 준다 — `bottom: %` 는 상자
 *   높이 기준이므로 그림과 같이 움직인다.
 *
 * ⚠ 그림을 다시 만들면 **이 표를 다시 재야 한다.** 여백이 1px 만 달라져도
 *   액자가 단 밖으로 나간다. 재는 법 — 알파·밝기로 윤곽을 잡고 열마다 맨 위
 *   픽셀을 훑으면 계단 세 칸의 윗면 y 가 그대로 나온다.
 *
 * ── 좁은 화면에서는 단상을 접는다 ─────────────────────────
 *
 * 폭이 640px 아래면 단 하나가 200px 이 안 된다. 그 안의 액자는 무슨 그림인지
 * 안 보이고 단상만 남는다. 거기서는 세로로 쌓고 메달을 단다.
 *
 * ⚠ **줄을 두 벌 그리지 않는다.** 처음엔 단상용과 세로용을 따로 뒀는데,
 *   `hidden` 은 DOM 에서 지우는 게 아니라서 위 세 작품의 `<img>` 가 문서에
 *   두 번씩 들어갔다. 한 벌만 그리고 **자리 잡는 방식만** 바꾼다 —
 *   좁으면 흐름대로, 넓으면 `absolute`.
 *
 * 그래서 DOM 순서는 1·2·3 이다. 화면에서 2·1·3 으로 보이는 것은 `left` 가
 * 정한다 — 읽어주는 기계와 탭 순서는 등수대로 간다.
 */

/* 단 하나. 원본 2042×350(가로세로 5.834) 기준이고 전부 % 다.
 *
 * 폭은 **보이는 만큼**이다. 2위와 3위는 1위 뒤로 일부가 가려져 있어서, 안
 * 가려진 구간의 한가운데에 액자를 세운다 — 가려진 데까지 쳐서 중심을 잡으면
 * 액자가 1위 쪽으로 쏠린다 */
const STEP: Record<number, { cx: number; w: number; top: number }> = {
  1: { cx: 50.29, w: 33.5, top: 0 },
  2: { cx: 17.26, w: 31.98, top: 23.14 },
  3: { cx: 83.06, w: 31.44, top: 33.14 },
}

/* 액자는 단보다 **좁아야** 올라선 것으로 보인다. 단 폭에 곱한다.
 *
 * 1위만 비율을 키웠다. 단 폭 차이가 33.5 대 31.2 로 7% 뿐이라 같은 비율을
 * 주면 셋이 거의 같은 크기로 보여서 가운데가 1등으로 안 읽힌다.
 *
 * 0.84 로 뒀더니 옆 단까지 덮었다 — 단 셋이 서로 붙어 있는 그림이라
 * 84% 면 액자끼리 맞닿는다. 단의 앞코가 보일 만큼 줄인다 */
const FIT: Record<number, number> = { 1: 0.8, 2: 0.74, 3: 0.74 }

/* 액자가 그림 위로 삐져나가는 만큼 자리를 미리 비운다.
   1위 액자 폭 = 33.5% × 0.8 = 26.8%, 4:3 이라 높이는 그 3/4 = 20.1%.
   `padding-top: %` 는 **폭 기준**이라 그림과 같은 비율로 늘고 준다 */
const HEADROOM = 'sm:pt-[21%]'

export function RankPodium({
  items,
  plate,
}: {
  items: RankGridItem[]
  /** 액자는 목록과 같은 것을 쓴다. 두 벌로 나뉘면 한쪽만 고쳐진다 */
  plate: (item: RankGridItem) => React.ReactNode
}) {
  const top = [...items].sort((a, b) => a.rank - b.rank)

  return (
    <div className={HEADROOM}>
      <div className="relative">
        <img
          src={`${ASSET}brand/rank/podium.webp`}
          alt=""
          aria-hidden="true"
          width={2042}
          height={350}
          className="hidden w-full select-none sm:block"
        />

        <ol className="space-y-3 sm:space-y-0">
          {top.map((item) => {
            const step = STEP[item.rank]
            if (!step) return null
            return (
              <li
                key={item.workId}
                className="relative sm:absolute sm:bottom-[var(--step-y)] sm:left-[var(--step-x)] sm:w-[var(--step-w)] sm:-translate-x-1/2"
                style={
                  {
                    '--step-x': `${step.cx}%`,
                    '--step-w': `${step.w * FIT[item.rank]!}%`,
                    // 윗면 y 를 그림 아래에서부터의 거리로 뒤집는다
                    '--step-y': `${100 - step.top}%`,
                  } as React.CSSProperties
                }
              >
                <Link
                  to={to.work(item.workId)}
                  className="group block origin-bottom transition-transform duration-200 ease-out hover:scale-[1.06] focus-visible:scale-[1.06]"
                >
                  {plate(item)}

                  {/* 메달은 액자 **모서리에 걸친다** — 매트 안으로 넣으면 작품
                      여백을 침범해서 액자가 아니라 배지 붙인 사진이 된다.

                      단에도 1·2·3 이 찍혀 있어서 한때 넓은 화면에서는 뺐는데,
                      **숫자는 자리를 알려주고 메달은 상을 알려준다.** 시상권을
                      걸어놓고 보는 자리로 만드는 것이 메달 쪽이라 다시 넣었다.
                      글자로 겹쳐 적는 「1위」만 단상이 대신한다 */}
                  <span className="absolute -left-2 -top-2">
                    <RankMedal rank={item.rank as MedalRank} />
                  </span>
                  <p className="mt-1.5 font-mono text-sm tabular-nums text-ink sm:hidden">
                    {item.rank}위
                  </p>
                </Link>
              </li>
            )
          })}
        </ol>
      </div>
    </div>
  )
}
