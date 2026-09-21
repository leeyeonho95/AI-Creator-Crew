import { Button } from './Button'

/* 못 가져왔을 때의 자리.
 *
 * **「없다」와 「못 가져왔다」는 다른 말이다.** 화면 대부분이 로딩만 처리하고
 * 오류는 안 봐서, 서버가 잠깐 안 되면 「아직 작품이 없습니다」·「없는
 * 사용자입니다」로 떨어졌다. 사용자는 계정이나 작품이 사라진 줄 안다.
 *
 * 그래서 셋으로 가른다.
 *
 *   못 가져왔다  ErrorState   ← 이 부품. 다시 시도를 준다
 *   진짜로 없다  EmptyState   비어 있는 것은 정상이다
 *   그 주소가 없다 404 안내    `isNotFound()` 로 가른다
 *
 * ⚠ **다시 시도 단추가 핵심이다.** 오류라고 말만 하고 길을 안 주면
 *   새로고침밖에 방법이 없다 — 그게 지금까지 하던 일이다.
 */
export function ErrorState({
  title = '불러오지 못했습니다',
  hint = '잠시 뒤에 다시 시도해주세요',
  onRetry,
}: {
  title?: string
  /** 이 자리에서 무엇이 안 왔는지. 화면마다 다르게 적는다 */
  hint?: string
  onRetry?: () => void
}) {
  return (
    /* `EmptyState` 와 같은 상자다. 다른 것은 **테두리가 실선**이라는 것뿐 —
       점선은 「비어 있음」의 표식이라 오류에 쓰면 뜻이 섞인다 */
    <div className="flex flex-col items-center justify-center gap-2 rounded-sm border border-line-2 bg-surface px-6 py-16 text-center">
      <p className="text-ink">{title}</p>
      <p className="max-w-sm text-sm text-ink-2">{hint}</p>
      {onRetry && (
        <div className="mt-3">
          <Button variant="ghost" size="sm" onClick={onRetry}>
            다시 시도
          </Button>
        </div>
      )}
    </div>
  )
}
