/* 순위 메달. 1·2·3 위 액자 왼쪽 위에 하나씩 걸린다.
 *
 * **그림 파일이다.** 처음엔 SVG 로 그렸는데, 받은 시안의 월계관·왕관·별·
 * 금속 질감을 코드로 흉내 내면 원본과 다른 물건이 된다. 그릴 게 아니라
 * 쓰라고 준 그림이다.
 *
 * ── 셋을 같은 크기로 보이게 맞췄다 ────────────────────────
 *
 * 원본 세 장은 여백을 자르고 나서도 비율이 제각각이었다(1.09 / 0.84 / 0.88).
 * 리본이 벌어진 정도가 달라서다. 바깥 상자에 맞춰 넣으면 **금메달만 크고
 * 납작해 보인다.**
 *
 * 그래서 상자가 아니라 **원반 지름**을 기준으로 맞췄다. 원반 중심이 세 장
 * 모두 같은 자리에 오도록 112×132 캔버스에 다시 앉혔다 — 나란히 섰을 때
 * 높이가 안 흔들린다.
 *
 * 화면에서는 28~36px 로 쓴다. 3배로 담아 뒀으므로 고해상도 화면에서도 안 뭉갠다.
 * 원본 1.7~2MB 짜리를 22~24KB 로 줄였다.
 *
 * ⚠ 다시 만들 일이 생기면 **원반 지름을 맞추는 것**을 잊지 말 것.
 *   그냥 리사이즈하면 셋이 다른 크기로 보인다.
 */

import { ASSET } from '@/shared/config/asset'

export type MedalRank = 1 | 2 | 3

const SRC: Record<MedalRank, string> = {
  1: `${ASSET}brand/medal/medal-gold.png`,
  2: `${ASSET}brand/medal/medal-silver.png`,
  3: `${ASSET}brand/medal/medal-bronze.png`,
}

/* 그릴 폭은 CSS 가 정한다 — **화면 크기에 따라 다르다.**
 *
 *   넓은 화면  36px  액자 폭의 12%. 원반 안 무늬까지 읽힌다
 *   휴대폰     28px  액자가 101px 까지 줄어서, 36 이면 36% 를 먹고 매트를 가린다
 *
 * width/height 속성은 **비율을 알려주려고만** 둔다. 이미지가 도착하기 전에
 * 자리를 잡아야 옆 액자가 안 밀린다. 실제 크기는 className 이 덮는다. */
const W = 36
const H = Math.round((W * 132) / 112)

export function RankMedal({ rank }: { rank: MedalRank }) {
  return (
    <img
      src={SRC[rank]}
      /* 등수는 이미 작품 이미지의 alt 에 있다. 여기서 또 읽어주면 두 번 들린다 */
      alt=""
      aria-hidden="true"
      width={W}
      height={H}
      className="h-auto w-7 select-none drop-shadow-[0_1px_2px_rgba(46,37,33,0.35)] sm:w-9"
    />
  )
}
