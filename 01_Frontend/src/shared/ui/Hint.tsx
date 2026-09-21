/* 물음표 동그라미. 올려놓으면 설명이 뜬다.
 *
 * ── 왜 필요한가 ──────────────────────────────────────────
 *
 * 규칙을 설명하는 회색 한 줄이 칸마다 붙어 있었다. 「직접 고른 것은 변경
 * 횟수에 포함되지 않습니다」 같은 것들이다. **처음 한 번은 읽고 그다음부터는
 * 안 읽는데 자리는 매번 먹는다** — 고르는 자리가 설명하는 자리가 됐다.
 *
 * 설명을 지우면 처음 온 사람이 막힌다. 그래서 접어 두고 **필요할 때만**
 * 편다. 라벨 옆 12px 동그라미는 평소엔 눈에 안 걸린다.
 *
 * ── 왜 title 속성이 아닌가 ───────────────────────────────
 *
 * `title=""` 은 공짜지만 **뜨는 데 1초 넘게 걸리고 모양을 못 정한다.**
 * 서체도 브라우저 것이라 지면과 따로 논다. 이 지면은 꾹꾹체를 쓴다.
 *
 * ── 손가락에도 열린다 ────────────────────────────────────
 *
 * hover 만 걸면 휴대폰에서는 영영 못 본다. `<button>` 으로 두고 눌러도
 * 열리게 한다. focus 도 같이 받으니 키보드로도 읽힌다.
 */

import { useId, useState } from 'react'

export function Hint({
  children,
  label = '설명',
  below,
}: {
  children: React.ReactNode
  label?: string
  /** 아래로 연다. **위에 자리가 없을 때 쓴다** — 지면 머리 줄에 붙은
   *  물음표는 위로 열면 화면 밖이라 풍선이 잘렸다 (2026-09-21 피드백) */
  below?: boolean
}) {
  const id = useId()
  const [open, setOpen] = useState(false)

  return (
    <span className="relative inline-flex">
      <button
        type="button"
        aria-label={label}
        aria-expanded={open}
        aria-describedby={open ? id : undefined}
        onMouseEnter={() => setOpen(true)}
        onMouseLeave={() => setOpen(false)}
        onFocus={() => setOpen(true)}
        onBlur={() => setOpen(false)}
        /* ⚠ **토글로 두면 안 된다.** 누르면 focus 가 먼저 들어와서 열리고,
           이어서 click 이 그걸 도로 닫는다 — 마우스로는 한 번도 안 열린다.
           여는 것만 담당하고 닫는 것은 blur·mouseleave 가 한다 */
        onClick={() => setOpen(true)}
        className="flex size-4 items-center justify-center rounded-full border border-line-2 font-mono text-[10px] leading-none text-mute transition hover:border-ink-2 hover:text-ink"
      >
        ?
      </button>

      {open && (
        /* 기본은 위로 띄운다. 아래로 열면 바로 밑의 고르는 칸을 덮어서,
           설명을 읽으려다 엉뚱한 것을 누르게 된다.
           위에 자리가 없는 곳에서만 `below` 로 뒤집는다 */
        <span
          id={id}
          role="tooltip"
          className={`absolute left-1/2 z-20 w-60 -translate-x-1/2 border border-line-2 bg-surface px-3 py-2 text-xs leading-relaxed text-ink-2 shadow-[0_6px_20px_rgba(46,37,33,0.18)] ${
            below ? 'top-full mt-1.5' : 'bottom-full mb-1.5'
          }`}
        >
          {children}
        </span>
      )}
    </span>
  )
}
