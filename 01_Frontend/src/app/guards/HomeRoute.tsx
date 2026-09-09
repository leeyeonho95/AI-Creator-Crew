import { useSession } from '@/features/account/model/session'
import GalleryPage from '@/pages/GalleryPage'
import LandingPage from '@/pages/LandingPage'

/** `/` 하나에 두 화면이 걸려 있다.
 *
 *  로그인 상태면 갤러리, 아니면 랜딩. 명세 SC-01 · SC-04
 *  주소를 나누지 않는 이유는 「메인이 갤러리」라는 걸 URL 로도 말하기 위해서다. */
export function HomeRoute() {
  const { isLoggedIn, isLoading } = useSession()

  if (isLoading) return null
  return isLoggedIn ? <GalleryPage /> : <LandingPage />
}
