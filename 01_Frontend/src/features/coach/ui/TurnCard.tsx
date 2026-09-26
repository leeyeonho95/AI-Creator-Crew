import { useState } from 'react'
import type { ChosenAxis, CoachAxis, CoachOption } from '../api/schema'
import { hasSample } from '../lib/optionSample'
import { labelOf } from '../lib/optionLabel'
import { OptionSample } from './OptionSample'
import { SUBJECT, type Question } from '../model/useCoach'

/** 보는 거리 기준의 이름 */
const SHOT = 'composition_shot'

/** 동작이 보이는 거리. **`term`(영어)으로 가른다** — 한글 라벨은 부르는 말이
 *  바뀔 수 있지만(`optionLabel`), `term` 은 사전의 뼈대라 안 흔들린다 */
const CLOSE_SHOTS = new Set(['close-up', 'macro'])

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
 * **칩에는 한국어만 둔다.** 영어 표현과 「검증됨」(✓) 배지를 같이 얹었더니
 * 칩마다 두 줄이 되어 고르는 일보다 읽는 일이 많아졌다. 영어는 끝에 완성된
 * 프롬프트로 한 번에 보여주는 쪽이 눈에 더 남는다.
 *
 * ⚠️ **글자 크기를 키우지 않는다.** 한 턴에 기준 셋이 칩까지 들어가서, 한 단계만
 *    올려도 카드가 화면을 넘어가 「다음」이 안 보인다. 강조가 필요하면 색으로 한다.
 *
 * ⚠️ **굵기를 함부로 바꾸지 않는다.** `@font-face` 에 `font-weight: 400` 이
 *    박혀 있어서(`index.css`) **400이 아닌 굵기는 전부 대체 서체(`Gowun Batang`)로
 *    넘어간다.** 즉 굵기를 건드리면 서체가 통째로 바뀐다.
 *
 *    칩 낱말의 `font-medium`(500)은 그래서 원래부터 Gowun Batang 이었다.
 *    한번 빼봤더니 꾹꾹체로 바뀌어 화면이 딴 얼굴이 됐다 — 되돌렸다.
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
  /** 앞 턴으로. **첫 턴이면 없다** */
  onPrev?: () => void
  onFinish: () => void
  /** 이 그림에 동작이 있나. 거리를 고를 때 미리 알린다 */
  hasAction?: boolean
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
  onPrev,
  onFinish,
  hasAction = false,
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
        /* 보기 이미지가 붙는 축은 **칸을 맞춘다.** 낱말 길이대로 흐르게 두면
           「접사」 칸과 「거대해 보이게」 칸이 두 배 차이가 나서, 나란히 놓인
           그림들이 서로 다른 자리를 차지한 것처럼 보인다.
           그림이 없는 축은 흐르는 쪽이 낫다 — 짧은 낱말에 빈자리가 안 생긴다 */
        const shown = hasSample(axis.name)

        return (
          <div key={axis.name} className="mt-3 border-t border-line-2 pt-3">
            {/* **질문과 이유를 한 줄에 둔다.** 줄을 나누면 질문 사이 간격이 벌어져
                한 턴이 화면을 넘어간다. 이유는 흐리게 옆에 붙여 곁말로 읽히게 한다 */}
            <p className="text-sm leading-snug text-ink">
              {q.text}
              {q.why && <span className="ml-2 text-xs text-mute">{q.why}</span>}
            </p>

            {/* **동작이 있으면 거리를 고르기 전에 알린다.**
             *
             * 동작은 얼굴과 그릇 사이 같은 **작은 영역**에서 일어난다. 멀리
             * 잡으면 물리적으로 안 보인다 — 「밥 먹는 고양이」를 중간 거리로
             * 뽑으면 밥그릇은 그려지는데 먹지는 않는다 (2026-09-26 화면 확인).
             *
             * **막지는 않는다.** 넓게 찍고 싶을 수도 있다. 말해주고 고르게 한다 */}
            {axis.name === SHOT && hasAction && (
              <p className="mt-1 text-xs text-accent">
                동작이 들어 있어요. 멀리서 잡으면 잘 안 보입니다. 가까이 볼수록 또렷해져요.
              </p>
            )}

            {/* **낱말 길이대로 흐른다.** 칸을 억지로 맞추면 짧은 낱말에 빈자리가
                생겨 무엇이 선택지인지 흐려진다. 줄바꿈은 흐르는 대로 둔다 */}
            <div
              className={[
                'mt-2 gap-1.5',
                shown ? 'grid grid-cols-[repeat(auto-fill,minmax(6.5rem,1fr))]' : 'flex flex-wrap',
                skipped ? 'opacity-40' : '',
              ].join(' ')}
            >
              {axis.options.map((o) => {
                /* ⚠️ **주제는 모양이 다르다.** 다른 기준은 `{entry}` 인데 주제는
                   `{value_en, value_ko}` 로 들어간다. 이걸 안 갈라서 **주인공
                   되묻기(「어떤 아이인가요?」)의 선택지가 눌러도 켜지지 않았다** —
                   상태는 바뀌는데 화면이 그대로라 고장으로 보였다 (2026-09-26) */
                const on =
                  axis.name === SUBJECT ? picked?.value_en === o.term : picked?.entry?.ko === o.ko
                return (
                  <button
                    key={o.ko}
                    type="button"
                    aria-pressed={on}
                    disabled={busy}
                    onClick={() => onChoose(axis.name, o)}
                    className={[
                      /* 모서리 값을 직접 준다 — 프로젝트는 `--radius-*` 가 전부 0 이다 */
                      'flex flex-col gap-1 overflow-hidden rounded-[6px] border px-2.5 py-1.5 transition',
                      shown ? 'items-center text-center' : 'items-start text-left',
                      on
                        ? 'border-accent bg-accent-soft text-ink'
                        : 'border-line-2 text-ink hover:border-accent hover:bg-accent-soft',
                      'disabled:cursor-not-allowed disabled:opacity-40',
                    ].join(' ')}
                  >
                    {shown && <OptionSample axis={axis.name} term={o.term} alt={o.ko} />}
                    {/* **한국어만 둔다.** 영어와 「검증됨」(✓)을 같이 얹으면 칩마다
                        두 줄이 되어 고르는 일보다 읽는 일이 많아진다. 영어는 끝의
                        「만들어진 프롬프트」 카드에 완성된 문장으로 한 번에 보여준다 */}
                    <span className="text-sm font-medium leading-tight">
                      {labelOf(axis.name, o.ko)}
                    </span>
                    {/* 동작이 있을 때 **가까이 보는 거리만** 추천으로 표시한다.
                        글자로만 말하면 어느 것이 그건지 찾아야 한다 */}
                    {axis.name === SHOT && hasAction && CLOSE_SHOTS.has(o.term) && (
                      <span className="text-[0.65rem] leading-none text-accent">추천</span>
                    )}
                  </button>
                )
              })}

              {/* 「직접 적기」·「건너뛰기」는 **점선**이다. 고르는 것이 아니라
                  고르기를 비껴가는 길이라, 실선 칩과 섞이면 선택지로 읽힌다 */}
              {axis.name !== 'subject' && (
                <button
                  type="button"
                  disabled={busy}
                  aria-expanded={writing === axis.name}
                  onClick={() => {
                    setWriting((cur) => (cur === axis.name ? null : axis.name))
                    setDraft('')
                  }}
                  className={[
                    'rounded-[6px] border border-dashed px-2.5 py-1.5 text-sm transition disabled:opacity-40',
                    writing === axis.name
                      ? 'border-accent text-ink'
                      : 'border-line-2 text-mute hover:border-ink-2 hover:text-ink-2',
                  ].join(' ')}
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
                  'rounded-[6px] border border-dashed px-2.5 py-1.5 text-sm transition disabled:opacity-40',
                  skipped
                    ? 'border-accent bg-accent-soft text-ink'
                    : 'border-line-2 text-mute hover:border-ink-2 hover:text-ink-2',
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
        {/* **앞 턴으로 돌아간다.** 「다음」을 누르면 그 카드가 사라져 돌아갈
            길이 없었다 — 세 번째 턴에서 첫 턴의 화풍을 바꾸려면 처음부터
            다시 해야 했다. 고른 것은 그대로 남아 있으니 바꿀 것만 바꾸면 된다 */}
        {onPrev && (
          <button
            type="button"
            disabled={busy}
            onClick={onPrev}
            className="rounded-sm border border-line-2 px-3 py-1.5 text-sm text-ink-2 transition hover:border-ink hover:text-ink disabled:opacity-40"
          >
            이전
          </button>
        )}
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
