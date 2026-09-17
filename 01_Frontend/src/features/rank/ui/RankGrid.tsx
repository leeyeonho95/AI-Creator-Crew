import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { RankMedal, type MedalRank } from './RankMedal'

/* 순위표 본문.
 *
 *   1~3위   시상권. 한 줄에 셋, 메달이 걸린다
 *   4위부터 목록. 한 줄에 한 점
 *
 * ── 여섯 칸 격자 → 한 줄 목록 → 두 줄 목록 ────────────────
 *
 * 처음엔 4위 아래를 **여섯 칸 격자**로 깔았다. 시상권과 한 벌로 이어지는
 * 건 좋았는데 한 점이 180px 이라 무슨 그림인지 안 보였다.
 *
 * 그래서 **한 줄에 한 점**으로 폈다. 그림은 커졌는데 이번엔 오른쪽
 * 700px 이 통째로 비었다. 그 여백이 아무 일도 안 하면서 목록만 두 배로
 * 길어졌다 — 20점이면 4700px 이다.
 *
 * 지금은 **두 줄**이다. 4·5 / 6·7 로 왼쪽에서 오른쪽으로 읽는다.
 *
 *   빈 데가 없다     액자가 제 열을 채운다(`flex-1`). 고정 폭으로 두면
 *                    열마다 200px 이 또 남아서 같은 문제가 작게 반복된다
 *   길이가 반이다    같은 20점이 2400px 안에 들어온다
 *
 * ⚠ **22rem 을 넘기면 안 된다.** 열을 그냥 채우게 뒀더니 4위 액자가
 *   416px, 1위가 376px 이 됐다 — 순위표에서 4등이 1등보다 컸다.
 *
 * 액자가 열을 거의 채우니 **제자리에서 커질 여유는 없다.** 1.5배로 두고
 * 옆 칸 위로 넘어가게 둔다 — 아랫줄을 덮는 것과 같은 일이고, `z-10` 덕에
 * 커진 쪽이 늘 위에 온다.
 *
 * ── 칸 크기를 고르게 둔다 ─────────────────────────────────
 *
 * 갤러리처럼 비율대로 쌓지 않는다. 갤러리 격자는 `dense` 배치라 뒤 작품이
 * 앞 빈칸으로 끌려 올라오는데, 자리 낭비를 줄이려는 그 장치가 여기서는
 * **순서를 뒤집는다.** 4위 다음 칸이 6위면 순위표가 아니다.
 *
 * 그래서 4:3 칸에 고르게 넣고 `object-contain` 으로 담는다. 세로 작품은
 * 좌우 여백이 넓어질 뿐 잘리지 않는다 — 액자의 매트와 같은 원리다.
 *
 * ── 번호는 밑에, 그림은 올리면 커진다 ─────────────────────
 *
 * 처음엔 메달 자리(모서리)에 검은 숫자 딱지를 붙였다. **딱지가 그림보다
 * 먼저 보였다** — 스무 칸에 검은 점이 스무 개 찍히니 작품이 배경이 됐다.
 * 시상권은 액자 밑 벽 라벨로, 목록은 액자 왼쪽 자리로 내린다.
 *
 * **올리면 그 한 점이 커진다** — 목록을 훑다가 눈에 걸린 것을 그 자리에서
 * 크게 본다. 상세로 들어갔다 뒤로 나오는 왕복이 없다.
 *
 * ⚠ 커지는 그림이 옆·아랫줄을 덮어야 해서 `overflow` 를 막으면 안 되고,
 *   겹칠 때 위로 와야 해서 `z-10` 이 필요하다. 목록은 왼쪽 끝에 붙어
 *   있으니 `origin-left` 로 오른쪽 빈자리를 향해 커진다.
 */

export interface RankGridItem {
  rank: number
  workId: string
  thumbUrl: string
  width: number
  height: number
}

export function RankGrid({ items }: { items: RankGridItem[] }) {
  if (items.length === 0) return null

  const podium = items.filter((r) => r.rank <= 3)
  const rest = items.filter((r) => r.rank > 3)

  return (
    <div className="space-y-6">
      {podium.length > 0 && (
        <ol className="grid grid-cols-1 gap-3 sm:grid-cols-3">
          {podium.map((r, i) => (
            <li key={r.workId} className="min-w-0">
              <Link
                to={to.work(r.workId)}
                className={[
                  'group relative block transition-transform duration-200 ease-out',
                  'hover:z-10 focus-visible:z-10',
                  'hover:scale-[1.12] focus-visible:scale-[1.12]',
                  i === 0 ? 'origin-left' : i === 2 ? 'origin-right' : 'origin-center',
                ].join(' ')}
              >
                <Plate src={r.thumbUrl} rank={r.rank} width={r.width} height={r.height} />

                {/* 메달은 액자 **모서리에 걸친다.** 매트 안으로 넣으면 작품
                    여백을 침범해서 액자가 아니라 배지 붙인 사진이 된다 */}
                <span className="absolute -left-2 -top-2">
                  <RankMedal rank={r.rank as MedalRank} />
                </span>

                <p className="mt-1.5 font-mono text-sm tabular-nums text-ink">{r.rank}위</p>
              </Link>
            </li>
          ))}
        </ol>
      )}

      {/* 4위부터. 두 줄로 나란히 — 오른쪽이 비지 않으면서 길이가 반이 된다 */}
      <ol className="grid border-t border-line sm:grid-cols-2 sm:gap-x-8">
        {rest.map((r) => (
          <li key={r.workId} className="min-w-0 border-b border-line">
            <Link
              to={to.work(r.workId)}
              className="group flex items-center gap-5 py-3 transition-colors hover:bg-sunken"
            >
              {/* 번호가 그림 왼쪽에 선다. 위에 얹으면 그림을 가린다 */}
              <span className="w-12 shrink-0 text-right font-mono text-base tabular-nums text-ink-2 transition-colors group-hover:text-ink">
                {r.rank}
              </span>

              {/* 커진 그림이 아랫줄을 덮어야 해서 z-10. 왼쪽에 붙어 있으니
                  오른쪽으로 자란다 — 1.6배가 제 열 폭 안에서 끝나게 잡았다 */}
              <span className="relative z-0 block min-w-0 max-w-[22rem] flex-1 transition-transform duration-200 ease-out group-hover:z-10 group-hover:scale-[1.5] group-focus-visible:z-10 group-focus-visible:scale-[1.5] [transform-origin:left_center]">
                <Plate src={r.thumbUrl} rank={r.rank} width={r.width} height={r.height} />
              </span>
            </Link>
          </li>
        ))}
      </ol>
    </div>
  )
}

/** 액자 세 겹 — 몰딩·매트·베벨. 시상권과 목록이 같은 것을 쓴다 */
function Plate({
  src,
  rank,
  width,
  height,
}: {
  src: string
  rank: number
  width: number
  height: number
}) {
  return (
    <span className="block rounded-[3px] bg-molding p-[3px] shadow-[0_3px_14px_rgba(46,37,33,0.16)] transition-shadow duration-200 group-hover:shadow-[0_10px_30px_rgba(46,37,33,0.28)]">
      <span className="flex aspect-[4/3] w-full items-center justify-center bg-mat p-2">
        <span className="flex size-full items-center justify-center overflow-hidden shadow-[inset_0_0_0_1px_rgba(46,37,33,0.16)]">
          <img
            src={src}
            alt={`${rank}위 작품`}
            width={width}
            height={height}
            loading="lazy"
            className="size-full object-contain"
          />
        </span>
      </span>
    </span>
  )
}
