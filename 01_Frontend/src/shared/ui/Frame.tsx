import type { CSSProperties, ReactNode } from 'react'

/* 액자.
 *
 * **작품 크기를 네 가지로 못 박는다.** 이미지를 다루는 사이트인데 화면마다
 * 크기가 제각각이라 아무것도 강조되지 않았다. 이름을 붙여 두면 새 화면을
 * 만들 때도 안 흔들린다.
 *
 *   wall     한 점을 크게 — 투표·게임·작품 상세
 *   exhibit  격자 한 칸 — 갤러리
 *   plate    목록 한 줄 — 랭킹·멘토 대표작·검수 목록
 *   index    아주 작게 — 칩·아바타·첨부
 *
 * **매트가 모양 차이를 먹는다.** 미술관은 크기가 다른 그림을 걸 때 액자
 * 바깥 치수를 맞추고 안쪽 여백(매트)으로 차이를 흡수한다. 그래서 벽에
 * 걸린 것들이 나란히 보인다.
 *
 * 투표가 딱 이 문제였다 — 세로 한 장과 가로 한 장을 면적만 맞춰 놓으니
 * **공정하긴 한데 나란히 안 보였다.** 액자 바깥을 맞추면 둘 다 해결된다.
 */

export type FrameSize = 'wall' | 'exhibit' | 'plate' | 'index'

/** plate·index 는 고정 치수다. wall·exhibit 는 쓰는 쪽이 잰 값을 넘긴다 */
const FIXED: Partial<Record<FrameSize, number>> = {
  plate: 72,
  index: 40,
}

interface FrameProps {
  size: FrameSize
  /** wall·exhibit 에서 바깥 치수를 직접 줄 때 */
  width?: number
  height?: number
  /** 걸린 작품. 없으면 빈 액자 */
  children?: ReactNode
  /** 이긴 쪽·고른 쪽에 빛이 떨어진다 */
  lit?: boolean
  /** 진 쪽은 물러난다 */
  dimmed?: boolean
  className?: string
  style?: CSSProperties
}

export function Frame({
  size,
  width,
  height,
  children,
  lit,
  dimmed,
  className = '',
  style,
}: FrameProps) {
  const fixed = FIXED[size]
  const box: CSSProperties = fixed ? { width: fixed, height: fixed } : { width, height }

  return (
    <div
      className={[
        'relative flex items-center justify-center overflow-hidden bg-surface',
        // 액자선. 벽에 걸린 것처럼 아주 옅은 그림자를 깐다
        'rounded-sm ring-1 ring-line-2',
        size === 'wall' || size === 'exhibit' ? 'shadow-[0_2px_10px_rgba(46,37,33,0.07)]' : '',
        'transition-[opacity,box-shadow,transform] duration-200 ease-out',
        lit ? 'ring-oak shadow-[0_6px_24px_rgba(242,217,160,0.55)]' : '',
        dimmed ? 'opacity-45' : 'opacity-100',
        className,
      ].join(' ')}
      style={{ ...box, ...style }}
    >
      {children}

      {/* 조명. 로고의 문에서 쏟아지던 그 빛이다 —
          고른 것 위로 위에서 아래로 내려앉는다 */}
      {lit && (
        <span
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-gradient-to-b from-light/60 to-transparent"
        />
      )}
    </div>
  )
}
