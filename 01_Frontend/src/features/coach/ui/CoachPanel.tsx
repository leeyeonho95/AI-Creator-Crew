import { useEffect, useRef, useState } from 'react'
import { Button } from '@/shared/ui/Button'
import { ASSET } from '@/shared/config/asset'
import { SOURCE_LABEL, USE_SERVER } from '../api'
import { useCoach } from '../model/useCoach'
import { useRevise, type Shot } from '../model/useRevise'
import { TurnCard } from './TurnCard'
import { ReviseCard } from './ReviseCard'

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
  /** 이 문장으로 `count` 장을 **한 장씩** 만들어 달라고 페이지에 부탁한다 */
  onGenerate?: (prompt: string, count: number) => void
  /** 방금 배치로 나온 그림들 */
  shots?: Shot[]
  /** 생성이 도는 중인가 */
  genBusy?: boolean
  /** 지금 무슨 단계인가. 「지갑 연결을 기다리는 중」처럼 **어디서 멈췄는지**를 말한다 */
  genLabel?: string
  /** 생성이 실패했다면 그 이유 */
  genError?: string | null
  /** 지금 만들 수 없는 이유. 「모델을 고르세요」·「토큰 N 개 부족」.
   *  **없으면 만들 수 있다는 뜻이다** */
  blockedReason?: string | null
  /** 가이드를 끝낸다 — 「이 그림으로 할게요」 */
  onFinish?: () => void
  /** 「이 그림으로 할게요」 — 이 그림을 들고 올리는 자리로 간다.
   *  없으면 가이드를 끄기만 한다 (2026-09-23 피드백) */
  onPublish?: (workId: string) => void
}

