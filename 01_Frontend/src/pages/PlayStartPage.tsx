import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Chip } from '@/shared/ui/Chip'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useAvailability, useStartPlay, useTodayStat } from '@/features/vote/api/queries'
import { usePlayStore } from '@/features/vote/model/playStore'
import type { PlayMode } from '@/shared/api/schema'

/* SC-06 투표 시작.
 *
 * **무엇을 볼지만 고르게 한다. 누가 나올지는 고르지 못한다.**
 * 참가작을 미리 보여주지 않는다 — 보여주면 다시 돌려서 원하는 조합을 만든다.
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

  const [styleId, setStyleId] = useState<string | null>(null)
  const [mode, setMode] = useState<PlayMode>('recommended')
  const [target, setTarget] = useState<number | null>(10)

  const availOf = (id: string) => availability.data?.find((a) => a.styleId === id)
  const chosen = styleId ? availOf(styleId) : null
  const canStart = !!styleId && chosen?.playable === true && !start.isPending

  // 한 작품은 세션에 한 번만 나온다. 10쌍이면 20장이 필요하다.
  // 그래서 스타일이 정해져야 고를 수 있는 횟수도 정해진다
  const tooMany = (v: number | null) => !!chosen && v !== null && v > chosen.maxPairs

  function chooseStyle(id: string) {
    setStyleId(id)
    // 20쌍을 고른 채 작은 스타일로 옮기면 조용히 15쌍으로 끝난다.
    // 속은 기분이 드니까 그 자리에서 가능한 최대로 내린다
    const max = availOf(id)?.maxPairs
    if (max !== undefined && target !== null && target > max) {
      const fit = COUNTS.filter((c) => c.value !== null && c.value <= max).pop()
      setTarget(fit ? fit.value : null)
    }
  }

  async function begin() {
    if (!styleId) return
    const session = await start.mutateAsync({ styleId, mode, targetPairs: target })
    startSession(session)
    navigate(PATH.PLAY_RUN)
  }

  return (
    <div className="mx-auto max-w-2xl space-y-8">
      <header>
        <h1 className="text-2xl text-ink">두 장 중 마음에 드는 쪽을 고릅니다</h1>
        <p className="mt-2 text-sm text-ink-2">
          창작자도 레이팅도 보이지 않습니다. 그림만 보고 고르면 됩니다
        </p>
      </header>

      <Field label="스타일">
        <div className="flex flex-wrap gap-2">
          {styles.data?.map((s) => {
            const a = availOf(s.id)
            return (
              <Chip
                key={s.id}
                selected={styleId === s.id}
                count={a?.workCount ?? s.workCount}
                disabled={a ? !a.playable : false}
                onClick={() => chooseStyle(s.id)}
              >
                {s.name}
              </Chip>
            )
          })}
        </div>
        {chosen && !chosen.playable && <p className="mt-2 text-sm text-accent">{chosen.reason}</p>}
      </Field>

      <Field label="방식">
        <div className="space-y-2">
          {MODES.map((m) => (
            <button
              key={m.key}
              onClick={() => setMode(m.key)}
              aria-pressed={mode === m.key}
              className={`flex w-full items-baseline gap-3 rounded-sm border px-4 py-3 text-left transition ${
                mode === m.key
                  ? 'border-accent bg-accent-soft/30'
                  : 'border-line-2 bg-surface hover:border-ink-2'
              }`}
            >
              <span className="text-sm text-ink">{m.label}</span>
              <span className="text-xs text-ink-2">{m.desc}</span>
            </button>
          ))}
        </div>
      </Field>

      <Field label="횟수">
        <div className="flex gap-2">
          {COUNTS.map((c) => (
            <Chip
              key={c.label}
              selected={target === c.value}
              disabled={tooMany(c.value)}
              onClick={() => setTarget(c.value)}
            >
              {c.label}
            </Chip>
          ))}
        </div>
        {/* 한 작품은 세션에 한 번만 나온다. 왜 못 고르는지 말해준다 */}
        {chosen && chosen.playable && (
          <p className="mt-2 text-xs text-mute">
            {chosen.workCount}장이 있어서 최대 {chosen.maxPairs}쌍까지 됩니다 · 같은 작품은 한
            세션에 한 번만 나옵니다
          </p>
        )}
      </Field>

      <div>
        <Button block onClick={begin} disabled={!canStart}>
          {start.isPending ? '준비 중' : '시작하기'}
        </Button>

        {/* 왜 못 누르는지 말해준다. 비활성 버튼만 두면 사용자가 멈춘다 */}
        {!styleId && (
          <p className="mt-2 text-center text-xs text-ink-2">스타일을 하나 골라주세요</p>
        )}

        {today.data && (
          // 한도는 토큰으로만 센다. 투표와 안목 게임이 합산되므로
          // 「쌍」으로 남은 양을 말하면 게임을 한 만큼 어긋난다
          <p className="mt-3 text-center text-xs text-mute">
            오늘 {today.data.pairsDone}쌍 비교 · {today.data.tokensEarned} T 획득
            {today.data.limitReached ? (
              <span className="ml-1 text-accent">오늘 토큰은 다 받았어요</span>
            ) : (
              <> · 한도까지 {today.data.dailyRewardCap - today.data.tokensEarned} T</>
            )}
          </p>
        )}
      </div>
    </div>
  )
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <section>
      <h2 className="mb-3 font-mono text-[11px] tracking-widest text-mute">{label}</h2>
      {children}
    </section>
  )
}
