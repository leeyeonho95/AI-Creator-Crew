import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useAvailability, useStartPlay, useTodayStat } from '@/features/vote/api/queries'
import { usePlayStore } from '@/features/vote/model/playStore'
import type { PlayMode } from '@/shared/api/schema'
import { PLAY_MODE_LABEL } from '@/features/vote/model/labels'

/* SC-06 투표 시작.
 *
 * **무엇을 볼지만 고르게 한다. 누가 나올지는 고르지 못한다.**
 * 참가작을 미리 보여주지 않는다 — 보여주면 다시 돌려서 원하는 조합을 만든다.
 *
 * ── 한 번에 하나만 묻는다 ──────────────────────────────────
 *
 * 처음에는 넷을 한 화면에 늘어놨다. 스타일 8개 · 방식 3개 · 횟수 3개 · 시작
 * 버튼. 들어온 순간 시작 버튼이 회색이라 첫 화면부터 막혀 있었고,
 * 블라인드로 그림을 고르는 놀이인데 신청서처럼 생겼다.
 *
 * 그다음엔 스타일만 누르면 바로 시작하게 했다. 막힘은 없어졌는데 방식과
 * 횟수가 접힌 채라 있는 줄도 모르고 지나갔다.
 *
 * 지금은 **세 걸음으로 나눠 하나씩 묻는다.**
 *
 *   ① 어떤 그림을 볼까요   스타일
 *   ② 어떻게 섞을까요      방식
 *   ③ 몇 쌍 볼까요        횟수 — 고르는 순간 시작한다
 *
 * 걸음마다 카드가 아래에서 올라온다. 무엇을 눌러서 이게 나왔는지가 이어진다.
 * 뒤로 갈 수 있고, 지나온 선택은 카드 머리에 남아 있다.
 */

/* **설명을 붙이지 않는다.** 「최근 30일 안에 올라온 작품 위주」,「5분쯤」 같은
   줄을 칸마다 달아뒀었는데, 고르는 데 도움이 안 되면서 자리만 먹었다.
   이름이 이미 그 뜻이다 — 「최신」이 무엇인지 설명이 필요하면 이름이 틀린 것이다.

   못 고르는 칸만 예외다. 왜 막혔는지는 그 자리에서 말해야 한다 */
const MODES: Array<{ key: PlayMode; label: string }> = [
  { key: 'recommended', label: PLAY_MODE_LABEL.recommended },
  { key: 'recent', label: PLAY_MODE_LABEL.recent },
  { key: 'top', label: PLAY_MODE_LABEL.top },
]

const COUNTS: Array<{ label: string; value: number | null }> = [
  { label: '10쌍', value: 10 },
  { label: '20쌍', value: 20 },
  { label: '계속', value: null },
]

