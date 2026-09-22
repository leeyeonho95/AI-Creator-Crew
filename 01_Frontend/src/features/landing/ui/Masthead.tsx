import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { LandingMascot } from './LandingMascot'
import { ASSET } from '@/shared/config/asset'

/** 제호에 세우는 문. **임시 그림이다.**
 *
 *  최종본은 이 문에서 캐릭터들이 걸어 나오는 그림이고, 걸어 나온 캐릭터가
 *  아래 전시 줄 위를 걸어다니는 것까지가 한 연출이다. 그림이 준비되면
 *  이 한 줄만 새 파일로 바꾼다 — 치수는 아래 width/height 도 같이.
 */
const DOOR = `${ASSET}brand/door-hall.webp`

/* 제호.
 *
 * ── 로고를 걷었다 ─────────────────────────────────────────
 *
 * 전에는 로고 GIF(512px) 가 지면에서 제일 큰 물건이었다. 이름을 각인시키는
 * 자리로는 맞았지만, **로고는 네브바에도 있다.** 같은 그림이 한 화면에 두
 * 번 있고 큰 쪽이 아무 데도 안 데려다줬다.
 *
 * 지금은 그 자리를 **문 하나**가 받는다. 로고가 그린 아치를 크게 세우고,
 * 거기서 캐릭터들이 걸어 나온다 — 이름을 그림으로 말하는 대신 **여기가
 * 무엇을 하는 곳인지**를 움직임으로 말한다.
 *
 * ── 왼쪽은 글이다 ─────────────────────────────────────────
 *
 * 문만 두면 예쁜 그림 한 장으로 끝난다. 처음 온 사람은 「AI 이미지를
 * 올려서 겨룬다」는 것부터 알아야 한다.
 *
 *   배지    누구를 위한 곳인지 한 마디
 *   제목    무엇을 하는 곳인지 두 줄
 *   본문    어떻게 돌아가는지 세 줄
 *   버튼    구경하러 / 만들러. 둘뿐이다
 *
 * **버튼이 왼쪽에 있는 이유.** 문을 누르는 링크로 만들면 캐릭터가 걸어
 * 나오는 연출과 싸운다 — 손을 올리면 커서가 바뀌고, 걸어 나오는 중에
 * 눌리면 화면이 넘어간다. 문은 무대로 두고 길은 글 쪽이 낸다.
 *
 * ⚠ 갤러리로 가는 길이 여기 「작품 구경하기」와 네브바 둘뿐이다.
 *   전시 줄에는 머리 라벨이 없어서(WorkStrip 주석) 이 버튼을 빼면
 *   지면에서 갤러리로 가는 길이 네브바 하나가 된다.
 */
export function Masthead({ onMascotExit }: { onMascotExit?: () => void }) {
  const [mascotPaused, setMascotPaused] = useState(false)
  const exitTimer = useRef<number | undefined>(undefined)

  useEffect(() => {
    if (globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches) onMascotExit?.()
    return () => clearTimeout(exitTimer.current)
  }, [onMascotExit])

  return (
    /* **한 화면을 통째로 쓴다.** 제호와 전시 줄이 한 화면을 나눠 가지면
       둘 다 어중간해진다 — 제호에서 한 번, 전시에서 한 번 멈추게 한다.

       `dvh` 를 쓴다. 휴대폰 주소창이 접히고 펴질 때 `vh` 는 안 따라와서
       화면이 덜컥거린다. 6rem 은 네브바와 지면 위쪽 여백 몫이다 — 실측값이다.

       ── 좌우 여백은 **제호만 더 받는다** ────────────────────

       지면의 좌우 여백은 `<main>` 의 px-6(24px) 하나다(ServiceLayout). 그
       24px 선에 네브바 로고부터 액자 줄, 걸음 원판까지 전부 맞춰 있는데,
       제호는 첫 화면이라 그 선이 유난히 좁아 보였다 — 글이 화면 왼쪽 끝에
       붙어 있었다.

       ⚠ 그래서 **여기만** 안으로 들인다. 아래 액자 줄·걸음과 왼쪽 선이
         어긋나는 것은 **알고 두는 것이다.** 맞추려고 이 패딩을 지우지 말 것.
         반대로 지면 전체를 넓히려면 여기가 아니라 ServiceLayout 의 px-6 과
         네브바 px-6 을 같이 올려야 한다(둘 중 하나만 올리면 로고가 어긋난다).

       좁은 화면에는 안 준다. px-6 위에 더 얹으면 제목이 두 줄에서 세 줄로
       넘어간다 — 320px 에서는 24px 도 넉넉하지 않다 */
    <header className="grid min-h-[calc(100dvh-6rem)] items-center gap-10 pt-2 sm:grid-cols-2 sm:gap-12 sm:px-10 lg:px-16">
      <div>
        {/* 배지. 회벽에 글자만 얹으면 본문과 같은 무게로 읽혀서 옅은 면을
            깔았다. 점 하나는 「지금 돌아가는 곳」이라는 표시다 */}
        <p className="inline-flex items-center gap-2 bg-sunken px-3 py-1.5 text-xs text-ink-2">
          <span aria-hidden="true" className="size-1.5 rounded-full bg-oak" />
          AI CREATOR CREW
        </p>

        <h1 className="mt-5 font-display text-3xl leading-tight text-ink sm:text-[2.875rem]">
          AI 이미지로
          <br />
          나만의 갤러리를 만들어 보세요
        </h1>

        {/* 세 줄이 각각 한 걸음이다 — 올리고, 겨루고, 배운다.
            아래 「걸음」 칸이 같은 순서를 원판 셋으로 다시 말한다 */}
        <p className="mt-5 max-w-md text-base leading-relaxed text-ink-2">
          AI로 생성한 이미지를 갤러리에 전시합니다.
          <br />
          같은 스타일 내에서 1대1로 대결합니다.
          <br />
          멘토의 도움을 받아 실력을 쌓고, 더 나은 작품으로 레이팅을 올립니다.
        </p>

        <div className="mt-8 flex flex-wrap gap-3">
          <Link to={PATH.GALLERY}>
            <Button>작품 구경하기</Button>
          </Link>
          <Link to={PATH.STUDIO}>
            <Button variant="ghost">스튜디오 시작하기</Button>
          </Link>
        </div>
      </div>

      {/* 문. **무대라서 아무것도 안 얹는다.**
          테두리도 배경도 주지 않는다 — 곧 여기서 캐릭터가 걸어 나오고,
          그때 눈이 가야 할 곳은 문 안쪽 어둠이지 칸의 경계가 아니다.

          바닥을 맞춘다(`self-end`). 문은 바닥에 서 있는 물건이라
          가운데 띄워두면 떠 보이고, 걸어 나올 자리도 안 생긴다 */}
      <div className="landing-door-stage" aria-label="레드카펫이 깔린 갤러리 입구">
        <div className="landing-door-carpet" aria-hidden="true" />
        <img
          src={DOOR}
          alt=""
          data-entrance-door-target
          width={1152}
          height={1152}
          className="landing-door-image"
          fetchPriority="high"
          decoding="async"
        />
        <div
          className="landing-door-traveler"
          data-paused={mascotPaused || undefined}
          onAnimationEnd={(event) => {
            if (
              event.currentTarget === event.target &&
              event.animationName === 'landing-door-exit'
            ) {
              clearTimeout(exitTimer.current)
              exitTimer.current = window.setTimeout(() => onMascotExit?.(), 600)
            }
          }}
        >
          <LandingMascot onReactingChange={setMascotPaused} />
        </div>
      </div>
    </header>
  )
}
