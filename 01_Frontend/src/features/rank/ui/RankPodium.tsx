import { Link } from 'react-router'
import { Frame } from '@/shared/ui/Frame'
import { to } from '@/shared/config/routes'
import { RankMedal, type MedalRank } from './RankMedal'

/* 상위 3작 — 시상대.
 *
 * **상위 3작만 액자로 크게. 나머지는 표다** — 전부 크게 두면 스크롤만
 * 길어지고 순위가 안 읽힌다.
 *
 * ── 시상대로 세운다 ───────────────────────────────────────
 *
 * 전에는 셋을 같은 크기로 1·2·3 순서대로 늘어놨다. 그러니까 **순위표인데
 * 순위가 안 느껴졌다** — 1등을 알려면 모서리의 작은 숫자를 읽어야 했다.
 *
 *          ① 금
 *    ② 은        ③ 동
 *
 * 1등이 가운데에 제일 크고 높게 선다. 2등이 왼쪽, 3등이 오른쪽이다.
 * **숫자를 읽기 전에 등수가 보인다** — 시상대가 원래 그런 장치다.
 *
 * ⚠ 예전 주석에 「액자 셋이 같은 크기다」라고 적혀 있었다. 그건 액자가
 *   작품 비율을 따라가는 바람에 **세로 작품이 걸린 1위가 3위보다 작아
 *   보이던 것**을 막으려던 규칙이다. 크기 차이를 없애려던 게 아니라
 *   우연한 차이를 없애려던 것이라, 등수대로 일부러 주는 것은 그 규칙과
 *   어긋나지 않는다. 지금도 **작품 비율은 크기에 영향을 못 준다** —
 *   액자 비율은 셋 다 4:3 이고 등수만 폭을 정한다.
 *
 * 크기를 **폭으로만** 준다. 비율이 고정이라 폭이 곧 높이다.
 * 바닥을 맞춰 세우면(items-end) 높낮이가 그대로 시상대가 된다.
 *
 * ── 순서는 눈에만 바꾼다 ──────────────────────────────────
 *
 * DOM 은 1·2·3 그대로 두고 CSS order 로만 자리를 옮긴다. 읽어주는 기계는
 * 1등부터 듣는 게 맞다 — 보이는 대로 2등을 먼저 읽으면 순위가 뒤집힌다.
 *
 * 누적과 월별이 같이 쓴다. **오른쪽 숫자만 다르다** —
 * 누적은 쌓인 레이팅, 월별은 그 달에 받은 표다.
 */

export interface PodiumItem {
  rank: number
  workId: string
  thumbUrl: string
  width: number
  height: number
  creatorNickname: string
  /** 오른쪽에 붙는 값. 부르는 쪽이 이미 다듬어서 넘긴다 */
  value: string
}

/* 등수별 자리. 폭이 곧 높이다(액자 비율 고정).
 *
 * **휴대폰에서는 덜 줄인다.** 장식 액자가 테에 52px 을 쓰는데, 375px 화면에서
 * 한 칸이 101px 이라 3등을 78% 로 줄이면 그림이 27px 밖에 안 남는다.
 * 시상대 모양은 유지하면서 94%·90% 로 완만하게 둔다. */
const PLACE = {
  1: { order: 'order-2', size: 'w-full' },
  2: { order: 'order-1', size: 'w-[94%] sm:w-[86%]' },
  3: { order: 'order-3', size: 'w-[90%] sm:w-[78%]' },
} as const

export function RankPodium({ items }: { items: PodiumItem[] }) {
  if (items.length === 0) return null

  return (
    <ol className="grid grid-cols-3 items-end gap-3">
      {items.map((r) => {
        /* 4위 이하가 실수로 들어와도 화면이 안 깨지게 1등 자리로 떨어뜨린다.
           부르는 쪽이 slice(0,3) 을 하고 있지만 여기서 한 번 더 막는다 */
        const medalRank = (r.rank >= 1 && r.rank <= 3 ? r.rank : 1) as MedalRank
        const place = PLACE[medalRank]

        return (
          <li key={r.workId} className={`flex flex-col items-center ${place.order}`}>
            {/* 액자와 벽 라벨이 같은 폭이어야 한다. 라벨을 칸 폭에 맞추면
                숫자가 옆 액자 아래로 밀려가 누구 것인지 안 보인다 */}
            <Link to={to.work(r.workId)} className={`group block ${place.size}`}>
              <Frame
                size="exhibit"
                className="aspect-[4/3] w-full"
                /* 메달은 액자 **모서리에 걸친다.** 매트 안으로 넣으면 작품
                   여백을 침범해서 액자가 아니라 배지 붙인 사진이 되고,
                   완전히 밖으로 빼면 어느 액자 것인지가 흐려진다 */
                corner={
                  <span className="absolute -left-2 -top-2">
                    <RankMedal rank={medalRank} />
                  </span>
                }
              >
                <img
                  src={r.thumbUrl}
                  alt={`${r.rank}위 작품`}
                  width={r.width}
                  height={r.height}
                  className="size-full object-contain transition duration-200 group-hover:scale-[1.03]"
                />
              </Frame>
              {/* 값은 안 접는다. 좁은 칸에서 「1,59 / 2」로 잘려서 숫자가 깨졌다.
                  자리가 모자라면 접히는 건 창작자 이름 쪽이다 */}
              <div className="mt-2 flex w-full items-baseline gap-2">
                <span className="min-w-0 truncate text-sm text-ink-2">{r.creatorNickname}</span>
                <span className="ml-auto shrink-0 whitespace-nowrap font-mono text-sm tabular-nums text-ink">
                  {r.value}
                </span>
              </div>
            </Link>
          </li>
        )
      })}
    </ol>
  )
}
