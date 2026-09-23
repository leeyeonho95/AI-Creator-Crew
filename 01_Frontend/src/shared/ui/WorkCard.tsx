import type { ReactNode } from 'react'
import { TierBadge } from './TierBadge'
import { Rating } from './Rating'
import type { Tier } from '@/shared/lib/rating'

/* 작품 카드.
 *
 * 도메인 타입을 받지 않는다. 원시값만 받는다.
 * Work 객체를 받으면 shared/ui 가 도메인을 알게 되고, 그 순간
 * 갤러리·투표·랭킹·리포트가 같은 컴포넌트를 못 쓰게 된다.
 *
 * **정보 노출은 부르는 쪽이 정한다.** 카드가 스스로 판단하지 않는다.
 * 투표 화면은 창작자도 레이팅도 넘기지 않는다 — 넘길 값 자체가 없다.
 * 서버가 필드를 안 내려주기 때문이다. 명세 §7.1
 */

interface WorkCardProps {
  thumbUrl: string
  /** 원본 크기. 이미지 로드 전에 자리를 잡으려면 반드시 필요하다.
   *  없으면 이미지가 하나씩 도착할 때마다 아래 카드들이 밀려 내려간다. */
  width: number
  height: number
  alt?: string

  /** 넘기면 표시한다. 안 넘기면 없다. */
  rating?: number
  matchCount?: number
  tier?: Tier

  /** 좌하단에 겹쳐 놓을 것. 순위 숫자 같은 것 */
  overlay?: ReactNode
  onClick?: () => void
}

export function WorkCard({
  thumbUrl,
  width,
  height,
  alt = '',
  rating,
  matchCount,
  tier,
  overlay,
  onClick,
}: WorkCardProps) {
  const hasMeta = rating !== undefined || tier !== undefined

  return (
    <figure
      // 바깥 여백을 카드가 갖지 않는다. 간격은 놓는 쪽 격자가 정한다
      className="group relative overflow-hidden rounded-sm bg-surface"
      // 누를 수 있으면 키보드로도 눌려야 한다. div 에 onClick 만 달면 탭으로 도달할 수 없다
      {...(onClick
        ? {
            onClick,
            role: 'button',
            tabIndex: 0,
            onKeyDown: (e: React.KeyboardEvent) => {
              if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault()
                onClick()
              }
            },
          }
        : {})}
    >
      <img
        src={thumbUrl}
        // 작품 자체가 내용이다. alt 를 비우면 접근성 트리에서 통째로 빠진다
        alt={alt}
        width={width}
        height={height}
        loading="lazy"
        decoding="async"
        // 잘라내지 않는다. 규격이 제각각이라 자르면 작품이 상한다. 명세 §7.3
        className="block h-auto w-full"
        style={{ aspectRatio: `${width} / ${height}` }}
      />

      {overlay && <div className="absolute left-2 top-2">{overlay}</div>}

      {hasMeta && (
        <figcaption className="flex items-center gap-2 px-2.5 py-2">
          {tier && <TierBadge tier={tier} />}
          {rating !== undefined && <Rating value={rating} matchCount={matchCount ?? 0} />}
        </figcaption>
      )}
    </figure>
  )
}
