import type { ReactNode } from 'react'

/* 전시형 골격.
 *
 * 갤러리·랭킹·작품상세·내 작품처럼 **작품이 주인공인 화면**의 뼈대다.
 *
 * PageMast/Band 와 무엇이 다른가 — 저쪽은 머리말·큰 제목·설명 한 문장을 놓고
 * 왼쪽에 라벨 칼럼을 세워 지면을 여유 있게 여는 **문서의 문법**이다.
 * 설정·지갑·멘토처럼 읽는 화면에는 맞다.
 *
 * 갤러리에 쓰면 망가진다. 실제로 망가져 있었다 —
 * 제호(150px) + 찾기 띠(140px) + 분류 띠(150px) 로 상단 440px 을 먹고
 * 작품이 첫 화면 밖으로 밀렸다. 랭킹은 1위 작품의 이름과 레이팅이
 * 화면 아래로 잘려서 **순위표인데 순위가 안 보였다.**
 * 「작품이 주인공」이라고 토큰에 써놓고 구조가 정반대로 하고 있었다.
 *
 * 여기서는 반대로 간다.
 *
 *   제호   한 줄. 제목과 개수뿐. 설명이 필요하면 같은 줄 오른쪽에 작게
 *   도구   한 줄. 스크롤해도 따라온다 — 긴 목록에서 필터가 사라지면
 *          맨 위까지 되돌아가야 한다. 네브바를 고정한 것과 같은 이유다
 *   작품   나머지 전부
 *
 * 둘을 합쳐 100px 안쪽이다. 세로 900px 짜리 창에서도 작품이 첫 화면에 온다.
 */

interface ExhibitHeadProps {
  title: ReactNode
  /** 몇 점이 걸려 있는지. 제목 옆에 작게 붙는다 */
  count?: number
  unit?: string
  /** 화면이 스스로를 설명해야 할 때만. 제목과 **같은 줄**에 놓는다 —
   *  아래로 내리면 그만큼 작품이 밀린다 */
  lead?: ReactNode
  aside?: ReactNode
}

export function ExhibitHead({ title, count, unit = '점', lead, aside }: ExhibitHeadProps) {
  return (
    <header className="flex flex-wrap items-baseline gap-x-4 gap-y-1 pb-3">
      <h1 className="font-display text-2xl leading-tight text-ink sm:text-3xl">{title}</h1>

      {count !== undefined && (
        <span className="font-mono text-sm tabular-nums text-mute">
          {count.toLocaleString()}
          {unit}
        </span>
      )}

      {/* 좁으면 제 줄로 내려가고 넓으면 제목 옆에 붙는다 */}
      {lead && <p className="w-full text-sm text-ink-2 sm:w-auto">{lead}</p>}

      {aside && <div className="ml-auto flex shrink-0 items-baseline gap-3">{aside}</div>}
    </header>
  )
}

/* 도구막대.
 *
 * 필터·탭·정렬이 **한 줄에** 들어간다. 좌측 라벨 칼럼을 쓰지 않는다 —
 * 「찾기」「분류」「방식」 두 글자를 쓰자고 sm:w-32 + gap-8 로 160px 을
 * 34개 화면 내내 버리고 있었다. 1440px 중 11% 다.
 * 무엇을 고르는 칩인지는 칩 자체가 말한다.
 *
 * 네브바 바로 아래에 붙어 따라온다. 네브바가 `--h-nav` 로 높이를 고정하고
 * 있어서 그 값만큼 띄우면 정확히 맞물린다.
 *
 * **배경이 불투명해야 한다.** 반투명이면 아래로 지나가는 작품이 비쳐서
 * 칩 글자가 안 읽힌다. 네브바에서 이미 겪은 것과 같은 문제다.
 */
export function ExhibitBar({
  children,
  lead,
  aside,
}: {
  children: ReactNode
  /** 칩보다 앞에 고정으로 서는 것. 탭처럼 **밀려나면 안 되는 것**만 —
   *  칩 스크롤 상자 밖이라 목록이 길어져도 자리를 지킨다 */
  lead?: ReactNode
  aside?: ReactNode
}) {
  return (
    <div className="sticky top-[var(--h-nav)] z-[var(--z-bar)] -mx-6 border-y border-line bg-bg px-6">
      <div className="flex items-center gap-4 py-2.5">
        {lead && (
          <div className="flex shrink-0 items-center gap-3 border-r border-line pr-4">{lead}</div>
        )}

        {/* 칩이 넘치면 가로로 민다. 줄바꿈시키면 막대 높이가 들쭉날쭉해져서
            아래 작품이 스크롤 중에 위아래로 튄다.

            **여기 안에는 열리는 메뉴를 넣지 않는다.** 스크롤 상자가 세로로도
            잘라서 펼쳐지는 것이 안 보인다 — 네브바 계정 메뉴가 32px 상자에
            잘렸던 것과 같은 사고다. 위아래 여백은 칩의 포커스 링이
            잘리지 않을 만큼만 준다 */}
        <div className="-my-1 flex min-w-0 flex-1 items-center gap-2 overflow-x-auto py-1">
          {children}
        </div>

        {aside && <div className="flex shrink-0 items-center gap-2">{aside}</div>}
      </div>
    </div>
  )
}

/* 도구막대 아래에 조건부로 한 줄 더.
 *
 * 고른 태그나 「함께 쓰인」 제안처럼 **있을 때만 나오는 것**을 담는다.
 * 늘 자리를 차지하면 그만큼 작품이 내려간다. 따라오지 않는다 —
 * 스크롤하면 사라져도 되는 부차적인 줄이다. */
export function ExhibitNote({ children }: { children: ReactNode }) {
  return (
    <div className="flex flex-wrap items-center gap-2 border-b border-line py-2.5">{children}</div>
  )
}
