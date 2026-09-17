import { useId } from 'react'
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
  /* **라벨 글자로 id 를 만들지 않는다.**
   *
   * `f-${label}` 이었는데 「비밀번호 확인」처럼 띄어쓰기가 있는 라벨이
   * `id="f-비밀번호 확인"` 을 만들었다. HTML5 가 허용하긴 하지만
   * `querySelector('#...')` 가 깨지고, 브라우저 비밀번호 관리자처럼 id 로
   * 필드를 식별하는 쪽이 오작동할 자리다.
   *
   * 라벨이 같은 칸이 한 화면에 둘 있으면 id 가 겹쳐 라벨이 엉뚱한 칸을
   * 가리키는 문제도 있었다. useId 는 그 둘을 한 번에 없앤다. */
  const auto = useId()
  const inputId = id ?? auto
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
        /* **비밀번호 칸만 모노로 둔다.** 본문 서체(꾹꾹체)에 불릿(U+2022)
           글리프가 들어 있는데 **폭이 0**이다. 브라우저는 비밀번호를 그 글자로
           가리는데, 글리프가 있으니 대체 서체로 넘어가지도 않는다.
           결과는 「쳐도 아무것도 안 보인다」 — 값은 멀쩡히 들어가 있다.
           자리를 세는 글자라 모노가 원래 더 맞기도 하다 */
        className={`w-full rounded-sm border bg-surface px-3 py-2.5 text-sm text-ink outline-none transition placeholder:text-mute ${
          rest.type === 'password' ? 'font-mono' : ''
        } ${error ? 'border-accent' : 'border-line-2 focus:border-ink-2'}`}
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
