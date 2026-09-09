/* 칩. 스타일 필터·해시태그·정렬에 전부 같은 것을 쓴다.
 *
 * **스타일마다 고유색을 주지 않는다.**
 * 가이드 컬러가 4색 웜톤이라 8종을 구분되게 나눌 수 없고, 억지로 만들면
 * 서로 안 갈리면서 갤러리까지 지저분해진다.
 * 전부 같은 뉴트럴로 두고 **선택 여부만** 색으로 표시한다. 명세 §7.3
 */

interface ChipProps {
  children: React.ReactNode
  selected?: boolean
  /** 우측에 붙는 수. 작품 수, 태그 사용 횟수 */
  count?: number
  /** 넘기면 해제 버튼이 생긴다. 해시태그 검색용 */
  onRemove?: () => void
  onClick?: () => void
  disabled?: boolean
}

export function Chip({ children, selected, count, onRemove, onClick, disabled }: ChipProps) {
  return (
    <span
      className={[
        'inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-sm transition-colors',
        selected
          ? 'border-accent bg-accent text-accent-fg'
          : 'border-line-2 bg-surface text-ink-2 hover:border-ink-2',
        disabled ? 'cursor-not-allowed opacity-45' : 'cursor-pointer',
      ].join(' ')}
      onClick={disabled ? undefined : onClick}
      role="button"
      aria-pressed={selected}
      aria-disabled={disabled}
    >
      {children}

      {count !== undefined && (
        <span className={`font-mono text-xs ${selected ? 'opacity-70' : 'text-mute'}`}>
          {count}
        </span>
      )}

      {onRemove && (
        <span
          className="-mr-1 ml-0.5 px-1 opacity-60 hover:opacity-100"
          onClick={(e) => {
            e.stopPropagation()
            onRemove()
          }}
          aria-label="해제"
        >
          ×
        </span>
      )}
    </span>
  )
}
