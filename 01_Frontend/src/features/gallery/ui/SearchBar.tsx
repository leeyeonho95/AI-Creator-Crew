import { useState } from 'react'
import { Chip } from '@/shared/ui/Chip'

/* 해시태그 검색.
 *
 * **스타일은 필터, 주제는 검색이다.** 축이 다르다.
 * 「사실적」은 필터 칩으로, 「야경」은 여기로 찾는다. 섞지 않는다. SC-04
 *
 * 입력한 태그는 칩으로 고정되고 여러 개를 겹칠 수 있다.
 * 겹칠수록 결과가 줄어든다 — AND 다.
 */

interface SearchBarProps {
  tags: string[]
  total: number | undefined
  onAdd: (tag: string) => void
  onRemove: (tag: string) => void
}

export function SearchBar({ tags, total, onAdd, onRemove }: SearchBarProps) {
  const [draft, setDraft] = useState('')

  function commit() {
    if (!draft.trim()) return
    onAdd(draft)
    setDraft('')
  }

  return (
    <div>
      <div className="flex items-center gap-2 rounded-sm border border-line-2 bg-surface px-3 py-2 focus-within:border-ink-2">
        <span aria-hidden="true" className="text-mute">
          #
        </span>

        <input
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter') commit()
            // 빈 칸에서 백스페이스를 누르면 마지막 칩을 지운다.
            // 칩마다 × 를 찾아 누르는 것보다 빠르다
            if (e.key === 'Backspace' && !draft && tags.length > 0) onRemove(tags[tags.length - 1]!)
          }}
          onBlur={commit}
          placeholder="야경, 골목 같은 주제로 찾기"
          aria-label="해시태그 검색"
          className="min-w-0 flex-1 bg-transparent text-sm text-ink outline-none placeholder:text-mute"
        />

        {total !== undefined && (
          <span className="shrink-0 font-mono text-xs text-mute">{total.toLocaleString()}점</span>
        )}
      </div>

      {tags.length > 0 && (
        <div className="mt-2 flex flex-wrap gap-2">
          {tags.map((t) => (
            <Chip key={t} selected onRemove={() => onRemove(t)}>
              #{t}
            </Chip>
          ))}
        </div>
      )}
    </div>
  )
}
