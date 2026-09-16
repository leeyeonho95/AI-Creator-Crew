import type { ReactNode } from 'react'

/* 페이지 제호.
 *
 * **모든 화면이 같은 방식으로 시작한다.** 작은 머리말 한 줄, 큰 명조 제목,
 * 오른쪽에 그 화면의 숫자나 도구. 그 아래를 가로줄 하나가 닫는다.
 *
 * 브랜드 사이트가 화면마다 달라 보이지 않는 이유가 이것이다 —
 * 내용이 뭐든 지면이 열리는 방식이 같다. 카드나 상자를 쓰지 않고
 * 가로줄만으로 띠를 나누면 화면이 인쇄물처럼 읽힌다.
 *
 * 제목을 왼쪽 끝에 붙이고 가운데 정렬을 쓰지 않는다. 가운데로 모으면
 * 줄이 어디서 시작하는지가 흐려져서 띠가 안 보인다.
 */
interface PageMastProps {
  /** 작은 머리말. 이 화면이 무엇의 갈래인지 — 없으면 생략된다 */
  eyebrow?: ReactNode
  title: ReactNode
  /** 제목 아래 한 문장. 화면이 스스로를 설명해야 할 때만 */
  lead?: ReactNode
  /** 제목 줄 오른쪽 끝. 개수·정렬·버튼 같은 것 */
  aside?: ReactNode
}

export function PageMast({ eyebrow, title, lead, aside }: PageMastProps) {
  return (
    <header className="border-b border-line pb-5">
      {eyebrow && <p className="mb-2 text-xs uppercase text-ink-2">{eyebrow}</p>}

      <div className="flex flex-wrap items-baseline justify-between gap-x-6 gap-y-2">
        <h1 className="font-display text-3xl leading-tight text-ink sm:text-4xl">{title}</h1>
        {aside && <div className="flex items-baseline gap-3">{aside}</div>}
      </div>

      {lead && <p className="mt-3 max-w-xl text-sm leading-relaxed text-ink-2">{lead}</p>}
    </header>
  )
}

/* 띠 하나. 제호 아래의 내용을 가로줄로 나눈다.
 *
 * 머리말을 왼쪽에 세로로 세우고 내용을 오른쪽에 두면 목차처럼 읽힌다.
 * 좁아지면 위아래로 접는다 — 칸을 버리지 않는다. */
export function Band({
  label,
  children,
  aside,
}: {
  label?: ReactNode
  children: ReactNode
  aside?: ReactNode
}) {
  return (
    <section className="border-b border-line py-6 last:border-0">
      <div className="flex flex-col gap-3 sm:flex-row sm:gap-8">
        {label && <p className="shrink-0 pt-1 text-xs uppercase text-ink-2 sm:w-32">{label}</p>}
        <div className="min-w-0 flex-1">{children}</div>
        {aside && <div className="shrink-0">{aside}</div>}
      </div>
    </section>
  )
}
