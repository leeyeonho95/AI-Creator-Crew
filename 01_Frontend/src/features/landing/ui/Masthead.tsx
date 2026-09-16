/* 제호.
 *
 * 로고 자체가 이미 미술관 입구다 — 아치문이 있고 그 안에서 빛이 쏟아지고
 * 팔레트를 든 사람이 걸어 들어간다. 그래서 따로 연출을 얹지 않는다.
 *
 * ── 폭을 절반으로 ─────────────────────────────────────────
 *
 * 전에는 **화면 폭 끝까지** 키웠다. 「브랜드 사이트가 첫 화면에서 하는 일은
 * 설명이 아니라 이름을 각인시키는 것」이라는 생각이었는데, 1440 화면에서
 * 로고 하나가 660px 을 먹어서 **첫 화면에 작품이 한 점도 없었다.**
 * 작품으로 겨루는 서비스의 첫인상이 그림 없는 화면이었던 셈이다.
 *
 * 지금은 로고와 주장을 **한 줄에 나란히** 놓는다. 로고는 여전히 지면에서
 * 제일 큰 물건이고(512px), 높이는 660 에서 240 으로 줄어서 바로 아래
 * 「이번 주 전시」가 첫 화면 안에 걸린다. 이름과 작품을 함께 본다.
 *
 * 가운데 정렬을 쓰지 않는다 — 양끝으로 밀어야 가로줄이 지면을 나누는
 * 구조로 읽힌다.
 */
export function Masthead() {
  return (
    <header className="grid items-center gap-8 py-8 sm:grid-cols-2 sm:gap-12">
      {/* alt 에 부제까지 넣는다. 이미지가 못 뜨면 여기가 제호를 대신한다 */}
      <img
        src="/brand/arkk-logo.png"
        alt="아크크 — AI CREATOR CREW"
        width={1324}
        height={623}
        className="block w-full max-w-lg select-none"
        // 첫 화면의 가장 큰 그림이다. 늦게 뜨면 제호가 비어 보인다
        fetchPriority="high"
        decoding="async"
      />

      <div>
        <p className="font-display text-2xl leading-snug text-ink sm:text-3xl">
          이름을 가리고
          <br />
          매겨진 순위입니다
        </p>
        <p className="mt-4 max-w-sm text-sm leading-relaxed text-ink-2">
          아크크는 AI로 만든 이미지를 창작자를 가린 채 1대1로 겨루게 합니다. 좋아요가 아니라 수천
          번의 판정이 순위를 만들고, 그 결과는 블록체인에 봉인됩니다.
        </p>
      </div>
    </header>
  )
}
