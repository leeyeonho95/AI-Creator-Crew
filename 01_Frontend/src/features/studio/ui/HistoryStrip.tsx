import type { StudioCreation } from '@/shared/api/schema'

/* 오늘 만든 것.
 *
 * **어떤 단어를 넣고 뺐을 때 결과가 어떻게 달라졌는지가 시간순으로 남는다.**
 * 이게 실력이 느는 기록이다. SC-13
 *
 * 누르면 그 프롬프트를 입력줄에 다시 채운다 — 「프롬프트 고쳐서 다시」가
 * 여기서 시작된다. 명세가 재생성을 두 갈래로 나눈 이유는 운이 나빴던 건지
 * 프롬프트가 문제였던 건지를 스스로 구분하게 하려는 것이다.
 */

interface HistoryStripProps {
  items: StudioCreation[]
  onReuse: (prompt: string) => void
}

export function HistoryStrip({ items, onReuse }: HistoryStripProps) {
  if (items.length === 0) return null

  return (
    <section>
      <h2 className="mb-2 font-mono text-[11px] tracking-widest text-mute">오늘 만든 것</h2>

      <ul className="flex gap-2 overflow-x-auto pb-1">
        {items.map((c) => (
          <li key={`${c.workId}-${c.createdAt}`} className="shrink-0">
            <button
              type="button"
              onClick={() => onReuse(c.prompt)}
              title={c.prompt}
              className="group relative block size-20 overflow-hidden rounded-sm border border-line bg-sunken transition hover:border-ink-2"
            >
              <img
                src={c.mediumUrl}
                alt={c.prompt}
                loading="lazy"
                className="size-full object-cover"
              />

              {/* 출품한 것과 보관만 한 것을 구분한다. 안 하면 무엇을 올렸는지 잊는다 */}
              {c.submitted && (
                <span className="absolute bottom-0 left-0 right-0 bg-ok/90 py-0.5 text-center text-[10px] text-white">
                  출품
                </span>
              )}
            </button>
          </li>
        ))}
      </ul>

      <p className="mt-1.5 text-[11px] text-mute">누르면 그 프롬프트를 다시 불러옵니다</p>
    </section>
  )
}
