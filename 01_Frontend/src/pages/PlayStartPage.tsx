import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Chip } from '@/shared/ui/Chip'
import { PATH } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useAvailability, useStartPlay, useTodayStat } from '@/features/vote/api/queries'
import { usePlayStore } from '@/features/vote/model/playStore'
import type { PlayMode } from '@/shared/api/schema'

/* SC-06 투표 시작.
 *
 * **무엇을 볼지만 고르게 한다. 누가 나올지는 고르지 못한다.**
 * 참가작을 미리 보여주지 않는다 — 보여주면 다시 돌려서 원하는 조합을 만든다.
 *
 * ── 결정을 하나로 ──────────────────────────────────────────
 *
 * 전에는 **결정이 넷**이었다. 스타일 8개 → 방식 3개 → 횟수 3개 → 시작 버튼.
 * 그리고 들어온 순간 시작 버튼이 회색이라 첫 화면부터 막혀 있었다.
 * 블라인드로 그림을 고르는 놀이인데 신청서처럼 생겼던 것이다.
 *
 * 지금은 **스타일을 누르면 그대로 시작한다.** 방식과 횟수에는 쓸 만한
 * 기본값이 있고(추천 · 10쌍), 바꾸고 싶은 사람만 펼친다.
 * 고를 것이 하나뿐이라 비활성 버튼도 필요 없다 — 못 누르는 칸은
 * 그 칸이 직접 왜인지 말한다.
 */

const MODES: Array<{ key: PlayMode; label: string; desc: string }> = [
  { key: 'recommended', label: '추천', desc: '새 작품과 상위 작품을 고르게 섞습니다' },
  { key: 'recent', label: '최신', desc: '최근 30일 안에 올라온 작품 위주' },
  { key: 'top', label: '상위', desc: '레이팅 상위 작품 위주' },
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

  const [mode, setMode] = useState<PlayMode>('recommended')
  const [target, setTarget] = useState<number | null>(10)
  const [showOptions, setShowOptions] = useState(false)
  /** 어느 칸을 눌러서 준비 중인지. 그 칸만 상태를 바꾼다 */
  const [starting, setStarting] = useState<string | null>(null)

  const availOf = (id: string) => availability.data?.find((a) => a.styleId === id)

  async function begin(styleId: string) {
    if (start.isPending) return
    setStarting(styleId)
    try {
      /* 한 작품은 세션에 한 번만 나오므로 스타일마다 만들 수 있는 쌍이 정해져
         있다. 20쌍을 고른 채 작은 스타일을 누르면 조용히 15쌍에서 끝나 속은
         기분이 드니까, 보내기 전에 그 스타일의 최대치로 내린다 */
      const max = availOf(styleId)?.maxPairs
      const fitted = target !== null && max !== undefined && target > max ? max : target

      const session = await start.mutateAsync({ styleId, mode, targetPairs: fitted })
      startSession(session)
      navigate(PATH.PLAY_RUN)
    } catch {
      // 오류는 useStartPlay 가 들고 있다. 여기서는 칸만 되돌린다
      setStarting(null)
    }
  }

  const modeLabel = MODES.find((m) => m.key === mode)?.label
  const countLabel = COUNTS.find((c) => c.value === target)?.label

  return (
    /* 고르는 칸 여덟이 주인공이다. 넓힌 만큼 칸이 커진다 */
    <div className="mx-auto max-w-7xl">
      <header className="pb-2">
        <h1 className="font-display text-2xl leading-tight text-ink sm:text-3xl">
          두 장 중 마음에 드는 쪽을 고릅니다
        </h1>
        <p className="mt-2 text-sm text-ink-2">
          창작자도 레이팅도 보이지 않습니다. 그림만 보고 고르면 됩니다
        </p>
      </header>

      {/* **고르는 순간 시작한다.** 스타일 선택과 시작 버튼을 하나로 합쳤다 */}
      <p className="border-b border-line pb-2 pt-6 text-xs uppercase text-ink-2">
        어떤 그림을 볼까요
      </p>

      <ul className="grid grid-cols-2 gap-px bg-line sm:grid-cols-4">
        {styles.data?.map((s) => {
          const a = availOf(s.id)
          const playable = a ? a.playable : true
          const busy = starting === s.id

          return (
            <li key={s.id}>
              <button
                type="button"
                onClick={() => void begin(s.id)}
                disabled={!playable || start.isPending}
                className={[
                  /* **칸을 크게 잡는다.** 납작하면 여덟 개가 위쪽에 몰려서
                     화면 아래 절반이 죽고, 고르는 화면이 아니라 목록으로
                     읽힌다. 이름을 칸 아래쪽에 붙이면 벽에 걸린 문처럼 보인다 */
                  'flex h-full min-h-[8.5rem] w-full flex-col items-start justify-end gap-1 bg-bg px-5 pb-5 pt-8 text-left transition',
                  playable
                    ? 'hover:bg-accent-soft/40 disabled:hover:bg-bg'
                    : 'cursor-not-allowed opacity-45',
                ].join(' ')}
              >
                <span className="font-display text-xl leading-tight text-ink">{s.name}</span>

                {busy ? (
                  <span className="font-mono text-xs text-accent">준비 중</span>
                ) : playable && a ? (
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

      {/* 기본값으로 충분한 사람은 여기를 안 본다. 바꿀 사람만 펼친다 */}
      <div className="border-b border-line">
        <button
          type="button"
          onClick={() => setShowOptions((v) => !v)}
          aria-expanded={showOptions}
          className="flex w-full items-center gap-2 py-3 text-left text-sm text-ink-2 transition hover:text-ink"
        >
          <span aria-hidden="true" className="font-mono text-xs">
            {showOptions ? '−' : '+'}
          </span>
          {modeLabel} · {countLabel ?? '계속'}
          <span className="text-mute">— 방식과 횟수 바꾸기</span>
        </button>

        {showOptions && (
          <div className="flex flex-col gap-5 pb-5 sm:flex-row sm:gap-10">
            <fieldset>
              <legend className="pb-2 text-xs uppercase text-ink-2">방식</legend>
              <div className="flex flex-wrap gap-2">
                {MODES.map((m) => (
                  <Chip key={m.key} selected={mode === m.key} onClick={() => setMode(m.key)}>
                    {m.label}
                  </Chip>
                ))}
              </div>
              <p className="mt-2 text-xs text-mute">{MODES.find((m) => m.key === mode)?.desc}</p>
            </fieldset>

            <fieldset>
              <legend className="pb-2 text-xs uppercase text-ink-2">횟수</legend>
              <div className="flex gap-2">
                {COUNTS.map((c) => (
                  <Chip
                    key={c.label}
                    selected={target === c.value}
                    onClick={() => setTarget(c.value)}
                  >
                    {c.label}
                  </Chip>
                ))}
              </div>
            </fieldset>
          </div>
        )}
      </div>

      {start.isError && (
        <p role="alert" className="pt-3 text-sm text-accent">
          시작하지 못했습니다. 잠시 후 다시 눌러주세요
        </p>
      )}

      {today.data && (
        // 한도는 토큰으로만 센다. 투표와 안목 게임이 합산되므로
        // 「쌍」으로 남은 양을 말하면 게임을 한 만큼 어긋난다
        <p className="pt-4 text-xs text-mute">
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
