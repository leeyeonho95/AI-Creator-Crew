import { useRef } from 'react'

/* 프롬프트 입력줄.
 *
 * 캔버스 아래에 붙는다. **결과를 보면서 프롬프트를 고치는 리듬**이 이 화면의
 * 핵심이라, 결과와 입력이 같은 화면에 있어야 한다. 페이지를 오가면 그 리듬이 끊긴다.
 *
 * Enter 로 보내고 Shift+Enter 로 줄을 바꾼다. 여러 줄 프롬프트가 흔해서
 * 반대로 두면 쓰다 만 문장이 자꾸 날아간다.
 */

const ROWS_MAX = 6

interface PromptBarProps {
  value: string
  max: number
  disabled?: boolean
  blockedReason: string | null
  placeholder?: string
  onChange: (v: string) => void
  onSubmit: () => void
}

export function PromptBar({
  value,
  max,
  disabled,
  blockedReason,
  placeholder,
  onChange,
  onSubmit,
}: PromptBarProps) {
  const ref = useRef<HTMLTextAreaElement>(null)

  function grow(el: HTMLTextAreaElement) {
    el.style.height = 'auto'
    const line = 22
    el.style.height = `${Math.min(el.scrollHeight, line * ROWS_MAX)}px`
  }

  return (
    <div className="rounded-sm border border-line-2 bg-surface p-3">
      <textarea
        ref={ref}
        value={value}
        rows={1}
        placeholder={placeholder ?? '어떤 그림을 만들까요'}
        onChange={(e) => {
          onChange(e.target.value.slice(0, max))
          grow(e.target)
        }}
        onKeyDown={(e) => {
          if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault()
            if (!disabled && !blockedReason) onSubmit()
          }
        }}
        className="w-full resize-none bg-transparent text-sm leading-[22px] text-ink outline-none placeholder:text-mute"
      />

      <div className="mt-2 flex items-center justify-between">
        <span className="font-mono text-[11px] tabular-nums text-mute">
          {value.length} / {max}
        </span>

        <div className="flex items-center gap-3">
          {blockedReason && <span className="text-xs text-ink-2">{blockedReason}</span>}

          <button
            type="button"
            onClick={onSubmit}
            disabled={disabled || blockedReason !== null}
            aria-label="생성하기"
            className={[
              'flex size-9 items-center justify-center rounded-full text-base transition',
              'bg-accent text-accent-fg hover:opacity-90',
              'disabled:cursor-not-allowed disabled:opacity-40',
            ].join(' ')}
          >
            ↑
          </button>
        </div>
      </div>
    </div>
  )
}
