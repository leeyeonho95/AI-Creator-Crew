import { useState } from 'react'
import type { CoachAxis, CoachOption } from '../api/schema'
import { saveImage } from '../lib/saveImage'
import { MAX_PICK, type Shot, type useRevise } from '../model/useRevise'
import { hasSample } from '../lib/optionSample'
import { labelOf } from '../lib/optionLabel'
import { OptionSample } from './OptionSample'
import { CopyPrompt } from './CopyPrompt'
import { ShotImage } from './ShotImage'

/** 화풍 기준의 이름. **다른 기준과 다르게 말해야 해서** 여기서만 이름으로 가른다 —
 *  문장 맨 앞에 오고 그림 전체를 정하니 구도까지 바뀐다 */
const STYLE = 'style'

/* 생성 이후 — 고쳐가기 화면.
 *
 * 프로토타입의 `stage0` · `pickBase` · `askWhich` · `askReplace` · `applyChange` 를
 * 한 컴포넌트에서 단계별로 그린다. 상태는 전부 `useRevise` 가 들고 있다.
 *
 * **설명이 이 화면의 절반이다.** 버튼만 늘어놓으면 「왜 두 곳까지만인지」,
 * 「왜 여러 장을 뽑는지」를 모른 채 누르게 되고, 그러면 배우는 게 없다.
 */

type R = ReturnType<typeof useRevise>

interface ReviseCardProps {
  r: R
  busy: boolean
  /** 같은 문장으로 더 뽑기 */
  onMore: (count: number) => void
  /** 바꾼 문장으로 뽑기 */
  onApply: () => void
  /** 이 그림으로 끝내기 */
  onKeepShot: () => void
  /** 고른 모델이 **기준 그림에서 고칠 수 있나.** 문구가 여기서 갈린다 */
  canEdit?: boolean
  /** 비교에서 **「지금」 그림을 안고 이어 고치기.**
   *
   *  「이전」 쪽은 `r.again()` 하나로 끝나지만(정해진 것이 그대로다), 이쪽은
   *  바꾼 것을 `chosen` 에 얹고 문장도 갈아 끼워야 해서 **위로 올려보내야** 한다 */
  onContinueFresh: () => void
  /** 방금 나온 것들. 비교의 「지금」 */
  fresh: Shot[]
  /** 지금 만들 수 없는 이유. 「모델을 고르세요」·「토큰 N 개 부족」.
   *
   *  ⚠️ **없으면 눌러도 아무 일이 안 일어난다.** 페이지의 `startBatch` 가
   *     `if (!model) return` 으로 조용히 삼키는데, 화면에는 아무 말도 안 뜨니
   *     버튼이 고장 난 것으로 보인다. 실제로 그렇게 걸렸다 (2026-09-23) */
  blockedReason?: string | null
}

