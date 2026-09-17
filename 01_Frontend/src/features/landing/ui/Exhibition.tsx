import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { Frame } from '@/shared/ui/Frame'
import { TierBadge } from '@/shared/ui/TierBadge'
import { to } from '@/shared/config/routes'
import type { RankRow } from '@/shared/api/schema'

/* 이번 주 전시.
 *
 * **한 점씩 천천히 넘긴다.** 격자로 다섯 장을 깔면 갤러리와 똑같아지고,
 * 처음 온 사람은 어디를 봐야 할지 모른다. 미술관은 한 점 앞에 서게 만든다.
 *
 * **벽 라벨이 이 화면의 구조다.** 미술관은 작품 옆에 작은 판을 붙인다 —
 * 제목, 작가, 재료, 연도. 우리 것으로 옮기면 작품 번호·창작자·레이팅·경기 수다.
 * 그게 곧 「이 숫자는 어디서 나왔나」에 대한 답이라 장식이 아니다.
 */

/** 한 점을 보는 시간. 짧으면 훑게 되고, 길면 멈춘 화면으로 보인다 */
const DWELL_MS = 5200

export function Exhibition({ works }: { works: RankRow[] }) {
  const [at, setAt] = useState(0)
  // 사람이 직접 넘기면 자동 순환을 멈춘다. 보던 것을 뺏지 않는다
  const [held, setHeld] = useState(false)

  useEffect(() => {
    if (held || works.length < 2) return
    const id = window.setInterval(() => setAt((i) => (i + 1) % works.length), DWELL_MS)
    return () => clearInterval(id)
  }, [held, works.length])

  if (works.length === 0) return null

  const work = works[Math.min(at, works.length - 1)]!

  return (
    <section className="space-y-5">
      <div className="flex items-baseline gap-3">
        <h2 className="text-xl text-ink">이번 주 전시</h2>
        <p className="text-sm text-ink-2">블라인드 평가에서 가장 높이 오른 작품들</p>
      </div>

      <div className="grid gap-6 lg:grid-cols-[1fr_17rem]">
        {/* 걸린 작품 한 점 */}
        <Link
          to={to.work(work.workId)}
          className="group block"
          onMouseEnter={() => setHeld(true)}
          onMouseLeave={() => setHeld(false)}
        >
          {/* 한 화면에 담는다. 4:3 을 그대로 두면 넓은 화면에서 벽 하나가
              화면을 넘어가서 아래 라벨도 안 보인다 */}
          <Frame size="wall" className="aspect-[4/3] max-h-[60vh] w-full">
            {works.map((w, i) => (
              <img
                key={w.workId}
                src={w.thumbUrl}
                alt={i === at ? `${w.rank}위 작품` : ''}
                aria-hidden={i !== at}
                className="absolute inset-0 size-full object-contain p-3 transition-opacity duration-[900ms] ease-in-out"
                style={{ opacity: i === at ? 1 : 0 }}
              />
            ))}
          </Frame>
        </Link>

        {/* 벽 라벨 */}
        <div className="flex flex-col gap-4">
          <div className="space-y-3 border-l-2 border-oak bg-surface px-5 py-4">
            <p className="font-mono text-xs text-mute">{work.rank}위 · 이번 주</p>

            <div className="space-y-1">
              <p className="font-display text-lg text-ink">작품 {work.workId}</p>
              <div className="flex items-center gap-2">
                <span className="text-sm text-ink-2">{work.creator.nickname}</span>
                <TierBadge tier={work.tier} />
              </div>
            </div>

            {/* 숫자가 곧 근거다. 레이팅만 크게 쓰면 어디서 나온 값인지 모른다 */}
            <dl className="space-y-1 border-t border-line pt-3">
              <Row k="레이팅" v={work.rating.toLocaleString()} />
              <Row k="경기" v={`${work.matchCount}회`} />
              {work.winRate !== null && <Row k="승률" v={`${Math.round(work.winRate * 100)}%`} />}
            </dl>
          </div>

          {/* 지금 몇 번째 점 앞에 서 있는가 */}
          <div className="flex gap-1.5">
            {works.map((w, i) => (
              <button
                key={w.workId}
                type="button"
                onClick={() => {
                  setAt(i)
                  setHeld(true)
                }}
                aria-label={`${w.rank}위 작품 보기`}
                aria-current={i === at}
                className={`h-1 flex-1 rounded-full transition-colors duration-300 ${
                  i === at ? 'bg-oak' : 'bg-line-2 hover:bg-ink-2'
                }`}
              />
            ))}
          </div>
        </div>
      </div>
    </section>
  )
}

function Row({ k, v }: { k: string; v: string }) {
  return (
    <div className="flex justify-between gap-3">
      <dt className="text-xs text-mute">{k}</dt>
      <dd className="font-mono text-sm tabular-nums text-ink">{v}</dd>
    </div>
  )
}
