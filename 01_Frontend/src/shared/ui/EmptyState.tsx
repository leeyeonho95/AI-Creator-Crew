import type { ReactNode } from 'react'

/* 빈 상태.
 *
 * **무엇을 하면 채워지는지 행동을 제시한다.** 명세 §7.3
 * 「작품이 없습니다」로 끝내면 사용자가 거기서 멈춘다.
 * 특히 초기에는 거의 모든 목록이 비어 있으므로 이 화면이 곧 온보딩이다.
 */

interface EmptyStateProps {
  title: string
  /** 무엇을 하면 채워지는지 */
  hint?: string
  action?: ReactNode
}

export function EmptyState({ title, hint, action }: EmptyStateProps) {
  return (
    <div className="flex flex-col items-center justify-center gap-2 rounded-sm border border-dashed border-line-2 px-6 py-16 text-center">
      <p className="text-ink">{title}</p>
      {hint && <p className="max-w-sm text-sm text-ink-2">{hint}</p>}
      {action && <div className="mt-3">{action}</div>}
    </div>
  )
}