export function ReviseCard({
  r,
  busy,
  onMore,
  onApply,
  onKeepShot,
  canEdit = false,
  onContinueFresh,
  fresh,
  blockedReason = null,
}: ReviseCardProps) {
  if (r.stage === 'none') return null

  return (
    <div className="arc-rise rounded-sm border border-line-2 bg-surface p-3">
      {r.note && <p className="mb-2 text-xs text-ink-2">{r.note}</p>}

      {/* **왜 못 만드는지 먼저 말한다.** 이게 없으면 「두 장 더」나 「이걸로 바꿔서
          만들기」를 눌러도 아무 일이 없고, 사용자는 버튼이 고장 난 줄 안다 */}
      {blockedReason && (
        <p className="mb-2 rounded-sm bg-sunken px-2.5 py-2 text-xs text-ink-2">
          {blockedReason}. 먼저 해결해야 만들 수 있어요
        </p>
      )}

      {/* ── 한 장 나왔다 ───────────────────────── */}
      {r.stage === 'shot' && (
        <>
          <Shots shots={r.baseSet} />
          {/* ⚠️ 전에는 「이 그림으로 할게요」였다. 누르면 가이드만 꺼져서 대화도
              고른 것도 그림도 사라졌는데, **무엇을 한 건지 이름이 말해주지 않았다.**
              이제 올리기로 간다 — 이름과 하는 일이 같아진다 (2026-09-23) */}
          <Acts>
            <Primary onClick={onKeepShot} disabled={busy}>
              이 그림으로 작품 올리기
            </Primary>
            <Ghost onClick={r.wantFix} disabled={busy}>
              고치고 싶어요
            </Ghost>
          </Acts>
        </>
      )}

      {/* ── 0단계 · 운인가 문장인가 ─────────────── */}
      {r.stage === 'fork' && (
        <>
          <Lead>두 가지 길이 있어요</Lead>
          {/* **왜 달라지는지를 말한다.** 「운」이라고만 하면 결과를 부를 뿐 원인이 안
              보여서, 같은 문장으로 더 뽑는 이유가 설명되지 않는다. 시드가 무엇인지
              한 줄 배우고 가는 게 이 화면의 값이다 */}
          <p className="mt-1 text-sm text-ink-2">
            같은 문장이라도 <b className="text-ink">시드</b>가 다르면 다른 그림이 나옵니다. 시드는
            그림이 시작되는 난수라, <b className="text-ink">문장만큼 결과를 크게 바꿔요.</b>
          </p>
          <div className="mt-3 grid gap-2 sm:grid-cols-2">
            <Fork
              title={`같은 문장으로 ${MAX_PICK}장 더`}
              desc="문장은 그대로 두고 시드만 바꿉니다. 여럿이 비슷하게 아쉬우면 문장 문제, 제각각이면 시드 탓이에요"
              primary
              disabled={busy}
              onClick={() => {
                r.toMore()
                onMore(2)
              }}
            />
            <Fork
              title="문장 고치기"
              desc={`어디를 바꿀지 고릅니다. 한 번에 ${MAX_PICK}곳까지`}
              disabled={busy}
              onClick={r.toWhich}
            />
          </div>
        </>
      )}

      {/* ── 기준 고르기 ───────────────────────── */}
      {r.stage === 'pick' && (
        <>
          <Lead>문장은 같고 시드만 달라요</Lead>
          <p className="mt-1 text-sm text-ink-2">
            비슷하게 아쉬우면 <b className="text-ink">문장</b> 문제고, 제각각이면{' '}
            <b className="text-ink">시드</b> 탓이에요. 이어서 고칠 기준 한 장을 고르세요.
          </p>
          <div className="mt-3 flex flex-wrap gap-2">
            {r.baseSet.map((s) => (
              /* 버튼 안에 버튼을 넣을 수 없어 저장은 **밖에** 둔다 */
              <div key={s.workId} className="flex flex-col items-center gap-1">
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => r.useAsBase(s)}
                  className="rounded-sm border border-line-2 p-1 transition hover:border-accent disabled:opacity-40"
                >
                  <img src={s.url} alt="후보" className="h-44 w-auto rounded-[2px] bg-sunken" />
                </button>
                <SaveButton shot={s} />
              </div>
            ))}
          </div>
        </>
      )}

      {/* ── 1단계 · 어디를 바꿀까 ────────────────── */}
      {r.stage === 'which' && (
        <>
          <Lead>어디를 바꿔볼까요?</Lead>
          <p className="mt-1 text-sm text-ink-2">
            <b className="text-ink">한 번에 {MAX_PICK}곳까지</b> 고를 수 있어요. 세 곳을 같이 바꾸면
            어느 것 때문에 달라졌는지 알 수 없습니다.
          </p>
          <div className="mt-3 space-y-1">
            {r.axes.map((a) => {
              const v = r.valueOf(a.name)
              const on = r.picked.includes(a.name)
              return (
                <button
                  key={a.name}
                  type="button"
                  aria-pressed={on}
                  disabled={busy}
                  onClick={() => r.togglePick(a.name)}
                  className={[
                    'flex w-full items-center gap-2 rounded-sm border px-2.5 py-1.5 text-left transition',
                    on
                      ? 'border-accent bg-accent-soft'
                      : 'border-line-2 hover:border-accent hover:bg-accent-soft',
                    'disabled:opacity-40',
                  ].join(' ')}
                >
                  <b className="min-w-[5.5rem] text-sm text-ink">{a.ko}</b>
                  <span className="flex-1 truncate text-xs text-ink-2">
                    {v ? labelOf(a.name, v) : '아직 정하지 않음. 지금은 모델 기본값이 나와요'}
                  </span>
                  <span className={['text-xs', v ? 'text-accent' : 'text-mute'].join(' ')}>
                    {v ? '정해둠' : '비어 있음'}
                  </span>
                </button>
              )
            })}
          </div>
          <Acts>
            <Primary onClick={r.toReplace} disabled={busy || !r.picked.length}>
              선택한 곳 바꾸기
            </Primary>
            <span className="text-xs text-mute">
              {r.picked.length} / {MAX_PICK} 선택
            </span>
          </Acts>
        </>
      )}

      {/* ── 2단계 · 무엇으로 바꿀까 ─────────────── */}
      {r.stage === 'replace' && (
        <>
          {r.picked.map((name) => {
            const a = r.axes.find((x) => x.name === name)
            if (!a) return null
            return (
              <Replace
                key={name}
                axis={a}
                now={r.valueOf(name)}
                picked={r.swap[name]}
                busy={busy}
                onPick={(o) => r.chooseSwap(name, o)}
              />
            )
          })}
          {/* **교체가 기본이다.** 같은 기준에 표현이 둘이면 서로 부딪힌다 */}
          <p className="mt-2 rounded-sm bg-sunken px-2.5 py-2 text-xs text-ink-2">
            지금 것을 <b className="text-ink">교체</b>합니다. 남겨두고 하나 더 넣으면 같은 기준에
            지시가 둘이 되어 서로 부딪힐 수 있어요.
          </p>
          <Acts>
            <Primary onClick={onApply} disabled={busy || r.picked.some((n) => !r.swap[n])}>
              이걸로 바꿔서 만들기
            </Primary>
            <Ghost onClick={r.again} disabled={busy}>
              다시 고르기
            </Ghost>
          </Acts>
        </>
      )}

      {/* ── 3단계 · 이전과 지금 ────────────────── */}
      {r.stage === 'compare' && (
        <>
          <Lead>
            {r.picked.map((n) => r.axes.find((a) => a.name === n)?.ko ?? n).join(' + ')} 만 바꿨어요
          </Lead>

          <div className="mt-3 space-y-2">
            <Row label={`이전 · ${r.baseSet.length}장`} shots={r.baseSet} onContinue={r.again} />
            <Row
              label={`지금 · ${fresh.length}장`}
              shots={fresh}
              accent
              onContinue={onContinueFresh}
            />
          </div>

          {/* ⚠️ **시드를 물려준다고 「바꾼 것만 달라진다」가 되지는 않는다.**
           *
           * 전에는 여기에 「달라진 건 바꾼 항목 때문입니다」라고만 적었다.
           * 틀린 말은 아닌데 **「바꾼 것만 달라진다」로 읽혀서**, 화풍만 바꿨는데
           * 구도가 통째로 달라지면 고장으로 보인다 (2026-09-26 화면 확인).
           *
           * 시드가 고정하는 것은 **출발 노이즈뿐**이다. 거기서 어디로 걸어갈지는
           * 문장이 정한다. 화풍은 특히 크다 — 문장 맨 앞이라 뒤따르는 낱말의
           * 해석까지 바꾸고, 길이가 달라지면 뒤 낱말의 자리가 밀린다.
           *
           * **그래서 숨기지 않고 말한다.** 「화풍은 국소 수정이 아니다」는 초보가
           * 모르는 것이고, 원인을 갈라 보여주는 게 이 화면의 일이다. */}
          <p className="mt-2 text-xs text-mute">
            {canEdit
              ? /* **기준 그림을 고친 것이다.** 새로 그리지 않았으니 구도가 남는다 */
                r.picked.length >= 2
                ? '기준 그림에서 두 곳을 고쳤어요. 어느 쪽 때문에 달라졌는지는 알 수 없습니다.'
                : '기준 그림에서 고쳤어요. 그래서 바꾼 곳 말고는 그대로 남습니다.'
              : r.picked.length >= 2
                ? '두 곳을 같이 바꿨어요. 어느 쪽 때문에 달라졌는지는 알 수 없습니다.'
                : r.picked.includes(STYLE)
                  ? '같은 시드로 뽑았지만 화풍은 그림 전체를 정합니다. 구도까지 달라지는 것이 화풍을 바꾼다는 뜻이에요.'
                  : '기준 그림과 같은 시드로 뽑았어요. 문장이 바뀌면 그림 전체가 조금씩 따라 움직입니다.'}
          </p>

          {/* 무엇이 달라졌는지는 **나란히 놓아야** 보인다 */}
          <div className="mt-3 rounded-sm border border-line-2 bg-sunken p-2.5">
            <p className="text-xs text-mute">이전</p>
            <p className="font-mono text-xs leading-relaxed text-ink-2">{r.prevPrompt}</p>
            <p className="mt-2 text-xs text-mute">지금</p>
            <p className="font-mono text-xs leading-relaxed text-ink">{r.nextPrompt}</p>
          </div>

          <Acts>
            <Primary onClick={onKeepShot} disabled={busy}>
              이걸로 유지
            </Primary>
            <Ghost onClick={r.undo} disabled={busy}>
              되돌리기
            </Ghost>
            {/* 「다른 곳도 바꿔보기」는 뺐다. 이름은 「도」인데 실제로는 **방금 바꾼
                것을 버리고** 이전으로 돌아가서, 화풍을 바꾼 뒤 구도도 바꾸려 하면
                화풍이 사라졌다. 이제 그림 옆에서 어디서 이어갈지 고른다
                (2026-09-26 화면 확인) */}
          </Acts>
        </>
      )}
    </div>
  )
}

