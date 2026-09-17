/* 제호.
 *
 * **로고를 화면 폭 끝까지 키운다.** 브랜드 사이트가 첫 화면에서 하는 일은
 * 설명이 아니라 이름을 각인시키는 것이다. 작게 얹은 로고는 아무도 기억 못 한다.
 *
 * 로고 자체가 이미 미술관 입구라서, 크게 걸면 「문 앞에 섰다」가 그림으로 성립한다.
 * 따로 연출을 얹을 필요가 없다.
 *
 * 그 아래는 **머리글 두 단**이다. 왼쪽은 한 문장으로 주장하고, 오른쪽은 작게
 * 무엇을 하는 곳인지 적는다. 가운데 정렬을 쓰지 않는다 — 양끝으로 밀어야
 * 가로줄(헤어라인)이 지면을 나누는 구조로 읽힌다.
 */
export function Masthead() {
  return (
    <header>
      {/* alt 에 부제까지 넣는다. 이미지가 못 뜨면 여기가 제호를 대신한다 */}
      <img
        src="/brand/arkk-logo.png"
        alt="아크크 — AI CREATOR CREW"
        className="block w-full select-none"
        // 첫 화면의 가장 큰 그림이다. 늦게 뜨면 제호가 비어 보인다
        fetchPriority="high"
        decoding="async"
      />

      <div className="border-t border-line">
        <div className="flex flex-col gap-6 py-7 sm:flex-row sm:items-start sm:justify-between sm:gap-16">
          <p className="font-display text-2xl leading-snug text-ink sm:text-3xl">
            이름을 가리고
            <br />
            매겨진 순위입니다
          </p>
          <p className="max-w-sm text-sm leading-relaxed text-ink-2 sm:text-right">
            아크크는 AI로 만든 이미지를 창작자를 가린 채 1대1로 겨루게 합니다. 좋아요가 아니라 수천
            번의 판정이 순위를 만들고, 그 결과는 블록체인에 봉인됩니다.
          </p>
        </div>
      </div>
    </header>
  )
}
