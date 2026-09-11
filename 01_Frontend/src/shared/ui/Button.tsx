import type { ButtonHTMLAttributes, ReactNode } from 'react'

/* 버튼.
 *
 * 색 규칙 — 명세 §7.3 · tech-stack.md §4-3
 *   누를 것        참나무 solid + 흰 글씨
 *   되돌릴 수 없는 것  alert 글씨 on alert 배경  ← 채움 방향을 반대로 해서 가른다
 *
 * **누르면 눌린 티가 난다.** 미술관 조명이 켜지듯 빛이 한 번 스친다 —
 * 클릭이 아무 반응 없이 지나가면 눌렸는지 모른다.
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
  primary:
    'bg-accent text-accent-fg shadow-[0_1px_0_rgba(46,37,33,0.25)] hover:brightness-115 active:brightness-95',
  ghost: 'border border-line-2 bg-surface text-ink hover:border-ink hover:bg-sunken',
  danger: 'bg-alert-bg text-alert hover:brightness-97',
}

const SIZE: Record<Size, string> = {
  sm: 'px-3.5 py-2 text-sm',
  md: 'px-6 py-3 text-base',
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
        'inline-flex items-center justify-center gap-2 rounded-sm',
        'transition duration-150 ease-out active:translate-y-px',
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