/* ── 조각들 ─────────────────────────────────── */

function Lead({ children }: { children: React.ReactNode }) {
  return <p className="text-sm font-medium text-ink">{children}</p>
}

function Acts({ children }: { children: React.ReactNode }) {
  return (
    <div className="mt-3 flex flex-wrap items-center gap-2 border-t border-line-2 pt-3">
      {children}
    </div>
  )
}

function Primary({
  children,
  ...rest
}: React.ButtonHTMLAttributes<HTMLButtonElement> & { children: React.ReactNode }) {
  return (
    <button
      type="button"
      {...rest}
      className="rounded-sm bg-accent px-3 py-1.5 text-sm text-accent-fg transition hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-40"
    >
      {children}
    </button>
  )
}

function Ghost({
  children,
  ...rest
}: React.ButtonHTMLAttributes<HTMLButtonElement> & { children: React.ReactNode }) {
  return (
    <button
      type="button"
      {...rest}
      className="rounded-sm border border-line-2 px-3 py-1.5 text-sm text-ink-2 transition hover:border-ink hover:text-ink disabled:opacity-40"
    >
      {children}
    </button>
  )
}

function Fork({
  title,
  desc,
  primary,
  ...rest
}: React.ButtonHTMLAttributes<HTMLButtonElement> & {
  title: string
  desc: string
  primary?: boolean
}) {
  return (
    <button
      type="button"
      {...rest}
      className={[
        'rounded-sm border p-3 text-left transition disabled:opacity-40',
        primary
          ? 'border-accent bg-accent-soft hover:opacity-90'
          : 'border-line-2 hover:border-accent',
      ].join(' ')}
    >
      <span className="block text-sm font-medium text-ink">{title}</span>
      <span className="mt-1 block text-xs text-ink-2">{desc}</span>
    </button>
  )
}

