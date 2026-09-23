import { useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { ApiError } from '@/shared/api/client'
import { useStyles } from '@/features/gallery/api/queries'
import { useAvailability, useStartPlay, useTodayStat } from '@/features/vote/api/queries'
import { usePlayStore } from '@/features/vote/model/playStore'
import type { PlayMode } from '@/shared/api/schema'
import { PLAY_MODE_LABEL } from '@/features/vote/model/labels'
import { toneOf } from '@/features/vote/model/styleTone'
import { StyleSwatch } from '@/features/vote/ui/StyleSwatch'

/* SC-06 투표 시작.
 *
 * **무엇을 볼지만 고르게 한다. 누가 나올지는 고르지 못한다.**
 * 참가작을 미리 보여주지 않는다 — 보여주면 다시 돌려서 원하는 조합을 만든다.
 *
 * ── 세 걸음을 한 화면에 쌓는다 ────────────────────────────
 *
 * 처음에는 넷을 한 화면에 늘어놨다(화풍 일곱 · 방식 셋 · 횟수 셋 · 시작).
 * 들어온 순간 시작 버튼이 회색이라 첫 화면부터 막혀 있었다.
 *
 * 그다음엔 걸음마다 **화면을 갈아끼웠다.** 화풍을 고르면 화풍 목록이
 * 사라지고 방식 카드가 그 자리에 들어앉았다. 막힘은 없어졌는데 누를 때마다
 * 페이지가 바뀌는 것처럼 보여서, 세 걸음이 한 벌이라는 게 안 읽혔다.
 *
 * 지금은 **쌓는다.** 고른 것은 그 자리에 한 줄로 접히고, 다음 물음이 그
 * 아래에서 올라온다. 위로 스크롤하면 지나온 답이 순서대로 남아 있고,
 * 아무 줄이나 눌러 그 걸음으로 돌아간다.
 *
 *   ① 어떤 그림을 볼까요   화풍
 *   ② 어떻게 섞을까요      방식
 *   ③ 몇 쌍 볼까요        횟수 — 고르는 순간 시작한다
 */

/* **설명을 붙이지 않는다.** 「최근 30일 안에 올라온 작품 위주」,「5분쯤」 같은
   줄을 칸마다 달아뒀었는데, 고르는 데 도움이 안 되면서 자리만 먹었다.
   이름이 이미 그 뜻이다 — 「최신」이 무엇인지 설명이 필요하면 이름이 틀린 것이다.

   못 고르는 칸도 예외가 아니다. 「이 스타일은 최대 15쌍」을 20쌍 밑에 달아
   뒀었는데, 칸이 흐려진 것만으로 못 고른다는 건 이미 읽힌다 */
const MODES: Array<{ key: PlayMode; label: string }> = [
  { key: 'RECOMMENDED', label: PLAY_MODE_LABEL.RECOMMENDED },
  { key: 'RECENT', label: PLAY_MODE_LABEL.RECENT },
  { key: 'TOP', label: PLAY_MODE_LABEL.TOP },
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

  const availOf = (id: string) => availability.data?.find((a) => a.styleId === id)
  const chosen = styleId ? availOf(styleId) : null
  const chosenStyle = styles.data?.find((s) => s.id === styleId) ?? null

  const step = styleId === null ? 1 : mode === null ? 2 : 3

  /* 새로 열린 걸음으로 초점을 옮긴다. 안 옮기면 키보드로 넘어온 사람은
     방금 뜬 것을 못 찾고 탭을 처음부터 다시 훑어야 한다 */
  const openRef = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (step > 1) openRef.current?.focus()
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
      /* **고른 값을 그대로 보낸다.**
       *
       * 전에는 스타일의 최대 쌍 수로 깎아서 보냈다(20을 골랐는데 후보가
       * 모자라면 15로). 그런데 서버는 `targetPairs` 를 **10·20·null 셋만**
       * 받는다(`PlayStartRequest.isTargetPairsAllowed`). 15를 보내면
       * `VALIDATION_FAILED` 로 떨어져서 시작 자체가 안 된다.
       *
       * 넘치는 선택지는 아래에서 이미 못 누르게 막아두었고, 그래도 후보가
       * 모자라면 서버가 `NOT_ENOUGH_ARTWORKS` 로 말해준다 */
      const session = await start.mutateAsync({ styleId, mode, targetPairs: target })
      startSession(session)
      navigate(PATH.PLAY_RUN)
    } catch {
      // 오류는 useStartPlay 가 들고 있다. 화면은 그 자리에 남는다
    }
  }

  return (
    <div className="mx-auto max-w-4xl">
      {/* **제목이 물음을 눌렀었다.** 「두 장 중 마음에 드는 쪽을 고릅니다」를
          제일 크게 걸어 놓고, 정작 지금 답해야 할 「어떤 그림을 볼까요」는
          12px 회색 라벨이었다. 그래서 큰 글씨는 규칙 설명인데 화면이 뭘
          시키는지는 안 읽혔다.

          규칙은 한 줄로 내리고 **물음이 제일 크다** */}
      <header className="pb-7">
        <p className="text-sm text-ink-2">두 장 중 마음에 드는 쪽을 고릅니다</p>
      </header>

      <div className="divide-y divide-line border-y border-line">
        {/* ① 화풍 */}
        <Step
          index={1}
          title="어떤 그림을 볼까요"
          open={step === 1}
          answer={chosenStyle?.name}
          swatchOf={chosenStyle?.name}
          onReopen={() => {
            setStyleId(null)
            setMode(null)
          }}
        >
          {/* ── 배치 ────────────────────────────────────────────
              2×4 헤어라인 격자 → 세로 한 줄 목록 → 지금의 타일이다.

              격자는 한 자리가 비어 어긋났고(일곱이라서), 세로 목록은 일곱
              줄을 위아래로 훑게 만들어 **한눈에 안 들어왔다.** 고르는 것은
              일곱 개뿐인데 눈이 세로로 400px 을 움직였다.

              타일을 흘려서 가운데 모은다(`flex-wrap justify-center`). 넷씩
              서고 남은 셋이 가운데 정렬돼서, 격자의 빈칸 문제 없이 한 덩어리로
              보인다. 좁아지면 셋·둘로 저절로 접힌다.

              ── 견본 ────────────────────────────────────────────
              단색과 추상 SVG 만으로는 화풍을 바로 알아보기 어려웠다. 지금은
              화풍마다 익숙한 결과물·도구를 같은 이모지 재질로 보여준다.
              `StyleSwatch` 참조 */}
          <ul className="flex flex-wrap justify-center gap-3 px-4 pb-5">
            {styles.data?.map((s) => {
              const a = availOf(s.id)
              const playable = a ? a.playable : true
              const tone = toneOf(s.name)

              return (
                <li key={s.id} className="w-[calc(50%-0.375rem)] sm:w-[calc(25%-0.5625rem)]">
                  <button
                    type="button"
                    onClick={() => setStyleId(s.id)}
                    disabled={!playable}
                    style={playable ? ({ '--wash': tone.wash } as React.CSSProperties) : undefined}
                    className={[
                      'group flex w-full flex-col items-center gap-2.5 border border-line-2 bg-surface px-3 py-4',
                      'transition duration-150 ease-out',
                      playable
                        ? 'hover:-translate-y-0.5 hover:border-ink-2 hover:bg-[var(--wash)]'
                        : 'cursor-not-allowed opacity-45',
                    ].join(' ')}
                  >
                    <StyleSwatch
                      name={s.name}
                      className="size-20 shrink-0 transition-transform duration-150 ease-out group-hover:scale-105"
                    />

                    <span className="font-display text-lg leading-tight text-ink">{s.name}</span>

                    {/* 못 누르는 칸만 한 줄 더 쓴다. 왜 막혔는지는 그 자리에서
                        말해야 한다 — 비활성 버튼 하나만 두면 그 앞에서 멈춘다 */}
                    {!playable && (
                      <span className="font-mono text-xs text-ink-2">{a?.reason ?? '준비 중'}</span>
                    )}
                  </button>
                </li>
              )
            })}
          </ul>
        </Step>

        {/* ② 방식. 화풍이 정해져야 나타난다 */}
        {step >= 2 && (
          <Step
            ref={step === 2 ? openRef : undefined}
            index={2}
            title="어떻게 섞을까요"
            open={step === 2}
            answer={mode ? PLAY_MODE_LABEL[mode] : undefined}
            onReopen={() => setMode(null)}
          >
            <Row>
              {MODES.map((m) => (
                <Choice key={m.key} label={m.label} onClick={() => setMode(m.key)} />
              ))}
            </Row>
          </Step>
        )}

        {/* ③ 횟수. 누르는 순간 시작한다 */}
        {step >= 3 && (
          <Step ref={openRef} index={3} title="몇 쌍 볼까요" open>
            <Row>
              {COUNTS.map((c) => {
                /* 화풍마다 만들 수 있는 쌍이 다르다. 넘는 선택지는 막고
                   그 자리에서 왜인지 말한다 */
                const tooMany = !!chosen && c.value !== null && c.value > chosen.maxPairs
                return (
                  <Choice
                    key={c.label}
                    label={c.label}
                    disabled={tooMany || start.isPending}
                    busy={start.isPending}
                    onClick={() => void begin(c.value)}
                  />
                )
              })}
            </Row>

            {start.isError && (
              <p role="alert" className="px-4 pb-4 text-sm text-accent">
                {startFailure(start.error, start.variables?.targetPairs ?? null)}
              </p>
            )}
          </Step>
        )}
      </div>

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

/* 왜 못 시작했는지. **서버가 이유를 코드로 준다** — 「잠시 후 다시」로 뭉개면
   후보가 모자란 스타일에서 같은 버튼을 계속 누르게 된다.
   `02_Backend/docs/features/evaluation/api.md` 2.3 */
function startFailure(error: unknown, target: number | null): string {
  if (error instanceof ApiError) {
    if (error.serverCode === 'NOT_ENOUGH_ARTWORKS') {
      /* **스타일 탓으로 돌리지 않는다.** 「이 스타일은 작품이 모자랍니다」라고만
         적어 뒀었는데, 일러스트는 94장이 있는데도 이 말이 떴다 — 모자란 건
         스타일이 아니라 **고른 조합의 후보**다. 「상위」는 상위 30%만 겨루게 해서
         후보를 3분의 1로 줄인다.

         위 「몇 쌍 볼까요」의 비활성 판정은 `maxPairs` 를 쓰는데 그 값은 전체 작품
         기준이라 모드를 모른다. 그래서 눌리는 채로 남았다가 여기서 막힌다 —
         서버가 몇 장인지 알려주므로 그 수를 그대로 말해준다.

         **「N쌍까지 됩니다」라고 말하지 않는다.** 서버가 받는 값은 10·20·null
         셋뿐이라(`PlayStartRequest.isTargetPairsAllowed`) 「7쌍까지」라고 해봤자
         고를 수가 없다. 지금 자리에서 실제로 누를 수 있는 것만 가리킨다 */
      const have = countOf(error.detail, 'currentCount')
      if (have === null) return '고른 조건에 겨룰 작품이 모자랍니다. 다른 조합을 골라주세요'
      /* 「계속」이 막힌 것이면 더 줄일 쌍 수가 없다. 남은 길은 조합을 바꾸는 것뿐 */
      if (target === null) {
        return `고른 조건에는 작품이 ${have}장뿐입니다. 「추천·최신」으로 고르거나 다른 화풍을 골라주세요`
      }
      return `고른 조건에는 작품이 ${have}장뿐이라 ${target}쌍은 안 됩니다. 「계속」으로 하거나 「추천·최신」으로 골라주세요`
    }
    if (error.serverCode === 'STYLE_NOT_FOUND') return '없는 스타일입니다'
  }
  return '시작하지 못했습니다. 잠시 후 다시 눌러주세요'
}

/** 서버가 details 에 실어 준 수. 모양이 다르면 null 이고 화면은 일반 문구로 떨어진다 */
function countOf(detail: unknown, key: string): number | null {
  if (typeof detail !== 'object' || detail === null) return null
  const raw = (detail as Record<string, unknown>)[key]
  const n = typeof raw === 'string' ? Number(raw) : raw
  return typeof n === 'number' && Number.isFinite(n) ? n : null
}

/* 걸음 하나. 열려 있으면 고르는 칸이 펼쳐지고, 답하면 한 줄로 접힌다.
 *
 * **접힌 줄도 누를 수 있다.** 되돌아가는 길을 따로 만들면(「← 뒤로」)
 * 지나온 답이 어디 있는지와 고치는 법이 서로 다른 자리가 된다.
 * 답이 적힌 그 줄을 누르는 게 제일 짧다. */
function Step({
  ref,
  index,
  title,
  open,
  answer,
  swatchOf,
  onReopen,
  children,
}: {
  ref?: React.RefObject<HTMLDivElement | null>
  index: number
  title: string
  open: boolean
  /** 접혔을 때 보여줄 고른 값 */
  answer?: string
  /** 화풍은 견본이 곧 이름표라 접힌 줄에도 같이 단다 */
  swatchOf?: string
  onReopen?: () => void
  children: React.ReactNode
}) {
  if (!open) {
    return (
      <button
        type="button"
        onClick={onReopen}
        // 걸음 번호와 「바꾸기」까지 이름에 섞이면 무엇을 되돌리는 줄인지 흐려진다
        aria-label={`${title}, ${answer ?? ''} 바꾸기`}
        className="group flex w-full items-center gap-3 px-4 py-3 text-left transition-colors hover:bg-sunken"
      >
        <span
          aria-hidden="true"
          className="flex size-6 shrink-0 items-center justify-center border border-line font-mono text-xs tabular-nums text-mute"
        >
          {index}
        </span>
        <span className="text-sm text-ink-2">{title}</span>

        <span className="ml-auto flex items-center gap-2">
          {swatchOf && <StyleSwatch name={swatchOf} className="size-5 shrink-0" />}
          <span className="font-display text-base text-ink">{answer}</span>
          <span className="text-xs text-mute opacity-0 transition-opacity group-hover:opacity-100">
            바꾸기
          </span>
        </span>
      </button>
    )
  }

  return (
    /* **새 걸음은 아래에서 올라온다.** 같은 자리에 툭 나타나면 방금 누른
       것이 먹혔는지 알 수가 없다 */
    <div ref={ref} tabIndex={-1} className="arc-rise outline-none">
      {/* 열린 걸음의 물음은 **이 화면에서 제일 큰 글씨**다. 지금 답할 것이
          하나뿐이므로 그것이 제목 노릇을 한다. 걸음 번호는 네모 안에 넣어
          아래 물감 덩어리와 같은 말을 쓰게 한다 */}
      <div className="flex items-center gap-3 px-4 pb-3 pt-5">
        <span
          aria-hidden="true"
          className="flex size-6 shrink-0 items-center justify-center border border-line-2 font-mono text-xs tabular-nums text-ink-2"
        >
          {index}
        </span>
        <h2 className="font-display text-2xl leading-tight text-ink">{title}</h2>
      </div>
      {children}
    </div>
  )
}

/** 나란한 칸들. 셋이 한 줄에 들어간다 */
function Row({ children }: { children: React.ReactNode }) {
  return <div className="grid gap-3 px-4 pb-5 sm:grid-cols-3">{children}</div>
}

/** 고르는 칸 하나. 누르면 다음 걸음으로 간다 */
function Choice({
  label,
  disabled,
  busy,
  onClick,
}: {
  label: string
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
        'flex h-full w-full flex-col items-start justify-end gap-1 border border-line-2 bg-surface px-5 py-5 text-left',
        'transition duration-150 ease-out',
        disabled
          ? 'cursor-not-allowed opacity-45'
          : 'hover:-translate-y-0.5 hover:border-ink-2 hover:bg-accent-soft/40',
      ].join(' ')}
    >
      <span className="font-display text-xl leading-tight text-ink">{label}</span>
      {busy && <span className="font-mono text-xs text-mute">준비 중</span>}
    </button>
  )
}
