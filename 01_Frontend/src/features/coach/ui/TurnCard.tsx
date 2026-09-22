import { useState } from 'react'
import type { ChosenAxis, CoachAxis, CoachOption } from '../api/schema'
import type { Question } from '../model/useCoach'

/* 한 턴 = 기준 몇 개를 한 카드에 펼친 것.
 *
 * 프로토타입(`kca/prototype-ai-coaching.html` 의 `askGroup()`)을 그대로 옮겼다.
 *
 * **한 문항씩 주고받지 않는 이유.** 같은 수를 물어도 왕복이 그만큼 늘어 취조처럼
 * 읽히고, 무엇보다 앞 답을 고치려면 되돌아갈 길이 없다. 한 화면에 펼쳐 두면
 * 전체가 보이고 **아무 때나 다시 눌러 바꿀 수 있다.**
 *
 * **칩으로만 고르게 하지 않는다.** 기준마다 「직접 적기」가 있어야 한다 —
 * 사전에 없는 표현이 사용자 머릿속에 있을 때 칩만 있으면 막힌다.
 * 직접 쓴 말은 서버가 「사전 밖이지만 방향은 있다」로 구제해 살려준다.
 *
 * 「검증됨」(✓)은 **사전에 있는 표현에만** 붙인다. 구제된 표현에 붙이면
 * 배지가 거짓말이 된다 — 검증 안 된 걸 검증됐다고 말하는 셈이다.
 */

interface TurnCardProps {
  axes: CoachAxis[]
  /** 0부터 */
  index: number
  count: number
  chosen: Record<string, ChosenAxis>
  questionOf: (a: CoachAxis) => Question
  busy: boolean
  onChoose: (name: string, o: CoachOption) => void
  onSkip: (name: string) => void
  /** @returns 입력칸을 닫아도 되는가. 되물어야 하면 열어 둔다 */
  onWrite: (name: string, text: string) => Promise<boolean>
  onNext: () => void
  onFinish: () => void
}