function Shots({ shots }: { shots: Shot[] }) {
  return (
    <div className="flex flex-wrap gap-2">
      {shots.map((s) => (
        <figure key={s.workId} className="flex flex-col items-center gap-1">
          <ShotImage shot={s} className="h-56" />
          {/* **시드를 견주는 동안만 뜬다.** 지정해서 바꿨을 때 시드가 그대로인지는
              눈으로 확인할 방법이 이것뿐이다. `import.meta.env.DEV` 로 감싸서
              배포 번들에는 통째로 안 들어간다 (`ChatStage` 와 같은 이유) */}
          {import.meta.env.DEV && s.seed != null && (
            <span className="font-mono text-[0.6875rem] tabular-nums text-mute">시드 {s.seed}</span>
          )}
          <SaveButton shot={s} />
        </figure>
      ))}
    </div>
  )
}

/** 그림 한 장 내려받기.
 *
 *  **다른 오리진이라 새 탭으로 열릴 수 있다.** 그때는 눌러도 아무 일 없는 것처럼
 *  보이므로 버튼 글자로 무슨 일이 일어났는지 말한다 */
function SaveButton({ shot }: { shot: Shot }) {
  const [state, setState] = useState<'idle' | 'busy' | 'opened'>('idle')
  return (
    <button
      type="button"
      disabled={state === 'busy'}
      onClick={async () => {
        setState('busy')
        const saved = await saveImage(shot.url, `aicc-${shot.workId}`)
        setState(saved ? 'idle' : 'opened')
      }}
      className="text-xs text-mute underline underline-offset-4 hover:text-ink disabled:opacity-40"
    >
      {state === 'busy' ? '저장 중…' : state === 'opened' ? '새 탭에서 열었어요' : '저장'}
    </button>
  )
}

