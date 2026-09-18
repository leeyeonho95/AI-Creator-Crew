import { useCallback, useEffect, useState } from 'react'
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
 * 큰 액자가 옆에 뜬다. 사진에서 벗어나면 사라진다.
 *
 * ── `scale()` 로 키우다가 걷어냈다 ────────────────────────
 *
 * 처음엔 썸네일 자체를 `transform: scale(6)` 으로 키웠다. 두 가지가 깨졌다.
 *
 *   **1px 선이 6px 이 된다.** 액자 베벨은 1px 헤어라인인데 같이 6배가 돼서
 *   회색 막대가 됐다. 매트 금테도 두꺼워졌다. 확대는 픽셀을 늘리지 구조를
 *   다시 그리지 않는다.
 *
 *   **화면 밖을 못 자른다.** 줄 한가운데를 기준으로 위아래로 자라는데,
 *   위쪽 줄에서는 윗동이 화면 위로 넘어가 통째로 잘렸다. z-index 를 올려도
 *   소용없다 — 창 밖은 그릴 데가 없다.
 *
 * 그래서 **제 크기로 따로 띄운다.** `position: fixed` 액자를 하나 두고
 * 자리를 계산해서 넣는다. 선은 1px 그대로고, 위아래를 화면 안으로 눌러
 * 담으므로 잘릴 일이 없다. 화면이 낮으면 액자가 그만큼 작아진다.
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

/** 띄워 놓은 큰 액자. 자리와 크기는 올린 썸네일에서 계산한다 */
interface Peek {
  item: RankGridItem
  top: number
  left: number
  width: number
  /** 액자 비율. 목록 칸과 달리 **작품을 따라간다** */
  ratio: number
}

/** 큰 액자의 최대 폭. 이보다 크면 목록이 아니라 상세 화면이 된다 */
const PEEK_MAX_W = 560
/** 화면 위아래로 남겨둘 자리. 네브바 높이는 실측한다 */
const PEEK_GUTTER = 12
/** 몰딩 두께(`p-[2px]` 양쪽). **비율은 몰딩 안쪽 칸에 걸린다** —
 *  `aspect-ratio` 는 테두리 상자 기준이라 매트는 그 안에서 같이 줄어든다.
 *  ⚠ Plate 의 `p-[2px]` 를 고치면 여기도 같이 고친다 */
const PEEK_MOLDING = 4
/** 비율 안전장치. 서버가 이상한 값을 줘도 액자가 실처럼 얇아지지 않게 */
const RATIO_MIN = 0.4
const RATIO_MAX = 3

