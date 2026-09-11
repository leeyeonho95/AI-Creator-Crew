import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { to } from '@/shared/config/routes'
import type { Phase } from '../model/useGenerate'
import type { GenerateJob } from '@/shared/api/schema'

/* 생성 결과가 놓이는 자리.
 *
 * 빈 상태 · 만드는 중 · 결과 · 실패 넷을 한 자리에서 바꿔 낀다.
 * **높이를 유지한다.** 상태가 바뀔 때마다 아래 입력줄이 오르내리면
 * 프롬프트를 고쳐 쓰는 중에 커서가 도망간다.
 */

type Done = Extract<GenerateJob, { status: 'done' }>

interface CanvasProps {
  phase: Phase
  label: string
  progress: number
  etaSec: number | null
  error: string | null
  result: Done | null
  onRetry: () => void
  onSubmit: () => void
  submitting: boolean
}

export function Canvas({
  phase,
  label,
  progress,
  etaSec,
  error,
  result,
  onRetry,
  onSubmit,
  submitting,
}: CanvasProps) {
  return (
    <div className="flex min-h-[26rem] flex-1 items-center justify-center rounded-sm border border-line bg-surface p-6">
      {phase === 'failed' ? (
        <Failed error={error} onRetry={onRetry} />
      ) : phase === 'done' && result ? (
        <Result result={result} onSubmit={onSubmit} submitting={submitting} />
      ) : phase === 'idle' ? (
        <Empty />
      ) : (
        <Working phase={phase} label={label} progress={progress} etaSec={etaSec} />
      )}
    </div>
  )
}

function Empty() {
  return (
    <div className="text-center">
      <p className="text-ink">아직 만든 것이 없습니다</p>
      <p className="mt-1.5 text-sm text-ink-2">프롬프트를 쓰고 보내면 여기에 나옵니다</p>
    </div>
  )
}

function Working({
  phase,
  label,
  progress,
  etaSec,
}: {
  phase: Phase
  label: string
  progress: number
  etaSec: number | null
}) {
  return (
    <div className="w-full max-w-sm text-center">
      <p className="text-ink">{label}</p>

      {/* 만드는 중에만 진행률이 있다. 그 앞 단계는 얼마나 걸릴지 모른다 —
          가짜 진행률을 그리면 멈춘 건지 도는 건지 더 헷갈린다 */}
      {phase === 'running' ? (
        <>
          <div className="mt-4 h-[3px] w-full overflow-hidden bg-line-2">
            <div
              className="h-full bg-accent transition-[width] duration-500"
              style={{ width: `${progress}%` }}
            />
          </div>
          <p className="mt-2 font-mono text-xs tabular-nums text-mute">
            {progress}%{etaSec !== null && ` · 약 ${etaSec}초`}
          </p>
        </>
      ) : (
        <p className="mt-2 text-sm text-ink-2">
          {phase === 'sending' ? '지갑 창을 확인해주세요' : '잠시만요'}
        </p>
      )}
    </div>
  )
}

function Result({
  result,
  onSubmit,
  submitting,
}: {
  result: Done
  onSubmit: () => void
  submitting: boolean
}) {
  return (
    <div className="flex w-full flex-col items-center gap-4">
      <img
        src={result.mediumUrl}
        alt="방금 만든 그림"
        width={result.width}
        height={result.height}
        style={{ aspectRatio: `${result.width} / ${result.height}` }}
        className="max-h-[22rem] w-auto rounded-sm bg-sunken object-contain"
      />

      <div className="flex items-center gap-3">
        <Button onClick={onSubmit} disabled={submitting}>
          {submitting ? '보내는 중' : '출품하기'}
        </Button>
        <Link
          to={to.work(result.workId)}
          className="text-sm text-ink-2 underline underline-offset-4"
        >
          크게 보기
        </Link>
      </div>

      {/* 만든 걸 전부 리그에 올리게 강제하면 실험을 안 하게 된다. §8.5 SC-13 */}
      <p className="text-xs text-mute">출품하지 않아도 보관함에 남습니다</p>
    </div>
  )
}

function Failed({ error, onRetry }: { error: string | null; onRetry: () => void }) {
  return (
    <div className="max-w-sm text-center">
      <p className="text-ink">{error ?? '만들지 못했습니다'}</p>
      <div className="mt-4">
        <Button variant="ghost" size="sm" onClick={onRetry}>
          다시
        </Button>
      </div>
    </div>
  )
}
