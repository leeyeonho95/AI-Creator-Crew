/* 이번 문제의 지문.
 *
 * **흰 사각형 텍스트 박스로 두지 않는다.** 그러면 시험지가 된다.
 * 모서리를 굴리고 옅은 그림자와 위쪽 빛을 넣어 카드로 세운다 —
 * 아래 사진 넉 장과 다른 물건이라는 것이 한눈에 보여야 시선이
 * 「지문 → 사진」 순으로 흐른다.
 *
 * ⚠ 지문이 사진보다 커지면 안 된다. 주인공은 사진이다. `text-2xl` 선에서
 *   멈춘다 — 카드가 눈에 띄는 것은 크기가 아니라 테두리와 배지가 하는 일이다.
 *
 * ⚠ **높이를 아껴야 한다.** 이 카드가 두꺼워진 만큼 아래 사진이 화면에서
 *   밀려난다. 배지는 글 옆에 세우고 안내 문구는 두지 않는다.
 */

export function MissionCard({
  index,
  children,
}: {
  index: number
  /** 지문. 단서를 짚은 마크업이 들어온다 */
  children: React.ReactNode
}) {
  return (
    <section
      className="relative overflow-hidden rounded-[14px] border border-line-2 bg-surface px-5 py-4 text-center shadow-[0_2px_16px_rgba(46,37,33,0.08)]"
      /* 위쪽에서 옅게 떨어지는 빛. 단색 카드보다 한 겹 더 서 있는 것으로 읽힌다 */
      style={{
        backgroundImage:
          'linear-gradient(to bottom, color-mix(in srgb, var(--color-accent-soft) 26%, transparent), transparent 42%)',
      }}
    >
      {/* 위쪽 테에 걸리는 금색 선. 시상대 액자와 같은 장치다 */}
      <span
        aria-hidden="true"
        className="absolute inset-x-0 top-0 h-[3px] bg-gradient-to-r from-transparent via-accent to-transparent opacity-70"
      />

      {/* **배지를 글 옆에 세운다.** 위에 따로 얹고 밑에 안내를 한 줄 더 달았더니
          카드 하나가 150px 이었다 — 사진 넉 장이 화면 밖으로 밀려났다.
          안내는 없어도 된다. 사진 넉 장이 밑에 깔려 있으면 고르는 화면인 것은
          보인다(레이팅 탭에서 같은 이유로 걷어냈다) */}
      <p className="break-keep font-display text-lg leading-snug text-ink sm:text-2xl">
        <span className="mr-2.5 inline-block align-middle rounded-full border border-accent/30 bg-accent-soft/50 px-2.5 py-0.5 font-mono text-[0.6875rem] font-bold uppercase tracking-[0.14em] text-accent">
          Q. {String(index).padStart(2, '0')}
        </span>
        {children}
      </p>
    </section>
  )
}
