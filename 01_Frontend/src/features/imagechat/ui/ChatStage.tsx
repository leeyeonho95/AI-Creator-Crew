import { useState } from 'react'
import type { ImageChat, Turn } from '../model/useImageChat'

/* 대화창. **캔버스가 있던 자리를 그대로 쓴다.**
 *
 * 테두리 상자 하나에 대화와 입력창이 같이 든다 — 입력창을 밖으로 빼면
 * 「캔버스 + 프롬프트 바」인 기존 화면과 구분이 안 된다. 주고받은 것과
 * 다음에 할 말은 한 덩어리여야 대화로 읽힌다.
 *
 * **영어 프롬프트를 보여주지 않는다.** 여기는 그냥 그리는 곳이고, 영어 표현을
 * 익히는 일은 AI 가이드 몫이다. 두 화면의 역할이 겹치지 않는다.
 */

const MAX = 800

interface ChatStageProps {
  chat: ImageChat
  /** 모델·잔액 때문에 막혔으면 그 이유. 없으면 `null` */
  blockedReason: string | null
  onPublish: (workId: string) => void
}

export function ChatStage({ chat, blockedReason, onPublish }: ChatStageProps) {
  const [draft, setDraft] = useState('')

  const empty = draft.trim().length === 0
  const locked = chat.busy || Boolean(blockedReason)

  function submit() {
    if (empty || locked) return
    chat.send(draft)
    setDraft('')
  }

  return (
    <div className="flex min-h-[26rem] flex-col rounded-sm border border-line bg-surface">
      <div className="flex flex-1 flex-col gap-5 p-6">
        {chat.turns.length === 0 ? (
          <div className="flex flex-1 items-center justify-center text-center">
            <div>
              <p className="text-ink">무엇을 그려볼까요?</p>
              <p className="mt-1.5 text-sm text-ink-2">
                한국어로 적으면 됩니다. 나온 그림을 보고 고쳐 말해도 됩니다
              </p>
            </div>
          </div>
        ) : (
          chat.turns.map((t) => (
            <TurnCard
              key={t.id}
              turn={t}
              onRetry={chat.retry}
              onRewind={chat.rewind}
              onPublish={onPublish}
            />
          ))
        )}

        {/* 접힌 턴이 있다는 걸 알린다. **말 없이 사라지면 지운 것으로 읽힌다** */}
        {chat.foldedCount > 0 && (
          <p className="self-center text-xs text-mute">
            {chat.foldedCount}개를 접어뒀습니다{' '}
            <button
              type="button"
              onClick={chat.unfold}
              className="text-ink-2 underline underline-offset-4 transition hover:text-ink"
            >
              펼치기
            </button>
          </p>
        )}

        {/* **대화를 처음부터 다시 시작할 길.**
            전에는 없어서, 주제를 바꾸려면 앞 대화를 계속 끌고 가거나 새로고침해야
            했다. 대화가 있을 때만 띄운다 — 빈 화면에 「새 대화」는 뜻이 없다 */}
        {chat.turns.length > 0 && (
          <button
            type="button"
            onClick={chat.reset}
            disabled={chat.busy}
            className="self-center text-xs text-mute underline underline-offset-4 transition hover:text-ink-2 disabled:opacity-40"
          >
            새 대화 시작
          </button>
        )}
      </div>

      {/* ── 입력 — 상자 안쪽 바닥 ─────────────────── */}
      <div className="border-t border-line p-4">
        <textarea
          rows={2}
          value={draft}
          maxLength={MAX}
          disabled={locked}
          aria-label="그리고 싶은 것"
          placeholder={
            chat.turns.length === 0 ? '비 온 뒤 골목을 걷는 여자' : '고치고 싶은 것을 적어보세요'
          }
          onChange={(e) => setDraft(e.target.value)}
          onKeyDown={(e) => {
            /* 엔터로 보낸다. 줄바꿈은 시프트 — 대화창의 통상 규칙이다 */
            if (e.key === 'Enter' && !e.shiftKey) {
              e.preventDefault()
              submit()
            }
          }}
          className="w-full resize-none bg-transparent text-sm leading-[22px] text-ink outline-none placeholder:text-mute disabled:opacity-50"
        />

        <div className="mt-2 flex flex-wrap items-center gap-2">
          {/* 「시드」라는 말을 쓰지 않는다. 칩 두 개면 설명이 필요 없다 */}
          <ModeChip on={chat.mode === 'continue'} onClick={() => chat.setMode('continue')}>
            이어서 고치기
          </ModeChip>
          <ModeChip on={chat.mode === 'fresh'} onClick={() => chat.setMode('fresh')}>
            새로 그리기
          </ModeChip>

          <span className="ml-auto font-mono text-xs tabular-nums text-mute">
            {draft.length} / {MAX}
          </span>
          {blockedReason && <span className="text-xs text-ink-2">{blockedReason}</span>}
          <button
            type="button"
            disabled={empty || locked}
            onClick={submit}
            className="rounded-sm bg-accent px-3.5 py-1.5 text-sm text-accent-fg transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-40"
          >
            보내기
          </button>
        </div>

        <p className="mt-2 text-xs text-mute">
          {/* **안내는 기본값 쪽에 붙인다.** 기본이 「새로 그리기」라서, 모르는 채로
              있게 되는 것은 「이어서 고치기」가 있다는 사실이다 */}
          {chat.mode === 'continue'
            ? '앞 그림을 이어서 고칩니다'
            : '앞 그림을 보지 않고 새로 그립니다. 방금 그림을 고치려면 「이어서 고치기」를 누르세요'}
        </p>
      </div>
    </div>
  )
}