export function CoachPanel({
  initial,
  onPrompt,
  onGenerate,
  shots = [],
  genBusy = false,
  genLabel,
  genError = null,
  blockedReason = null,
  onFinish,
  onPublish,
}: CoachPanelProps) {
  const c = useCoach()
  const rev = useRevise({ chosen: c.chosen, tax: c.tax, prompt: c.prompt })
  const [text, setText] = useState(initial ?? '')
  const endRef = useRef<HTMLDivElement>(null)
  /* 이번 배치가 어떤 목적이었나. 결과가 왔을 때 어디로 보낼지가 달라진다 */
  const mode = useRef<'first' | 'more' | 'apply'>('first')
  /* 이미 처리한 배치. 같은 배열을 두 번 읽으면 단계가 건너뛰어진다 */
  const handled = useRef<Shot[] | null>(null)

  function ask(prompt: string, count: number, m: 'first' | 'more' | 'apply') {
    mode.current = m
    handled.current = null
    onGenerate?.(prompt, count)
  }

  /* 배치가 끝나면 고쳐가기로 넘긴다. **끝나기 전에 넘기면** 한 장만 받고
     다음 단계로 가버린다 */
  useEffect(() => {
    if (genBusy || !shots.length || handled.current === shots) return
    handled.current = shots
    if (mode.current === 'first') rev.arrived(shots)
    else if (mode.current === 'more') rev.arrived([...rev.baseSet, ...shots])
    /* 'apply' 는 비교 화면의 「지금」으로 그대로 쓴다 */
  }, [genBusy, shots, rev])

  /* 새 말풍선이나 턴이 붙으면 아래로 따라간다. 안 하면 답을 썼는데 화면이
     안 움직여 「보내진 건가?」 하게 된다.
     **없을 수도 있는 API 다** — jsdom 에는 아예 없고 오래된 브라우저에도 없다.
     스크롤이 안 따라가는 건 불편이지만, 여기서 터지면 대화가 통째로 멈춘다 */
  useEffect(() => {
    endRef.current?.scrollIntoView?.({ block: 'end' })
  }, [c.messages.length, c.turnIndex, rev.stage])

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
  /* 만들기 시작한 뒤로는 프롬프트 카드와 「만들기」 버튼을 안 띄운다 —
     고쳐가기가 그 자리를 이어받는다 */
  const revising = rev.stage !== 'none'

  return (
    /* `arc-rise` 는 전역 클래스다(`index.css`, reduced-motion 가드 포함).
       **코칭을 켠 순간 화면이 바뀌었다는 게 보여야 한다** — 캔버스 자리에
       조용히 갈아끼워지면 토글이 먹었는지 알 수 없다 */
    <div className="arc-rise flex min-h-[26rem] flex-1 flex-col rounded-sm border border-accent bg-surface">
      {/* ── 머리 ─────────────────────────────── */}
      <div className="flex items-center justify-between border-b border-line-2 bg-accent-soft px-4 py-2.5">
        <span className="flex items-center gap-2 text-base text-ink">
          {/* 토글 옆에 선 마스코트가 여기까지 따라온다 — 같은 기능이라는 표시다.
              `ASSET` 을 붙이는 이유는 `CoachToggle` 의 주석과 같다 */}
          <img
            src={`${ASSET}brand/mascot-painter-wave.webp`}
            alt=""
            aria-hidden
            className="-my-1 size-8 flex-none"
          />
          {/* 켜져 있다는 신호. 멈춰 있는 점은 장식으로 읽혀서 안 보인다 */}
          <span aria-hidden className="size-1.5 animate-pulse rounded-full bg-accent" />
          AI 가이드
          {/* **무엇을 보고 있는지** 알린다. 목 결과를 실물로 착각하면
              판정 품질을 잘못 판단하게 된다. 붙고 나면 이 배지를 지운다 */}
          {!USE_SERVER && (
            <span className="rounded-full bg-surface px-2 py-0.5 text-xs text-mute">
              {SOURCE_LABEL}
            </span>
          )}
        </span>
        {asking && c.turnCount > 0 && (
          <span className="flex items-center gap-2 text-sm text-mute">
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
            className="text-sm text-mute underline underline-offset-4"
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
          <span className="text-sm text-mute">정해둔 것</span>
          {c.preset.map((p) => (
            <span key={p.ko} className="text-sm text-ink-2">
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
            <p className="text-base text-accent">AI 가이드가 시작됐어요</p>
            <p className="mt-2 text-lg text-ink">무엇을 만들고 싶으세요?</p>
            <p className="mt-2 text-base text-ink-2">
              한국어로 한 줄이면 됩니다. 몇 가지를 여쭤보고 영어 프롬프트로 만들어 드려요
            </p>
          </div>
        )}

        {c.messages.map((m) => (
          <div key={m.id} className={m.who === 'user' ? 'text-right' : ''}>
            {/* ⚠️ **모서리 값을 직접 준다.** 이 프로젝트는 `--radius-*` 를 전부 0 으로
                깎아뒀다(「각지게 간다」). 말풍선만 예외라 `rounded-sm` 을 쓰면 각진다.
                말꼬리 쪽 한 귀퉁이만 각을 남긴다 — 누가 한 말인지 모양으로도 갈린다 */}
            <div
              className={[
                'inline-block max-w-[85%] rounded-[1.1rem] px-3.5 py-2 text-left text-sm',
                m.who === 'user'
                  ? 'rounded-br-sm bg-accent-soft text-ink'
                  : m.hard
                    ? 'rounded-bl-sm bg-sunken text-ink-2'
                    : 'rounded-bl-sm bg-sunken text-ink',
              ].join(' ')}
            >
              {m.text}
              {/* 왜 묻는지 한 줄. 이게 없으면 되묻기가 잔소리로 읽힌다 */}
              {m.why && <p className="mt-1 text-sm text-mute">{m.why}</p>}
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
            /* 첫 턴에는 안 준다 — 돌아갈 곳이 없다 */
            onPrev={c.turnIndex > 0 ? c.prevTurn : undefined}
            onFinish={() => void c.finishNow()}
          />
        )}

        {c.busy && <p className="text-base text-mute">…</p>}

        {done && c.prompt && !revising && (
          <div className="rounded-sm border border-line-2 bg-sunken p-3">
            <p className="mb-2 text-sm text-mute">만들어진 프롬프트</p>
            <p className="font-mono text-base leading-relaxed text-ink">{c.prompt}</p>
          </div>
        )}

        {/* **어느 단계인지 말한다.** 「그리는 중」만 띄우면 지갑 팝업을 기다리는
            중인지 진짜 그리는 중인지 알 수 없어 멈춘 것처럼 보인다.
            캔버스를 가이드로 갈아끼우면서 이 정보를 잃었었다 */}
        {genBusy && <p className="text-base text-mute">{genLabel || '그리는 중'}…</p>}

        {/* 생성 실패. **가이드 안에서 보여야 한다** — 캔버스가 안 보이는 동안에는
            여기 말고 알릴 자리가 없다 */}
        {genError && !genBusy && (
          <div className="rounded-sm border border-line-2 bg-sunken p-3">
            <p className="text-base text-ink-2">{genError}</p>
            <button
              type="button"
              onClick={() => ask(c.prompt, 1, 'first')}
              className="mt-2 text-sm text-accent underline underline-offset-4"
            >
              다시 시도
            </button>
          </div>
        )}

        {/* 만든 뒤 — 고쳐가기. **여기가 가이드의 값이다** */}
        {revising && !genBusy && (
          <ReviseCard
            r={rev}
            busy={c.busy}
            fresh={shots}
            onMore={(n) => ask(c.prompt, n, 'more')}
            onApply={() => {
              void rev.build().then((built) => {
                if (built) ask(built.prompt, built.shots, 'apply')
              })
            }}
            onKeepShot={() => {
              /* 비교에서 「유지」면 바꾼 것을 확정한다. **새 그림이 새 기준이 되고**
                 문장도 같이 갈아 끼운다 — 화면의 그림과 문장이 어긋나면 안 된다 */
              if (rev.stage === 'compare') {
                const kept = rev.keep(shots)
                c.applyChosen(kept.chosen)
                c.setBuilt(kept.prompt)
                onPrompt(kept.prompt)
                return
              }
              /* 「이 그림으로 할게요」 — **올리는 자리로 바로 간다** (2026-09-23 피드백).
                 전에는 가이드만 끄고 대화 화면으로 돌려보냈는데, 거기서 「작품으로
                 올리기」를 한 번 더 찾아야 했다. 고른 그림이 이미 정해져 있으므로
                 그대로 들고 간다.

                 마지막 장을 고른다 — 「이 그림」이 가리키는 것은 지금 보고 있는
                 한 장이고, `baseSet` 은 그 묶음이다 */
              const pick = rev.stage === 'shot' ? rev.baseSet.at(-1) : undefined
              onFinish?.()
              if (pick && onPublish) {
                onPublish(pick.workId)
              }
            }}
          />
        )}

        <div ref={endRef} />
      </div>

      {/* ── 입력 ─────────────────────────────── */}
      {/* 되묻는 동안에는 입력줄을 안 띄운다. 턴 카드 안에 기준마다
          「직접 적기」가 있어서, 바깥에 또 두면 **어느 기준에 쓰는 말인지**
          알 수 없는 칸이 하나 더 생긴다 */}
      {(idle || (done && !revising) || c.phase === 'parsing') && (
        <div className="border-t border-line-2 p-3">
          {done ? (
            <>
              {/* **왜 못 만드는지 말한다.** 전에는 눌러도 아무 일이 없어서
                  고장으로 보였다 — 스튜디오 프롬프트 바는 이걸 하고 있었는데
                  가이드에만 없었다 */}
              {blockedReason && (
                <p className="mb-2 text-center text-xs text-ink-2">{blockedReason}</p>
              )}
              <Button
                onClick={() => ask(c.prompt, 1, 'first')}
                block
                disabled={genBusy || Boolean(blockedReason)}
              >
                이 프롬프트로 만들기
              </Button>
            </>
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