export default function PlayStartPage() {
  const navigate = useNavigate()
  const styles = useStyles()
  const availability = useAvailability()
  const today = useTodayStat()
  const start = useStartPlay()
  const startSession = usePlayStore((s) => s.start)

  const [styleId, setStyleId] = useState<string | null>(null)
  const [mode, setMode] = useState<PlayMode | null>(null)

  const cardRef = useRef<HTMLDivElement>(null)
  const availOf = (id: string) => availability.data?.find((a) => a.styleId === id)
  const chosen = styleId ? availOf(styleId) : null
  const styleName = styles.data?.find((s) => s.id === styleId)?.name ?? ''

  const step = styleId === null ? 1 : mode === null ? 2 : 3

  /* 카드가 올라오면 거기로 초점을 옮긴다. 안 옮기면 키보드로 넘어온 사람은
     방금 뜬 것을 못 찾고 탭을 처음부터 다시 훑어야 한다 */
  useEffect(() => {
    if (step > 1) cardRef.current?.focus()
  }, [step])

  // 되돌아가는 길은 항상 열어 둔다. 잘못 눌렀을 때 새로고침 말고는 길이 없으면 안 된다
  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      if (e.key !== 'Escape') return
      if (mode !== null) setMode(null)
      else setStyleId(null)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [mode])

  async function begin(target: number | null) {
    if (!styleId || mode === null || start.isPending) return
    try {
      /* 한 작품은 세션에 한 번만 나오므로 스타일마다 만들 수 있는 쌍이 정해져
         있다. 20쌍을 골랐는데 조용히 15쌍에서 끝나면 속은 기분이 드니까,
         보내기 전에 그 스타일의 최대치로 내린다 */
      const max = chosen?.maxPairs
      const fitted = target !== null && max !== undefined && target > max ? max : target

      const session = await start.mutateAsync({ styleId, mode, targetPairs: fitted })
      startSession(session)
      navigate(PATH.PLAY_RUN)
    } catch {
      // 오류는 useStartPlay 가 들고 있다. 화면은 그 자리에 남는다
    }
  }

  return (
    <div className="mx-auto max-w-5xl">
      <header className="pb-6">
        <h1 className="font-display text-2xl leading-tight text-ink sm:text-3xl">
          두 장 중 마음에 드는 쪽을 고릅니다
        </h1>
        <p className="mt-2 text-sm text-ink-2">
          창작자도 레이팅도 보이지 않습니다. 그림만 보고 고르면 됩니다
        </p>
      </header>

      {step === 1 ? (
        /* 뒤로 왔을 때도 올라온다. 같은 자리에 툭 나타나면 돌아온 건지
           아무 일도 안 일어난 건지 구분이 안 된다 */
        <section key="styles" className="arc-rise">
          <p className="border-b border-line pb-2 text-xs uppercase text-ink-2">
            어떤 그림을 볼까요
          </p>

          <ul className="grid grid-cols-2 gap-px bg-line sm:grid-cols-4">
            {styles.data?.map((s) => {
              const a = availOf(s.id)
              const playable = a ? a.playable : true

              return (
                <li key={s.id}>
                  <button
                    type="button"
                    onClick={() => setStyleId(s.id)}
                    disabled={!playable}
                    className={[
                      /* **칸을 크게 잡는다.** 납작하면 여덟 개가 위쪽에 몰려서
                         화면 아래 절반이 죽고, 고르는 화면이 아니라 목록으로
                         읽힌다. 이름을 칸 아래쪽에 붙이면 벽에 걸린 문처럼 보인다 */
                      'flex h-full min-h-[8.5rem] w-full flex-col items-start justify-end gap-1 bg-bg px-5 pb-5 pt-8 text-left',
                      'transition duration-150 ease-out',
                      playable
                        ? 'hover:-translate-y-0.5 hover:bg-accent-soft/40'
                        : 'cursor-not-allowed opacity-45',
                    ].join(' ')}
                  >
                    <span className="font-display text-xl leading-tight text-ink">{s.name}</span>

                    {playable && a ? (
                      <span className="font-mono text-xs text-mute">
                        {a.workCount}장 · 최대 {a.maxPairs}쌍
                      </span>
                    ) : (
                      /* 못 누르는 칸이 스스로 왜인지 말한다. 비활성 버튼 하나만
                         두면 사용자가 그 앞에서 멈춘다 */
                      <span className="font-mono text-xs text-ink-2">{a?.reason ?? '준비 중'}</span>
                    )}
                  </button>
                </li>
              )
            })}
          </ul>
        </section>
      ) : (
        <Card
          ref={cardRef}
          crumbs={step === 2 ? [styleName] : [styleName, MODES.find((m) => m.key === mode)!.label]}
          title={step === 2 ? '어떻게 섞을까요' : '몇 쌍 볼까요'}
          onBack={() => (step === 3 ? setMode(null) : setStyleId(null))}
        >
          {/* **걸음이 바뀔 때마다 다시 올라온다.** key 가 바뀌면서 다시 마운트되기
              때문이다. 없으면 카드 안 내용만 소리 없이 갈아끼워져서, 방금 누른
              것이 먹혔는지 알 수가 없다 */}
          {step === 2 ? (
            <ul key="modes" className="arc-rise grid gap-px bg-line sm:grid-cols-3">
              {MODES.map((m) => (
                <li key={m.key}>
                  <Choice label={m.label} onClick={() => setMode(m.key)} />
                </li>
              ))}
            </ul>
          ) : (
            <ul key="counts" className="arc-rise grid gap-px bg-line sm:grid-cols-3">
              {COUNTS.map((c) => {
                /* 스타일마다 만들 수 있는 쌍이 다르다. 넘는 선택지는 막고
                   그 자리에서 왜인지 말한다 */
                const tooMany = !!chosen && c.value !== null && c.value > chosen.maxPairs
                return (
                  <li key={c.label}>
                    <Choice
                      label={c.label}
                      desc={tooMany ? `이 스타일은 최대 ${chosen.maxPairs}쌍` : undefined}
                      disabled={tooMany || start.isPending}
                      busy={start.isPending}
                      onClick={() => void begin(c.value)}
                    />
                  </li>
                )
              })}
            </ul>
          )}

          {start.isError && (
            <p role="alert" className="pt-4 text-sm text-accent">
              시작하지 못했습니다. 잠시 후 다시 눌러주세요
            </p>
          )}
        </Card>
      )}

      {today.data && (
        // 한도는 토큰으로만 센다. 투표와 안목 게임이 합산되므로
        // 「쌍」으로 남은 양을 말하면 게임을 한 만큼 어긋난다
        <p className="pt-6 text-xs text-mute">
          오늘 {today.data.pairsDone}쌍 비교 · {today.data.tokensEarned} T 획득
          {today.data.limitReached ? (
            <span className="ml-1 text-accent">오늘 토큰은 다 받았어요</span>
          ) : (
            <> · 한도까지 {today.data.dailyRewardCap - today.data.tokensEarned} T</>
          )}
        </p>
      )}
    </div>
  )
}

