import { Link, Outlet, useLocation } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { PATH, to } from '@/shared/config/routes'
import { useSession } from '@/features/account/model/session'

/* 로그인해야 들어갈 수 있는 화면들.
 *
 * **열려 있는 것은 랜딩과 갤러리뿐이다.** 처음 온 사람이 무엇을 하는 곳인지
 * 보고(랜딩), 어떤 그림이 걸려 있는지 둘러보는 것(갤러리)까지가 로그인 없이
 * 되는 일이다. 그 앞은 전부 계정이 있어야 한다 — 투표는 레이팅을 움직이고,
 * 게임과 스튜디오는 토큰이 오가고, 멘토는 사람과 사람이 붙는다.
 *
 * ── 왜 막는 대신 보여주나 ─────────────────────────────────
 *
 * 네브바에서 항목을 빼버리면 **여기에 뭐가 있는지조차 모른다.** 로그인할
 * 이유가 화면에 안 남는다. 그래서 항목은 그대로 두고, 누르면 여기로 와서
 * 「왜 막혔고 무엇을 하면 되는지」를 말한다.
 *
 * 그냥 로그인으로 튕기지도 않는다. 튕기면 뒤로가기가 꼬이고, 무엇을 누르다
 * 이렇게 됐는지가 사라진다.
 *
 * ── 로그인한 뒤 제자리로 ──────────────────────────────────
 *
 * 누르려던 주소를 `?next=` 로 들려 보낸다. 안 그러면 멘토를 누른 사람이
 * 로그인하고 나서 갤러리에 떨어진다.
 *
 * ⚠ 검증 화면(`/verify/...`)은 **안 막는다.** 온체인 결과를 밖에서
 *   확인하라고 만든 주소라, 로그인을 요구하면 그 자체가 무의미해진다.
 * ⚠ 이건 안내일 뿐이다. 진짜 차단은 서버가 한다 — 여기서 막혀도 API 는
 *   제 권한 검사를 그대로 해야 한다.
 */
export function LoginRequired() {
  const { me, isLoading } = useSession()
  const { pathname, search } = useLocation()

  /* 판정 전에 안내를 띄우면 로그인한 사람에게 「로그인하세요」가 한 번
     번쩍인다. WalletRequired 와 같은 이유로 아무것도 안 그린다 */
  if (isLoading) return null
  if (me) return <Outlet />

  return <LoginWall next={pathname + search} />
}

function LoginWall({ next }: { next: string }) {
  return (
    <div className="mx-auto max-w-sm py-10 text-center">
      {/* 설명을 안 붙인다. 무엇이 열려 있고 무엇이 막혔는지 늘어놓는 줄을
          달아뒀었는데, 읽을 것도 없이 둘 중 하나를 누르는 자리다 */}
      <h1 className="mb-8 font-display text-3xl text-ink">로그인이 필요합니다</h1>

      <div className="space-y-3">
        <Link to={to.login(next)} className="block">
          <Button block>로그인 하러 가기</Button>
        </Link>
        <Link to={PATH.SIGNUP} className="block">
          <Button block variant="ghost">
            계정 만들기
          </Button>
        </Link>
      </div>

      {/* 막다른 길로 두지 않는다. 로그인할 생각이 없는 사람도 갈 데가 있어야 한다 */}
      <Link
        to={PATH.GALLERY}
        className="mt-8 inline-block text-xs text-mute underline underline-offset-4 hover:text-ink-2"
      >
        갤러리 둘러보기
      </Link>
    </div>
  )
}