function Row({
  label,
  shots,
  accent,
  onContinue,
}: {
  label: string
  shots: Shot[]
  accent?: boolean
  /** 있으면 **이 줄에서 이어 고치는 길**을 연다 (비교 화면) */
  onContinue?: () => void
}) {
  return (
    /* `items-start` 다 — 프롬프트를 펼치면 칸이 길어지는데 `items-center` 면
       왼쪽 이름표가 가운데로 내려간다 */
    <div className="flex items-start gap-2">
      <span className={['mt-1 w-20 text-xs', accent ? 'text-accent' : 'text-mute'].join(' ')}>
        {label}
        {onContinue && (
          /* **어느 그림에서 이어갈지를 그림 옆에서 고른다.** 아래 버튼줄에
             몰아두면 「이전」인지 「지금」인지가 이름만으로는 안 보인다 */
          <button
            type="button"
            onClick={onContinue}
            className="mt-1 block text-left text-xs text-accent underline-offset-2 hover:underline"
          >
            이 그림에서
            <br />
            이어 고치기
          </button>
        )}
      </span>
      <div className="flex flex-wrap gap-1.5">
        {shots.map((s) => (
          <figure key={s.workId} className="flex flex-col items-center gap-0.5">
            {/* **이전과 지금은 문장이 서로 다르다.** 여기가 그림마다 문장을
                붙여야 하는 가장 분명한 자리다 */}
            <ShotImage shot={s} className="h-36" />
            <SaveButton shot={s} />
          </figure>
        ))}
      </div>
    </div>
  )
}

function Replace({
  axis,
  now,
  picked,
  busy,
  onPick,
}: {
  axis: CoachAxis
  now: string | null
  picked?: CoachOption
  busy: boolean
  onPick: (o: CoachOption) => void
}) {
  /* 지금 들어 있는 것은 보기에서 뺀다 — 같은 걸 다시 고르면 바뀐 게 없다 */
  const opts = axis.options.filter((o) => o.ko !== now)
  const shown = hasSample(axis.name)
  return (
    <div className="mt-2 border-t border-line-2 pt-2 first:mt-0 first:border-t-0 first:pt-0">
      <p className="text-sm text-ink">{axis.ko} 를 무엇으로 바꿀까요?</p>
      {/* **거르는 데 쓰는 `now` 는 사전 글자 그대로다.** 여기서만 부르는 말로 바꾼다 */}
      <p className="mt-0.5 text-xs text-mute">
        지금은 {now ? labelOf(axis.name, now) : '비어 있음'} 입니다
      </p>
      {/* **처음 고를 때와 같은 모양이다** (`TurnCard`). 한국어만 두고 보기 이미지를
          같이 띄운다 — 같은 선택지가 화면마다 다르게 보이면 같은 것인지 모른다.
          그림이 있는 축만 칸을 맞춘다. 그림이 없으면 낱말 길이대로 흐르는 쪽이 낫다 */}
      <div
        className={[
          'mt-2 gap-1.5',
          shown ? 'grid grid-cols-[repeat(auto-fill,minmax(6.5rem,1fr))]' : 'flex flex-wrap',
        ].join(' ')}
      >
        {opts.map((o) => {
          const on = picked?.ko === o.ko
          return (
            <button
              key={o.ko}
              type="button"
              aria-pressed={on}
              disabled={busy}
              onClick={() => onPick(o)}
              className={[
                'flex flex-col gap-1 overflow-hidden rounded-[6px] border px-2.5 py-1.5 transition',
                shown ? 'items-center text-center' : 'items-start text-left',
                on
                  ? 'border-accent bg-accent-soft text-ink'
                  : 'border-line-2 text-ink hover:border-accent hover:bg-accent-soft',
                'disabled:opacity-40',
              ].join(' ')}
            >
              {shown && <OptionSample axis={axis.name} term={o.term} alt={o.ko} />}
              <span className="text-sm font-medium leading-tight">{labelOf(axis.name, o.ko)}</span>
            </button>
          )
        })}
      </div>
    </div>
  )
}
