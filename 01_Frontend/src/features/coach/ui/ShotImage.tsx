import { useState } from 'react'
import type { Shot } from '../model/shot'
import { CopyPrompt } from './CopyPrompt'

/** 대화에 남는 그림줄. **프롬프트는 그림 아래에 가로로 펼친다.**
 *
 *  ⚠️ `ShotImage` 를 그냥 여러 개 늘어놓으면 **프롬프트가 그림 칸 폭에 갇힌다** —
 *     112px 안에서 한 낱말씩 세로로 말려 내려갔다 (2026-09-26 화면 확인).
 *     그래서 「어느 것을 펼쳤나」를 줄이 들고 있다가, 펼친 것만 **줄 전체 폭**으로
 *     아래에 그린다.
 *
 *  한 번에 하나만 펼친다. 여럿을 펼치면 대화가 프롬프트로 덮인다.
 */
export function ShotStrip({
  shots,
  onResume,
}: {
  shots: Shot[]
  /** 이 그림에서 이어 고치기 */
  onResume?: (s: Shot) => void
}) {
  const [open, setOpen] = useState<string | null>(null)
  const shown = shots.find((s) => s.workId === open)

  return (
    <div className="mt-2">
      <div className="flex flex-wrap items-start gap-2">
        {shots.map((s) => (
          <div key={s.workId} className="w-40">
            <button
              type="button"
              onClick={() => setOpen((v) => (v === s.workId ? null : s.workId))}
              aria-expanded={open === s.workId}
              aria-label={`만든 그림 ${s.workId}`}
              title="눌러서 이 그림의 프롬프트 보기"
              disabled={!s.prompt}
              className="block w-full rounded-sm transition hover:opacity-90 disabled:cursor-default"
            >
              <img
                src={s.url}
                alt="만든 그림"
                className="h-40 w-full rounded-sm bg-sunken object-cover"
              />
            </button>
            {onResume && (
              <button
                type="button"
                onClick={() => onResume(s)}
                className="mt-1 w-full text-xs text-accent underline-offset-2 hover:underline"
              >
                이 그림으로 고치기
              </button>
            )}
          </div>
        ))}
      </div>

      {shown?.prompt && (
        <div className="mt-2 rounded-sm border border-line-2 bg-sunken p-2">
          <div className="mb-1 flex items-center justify-between gap-2">
            <span className="text-xs text-mute">이 그림의 프롬프트</span>
            <CopyPrompt text={shown.prompt} />
          </div>
          <p className="font-mono text-xs leading-relaxed break-words text-ink-2">{shown.prompt}</p>
        </div>
      )}
    </div>
  )
}

/** 그림 한 장. **누르면 그 그림을 만든 문장이 펼쳐진다.**
 *
 *  만들고 나면 문장을 볼 자리가 없었다. 고쳐가는 동안 문장이 계속 바뀌는데
 *  카드 아래에 하나만 두면 **어느 그림의 것인지 알 수 없어서**, 그림마다 붙인다.
 *
 *  ⚠️ 문장이 없는 그림도 있다(옛 그림·개발용 가짜 그림). 그때는 누를 것이 없으니
 *     평범한 이미지로 둔다 — 눌러도 아무 일 없는 버튼은 고장으로 보인다.
 *
 *  `ReviseCard` 안에 있던 것을 꺼냈다. 지난 라운드가 대화에도 남게 되면서
 *  **두 곳에서 같은 그림을 그리게** 됐다 (2026-09-26).
 */
export function ShotImage({ shot, className }: { shot: Shot; className: string }) {
  const [open, setOpen] = useState(false)
  const img = (
    <img src={shot.url} alt="만든 그림" className={`${className} w-auto rounded-sm bg-sunken`} />
  )
  if (!shot.prompt) return img

  return (
    <>
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        aria-expanded={open}
        title="눌러서 이 그림의 프롬프트 보기"
        className="rounded-sm transition hover:opacity-90"
      >
        {img}
      </button>
      {open && (
        <div className="mt-1 w-full rounded-sm border border-line-2 bg-sunken p-2">
          <div className="mb-1 flex items-center justify-between gap-2">
            <span className="text-xs text-mute">이 그림의 프롬프트</span>
            <CopyPrompt text={shot.prompt} />
          </div>
          <p className="font-mono text-xs leading-relaxed break-words text-ink-2">{shot.prompt}</p>
        </div>
      )}
    </>
  )
}
