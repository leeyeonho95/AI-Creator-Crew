import { createContext, useContext, useState } from 'react'
import { NavLink, Outlet } from 'react-router'
import { PATH } from '@/shared/config/routes'
import { ASSET } from '@/shared/config/asset'

/* 머리 줄을 화면과 나눠 쓴다.
 *
 * 전에는 레이아웃이 로고만 그리고, 진행 상황(「사실적 · 추천 · 10쌍 · 1번째」)과
 * 「그만하기」는 화면이 그 아래에 따로 한 줄을 더 썼다. **줄이 둘이라 위가 무겁고
 * 로고만 덩그러니 커 보였다** — 48px 짜리 줄을 로고 하나가 통째로 쓰고 있었다.
 *
 * 한 줄로 합친다. 자리만 빌려주고 내용은 화면이 꽂는다(`createPortal`) — 무엇을
 * 보여줄지는 화면마다 다르고, 그 상태가 전부 화면 안에 있다. */
const FocusHeaderSlot = createContext<HTMLElement | null>(null)

/** 머리 줄에 꽂을 자리. 레이아웃 밖에서 부르면 null 이고 그때는 안 그리면 된다 */
export function useFocusHeaderSlot() {
  return useContext(FocusHeaderSlot)
}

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
  const [slot, setSlot] = useState<HTMLElement | null>(null)

  return (
    <div className="flex min-h-full flex-col">
      {/* **머리 줄을 네브바와 같은 치수로 둔다.** 몰입 화면이라고 얇게 잡았더니
          (헤더 48px · 로고 28px) 다른 지면에서 오던 사람 눈에 로고만 쪼그라든
          것으로 보였다. 높이도 로고도 `ServiceLayout` 과 같은 값을 쓴다 —
          `--h-nav`(64px)와 h-12(48px). 16px 더 쓰는 값으로 「같은 서비스의
          같은 머리 줄」이 된다 */}
      <header className="flex h-[var(--h-nav)] shrink-0 items-center px-6">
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
            className="h-12 w-auto select-none"
          />
        </NavLink>

        {/* 화면이 꽂는 자리. 로고 **옆**이다 — 아래에 한 줄을 더 쓰면 그만큼
            그림이 작아지고, 위가 두 줄이면 무거워 보인다 */}
        <div ref={setSlot} className="ml-6 flex min-w-0 flex-1 items-baseline gap-4" />
      </header>

      {/* 폭을 묶지 않는다. 투표는 넓게 써야 두 장이 커진다 */}
      <main className="flex-1 px-6 pb-8">
        <FocusHeaderSlot.Provider value={slot}>
          <Outlet />
        </FocusHeaderSlot.Provider>
      </main>
    </div>
  )
}
