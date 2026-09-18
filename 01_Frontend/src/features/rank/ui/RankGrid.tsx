import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { RankMedal, type MedalRank } from './RankMedal'

/* 순위표 본문.
 *
 *   1~3위   시상권. 한 줄에 셋, 액자로 크게 걸고 메달을 단다
 *   4위부터 목록. 한 줄에 한 점, 칸을 맞춘 표
 *
 * ── 4위 아래는 표다 ──────────────────────────────────────
 *
 * 여섯 칸 격자 → 한 줄에 액자 하나 → 두 줄 순으로 돌아봤다. 전부 **작품을
 * 크게 거는 쪽**으로 풀었는데, 그러면 한 점 보는 데 화면을 다 쓰느라
 * 20등까지 훑는 일이 안 됐다. 시상권과 구분도 안 갔다.
 *
 * 시상권은 **걸어놓고 보는 자리**고 4위 아래는 **훑어 내리는 자리**다.
 * 하는 일이 다르니 모양도 달라야 한다. 표로 세운다 —
 *
 *   순위 · 썸네일 · 작품 번호 · 세는 값 두셋
 *
 * 한 줄이 90px 남짓이라 스무 줄이 한 화면 반에 들어온다.
 *
 * ⚠ 전에 이 줄에서 **일곱 조각**(순위·썸네일·번호·창작자·레이팅·경기·승률)을
 *   걷어낸 적이 있다. 그대로 되돌린 게 아니다 — 창작자는 여전히 없고(다른 탭
 *   얘기다), 세는 값은 그 화면이 **정렬 기준으로 쓰는 것**만 남긴다. 누적은
 *   레이팅·경기·승률, 월별은 표·경기다. 무엇을 셀지는 부르는 쪽이 `stats` 로
 *   정한다 — 여기서 정하면 월별과 누적 중 하나는 반드시 거짓말이 된다.
 *
 * ── 훑다가 눈에 걸리면 크게 본다 ──────────────────────────
 *
 * 썸네일이 96px 이라 그것만으로는 무슨 그림인지 모른다. 사진 위에 올리면
 * **화면 가운데에 크게** 뜬다. 내 작품 목록과 같은 장치다(MyWorksPage).
 *
 * ── 여기까지 두 번 갈아엎었다 ────────────────────────────
 *
 * 처음엔 썸네일을 `transform: scale(6)` 으로 키웠다. **1px 베벨선이 6px
 * 회색 막대**가 됐고(확대는 픽셀을 늘리지 구조를 다시 그리지 않는다),
 * 위쪽 줄에서는 윗동이 **화면 밖으로 넘어가 잘렸다** — 창 밖은 z-index 로
 * 어쩔 수 없다.
 *
 * 다음엔 `fixed` 액자를 썸네일 옆에 세우고 자리를 계산해 넣었다. 안 잘리긴
 * 했는데 **자리 계산이 화면마다 다시 틀어졌다** — 네브바 높이를 실측하고,
 * 위아래를 눌러 담고, 비율까지 풀고, 스크롤하면 닫아야 했다. 장치 하나에
 * 규칙이 넷이었다.
 *
 * 지금은 **가운데에 띄운다.** 지면을 눌러 어둡게 하고 그 위에 한 점만
 * 남긴다. 자리 계산이 없으니 틀어질 데가 없고, `object-contain` 과
 * `max-h/max-w` 가 어떤 비율이든 알아서 담는다. 같은 일을 하는 자리가
 * 두 곳(내 작품·순위표)인데 방식이 달랐던 것도 같이 정리됐다.
 *
 * ⚠ 미리보기는 **네브바보다 위**여야 한다(`--z-peek` 40 > `--z-nav` 30).
 *   지면을 덮는 장치인데 네브바만 남으면 덮다 만 것으로 보인다.
 *
 * ── 액자 안에서 자르지 않는다 ─────────────────────────────
 *
 * 4:3 칸에 `object-contain` 으로 담는다. 세로 작품은 좌우 매트가 넓어질 뿐
 * 잘리지 않는다. SC-04
 */

/** 오른쪽에 세우는 값 한 칸. 무엇을 세는지는 화면마다 다르다 */
export interface RankStat {
  label: string
  value: string
  tone?: 'ok' | 'alert'
}

export interface RankGridItem {
  rank: number
  workId: string
  thumbUrl: string
  width: number
  height: number
  stats?: RankStat[]
}

