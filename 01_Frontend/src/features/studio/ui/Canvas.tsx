import { useState } from 'react'
import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { PATH, to } from '@/shared/config/routes'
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
  /** 걸린 시간(ms). **로컬 확인 경로에서만 찬다** — 배포에서는 늘 `null` 이라
   *  아무것도 안 그린다 (`useGenerate` 의 `elapsedMs`) */
  elapsedMs?: number | null
  onRetry: () => void
  /** 「올리기」를 눌렀을 때. 업로드 탭으로 이 그림을 들려 보낸다 */
  onPublish: () => void
}

export function Canvas({
  phase,
  label,
  progress,
  etaSec,
  error,
  result,
  elapsedMs,
  onRetry,
  onPublish,
}: CanvasProps) {
  return (
    <div className="flex min-h-[26rem] flex-1 items-center justify-center rounded-sm border border-line bg-surface p-6">
      {phase === 'failed' ? (
        <Failed error={error} onRetry={onRetry} />
      ) : phase === 'done' && result ? (
        <Result result={result} elapsedMs={elapsedMs} onPublish={onPublish} />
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
          {phase === 'paying' ? '지갑 창을 확인해주세요' : '잠시만요'}
        </p>
      )}
    </div>
  )
}

/* 다 만들었다. **여기서 갈림길을 물어본다.**
 *
 * 전에는 「출품하기」 하나뿐이었다. 그래서 안 올리기로 한 사람은 아무것도
 * 안 누르고 다음 프롬프트를 쓰게 되는데, 그러면 방금 만든 게 **어디로 갔는지
 * 모른 채** 사라진다. 사실은 보관함에 들어가 있었다.
 *
 * 지금은 둘을 나란히 둔다. 어느 쪽을 골라도 그림은 남고, 다른 점은 리그에
 * 올라가느냐뿐이다.
 *
 *   올리기        업로드 탭으로 이 그림을 들려 보낸다
 *   보관함에 두기  이미 거기 있다. 그렇다고 말해주고 갈 길을 알려준다
 *
 * ⚠ 만든 걸 전부 리그에 올리게 강제하면 실험을 안 하게 된다. §8.5 SC-13
 *   그래서 「보관함에 두기」가 **거절 버튼처럼 보이면 안 된다.** 둘 다 정상이다. */
function Result({
  result,
  elapsedMs,
  onPublish,
}: {
  result: Done
  elapsedMs?: number | null
  onPublish: () => void
}) {
  /* 보관함행을 고른 뒤. 화면을 갈아끼우지 않는다 — 방금 만든 그림은
     계속 보여야 프롬프트를 고쳐 다시 만들 수 있다 */
  const [kept, setKept] = useState(false)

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

      {/* 모델을 견주는 동안만 뜬다. 시드도 같이 둔다 — 같은 시드로 다시 뽑아야
          모델 차이만 남는다. `import.meta.env.DEV` 로 감싸는 이유는 `ChatStage` 와 같다 */}
      {import.meta.env.DEV && elapsedMs != null && (
        <p className="font-mono text-xs tabular-nums text-mute">
          {(elapsedMs / 1000).toFixed(1)}초
          {result.seed != null && result.seed >= 0 && ` · 시드 ${result.seed}`}
          {` · ${result.width}×${result.height}`}
        </p>
      )}

      {kept ? (
        /* 새로 한 일은 없다 — 만드는 순간 이미 보관함에 들어갔다.
           말해주지 않으면 그걸 모른다는 게 문제였다 */
        <p className="text-center text-sm text-ink-2">
          보관함에 담아뒀습니다 ·{' '}
          <Link to={PATH.ME_WORKS} className="text-ink underline underline-offset-4">
            내 작품에서 보기
          </Link>
        </p>
      ) : (
        <>
          <p className="text-sm text-ink">이 그림 올리시겠습니까</p>

          <div className="flex items-center gap-2">
            <Button onClick={onPublish}>올리기</Button>
            <Button variant="ghost" onClick={() => setKept(true)}>
              보관함에 두기
            </Button>
          </div>
        </>
      )}

      <Link to={to.work(result.workId)} className="text-sm text-ink-2 underline underline-offset-4">
        크게 보기
      </Link>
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
