import { useEffect, useState } from 'react'

/* 「더 있습니다」를 알리는 아래쪽 화살표.
 *
 * ── 왜 필요한가 (2026-09-23 피드백) ──────────────────────
 *
 * 로그인 안 한 사람이 처음 들어오면 마스코트를 따라 첫 화면을 본다. 그런데
 * **마스코트가 아래로 사라지고 나면 화면이 멈춘 것처럼 보인다.** 제호가 한
 * 화면을 꽉 채우고 있어서 아래에 무엇이 더 있는지 알 방법이 없다 — 스크롤을
 * 내려볼 이유를 화면이 안 준다.
 *
 * 마스코트가 나간 자리에 화살표를 세운다. 마스코트가 내려간 방향과 같아서
 * 「따라 내려가라」로 읽힌다.
 *
 * ── 언제 사라지나 ────────────────────────────────────────
 *
 * **한 번이라도 내리면 끝이다.** 할 일을 이미 알아낸 사람에게 계속 가리키는
 * 것은 잔소리다. 다시 올라와도 되살리지 않는다.
 *
 * ── 왜 문자가 아니라 SVG 인가 ────────────────────────────
 *
 * 이 지면은 꾹꾹체를 쓰는데 그 서체에 화살표 글리프가 없다. `↓` 를 적으면
 * 폭 0 으로 잡혀 **아무것도 안 보인다** — 공용 슬라이드에서 같은 일을 겪었다.
 */
export function ScrollCue({ show }: { show: boolean }) {
  const [scrolled, setScrolled] = useState(false)

  useEffect(() => {
    if (scrolled) return
    const onScroll = () => {
      // 관성 스크롤의 한두 픽셀로는 안 지운다. 사람이 내린 만큼은 돼야 한다
      if (window.scrollY > 48) setScrolled(true)
    }
    onScroll()
    window.addEventListener('scroll', onScroll, { passive: true })
    return () => window.removeEventListener('scroll', onScroll)
  }, [scrolled])

  const visible = show && !scrolled

  return (
    <button
      type="button"
      aria-label="아래로 내려 더 보기"
      /* 안 보일 때는 눌리지도, 탭으로 잡히지도 않아야 한다 */
      tabIndex={visible ? 0 : -1}
      aria-hidden={!visible}
      onClick={() => window.scrollTo({ top: window.innerHeight * 0.8, behavior: 'smooth' })}
      className={`absolute bottom-8 left-1/2 z-10 flex -translate-x-1/2 items-center justify-center text-mute transition-opacity duration-500 hover:text-ink ${
        visible ? 'opacity-100' : 'pointer-events-none opacity-0'
      }`}
    >
      {/* **글자는 안 적는다.** 「더 있습니다」를 붙여봤는데 말로 시키는 꼴이 됐다
          (2026-09-23 피드백). 아래를 가리키는 화살표면 무슨 뜻인지 다 안다.
          읽어주는 이름은 `aria-label` 에만 남긴다.

          위아래로 천천히 오르내린다. **덜컥거리면 안 된다** — 눈에 걸리라고
          두는 것이지 재촉하려는 것이 아니다. `motion-reduce` 는 멈춘다 */}
      <svg
        viewBox="0 0 24 24"
        aria-hidden="true"
        className="size-12 animate-[scroll-cue_1.8s_ease-in-out_infinite] motion-reduce:animate-none"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.25"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <path d="M6 9l6 6 6-6" />
      </svg>
    </button>
  )
}