export function TurnCard({
  axes,
  index,
  count,
  chosen,
  questionOf,
  busy,
  onChoose,
  onSkip,
  onWrite,
  onNext,
  onFinish,
}: TurnCardProps) {
  /* 「직접 적기」가 열린 기준. 한 번에 하나만 연다 — 여러 칸이 열려 있으면
     어디에 쓰고 있는지 헷갈린다 */
  const [writing, setWriting] = useState<string | null>(null)
  const [draft, setDraft] = useState('')

  if (!axes.length) return null

  const last = index + 1 >= count

  async function submit(name: string) {
    const v = draft.trim()
    if (!v || busy) return
    const close = await onWrite(name, v)
    if (close) {
      setWriting(null)
      setDraft('')
    }
  }

  return (
    /* `arc-rise` 는 전역 클래스다(`index.css`). 부르는 쪽이 턴마다 `key` 를 갈아
       이 컴포넌트를 다시 태운다 — 안 그러면 애니메이션이 첫 턴에만 돌고,
       「직접 적기」에 쓰던 글이 다음 턴까지 따라온다 */
    <div className="arc-rise rounded-sm border border-line-2 bg-surface p-3">
      <div className="flex items-baseline justify-between">
        <span className="text-xs font-medium text-ink">
          턴 {index + 1} / {count}
        </span>
        <span className="text-xs text-mute">고른 것을 다시 누르면 취소됩니다</span>
      </div>

      {axes.map((axis) => {
        const q = questionOf(axis)
        const picked = chosen[axis.name]
        const skipped = Boolean(picked?.skipped)
        const extra = !picked?.entry && picked?.extra ? picked.extra : null

        return (
          <div key={axis.name} className="mt-3 border-t border-line-2 pt-3">
            <p className="text-sm text-ink">{q.text}</p>
            {/* 왜 묻는지 한 줄. 이게 없으면 되묻기가 잔소리로 읽힌다 */}
            {q.why && <p className="mt-0.5 text-xs text-mute">{q.why}</p>}

            <div className={['mt-2 flex flex-wrap gap-1.5', skipped ? 'opacity-40' : ''].join(' ')}>
              {axis.options.map((o) => {
                const on = picked?.entry?.ko === o.ko
                return (
                  <button
                    key={o.ko}
                    type="button"
                    aria-pressed={on}
                    disabled={busy}
                    onClick={() => onChoose(axis.name, o)}
                    className={[
                      'flex flex-col items-start rounded-sm border px-2.5 py-1 text-left transition',
                      on
                        ? 'border-accent bg-accent-soft text-ink'
                        : 'border-line-2 text-ink hover:border-accent hover:bg-accent-soft',
                      'disabled:cursor-not-allowed disabled:opacity-40',
                    ].join(' ')}
                  >
                    <span className="text-sm font-medium leading-tight">
                      {o.ko}
                      {o.verified && <span className="ml-1 text-xs text-accent">✓</span>}
                    </span>
                    {/* 영어 표현을 같이 보여준다 — 페인 2(영어가 어렵다)가
                        코칭의 목적 중 하나라, 고르면서 표현이 눈에 익어야 한다 */}
                    <span className="font-mono text-[10px] leading-tight text-mute">{o.term}</span>
                  </button>
                )
              })}

              {/* 주제는 직접 적을 수 없다. 사전 밖 표현을 영어로 옮기는 길
                  (`classify`)이 기준용이라 주제에는 안 맞는다 */}
              {axis.name !== 'subject' && (
                <button
                  type="button"
                  disabled={busy}
                  aria-expanded={writing === axis.name}
                  onClick={() => {
                    setWriting((cur) => (cur === axis.name ? null : axis.name))
                    setDraft('')
                  }}
                  className="self-stretch rounded-sm px-2.5 py-1 text-sm text-mute underline underline-offset-4 disabled:opacity-40"
                >
                  직접 적기
                </button>
              )}

              <button
                type="button"
                aria-pressed={skipped}
                disabled={busy}
                onClick={() => onSkip(axis.name)}
                className={[
                  'self-stretch rounded-sm px-2.5 py-1 text-sm underline underline-offset-4 disabled:opacity-40',
                  skipped ? 'text-ink' : 'text-mute',
                ].join(' ')}
              >
                {/* 주제는 **비워둘 수 없다.** 「건너뛰기」로 보이면 비울 수 있는
                    것처럼 읽힌다 — 실제로는 되묻기 전의 주제로 돌아간다 */}
                {axis.name === 'subject' ? '그대로 둘게요' : '건너뛰기'}
              </button>
            </div>

            {/* 직접 쓴 말이 반영됐다는 걸 보여준다. 안 보이면 눌렀는지 알 수 없다 */}
            {extra && (
              <p className="mt-1.5 text-xs text-ink-2">적어주신 대로 「{extra}」 로 넣을게요</p>
            )}

            {writing === axis.name && (
              <input
                autoFocus
                value={draft}
                disabled={busy}
                aria-label={`${axis.ko} 직접 적기`}
                placeholder="원하는 표현을 한국어로"
                onChange={(e) => setDraft(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter') {
                    e.preventDefault()
                    void submit(axis.name)
                  }
                  if (e.key === 'Escape') setWriting(null)
                }}
                className="mt-2 w-full rounded-sm border border-line-2 bg-sunken px-2.5 py-1.5 text-sm text-ink outline-none focus:border-accent placeholder:text-mute"
              />
            )}
          </div>
        )
      })}

      <div className="mt-3 flex items-center gap-2 border-t border-line-2 pt-3">
        <button
          type="button"
          disabled={busy}
          onClick={onNext}
          className="rounded-sm bg-accent px-3 py-1.5 text-sm text-accent-fg transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-40"
        >
          {last ? '프롬프트 만들기' : '다음'}
        </button>
        {/* **끝까지 답할 마음이 없는 사람을 붙잡아 두지 않는다.**
            남은 턴을 버리고 지금까지 고른 것으로 만든다 */}
        {!last && (
          <button
            type="button"
            disabled={busy}
            onClick={onFinish}
            className="rounded-sm border border-line-2 px-3 py-1.5 text-sm text-ink-2 transition hover:border-ink hover:text-ink disabled:opacity-40"
          >
            이대로 만들기
          </button>
        )}
      </div>
    </div>
  )
}