/** 다음 걸음. 아래에서 올라온다 */
function Card({
  ref,
  crumbs,
  title,
  onBack,
  children,
}: {
  ref: React.RefObject<HTMLDivElement | null>
  crumbs: string[]
  title: string
  onBack: () => void
  children: React.ReactNode
}) {
  return (
    <section
      ref={ref}
      tabIndex={-1}
      className="arc-rise border border-line-2 bg-surface outline-none"
    >
      <header className="flex flex-wrap items-center gap-x-3 gap-y-1 border-b border-line px-5 py-3">
        <button
          type="button"
          onClick={onBack}
          className="text-sm text-ink-2 transition hover:text-ink"
        >
          ← 뒤로
        </button>

        {/* 지나온 선택을 남겨 둔다. 지우면 지금 무엇에 대해 고르는지가 사라진다 */}
        {crumbs.map((c) => (
          <span key={c} className="font-mono text-xs text-mute">
            {c}
          </span>
        ))}

        <h2 className="ml-auto font-display text-lg text-ink">{title}</h2>
      </header>

      <div className="p-px">{children}</div>
    </section>
  )
}

/** 고르는 칸 하나. 누르면 다음 걸음으로 간다 */
function Choice({
  label,
  desc,
  disabled,
  busy,
  onClick,
}: {
  label: string
  /** 못 고르는 칸이 왜인지 말할 때만. 평소에는 없다 */
  desc?: string
  disabled?: boolean
  busy?: boolean
  onClick: () => void
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className={[
        'flex h-full w-full flex-col items-start justify-end gap-1 bg-bg px-5 pb-5 pt-8 text-left',
        'transition duration-150 ease-out',
        disabled
          ? 'cursor-not-allowed opacity-45'
          : 'hover:-translate-y-0.5 hover:bg-accent-soft/40',
      ].join(' ')}
    >
      <span className="font-display text-xl leading-tight text-ink">{label}</span>
      {(busy || desc) && (
        <span className="font-mono text-xs text-mute">{busy ? '준비 중' : desc}</span>
      )}
    </button>
  )
}