export function RankGrid({ items }: { items: RankGridItem[] }) {
  if (items.length === 0) return null

  const podium = items.filter((r) => r.rank <= 3)
  const rest = items.filter((r) => r.rank > 3)
  // 칸 이름은 첫 줄에서 가져온다. 줄마다 다를 일이 없다
  const columns = rest[0]?.stats ?? []

  return (
    <div className="space-y-8">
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

      {rest.length > 0 && (
        <div>
          {/* 칸 이름. 숫자가 무엇을 센 것인지 한 번만 적는다 */}
          <div className="flex items-center gap-4 border-b border-line px-1 pb-2 text-xs uppercase text-mute">
            <span className="w-10 shrink-0 text-right">순위</span>
            <span className="w-24 shrink-0">작품</span>
            <span className="min-w-0 flex-1" />
            {columns.map((c) => (
              <span key={c.label} className="hidden w-20 shrink-0 text-right sm:block">
                {c.label}
              </span>
            ))}
          </div>

          <ol className="divide-y divide-line border-b border-line">
            {rest.map((r) => (
              <li key={r.workId}>
                <Link
                  to={to.work(r.workId)}
                  className="group flex items-center gap-4 px-1 py-2 transition-colors hover:bg-sunken"
                >
                  <span className="w-10 shrink-0 text-right font-mono text-base tabular-nums text-ink-2 transition-colors group-hover:text-ink">
                    {r.rank}
                  </span>

                  {/* **그림 위에서만** 크게 띄운다. 줄 전체에 걸었더니 숫자
                      칸을 스쳐도 튀어나왔다. 벗어나면 바로 닫힌다 */}
                  <span className="group/peek relative block w-24 shrink-0">
                    <Plate src={r.thumbUrl} rank={r.rank} width={r.width} height={r.height} />

                    {/* 미리보기. 지면을 눌러 어둡게 하고 그 위에 한 점만 남긴다.
                        마우스를 막아야 한다 — 안 막으면 덮이는 순간 썸네일에서
                        벗어난 것이 되어 닫히고, 닫히면 다시 열려 깜빡인다 */}
                    <span className="pointer-events-none fixed inset-0 z-[var(--z-peek)] hidden items-center justify-center bg-bg/85 p-8 group-hover/peek:flex">
                      <img
                        src={r.thumbUrl}
                        alt=""
                        className="max-h-[82vh] max-w-[82vw] object-contain shadow-[0_20px_60px_rgba(46,37,33,0.35)]"
                      />
                    </span>
                  </span>

                  <span className="min-w-0 flex-1 truncate text-sm text-ink-2 transition-colors group-hover:text-ink">
                    작품 {r.workId}
                  </span>

                  {r.stats?.map((s) => (
                    <span
                      key={s.label}
                      className={[
                        'hidden w-20 shrink-0 text-right font-mono text-sm tabular-nums sm:block',
                        s.tone === 'ok'
                          ? 'text-ok'
                          : s.tone === 'alert'
                            ? 'text-alert'
                            : 'text-ink',
                      ].join(' ')}
                    >
                      {s.value}
                    </span>
                  ))}
                </Link>
              </li>
            ))}
          </ol>
        </div>
      )}
    </div>
  )
}

/** 액자 세 겹 — 몰딩·매트·베벨. 시상권과 목록이 같은 것을 쓴다.
 *
 *  칸은 언제나 4:3 이다. 비율을 작품에 맞추면 줄 높이가 들쭉날쭉해져서
 *  순위표로 안 읽힌다 — 세로 작품은 좌우 매트가 넓어질 뿐 잘리지 않는다 */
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
    <span className="block rounded-[3px] bg-molding p-[2px] shadow-[0_2px_10px_rgba(46,37,33,0.16)] transition-shadow duration-200 group-hover:shadow-[0_10px_30px_rgba(46,37,33,0.28)] group-hover/peek:shadow-[0_10px_30px_rgba(46,37,33,0.28)]">
      <span className="flex aspect-[4/3] w-full items-center justify-center bg-mat p-1.5">
        {/* 베벨 — 매트가 잘린 단면.
            ⚠ **그림과 같은 상자에 그리면 안 된다.** `inset` 그림자를 이 칸에
              걸고 안에 `object-contain` 이미지를 넣었더니, 그림이 닿는 두 변만
              선이 덮여서 **네 변 중 둘만 남았다**. 선을 그림 위에 따로 얹는다 */}
        <span className="relative flex size-full items-center justify-center overflow-hidden">
          <img
            src={src}
            alt={`${rank}위 작품`}
            width={width}
            height={height}
            loading="lazy"
            className="size-full object-contain"
          />
          <span
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 shadow-[inset_0_0_0_1px_rgba(46,37,33,0.16)]"
          />
        </span>
      </span>
    </span>
  )
}
