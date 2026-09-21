import { canonicalStyleName, toneOf } from '../model/styleTone'

/* 화풍 견본. 그 화풍이 **쓰는 재료**를 작게 그려 둔다.
 *
 * ── 색만으로는 안 됐다 ───────────────────────────────────
 *
 * 처음엔 단색 네모를 걸었다. 일곱 개가 구분은 됐는데 **어느 색이 어느
 * 화풍인지가 임의**였다 — 픽셀아트가 왜 초록인지 설명할 길이 없으니
 * 결국 글자를 읽어야 했고, 색은 장식이 됐다.
 *
 * 재료를 그린다. 수채는 번지고, 픽셀아트는 격자로 끊기고, 3D 렌더는 빛을
 * 받는다. **보면 아는 것**을 그려야 색이 이름표 노릇을 한다.
 *
 * ⚠ 글자·이모지로 그리지 않는다. 지면 서체에 없는 글리프는 폭 0으로
 *   떨어져서 빈칸이 된다(슬라이드 화살표에서 겪었다). 전부 SVG 다.
 *
 * ⚠ **이름으로 찾는다.** 화풍 목록은 서버가 주고 id 는 시드가 정한다.
 *   모르는 이름은 무늬 없는 단색으로 떨어진다 — 서버 시드가 아직 옛 8종
 *   이라 이 길이 실제로 쓰인다.
 */

/** 견본 하나. 48px 안에서 읽혀야 하므로 획을 굵게 잡는다 */
export function StyleSwatch({ name, className = '' }: { name: string; className?: string }) {
  const tone = toneOf(name)
  const ink = tone.swatch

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
