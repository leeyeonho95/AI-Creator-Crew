import { Button } from '@/shared/ui/Button'

/* 결과 줄. **두 게임이 같은 것을 쓴다.**
 *
 * 판정을 왼쪽에 크게, 다음 버튼을 오른쪽에. 눈이 판정을 먼저 읽고 오른쪽으로
 * 빠져나간다. 가운데는 게임마다 다른 것이 들어간다 — 프롬프트 게임은 정답률과
 * 단서, 대결 게임은 점수 차와 두 작품 링크다.
 *
 * 한 벌로 묶어둔 이유 — 두 게임이 같은 서비스로 읽혀야 한다. 각자 들고 있으면
 * 한쪽만 고쳐져서 어느 탭에서는 「맞혔습니다」, 다른 탭에서는 「정답!」이 된다.
 * 실제로 그랬다.
 */
export function GameReveal({
  correct,
  meta,
  detail,
  last,
  nextLabel,
  onNext,
  busy,
}: {
  correct: boolean
  /** 판정 옆에 서는 짧은 값들. 점수 차·정답률·작품 링크 */
  meta?: React.ReactNode
  /** 판정 줄에 같이 서는 긴 값. 단서처럼 문장이 되는 것 */
  detail?: React.ReactNode
  /** 마지막 문제였다. 버튼이 「결과 보기」로 바뀐다 */
  last: boolean
  /** 다음으로 가는 버튼 이름. 게임마다 부르는 말이 다르다 */
  nextLabel: string
  onNext: () => void
  busy: boolean
}) {
  return (
    <div
      className={[
        'arc-rise rounded-[14px] border-2 px-5 py-4',
        correct ? 'border-ok/40 bg-ok-bg/50' : 'border-line-2 bg-surface',
      ].join(' ')}
    >
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <p className={`font-display text-xl leading-none ${correct ? 'text-ok' : 'text-ink-2'}`}>
          {correct ? '정답!' : '아쉽네요!'}
        </p>

        {meta}

        {/* **한 줄에 같이 세운다.** 아래로 내렸더니 결과 줄이 120px 이 되고,
            그만큼을 미리 비워두느라 사진이 작아졌다. 넓은 화면에서는 단서
            문장도 이 줄에 들어간다 — 좁으면 알아서 다음 줄로 접힌다 */}
        {detail}

        <span className="ml-auto">
          <Button onClick={onNext} disabled={busy}>
            {last ? '결과 보기' : nextLabel}
          </Button>
        </span>
      </div>
    </div>
  )
}
