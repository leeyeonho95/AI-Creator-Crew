import type { Tier } from '@/shared/lib/rating'

/* 티어 뱃지.
 *
 * 티어는 **순서가 있는 값**이라 한 색의 명도 단계로 표현한다.
 * 밝을수록 아래, 어두울수록 위다. 색만 보고도 순서가 읽힌다.
 *
 * 스타일 8종은 서로 우열이 없는 병렬 항목이라 색을 주지 않는다. 명세 §7.3
 */

const LABEL: Record<Tier, string> = {
  BRONZE: '브론즈',
  SILVER: '실버',
  GOLD: '골드',
  PLATINUM: '플래티넘',
  DIAMOND: '다이아',
}

/** 티어 색만 따로 쓰는 곳이 있다 — 작품 상세의 레이팅 숫자 */
export const TIER_TEXT: Record<Tier, string> = {
  BRONZE: 'text-tier-bronze',
  SILVER: 'text-tier-silver',
  GOLD: 'text-tier-gold',
  PLATINUM: 'text-tier-platinum',
  DIAMOND: 'text-tier-diamond',
}

export function TierBadge({ tier }: { tier: Tier }) {
  return (
    <span
      className={`inline-flex items-center border border-line px-2 py-0.5 font-mono text-xs leading-none ${TIER_TEXT[tier]}`}
    >
      {LABEL[tier]}
    </span>
  )
}
