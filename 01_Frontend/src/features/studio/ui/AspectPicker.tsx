import type { Aspect } from '@/shared/api/schema'

/* 비율 고르기.
 *
 * 글자 대신 **그 비율의 사각형**을 그린다. `4:5` 와 `3:2` 를 숫자로 읽고
 * 머리로 환산하는 것보다 모양을 보는 편이 빠르다. 숫자는 아래에 같이 둔다 —
 * 모양만 있으면 16:9 와 3:2 를 구분하기 어렵다.
 */

/** 아이콘 상자 안에서 사각형이 차지할 크기. 긴 변을 22px 로 맞춘다 */
const SHAPE: Record<Aspect, { w: number; h: number }> = {
  '1:1': { w: 20, h: 20 },
  '4:5': { w: 18, h: 22 },
  '3:2': { w: 22, h: 15 },
  '16:9': { w: 24, h: 14 },
  '9:16': { w: 13, h: 23 },
}

interface AspectPickerProps {
  all: Aspect[]
  value: Aspect
  supported: Aspect[]
  onChange: (a: Aspect) => void
}

export function AspectPicker({ all, value, supported, onChange }: AspectPickerProps) {
  return (
    <div className="flex gap-1.5">
      {all.map((a) => {
        const off = !supported.includes(a)
        const on = a === value
        const s = SHAPE[a]

        return (
          <button
            key={a}
            type="button"
            onClick={() => !off && onChange(a)}
            disabled={off}
            aria-pressed={on}
            className={[
              'flex min-w-0 flex-1 flex-col items-center gap-1 rounded-sm border py-2 transition',
              on ? 'border-accent bg-accent-soft/40' : 'border-line-2 bg-surface',
              off ? 'cursor-not-allowed opacity-40' : 'cursor-pointer hover:border-ink-2',
            ].join(' ')}
          >
            <span className="flex h-6 items-center">
              <span
                style={{ width: s.w, height: s.h }}
                className={`block rounded-[2px] border ${on ? 'border-accent' : 'border-ink-2'}`}
              />
            </span>
            <span className={`font-mono text-[10px] ${on ? 'text-ink' : 'text-mute'}`}>{a}</span>
          </button>
        )
      })}
    </div>
  )
}