export function RankGrid({ items }: { items: RankGridItem[] }) {
  const [peek, setPeek] = useState<Peek | null>(null)
  const close = useCallback(() => setPeek(null), [])

  /* 스크롤하면 닫는다. 자리를 한 번 계산해서 고정해 두기 때문에, 화면이
     움직이면 액자만 제자리에 남아 엉뚱한 줄을 가리킨다 */
  useEffect(() => {
    if (!peek) return
    window.addEventListener('scroll', close, { passive: true })
    window.addEventListener('resize', close)
    return () => {
      window.removeEventListener('scroll', close)
      window.removeEventListener('resize', close)
    }
  }, [peek, close])

  /* 썸네일 옆에 세우되 **화면 안으로 눌러 담는다.**
     위로는 네브바 아래까지, 아래로는 화면 끝까지. 그래도 모자라면 액자를
     줄인다 — 잘라서 보여주느니 작게 보여주는 게 낫다.

     **액자 비율은 작품을 따라간다.** 목록 칸은 4:3 으로 고르게 두지만(줄이
     들쭉날쭉하면 순위표가 아니다) 크게 볼 때까지 4:3 이면 세로 작품이 액자
     안에서 쪼그라든다 — 0.56 짜리는 544px 칸 안에 227px 로 들어가서, 크게
     보라고 띄운 액자의 절반이 빈 매트였다. 크게 보는 자리에서는 작품이
     정한다 */
  const open =
    (item: RankGridItem) =>
    (e: { currentTarget: HTMLElement }): void => {
      const box = e.currentTarget.getBoundingClientRect()
      const navBottom = document.querySelector('nav')?.getBoundingClientRect().bottom ?? 0
      const roomY = window.innerHeight - navBottom - PEEK_GUTTER * 2
      const roomX = window.innerWidth - box.left - PEEK_GUTTER

      const ratio = clampRatio(item.width, item.height)

      /* 실제로 그려질 식 그대로 푼다 —
           height = 몰딩 + (width − 몰딩) ÷ 비율
         바깥 치수로 어림하면 세로로 길수록 어긋나서, 클램프가 몇 px 씩
         빗나가고 결국 아래가 잘린다 */
      const capW = Math.min(PEEK_MAX_W, roomX)
      const width = Math.max(200, Math.min(capW, PEEK_MOLDING + (roomY - PEEK_MOLDING) * ratio))
      const height = PEEK_MOLDING + (width - PEEK_MOLDING) / ratio

      const wanted = box.top + box.height / 2 - height / 2
      const top = Math.min(
        Math.max(wanted, navBottom + PEEK_GUTTER),
        window.innerHeight - height - PEEK_GUTTER,
      )

      setPeek({ item, top, left: box.left, width, ratio })
    }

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

                  {/* **그림 위에서만** 큰 액자를 띄운다. 줄 전체에 걸었더니
                      숫자 칸을 스쳐도 튀어나왔다. 벗어나면 바로 닫힌다 */}
                  <span
                    className="block w-24 shrink-0"
                    onMouseEnter={open(r)}
                    onMouseLeave={close}
                    onFocus={open(r)}
                    onBlur={close}
                  >
                    <Plate src={r.thumbUrl} rank={r.rank} width={r.width} height={r.height} />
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

      {/* 띄운 액자. 마우스를 안 받는다 — 받으면 썸네일에서 벗어난 것이 되어
          바로 닫히고, 닫히면 다시 열리는 깜빡임이 생긴다 */}
      {peek && (
        <div
          aria-hidden="true"
          className="pointer-events-none fixed z-[var(--z-peek)]"
          style={{ top: peek.top, left: peek.left, width: peek.width }}
        >
          <Plate
            src={peek.item.thumbUrl}
            rank={peek.item.rank}
            width={peek.item.width}
            height={peek.item.height}
            ratio={peek.ratio}
          />
        </div>
      )}
    </div>
  )
}

/** 서버 값이 비었거나 이상해도 액자가 실처럼 얇아지지 않게 가둔다 */
function clampRatio(w: number, h: number): number {
  if (!w || !h) return 4 / 3
  return Math.min(RATIO_MAX, Math.max(RATIO_MIN, w / h))
}

/** 액자 세 겹 — 몰딩·매트·베벨. 시상권과 목록이 같은 것을 쓴다.
 *
 *  `ratio` 를 안 주면 4:3 이다. 목록과 시상권은 칸이 고르게 보여야 해서
 *  그대로 두고, 크게 띄우는 액자만 작품 비율을 넘긴다 */
function Plate({
  src,
  rank,
  width,
  height,
  ratio,
}: {
  src: string
  rank: number
  width: number
  height: number
  ratio?: number
}) {
  return (
    <span className="block rounded-[3px] bg-molding p-[2px] shadow-[0_2px_10px_rgba(46,37,33,0.16)] transition-shadow duration-200 group-hover:shadow-[0_10px_30px_rgba(46,37,33,0.28)] group-hover/peek:shadow-[0_10px_30px_rgba(46,37,33,0.28)]">
      <span
        className="flex w-full items-center justify-center bg-mat p-1.5"
        style={{ aspectRatio: ratio ?? 4 / 3 }}
      >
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
