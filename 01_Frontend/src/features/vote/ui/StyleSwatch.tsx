import { ASSET } from '@/shared/config/asset'
import { canonicalStyleName, toneOf } from '../model/styleTone'

/* 화풍 견본. 일곱 화풍은 같은 재질의 이모지형 이미지로 보여준다.
 *
 * ── 기호만으로는 안 됐다 ─────────────────────────────────
 *
 * 단색 네모 다음에는 렌즈·붓질·도형을 SVG 로 그렸다. 작게는 잘 읽혔지만
 * 「애니 눈」인지 「눈 아이콘」인지, 「그래픽」인지 「도형」인지가 모호했다.
 * 그래서 화풍마다 가장 익숙한 결과물·도구를 같은 3D 이모지 재질로 만든다.
 * 일러스트는 그림이 완성된 스케치북, 그래픽은 레이아웃이 잡힌 포스터다.
 *
 * ⚠ **이름으로 찾는다.** 화풍 목록은 서버가 주고 id 는 시드가 정한다.
 *   모르는 이름은 기존 SVG 견본으로 떨어진다.
 *
 * ⚠ **열쇠는 서버 이름이다.** 목은 「애니」인데 서버는 「애니메이션풍」이라
 *   목 이름으로 표를 만들면 배포에서 일곱 중 넷이 SVG 로 떨어진다.
 *   색(`toneOf`)이 같은 함정에 빠져 있었고 그래서 배포에서만 회색이었다.
 *   `canonicalStyleName` 으로 옮겨서 찾는다 — 색과 같은 열쇠다.
 *
 * ⚠ **주소는 `ASSET` 으로 시작한다.** dev 배포가 `/dev/` 밑이라 코드에 박힌
 *   `/vote/...` 는 도메인 바로 밑을 부르고 502 로 떨어진다. 실제로 배포에서
 *   견본 일곱이 전부 안 떴다 (2026-09-21).
 */

const STYLE_ICON: Readonly<Record<string, string>> = {
  사실적: `${ASSET}vote/style-icons/realistic.webp`,
  애니메이션풍: `${ASSET}vote/style-icons/anime-v3.webp`,
  일러스트: `${ASSET}vote/style-icons/illustration-v2.webp`,
  '수채·회화': `${ASSET}vote/style-icons/watercolor.webp`,
  '3D 렌더': `${ASSET}vote/style-icons/3d-render.webp`,
  '미니멀·그래픽': `${ASSET}vote/style-icons/graphic-v2.webp`,
  '픽셀 아트': `${ASSET}vote/style-icons/pixel-art.webp`,
}

/** 견본 하나. 48px 안에서 읽혀야 하므로 획을 굵게 잡는다 */
export function StyleSwatch({ name, className = '' }: { name: string; className?: string }) {
  const icon = STYLE_ICON[canonicalStyleName(name)]
  const tone = toneOf(name)
  const ink = tone.swatch

  if (icon) {
    return (
      <span
        aria-hidden="true"
        className={`block bg-contain bg-center bg-no-repeat ${className}`}
        style={{ backgroundImage: `url(${icon})` }}
      />
    )
  }

  return (
    <svg
      viewBox="0 0 48 48"
      className={className}
      aria-hidden="true"
      style={{ backgroundColor: tone.wash }}
    >
      <Texture name={name} ink={ink} />
    </svg>
  )
}

function Texture({ name, ink }: { name: string; ink: string }) {
  /* 색과 **같은 열쇠**로 찾는다. 목 이름과 서버 이름이 넷 다르다 — `styleTone` 참조 */
  switch (canonicalStyleName(name)) {
    /* 사실적 — 렌즈. 이 화풍의 재료는 「재료가 안 보이는 것」이라
       그릴 질감이 없다. 대신 그것을 찍는 도구를 그린다 */
    case '사실적':
      return (
        <>
          <circle cx="24" cy="24" r="14" fill="none" stroke={ink} strokeWidth="3" />
          <circle cx="24" cy="24" r="6" fill={ink} opacity="0.35" />
          <circle cx="19" cy="19" r="2.5" fill="#fff" opacity="0.9" />
        </>
      )

    /* 애니 — 셀 채색. 평평한 색면을 굵은 윤곽선이 가둔다 */
    case '애니메이션풍':
      return (
        <>
          <path d="M10 30 L24 12 L38 30 Z" fill={ink} opacity="0.35" />
          <path
            d="M10 30 L24 12 L38 30 Z"
            fill="none"
            stroke={ink}
            strokeWidth="3.5"
            strokeLinejoin="round"
          />
          <path d="M24 12 L24 30" stroke={ink} strokeWidth="2.5" />
        </>
      )

    /* 일러스트 — 붓질 한 획. 시작은 가늘고 끝은 눌린다 */
    case '일러스트':
      return (
        <>
          <path
            d="M9 34 C18 14, 30 12, 39 16"
            fill="none"
            stroke={ink}
            strokeWidth="7"
            strokeLinecap="round"
            opacity="0.35"
          />
          <path
            d="M9 34 C18 14, 30 12, 39 16"
            fill="none"
            stroke={ink}
            strokeWidth="3"
            strokeLinecap="round"
          />
        </>
      )

    /* 수채화 — 번짐. 경계가 없고 겹친 데가 진해진다 */
    case '수채·회화':
      return (
        <>
          <circle cx="19" cy="21" r="11" fill={ink} opacity="0.3" />
          <circle cx="29" cy="27" r="10" fill={ink} opacity="0.3" />
          <circle cx="24" cy="24" r="6" fill={ink} opacity="0.3" />
        </>
      )

    /* 3D 렌더 — 빛을 받는 구. 이 화풍에만 광원이 있다 */
    case '3D 렌더':
      return (
        <>
          <circle cx="24" cy="25" r="14" fill={ink} opacity="0.45" />
          <path d="M24 11 A14 14 0 0 1 36 32 A18 18 0 0 0 24 11 Z" fill={ink} opacity="0.35" />
          <ellipse cx="19" cy="18" rx="4.5" ry="3" fill="#fff" opacity="0.85" />
          <ellipse cx="24" cy="41" rx="12" ry="2.5" fill={ink} opacity="0.2" />
        </>
      )

    /* 그래픽 — 인쇄 망점과 도형. 손이 아니라 판이 찍는다 */
    case '미니멀·그래픽':
      return (
        <>
          <rect x="8" y="8" width="15" height="15" fill={ink} opacity="0.5" />
          <circle cx="33" cy="15" r="7.5" fill={ink} opacity="0.35" />
          {[0, 1, 2, 3].map((r) =>
            [0, 1, 2, 3].map((c) => (
              <circle key={`${r}-${c}`} cx={11 + c * 8} cy={31 + r * 4} r={1.6} fill={ink} />
            )),
          )}
        </>
      )

    /* 픽셀아트 — 격자. 곡선이 없고 계단으로 내려간다 */
    case '픽셀 아트':
      return (
        <>
          {[
            [16, 10],
            [22, 10],
            [10, 16],
            [16, 16],
            [22, 16],
            [28, 16],
            [16, 22],
            [22, 22],
            [28, 22],
            [10, 28],
            [22, 28],
            [28, 28],
            [16, 34],
            [28, 34],
          ].map(([x, y]) => (
            <rect key={`${x}-${y}`} x={x} y={y} width="6" height="6" fill={ink} />
          ))}
        </>
      )

    /* 모르는 이름. 서버 시드가 바뀌기 전까지 옛 8종이 여기로 온다 */
    default:
      return <rect x="10" y="10" width="28" height="28" fill={ink} opacity="0.45" />
  }
}
