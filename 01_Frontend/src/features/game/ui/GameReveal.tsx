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
  /** 단서 뒤에 작게 붙는 곁다리. 점수 차·정답률·작품 링크 */
  meta?: React.ReactNode
  /** 판정 옆에 서는 **배운 것**. 프롬프트 게임의 단서가 여기 온다 */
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
      {/* **한 줄에 세우되 무게로 가른다.**
       *
       * 줄을 둘로 나눠봤더니 결과 줄이 88 에서 112px 이 됐고, 그만큼을 미리
       * 비워두느라 사진이 24px 작아졌다. 이 화면의 주인공은 사진이라 줄로
       * 가르는 대신 크기와 색으로 가른다.
       *
       *   판정   20px 판형 서체        — 맞았나 틀렸나
       *   단서   지문과 같은 노란 칩    — 왜 그런가
       *   곁다리 12px 흐린 글씨        — 정답률·점수 차·작품 링크
       *
       * 눈이 왼쪽에서 오른쪽으로 가면서 굵기가 빠진다. 전에는 다섯이 같은
       * 크기 회색이라 무엇을 먼저 읽을지가 없었다 */}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
        <p className={`font-display text-xl leading-none ${correct ? 'text-ok' : 'text-ink-2'}`}>
          {correct ? '정답!' : '아쉽네요!'}
        </p>

        {detail}

        {meta}

        <span className="ml-auto">
          <Button onClick={onNext} disabled={busy}>
            {last ? '결과 보기' : nextLabel}
          </Button>
        </span>
      </div>
    </div>
  )
}
