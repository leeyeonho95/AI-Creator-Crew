import { NavLink, Outlet } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { ASSET } from '@/shared/config/asset'

/** 몰입 레이아웃.
 *
 *  투표와 게임은 **그림만 보고 판단하는 화면**이다. 그런데 서비스 네브바가
 *  위에 그대로 있었다 — 로고, 메뉴 여섯, 토큰 잔액, 계정 아바타.
 *  블라인드로 두 장을 비교하는 화면에서 그만큼이 같이 보이면 시선이 갈린다.
 *  토큰 잔액은 특히 나쁘다. 보상을 세면서 고르게 된다. SC-07
 *
 *  그래서 이동 수단을 전부 걷어낸다. 남는 것은 **나가는 길 하나**뿐이다.
 *  왼쪽 위 로고는 장식이 아니라 그 출구다. 지우지 말 것.
 *
 *  투표 진행은 제 화면에 「그만하기」를 따로 가지고 있다. 그쪽은 고른 것을
 *  정산해서 결과로 보내주므로, 중간에 그만둘 때는 그걸 쓰는 게 맞다.
 *
 *  ⚠ **시작 화면과 진행 화면이 갈린 곳에만 쓴다.**
 *  안목·프롬프트 게임에도 씌워봤는데, 그쪽은 한 라우트가 시작과 진행을
 *  겸해서 **아직 시작도 안 한 화면에서 네브바가 사라졌다.** 되돌렸다.
 *  게임에 몰입을 주려면 /game/rating/run 처럼 라우트부터 쪼개야 한다.
 */
export function FocusLayout() {
  return (
    <div className="flex min-h-full flex-col">
      {/* 얇게 간다. 여기서 높이를 쓰면 그만큼 그림이 작아진다.
          다만 **줄일 것은 헤더지 로고가 아니다.** 로고를 h-4(16px)로 뒀더니
          692×322 원본이 34px 폭으로 찍혀 깨진 것처럼 보였다. 헤더가 이미
          48px 로 고정이라 그 안에서 로고를 키워도 그림은 한 픽셀도 안 줄어든다 */}
      <header className="flex h-12 shrink-0 items-center px-6">
        <NavLink
          to={PATH.GALLERY}
          className="opacity-60 transition hover:opacity-100"
          title="나가기 (갤러리로)"
        >
          <img
            src={`${ASSET}brand/arkk-logo.webp`}
            alt="아크크, 나가기"
            width={692}
            height={322}
            className="h-7 w-auto select-none"
          />
        </NavLink>
      </header>

      {/* 폭을 묶지 않는다. 투표는 넓게 써야 두 장이 커진다 */}
      <main className="flex-1 px-6 pb-8">
        <Outlet />
      </main>
    </div>
  )
}
