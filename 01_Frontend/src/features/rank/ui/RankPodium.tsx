import { Link } from 'react-router'
import { Frame } from '@/shared/ui/Frame'
import { to } from '@/shared/config/routes'

/* 상위 3작.
 *
 * **상위 3작만 액자로 크게. 나머지는 표다** — 전부 크게 두면 스크롤만
 * 길어지고 순위가 안 읽힌다.
 *
 * **액자 셋이 같은 크기다.** 전에는 액자가 작품 비율을 따라가서 세로 작품과
 * 가로 작품이 나란히 서면 1위가 3위보다 작아 보였다. 면적을 맞춰도 모양이
 * 다르면 눈에는 크기가 다르게 읽힌다.
 * 대신 안쪽에서 제 비율대로 눕는다 — 자르지 않는다. SC-04
 *
 * 실시간과 월별이 같이 쓴다. **오른쪽 숫자만 다르다** —
 * 실시간은 누적 레이팅, 월별은 그 달에 받은 표다.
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

export function RankPodium({ items }: { items: PodiumItem[] }) {
  if (items.length === 0) return null

  return (
    <ol className="grid grid-cols-3 items-end gap-3">
      {items.map((r) => (
        <li key={r.workId} className="flex flex-col items-center">
          {/* 액자와 벽 라벨이 같은 폭이어야 한다. 라벨을 칸 폭에 맞추면
              숫자가 옆 액자 아래로 밀려가 누구 것인지 안 보인다 */}
          <Link to={to.work(r.workId)} className="group block w-full">
            <Frame
              size="exhibit"
              className="aspect-[4/3] w-full"
              /* 순위는 몰딩 위에 얹는다. 매트에 띄우면 작품 여백을
                 침범해서 액자가 아니라 배지 붙인 사진이 된다 */
              corner={
                <span className="absolute -left-1 -top-1 bg-oak px-2 py-0.5 font-mono text-xs text-light">
                  {r.rank}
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
            <div className="mt-2 flex w-full items-baseline gap-2">
              <span className="truncate text-sm text-ink-2">{r.creatorNickname}</span>
              <span className="ml-auto font-mono text-sm tabular-nums text-ink">{r.value}</span>
            </div>
          </Link>
        </li>
      ))}
    </ol>
  )
}
