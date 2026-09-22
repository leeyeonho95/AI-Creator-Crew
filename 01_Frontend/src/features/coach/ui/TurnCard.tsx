import { useState } from 'react'
import { ASSET } from '@/shared/config/asset'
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

/** `golden hour` -> `golden-hour`.
 *
 *  ⚠️ **서버와 같은 규칙이어야 한다.** `05_ML/tools/import_samples.py` 와
 *     `build_samples_plan.py` 의 `slug()` 가 이 규칙으로 파일 이름을 짓는다.
 *     한쪽만 바꾸면 이미지를 조용히 못 찾는다 */
const slug = (t: string) =>
  t
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')

/** 보기 이미지가 있는 기준.
 *
 *  **이름만 보고 못 고르는 것들이다.** 「빛줄기」·「하이키」·「접사」는 글자만
 *  있으면 아는 사람만 쓸 수 있고, 그러면 가이드가 초보를 못 돕는다.
 *
 *  2026-09-22 현재 **스물여섯 장이 다 있다** (조명 9 · 거리 7 · 높이 5 · 색감 5).
 *  그래도 `onError` 로
 *  숨기는 장치는 남긴다 — 선택지가 늘면 그 칩만 글자로 남으면 되고, 그게
 *  이미지가 깨진 채 뜨는 것보다 낫다.
 *  규격과 파일 이름은 `01_Frontend/public/coach/samples/README.md` 다 */
const WITH_SAMPLES = new Set(['lighting', 'composition_shot', 'composition_angle', 'mood'])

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
        const shown = WITH_SAMPLES.has(axis.name)

        return (
          <div key={axis.name} className="mt-3 border-t border-line-2 pt-3">
            {/* **질문과 이유를 한 줄에 둔다.** 줄을 나누면 질문 사이 간격이 벌어져
                한 턴이 화면을 넘어간다. 이유는 흐리게 옆에 붙여 곁말로 읽히게 한다 */}
            <p className="text-sm leading-snug text-ink">
              {q.text}
              {q.why && <span className="ml-2 text-xs text-mute">{q.why}</span>}
            </p>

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
                const on = picked?.entry?.ko === o.ko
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
                    {shown && <Sample axis={axis.name} term={o.term} alt={o.ko} />}
                    {/* **한국어만 둔다.** 영어와 「검증됨」(✓)을 같이 얹으면 칩마다
                        두 줄이 되어 고르는 일보다 읽는 일이 많아진다. 영어는 끝의
                        「만들어진 프롬프트」 카드에 완성된 문장으로 한 번에 보여준다 */}
                    <span className="text-sm font-medium leading-tight">{o.ko}</span>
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

/** 선택지 보기 이미지.
 *
 *  **없으면 사라진다.** 조명 9장은 GPU 가 필요해서 아직 없는데, 그때 깨진
 *  이미지 아이콘이 뜨면 칩이 오히려 더 읽기 어려워진다. `onError` 로 숨기면
 *  글자만 남은 예전 모습으로 돌아간다 — 그게 안전한 실패다.
 */
function Sample({ axis, term, alt }: { axis: string; term: string; alt: string }) {
  const [gone, setGone] = useState(false)
  if (gone) return null
  return (
    <img
      src={`${ASSET}coach/samples/${axis}/${slug(term)}.webp`}
      alt={alt}
      loading="lazy"
      onError={() => setGone(true)}
      /* **고정 크기다.** `w-full` 로 두면 칩 너비를 따라가서, 낱말이 긴 칩만
         그림이 커진다 — 나란히 놓인 보기들이 서로 다른 크기가 된다 */
      className="block size-14 shrink-0 rounded-[4px] bg-sunken object-cover"
    />
  )
}
