/* 번호 페이지.
 *
 * **커서 목록에는 못 쓴다.** 커서는 「다음」만 알아서 5페이지로 건너뛸 수
 * 없다. 갤러리·랭킹처럼 남이 계속 올리는 목록은 커서가 맞고, 내 작품처럼
 * 내가 올린 것만 있는 목록은 번호가 맞다.
 *
 * 페이지가 많아도 버튼을 다 그리지 않는다. 현재 쪽 주변만 보여준다.
 */

import { pageWindow } from '@/shared/lib/pageWindow'

interface PaginationProps {
  /** 1 부터 */
  page: number
  total: number
  size: number
  onChange: (page: number) => void
}

export function Pagination({ page, total, size, onChange }: PaginationProps) {
  const last = Math.max(1, Math.ceil(total / size))
  // 한 쪽에 다 들어가면 페이저가 필요 없다
  if (last <= 1) return null

  const pages = pageWindow(page, last)

  return (
    <nav className="flex items-center justify-center gap-1" aria-label="페이지">
      <Arrow dir="prev" disabled={page <= 1} onClick={() => onChange(page - 1)} />

      {/* 창이 1쪽을 안 덮으면 첫 쪽으로 가는 길을 따로 둔다 */}
      {pages[0]! > 1 && (
        <>
          <Num n={1} current={page} onClick={onChange} />
          {pages[0]! > 2 && <Gap />}
        </>
      )}

      {pages.map((n) => (
        <Num key={n} n={n} current={page} onClick={onChange} />
      ))}

      {pages[pages.length - 1]! < last && (
        <>
          {pages[pages.length - 1]! < last - 1 && <Gap />}
          <Num n={last} current={page} onClick={onChange} />
        </>
      )}

      <Arrow dir="next" disabled={page >= last} onClick={() => onChange(page + 1)} />
    </nav>
  )
}

function Num({
  n,
  current,
  onClick,
}: {
  n: number
  current: number
  onClick: (p: number) => void
}) {
  const on = n === current
  return (
    <button
      type="button"
      onClick={() => onClick(n)}
      aria-current={on ? 'page' : undefined}
      aria-label={`${n}쪽`}
      className={[
        'size-8 rounded-sm font-mono text-sm tabular-nums transition',
        on
          ? 'bg-accent text-accent-fg'
          : 'border border-line-2 bg-surface text-ink-2 hover:border-ink-2 hover:text-ink',
      ].join(' ')}
    >
      {n}
    </button>
  )
}

function Gap() {
  return <span className="px-1 text-mute">…</span>
}

function Arrow({
  dir,
  disabled,
  onClick,
}: {
  dir: 'prev' | 'next'
  disabled: boolean
  onClick: () => void
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      aria-label={dir === 'prev' ? '이전 쪽' : '다음 쪽'}
      className="flex size-8 items-center justify-center rounded-sm border border-line-2 bg-surface text-ink-2 transition hover:border-ink-2 hover:text-ink disabled:opacity-40 disabled:hover:border-line-2"
    >
      <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <path
          d={dir === 'prev' ? 'M10 3L5 8l5 5' : 'M6 3l5 5-5 5'}
          stroke="currentColor"
          strokeWidth="1.4"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
    </button>
  )
}
