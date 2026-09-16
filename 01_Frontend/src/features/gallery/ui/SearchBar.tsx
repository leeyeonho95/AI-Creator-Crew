import { useState } from 'react'

/* 해시태그 검색.
 *
 * **스타일은 필터, 주제는 검색이다.** 축이 다르다.
 * 「사실적」은 필터 칩으로, 「야경」은 여기로 찾는다. 섞지 않는다. SC-04
 *
 * 입력한 태그는 여러 개를 겹칠 수 있다. 겹칠수록 결과가 줄어든다 — AND 다.
 *
 * **고른 태그 칩은 여기서 그리지 않는다.** 전에는 입력칸 아래에 붙여서
 * 태그를 하나 넣을 때마다 줄이 생기고 그만큼 작품이 내려갔다.
 * 지금은 제호 줄에 입력칸만 놓고, 고른 태그와 제안은 도구막대 아래
 * 한 줄(ExhibitNote)에 함께 모은다 — 같은 성격이라 같은 자리에 있는 게 맞다.
 */

interface SearchBarProps {
  tags: string[]
  onAdd: (tag: string) => void
  /** 빈 칸에서 백스페이스를 눌렀을 때 마지막 것을 지우는 데만 쓴다 */
  onRemove: (tag: string) => void
  className?: string
}

export function SearchBar({ tags, onAdd, onRemove, className = '' }: SearchBarProps) {
  const [draft, setDraft] = useState('')

  function commit() {
    if (!draft.trim()) return
    onAdd(draft)
    setDraft('')
  }

  return (
    <div /* 상자가 아니라 **밑줄 하나**다. 상자를 두르면 입력칸이 화면에서
       제일 무거운 물건이 되는데, 여기 주인공은 그림이다 */
      className={`flex items-center gap-2 border-b border-line-2 bg-transparent py-1 focus-within:border-ink ${className}`}
    >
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
    </div>
  )
}