function ModeChip({
  on,
  onClick,
  children,
}: {
  on: boolean
  onClick: () => void
  children: React.ReactNode
}) {
  return (
    <button
      type="button"
      aria-pressed={on}
      onClick={onClick}
      className={[
        'rounded-sm border px-2.5 py-1 text-xs transition',
        on
          ? 'border-accent bg-accent-soft text-ink'
          : 'border-line-2 text-ink-2 hover:border-ink-2 hover:text-ink',
      ].join(' ')}
    >
      {children}
    </button>
  )
}

/** 턴 하나. 지시가 위(오른쪽), 결과가 아래(왼쪽) */
function TurnCard({
  turn,
  onRetry,
  onRewind,
  onPublish,
}: {
  turn: Turn
  onRetry: (id: string) => void
  onRewind: (id: string) => void
  onPublish: (workId: string) => void
}) {
  return (
    /* 접힌 턴은 **지워지지 않고 흐려진다.** 대화에서 빠졌다는 것과 아직 여기
       있다는 것을 한꺼번에 말해야 한다 */
    <div
      className={['flex flex-col gap-2.5 transition-opacity', turn.folded ? 'opacity-35' : ''].join(
        ' ',
      )}
    >
      {/* 사용자가 한 말은 오른쪽에 빛 바탕으로. 읽지 않아도 누가 한 말인지 갈린다.
       *
       * ⚠️ **모서리 값을 직접 준다.** 이 프로젝트는 `--radius-*` 를 전부 0 으로
       *    깎아뒀다(「각지게 간다」). 말풍선만 예외라서 `rounded-sm` 을 쓰면 각진다.
       *    오른쪽 아래만 각을 남겨 말꼬리처럼 보이게 한다 */}
      <p className="max-w-[26rem] self-end rounded-[1.1rem] rounded-br-sm bg-accent-soft px-3.5 py-2 text-sm text-ink">
        {turn.instruction}
      </p>

      {turn.status === 'composing' && (
        <p className="self-start text-sm text-ink-2">무슨 말인지 읽고 있어요…</p>
      )}

      {turn.status === 'drawing' && (
        <div className="w-full max-w-[20rem] self-start">
          <div className="border border-dashed border-line-2 bg-mat p-2">
            <div className="flex aspect-square items-center justify-center bg-sunken text-sm text-ink-2">
              그리는 중
            </div>
          </div>
          <div className="mt-2 h-[3px] w-full overflow-hidden bg-line-2">
            <div className="h-full w-1/3 animate-pulse bg-accent" />
          </div>
        </div>
      )}

      {turn.status === 'failed' && (
        <div className="w-full max-w-[20rem] self-start border-l-[3px] border-alert bg-alert-bg px-3 py-2.5">
          <p className="text-sm text-ink">{turn.error}</p>
          {/* 차감은 생성 뒤에 온다. 실패했으면 안 빠진 것이고,
              말해주지 않으면 사용자는 토큰이 날아간 줄 안다 */}
          <p className="mt-0.5 text-xs text-ink-2">토큰은 빠지지 않았습니다.</p>
          <button
            type="button"
            onClick={() => onRetry(turn.id)}
            className="mt-2 rounded-sm border border-alert px-2.5 py-1 text-xs text-alert transition hover:bg-alert hover:text-surface"
          >
            다시 보내기
          </button>
        </div>
      )}

      {turn.status === 'done' && turn.image && (
        <div className="w-full max-w-[20rem] self-start">
          <div className="border border-line-2 bg-mat p-2">
            <img
              src={turn.image.url}
              alt={turn.instruction}
              className="block aspect-square w-full object-cover"
            />
          </div>

          {/* 모델을 견주는 동안만 뜬다. 그림만 봐서는 「느리지만 낫다」인지
              「빠르고 낫다」인지 못 가른다 (`useImageChat` 의 `meter`).
              ⚠️ **`import.meta.env.DEV` 로 감싼다.** `meter` 조건만 두면 값이 안 차서
                 화면에는 안 뜨지만 **그리는 코드와 「시드」 문자열이 배포 번들에 남는다.**
                 빌드에서 `false` 로 치환돼야 통째로 빠진다 */}
          {import.meta.env.DEV && turn.meter && (
            <p className="mt-1.5 font-mono text-[0.6875rem] tabular-nums text-mute">
              {(turn.meter.ms / 1000).toFixed(1)}초
              {turn.meter.seed != null && turn.meter.seed >= 0 && ` · 시드 ${turn.meter.seed}`}
            </p>
          )}

          <div className="mt-2 flex flex-wrap gap-3.5">
            <button
              type="button"
              onClick={() => onPublish(turn.image!.workId)}
              className="text-xs text-ink-2 underline underline-offset-4 transition hover:text-ink"
            >
              작품으로 올리기
            </button>
            {/* **되돌리기.** 이 그림을 현재 지점으로 삼고 뒤엣것을 접는다 —
                세 번 고친 뒤 「두 번째가 나았다」 할 때 쓰는 자리다.
                접힌 턴에는 안 띄운다. 이미 지나간 갈래다 */}
            {!turn.folded && (
              <button
                type="button"
                onClick={() => onRewind(turn.id)}
                className="text-xs text-ink-2 underline underline-offset-4 transition hover:text-ink"
              >
                여기서 다시
              </button>
            )}
          </div>
        </div>
      )}
    </div>
  )
}
