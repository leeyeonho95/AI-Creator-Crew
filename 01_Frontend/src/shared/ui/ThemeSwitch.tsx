import { useEffect, useState } from 'react'

/* 시안 전환기. **개발 빌드에만 뜬다.**
 *
 * 디자인을 여러 개 놓고 고르려면 **같은 화면에서 즉시 갈아끼워야** 한다.
 * 브랜치를 나눠 찍어 비교하면 화면도 데이터도 미묘하게 달라져서,
 * 색 때문인지 다른 것 때문인지 구분이 안 간다.
 *
 * 바꾸는 건 `<html data-theme>` 하나뿐이다. 화면 코드는 안 건드린다 —
 * `bg-oak` 는 그대로고 `--color-oak` 이 바뀐다.
 *
 * **이걸로 못 바꾸는 것도 분명하다.** 색·글자·굵기·모서리·그림자까지다.
 * 레이아웃과 구조가 다른 시안은 컴포넌트를 갈라야 하고, 그건 훨씬 비싸다.
 */

const THEMES = [
  { id: '', label: '회벽', hint: '지금 것. 밝은 전시실' },
  { id: 'night', label: '야간', hint: '어두운 전시실. 그림에 조명만' },
  { id: 'linen', label: '마', hint: '따뜻한 벽 + 세이지 강조' },
  { id: 'plate', label: '도판', hint: '도록. 색을 빼고 검정 하나' },
  { id: 'salon', label: '살롱', hint: '아주 옅은 버건디 벽' },
] as const

const KEY = 'arc:theme'

export function ThemeSwitch() {
  const [theme, setTheme] = useState(() => {
    try {
      return globalThis.localStorage?.getItem(KEY) ?? ''
    } catch {
      return ''
    }
  })
  const [open, setOpen] = useState(false)

  useEffect(() => {
    const root = document.documentElement
    if (theme) root.dataset['theme'] = theme
    else delete root.dataset['theme']

    try {
      if (theme) globalThis.localStorage?.setItem(KEY, theme)
      else globalThis.localStorage?.removeItem(KEY)
    } catch {
      // 저장소가 막혀 있으면 이번 새로고침까지만 산다
    }
  }, [theme])

  const current = THEMES.find((t) => t.id === theme) ?? THEMES[0]

  return (
    <div className="fixed bottom-4 left-4 z-[var(--z-devtool)] font-sans">
      {open && (
        <ul className="mb-2 w-60 overflow-hidden rounded-sm border border-line-2 bg-surface shadow-lg">
          {THEMES.map((t) => (
            <li key={t.id || 'base'}>
              <button
                type="button"
                onClick={() => {
                  setTheme(t.id)
                  setOpen(false)
                }}
                className={`block w-full px-3 py-2 text-left transition hover:bg-sunken ${
                  t.id === theme ? 'bg-sunken' : ''
                }`}
              >
                <span className="block text-sm text-ink">{t.label}</span>
                <span className="block text-xs text-mute">{t.hint}</span>
              </button>
            </li>
          ))}
        </ul>
      )}

      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        title="시안 전환 (개발 빌드 전용)"
        className="flex items-center gap-2 rounded-full border border-line-2 bg-surface px-3 py-1.5 text-xs text-ink-2 shadow-sm transition hover:border-ink-2 hover:text-ink"
      >
        <span className="size-3 rounded-full bg-accent" />
        시안 · {current.label}
      </button>
    </div>
  )
}
