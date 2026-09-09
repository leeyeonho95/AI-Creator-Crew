import type { ButtonHTMLAttributes, ReactNode } from 'react'

/* 버튼.
 *
 * 색 규칙 — 명세 §7.3 · tech-stack.md §4-3
 *   누를 것        wine solid + 흰 글씨
 *   나쁜 소식/위험  wine 텍스트 on rose 배경   ← 채움 방향을 반대로 해서 가른다
 */

type Variant = 'primary' | 'ghost' | 'danger'
type Size = 'sm' | 'md'

interface ButtonProps extends Omit<ButtonHTMLAttributes<HTMLButtonElement>, 'className'> {
  children: ReactNode
  variant?: Variant
  size?: Size
  block?: boolean
}

const VARIANT: Record<Variant, string> = {
  primary: 'bg-accent text-accent-fg hover:opacity-90',
  ghost: 'border border-line-2 bg-surface text-ink hover:border-ink-2',
  danger: 'bg-accent-soft text-accent hover:brightness-97',
}

const SIZE: Record<Size, string> = {
  sm: 'px-3 py-1.5 text-sm',
  md: 'px-5 py-2.5 text-sm',
}

export function Button({
  children,
  variant = 'primary',
  size = 'md',
  block,
  disabled,
  ...rest
}: ButtonProps) {
  return (
    <button
      {...rest}
      disabled={disabled}
      className={[
        'inline-flex items-center justify-center gap-2 rounded-sm transition',
        VARIANT[variant],
        SIZE[size],
        block ? 'w-full' : '',
        disabled ? 'cursor-not-allowed opacity-45' : '',
      ].join(' ')}
    >
      {children}
    </button>
  )
}
