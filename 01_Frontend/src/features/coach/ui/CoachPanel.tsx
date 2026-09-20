import { useEffect, useRef, useState } from 'react'
import { Button } from '@/shared/ui/Button'
import { SOURCE_LABEL, USE_SERVER } from '../api'
import { useCoach } from '../model/useCoach'
import { TurnCard } from './TurnCard'

/* 코칭이 켜졌을 때 캔버스 자리에 들어가는 대화.
 *
 * **캔버스와 높이를 맞춘다** (`min-h-[26rem]`). 토글을 켜고 끌 때 아래 입력줄이
 * 오르내리면 프롬프트를 고쳐 쓰던 커서가 도망간다 — Canvas 가 높이를 고정해 둔
 * 것과 같은 이유다.
 *
 * 첫 입력은 **여기서 받는다.** 다만 스튜디오에 이미 쓴 프롬프트가 있으면
 * 채워만 둔다 — 버리면 쓴 사람이 당황하고, 자동으로 보내면 의도를 앞지른다.
 *
 * 되묻기는 한 문항씩이 아니라 **턴 단위**다. 카드 하나에 기준 몇 개가 같이
 * 펼쳐진다 (`TurnCard`).
 */

interface CoachPanelProps {
  /** 스튜디오에 이미 쓰여 있던 프롬프트. 첫 입력에 채워만 둔다 */
  initial?: string
  /** 조립이 끝나면 스튜디오 프롬프트를 이걸로 바꾼다 */
  onPrompt: (v: string) => void
  onGenerate?: () => void
}

