import type { ReactNode } from 'react'
import { useSession } from '@/features/account/model/session'
import NotFoundPage from '@/pages/NotFoundPage'

/** 권한이 없으면 404 를 보여준다. 403 이 아니다.
 *
 *  403 은 「그 화면이 존재한다」를 알려준다. 운영 화면의 목록이 노출될 이유가 없다.
 *  리다이렉트도 하지 않는다. 주소창이 바뀌면 그것도 힌트다. 명세 §7.3
 *
 *  ⚠ 이건 편의 기능일 뿐이다. 브라우저에서 얼마든지 우회된다.
 *     실제 차단은 BE 가 매 요청 한다. BE-협의사항 §2-7 */
export function AdminOnly({ children }: { children: ReactNode }) {
  const { isAdmin, isLoading } = useSession()

  // 판정 전에 화면을 보여주면 관리자 화면이 한 번 깜빡인다.
  if (isLoading) return null
  if (!isAdmin) return <NotFoundPage />

  return <>{children}</>
}
