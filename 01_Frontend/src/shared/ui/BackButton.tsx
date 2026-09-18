import { useLocation, useNavigate } from 'react-router'
import { PATH } from '@/shared/config/routes'

/* 뒤로가기.
 *
 * **화살표 하나뿐이고 돌아갈 곳 이름을 쓰지 않는다.**
 * 작품 상세 하나에만 진입 경로가 5개다. 「← 갤러리」라고 써두면
 * 랭킹에서 들어온 사람에게는 거짓말이 된다. 명세 §7.3
 *
 * **네브바 안에 두지 않는다.** 네브바는 모든 화면에서 같은 전역 컴포넌트이고,
 * 뒤로가기는 그 화면에만 있는 것이라 성격이 다르다. 본문 최상단에 둔다.
 *
 * history.back() 을 쓰되, 히스토리가 없을 때(링크로 바로 들어온 경우)를 위해
 * 경로별 기본 목적지를 둔다.
 */

/** 히스토리가 없을 때만 쓴다. 있으면 항상 history.back() 이 이긴다. */
function fallbackFor(pathname: string): string {
  if (pathname.startsWith('/admin')) return PATH.ADMIN
  if (pathname.startsWith('/mentor')) return PATH.MENTOR
  if (pathname.startsWith('/studio')) return PATH.STUDIO
  if (pathname.startsWith('/me')) return PATH.ME
  if (pathname.startsWith('/rank')) return PATH.RANK
  if (pathname.startsWith('/verify')) return PATH.VERIFY
  // 돌아갈 곳이 없으면 둘러볼 곳으로 보낸다. 랜딩은 소개 화면이라 막다른 길이다
  return PATH.GALLERY
}

/** 머리말과 같은 줄에 놓을 때는 아래 여백을 뺀다.
 *  화면을 한 눈에 담아야 하는 곳에서 줄 하나가 통째로 아깝다 */
export function BackButton({ inline = false }: { inline?: boolean }) {
  const navigate = useNavigate()
  const { pathname } = useLocation()

  function goBack() {
    // 이 앱 안에서 넘어온 기록이 있으면 그대로 되돌린다.
    if (window.history.length > 1) navigate(-1)
    else navigate(fallbackFor(pathname), { replace: true })
  }

  return (
    <button
      onClick={goBack}
      aria-label="뒤로"
      className={`${inline ? '' : 'mb-5'} inline-flex size-8 items-center justify-center border border-line-2 bg-surface text-ink-2 transition hover:border-ink-2 hover:text-ink`}
    >
      <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <path
          d="M10 3L5 8l5 5"
          stroke="currentColor"
          strokeWidth="1.4"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
    </button>
  )
}
