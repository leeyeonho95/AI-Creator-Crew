import { Link } from 'react-router'
import { to } from '@/shared/config/routes'
import { TierBadge } from '@/shared/ui/TierBadge'
import type { Tier } from '@/shared/lib/rating'
import { RankPodium } from './RankPodium'

/* 순위표 본문.
 *
 *   1~3위   시상권. 받은 시상대 그림 위에 작품을 올린다 (`RankPodium`)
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
 * 세는 값은 그 화면이 **정렬 기준으로 쓰는 것**만 남긴다. 누적은 레이팅·
 * 경기·승률, 월별은 표·경기다. 무엇을 셀지는 부르는 쪽이 `stats` 로 정한다 —
 * 여기서 정하면 월별과 누적 중 하나는 반드시 거짓말이 된다.
 *
 * ── 창작자를 도로 넣었다 ─────────────────────────────────
 *
 * 한 번 걷어냈던 칸이다. 「창작자 순위는 다른 탭 얘기」라서 뺐는데, 넓은
 * 화면에서 **작품 이름 칸이 912px 를 먹고 그 안에 글자가 60px** 이었다.
 * 간격 문제가 아니라 채울 것이 없는 문제였다.
 *
 * 창작자와 티어는 서버가 이미 한 줄에 실어 보낸다(`RankedWorkResponse`).
 * 작품 순위표에서 누가 그렸는지는 순위를 다투는 정보가 아니라 **그 작품에
 * 딸린 정보**다 — 창작자 탭과 겹치지 않는다.
 *
 * ⚠ 월별 줄에는 `tier` 가 없다(`MonthlyRankRowSchema`). 그래서 둘 다
 *   선택값이고, 없으면 칸 자체를 안 그린다 — 빈 칸을 남기면 서버가 값을
 *   빠뜨린 것처럼 보인다.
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
  /** 작품 이름. 월별·누적 둘 다 서버가 준다 */
  title: string
  thumbUrl: string
  width: number
  height: number
  /** 누구 작품인지. 월별·누적 둘 다 서버가 준다 */
  creator?: { userId: string; nickname: string }
  /** 누적에만 있다. 월별 줄에는 없는 값이다 */
  tier?: Tier
  stats?: RankStat[]
}

export function RankGrid({ items }: { items: RankGridItem[] }) {
  if (items.length === 0) return null

  const podium = items.filter((r) => r.rank <= 3)
  const rest = items.filter((r) => r.rank > 3)
  // 칸 이름은 첫 줄에서 가져온다. 줄마다 다를 일이 없다
  const columns = rest[0]?.stats ?? []
  const named = rest.some((r) => r.creator)
  const tiered = rest.some((r) => r.tier)

  return (
    <div className="space-y-8">
      {podium.length > 0 && (
        <RankPodium
          items={podium}
          plate={(r) => <Plate src={r.thumbUrl} rank={r.rank} width={r.width} height={r.height} />}
        />
      )}

      {rest.length > 0 && (
        <div>
          {/* 칸 이름. 숫자가 무엇을 센 것인지 한 번만 적는다 */}
          <div className="flex items-center gap-4 border-b border-line px-1 pb-2 text-xs uppercase text-mute">
            <span className="w-10 shrink-0 text-right">순위</span>
            <span className="w-24 shrink-0">작품</span>
            <span className="w-40 shrink-0" />
            {named && <span className="hidden min-w-0 flex-1 md:block">창작자</span>}
            {tiered && <span className="hidden w-20 shrink-0 lg:block">티어</span>}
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
                        벗어난 것이 되어 닫히고, 닫히면 다시 열려 깜빡인다.

                        ── 왜 바로 안 켜는가 (2026-09-23 피드백) ──────────────

                        `hidden → flex` 로 두었더니 **지나가기만 해도 켜졌다.**
                        목록을 죽 훑으면 줄마다 지면 전체가 어두워졌다 밝아졌다
                        해서 화면이 점멸했다.

                        **켜는 데만 뜸을 들인다.** 180ms 머물러야 열리니 스쳐
                        지나가는 동안은 아무것도 안 열린다. 끄는 건 120ms 로
                        짧게 — 떠날 때까지 굼뜨면 답답하다.

                        `hidden` 대신 `opacity` 를 쓴다. `display` 는 사이값이
                        없어서 아무리 delay 를 줘도 결국 탁 켜진다. */}
                    <span className="pointer-events-none fixed inset-0 z-[var(--z-peek)] flex items-center justify-center bg-bg/85 p-8 opacity-0 transition-opacity delay-0 duration-120 group-hover/peek:opacity-100 group-hover/peek:delay-[180ms] group-hover/peek:duration-200">
                      <img
                        src={r.thumbUrl}
                        alt=""
                        className="max-h-[82vh] max-w-[82vw] object-contain shadow-[0_20px_60px_rgba(46,37,33,0.35)]"
                      />
                    </span>
                  </span>

                  {/* **폭을 고정한다.** `flex-1` 로 뒀더니 1440px 화면에서
                      이 칸 하나가 912px 를 먹고 안에 글자가 60px 이었다.
                      남는 폭은 창작자 칸이 가져간다 — 이름은 길이가 제각각이라
                      늘어나는 칸이 맞다 */}
                  {/* **번호가 아니라 이름이다.** 「작품 124」는 아무 말도 안 한다 —
                      갤러리는 진작 제목을 쓰고 있었는데 순위표만 번호로 남아 있었다.
                      칸이 좁아 넘치면 `truncate` 가 끊는다 */}
                  <span
                    title={r.title}
                    className="w-40 shrink-0 truncate text-sm text-ink-2 transition-colors group-hover:text-ink"
                  >
                    {r.title}
                  </span>

                  {/* 창작자는 **링크가 아니다.** 줄 전체가 이미 작품으로
                      가는 링크라, 안에 또 링크를 넣으면 겹친다(HTML 이
                      금지한다). 이름만 적고 프로필은 작품 상세에서 연다 */}
                  {named && (
                    <span className="hidden min-w-0 flex-1 truncate text-sm text-ink-2 md:block">
                      {r.creator?.nickname ?? ''}
                    </span>
                  )}

                  {tiered && (
                    <span className="hidden w-20 shrink-0 lg:block">
                      {r.tier && <TierBadge tier={r.tier} />}
                    </span>
                  )}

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
