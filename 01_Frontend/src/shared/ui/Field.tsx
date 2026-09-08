import type { InputHTMLAttributes, ReactNode } from 'react'

/* 폼 입력 한 칸.
 *
 * 오류는 항상 입력 아래에 둔다. 위에 두면 오류가 뜰 때 입력칸이 밀려 내려가서
 * 타이핑하던 위치가 바뀐다.
 *
 * 오류가 있을 때만 테두리를 강조색으로 바꾼다. 평소에 색을 쓰면 무엇이
 * 문제인지 안 보인다.
 */

interface FieldProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'className'> {
  label: string
  error?: string
  /** 오류가 아닌 안내. 「8자 이상, 영문과 숫자」 */
  hint?: ReactNode
  /** 우측에 붙는 상태. 중복 확인 결과 같은 것 */
  status?: ReactNode
}

export function Field({ label, error, hint, status, id, ...rest }: FieldProps) {
  const inputId = id ?? `f-${label}`
  const describedBy = error ? `${inputId}-err` : hint ? `${inputId}-hint` : undefined

  return (
    <div>
      <label htmlFor={inputId} className="mb-1.5 flex items-baseline justify-between">
        <span className="text-sm text-ink-2">{label}</span>
        {status}
      </label>

      <input
        {...rest}
        id={inputId}
        aria-invalid={!!error}
        aria-describedby={describedBy}
        className={`w-full rounded-sm border bg-surface px-3 py-2.5 text-sm text-ink outline-none transition placeholder:text-mute ${
          error ? 'border-accent' : 'border-line-2 focus:border-ink-2'
        }`}
      />

      {error ? (
        <p id={`${inputId}-err`} className="mt-1.5 text-xs text-accent">
          {error}
        </p>
      ) : hint ? (
        <p id={`${inputId}-hint`} className="mt-1.5 text-xs text-mute">
          {hint}
        </p>
      ) : null}
    </div>
  )
}