export function CoachPanel({ initial, onPrompt, onGenerate }: CoachPanelProps) {
  const c = useCoach()
  const [text, setText] = useState(initial ?? '')
  const endRef = useRef<HTMLDivElement>(null)

  /* 새 말풍선이나 턴이 붙으면 아래로 따라간다. 안 하면 답을 썼는데 화면이
     안 움직여 「보내진 건가?」 하게 된다.
     **없을 수도 있는 API 다** — jsdom 에는 아예 없고 오래된 브라우저에도 없다.
     스크롤이 안 따라가는 건 불편이지만, 여기서 터지면 대화가 통째로 멈춘다 */
  useEffect(() => {
    endRef.current?.scrollIntoView?.({ block: 'end' })
  }, [c.messages.length, c.turnIndex])

  /* 조립이 끝나면 스튜디오 프롬프트를 갈아 끼운다.
   **코칭을 꺼도 결과가 남아야** 한다 — 대화가 통째로 사라지면 헛수고가 된다 */
  useEffect(() => {
    if (c.phase === 'done' && c.prompt) onPrompt(c.prompt)
  }, [c.phase, c.prompt, onPrompt])

  function send() {
    const v = text.trim()
    if (!v || c.busy) return
    setText('')
    void c.start(v)
  }

  const asking = c.phase === 'asking'
  const done = c.phase === 'done'
  const idle = c.phase === 'idle' && !c.messages.length

  return (
    /* `arc-rise` 는 전역 클래스다(`index.css`, reduced-motion 가드 포함).
       **코칭을 켠 순간 화면이 바뀌었다는 게 보여야 한다** — 캔버스 자리에
       조용히 갈아끼워지면 토글이 먹었는지 알 수 없다 */
    <div className="arc-rise flex min-h-[26rem] flex-1 flex-col rounded-sm border border-accent bg-surface">
      {/* ── 머리 ─────────────────────────────── */}
      <div className="flex items-center justify-between border-b border-line-2 bg-accent-soft px-4 py-2.5">
        <span className="flex items-center gap-2 text-sm text-ink">
          {/* 켜져 있다는 신호. 멈춰 있는 점은 장식으로 읽혀서 안 보인다 */}
          <span aria-hidden className="size-1.5 animate-pulse rounded-full bg-accent" />
          AI 코칭
          {/* **무엇을 보고 있는지** 알린다. 목 결과를 실물로 착각하면
              판정 품질을 잘못 판단하게 된다. 붙고 나면 이 배지를 지운다 */}
          {!USE_SERVER && (
            <span className="rounded-full bg-surface px-2 py-0.5 text-xs text-mute">
              {SOURCE_LABEL}
            </span>
          )}
        </span>
        {asking && c.turnCount > 0 && (
          <span className="flex items-center gap-2 text-xs text-mute">
            {/* 무엇으로 보고 있나. 말풍선은 대화가 길어지면 위로 밀려서 안 보인다 */}
            {c.categoryKo && <span>{c.categoryKo}</span>}
            <span className="font-mono tabular-nums">
              {c.turnIndex + 1} / {c.turnCount}
            </span>
          </span>
        )}
        {done && (
          <button
            type="button"
            onClick={c.reset}
            className="text-xs text-mute underline underline-offset-4"
          >
            다시 하기
          </button>
        )}
      </div>

      {/* ── 이미 정해진 것 ───────────────────── */}
      {/* **대화가 아니라 상태다.** 말풍선으로 띄우면 질문이 나오기도 전에 화면이
          안내문으로 차고, 스크롤이 지나가면 무엇이 정해졌는지 다시 못 본다.
          여기 두면 되묻는 내내 계속 보인다 */}
      {asking && c.preset.length > 0 && (
        <div className="flex flex-wrap items-baseline gap-x-2 gap-y-1 border-b border-line-2 px-4 py-2">
          <span className="text-xs text-mute">정해둔 것</span>
          {c.preset.map((p) => (
            <span key={p.ko} className="text-xs text-ink-2">
              {p.ko} <span className="text-ink">{p.value}</span>
            </span>
          ))}
        </div>
      )}

      {/* ── 대화 ─────────────────────────────── */}
      <div className="flex-1 space-y-3 overflow-y-auto px-4 py-4">
        {idle && (
          <div className="py-10 text-center">
            {/* 켠 직후 첫 화면. **시작됐다는 말을 해준다** */}
            <p className="text-sm text-accent">AI 코칭이 시작됐어요</p>
            <p className="mt-2 text-ink">무엇을 만들고 싶으세요?</p>
            <p className="mt-1.5 text-sm text-ink-2">
              한국어로 한 줄이면 됩니다. 몇 가지를 여쭤보고 영어 프롬프트로 만들어 드려요
            </p>
          </div>
        )}

        {c.messages.map((m) => (
          <div key={m.id} className={m.who === 'user' ? 'text-right' : ''}>
            <div
              className={[
                'inline-block max-w-[85%] rounded-sm px-3 py-2 text-left text-sm',
                m.who === 'user'
                  ? 'bg-accent-soft text-ink'
                  : m.hard
                    ? 'bg-sunken text-ink-2'
                    : 'bg-sunken text-ink',
              ].join(' ')}
            >
              {m.text}
              {/* 왜 묻는지 한 줄. 이게 없으면 되묻기가 잔소리로 읽힌다 */}
              {m.why && <p className="mt-1 text-xs text-mute">{m.why}</p>}
            </div>
          </div>
        ))}

        {/* 지금 턴. **말풍선 아래에 붙는다** — 대화 흐름 안에 있어야
            방금 한 말에 대한 되물음으로 읽힌다 */}
        {asking && (
          <TurnCard
            /* **턴마다 다시 태운다.** 등장 애니메이션이 첫 턴에만 돌면 다음 턴이
               자리에서 툭 갈아끼워지고, 「직접 적기」에 쓰던 글이 따라온다 */
            key={c.turnIndex}
            axes={c.turnAxes}
            index={c.turnIndex}
            count={c.turnCount}
            chosen={c.chosen}
            questionOf={c.questionOf}
            busy={c.busy}
            onChoose={c.choose}
            onSkip={c.skipAxis}
            onWrite={c.writeIn}
            onNext={() => void c.next()}
            onFinish={() => void c.finishNow()}
          />
        )}

        {c.busy && <p className="text-sm text-mute">…</p>}

        {done && c.prompt && (
          <div className="rounded-sm border border-line-2 bg-sunken p-3">
            <p className="mb-1.5 text-xs text-mute">만들어진 프롬프트</p>
            <p className="font-mono text-sm leading-relaxed text-ink">{c.prompt}</p>
          </div>
        )}

        <div ref={endRef} />
      </div>

      {/* ── 입력 ─────────────────────────────── */}
      {/* 되묻는 동안에는 입력줄을 안 띄운다. 턴 카드 안에 기준마다
          「직접 적기」가 있어서, 바깥에 또 두면 **어느 기준에 쓰는 말인지**
          알 수 없는 칸이 하나 더 생긴다 */}
      {(idle || done || c.phase === 'parsing') && (
        <div className="border-t border-line-2 p-3">
          {done ? (
            <Button onClick={onGenerate} block>
              이 프롬프트로 만들기
            </Button>
          ) : (
            <div className="flex items-end gap-2">
              <textarea
                value={text}
                rows={1}
                disabled={c.busy}
                placeholder="비 온 뒤 골목을 걷는 여자"
                onChange={(e) => setText(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault()
                    send()
                  }
                }}
                className="w-full resize-none bg-transparent text-sm leading-[22px] text-ink outline-none placeholder:text-mute"
              />
              <button
                type="button"
                onClick={send}
                disabled={c.busy || !text.trim()}
                aria-label="보내기"
                className={[
                  'flex size-8 flex-none items-center justify-center rounded-full text-sm transition',
                  'bg-accent text-accent-fg hover:opacity-90',
                  'disabled:cursor-not-allowed disabled:opacity-40',
                ].join(' ')}
              >
                ↑
              </button>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
