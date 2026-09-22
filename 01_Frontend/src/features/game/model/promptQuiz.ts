/* 프롬프트 맞히기의 지문과 단서를 화면에 맞게 다듬는다.
 *
 * 서버가 주는 대로 그리면 두 가지가 무너진다.
 *
 * ── ① 지문이 너무 길다 ────────────────────────────────────
 *
 * 서버는 800자까지 준다. 배포에서 실제로 800자짜리가 나왔고, 문장이 중간에
 * 끊긴 채였다. 그만큼을 한 화면에 그리면 지문이 사진 넉 장을 밖으로 밀어낸다 —
 * 이 게임은 지문과 사진을 **같이 보면서** 고르는 게임이라 그러면 못 푼다.
 *
 * 300자로 끊는다. 낱말 가운데를 자르지 않게 뒤로 조금 물러선다.
 *
 * ── ② 단서가 프롬프트와 상관없는 말이다 ──────────────────
 *
 * 단서는 올린 사람이 붙인 해시태그를 그대로 가져온다. 그런데 해시태그는
 * 프롬프트에 들어 있으란 법이 없다. 배포에서 나온 것이
 *
 *     단서: 갤러리시드 · 계정02
 *
 * 였다. 올린 사람의 정리용 꼬리표지 그림의 단서가 아니다. 게다가 지문에 없는
 * 말이라 **짚어줄 자리도 없어서 불이 안 들어온다** — 단서라고 적어놓고 아무
 * 것도 안 가리키는 꼴이다.
 *
 * 그래서 **지문에 실제로 들어 있는 것만** 남긴다. 하나도 안 남으면 단서 줄을
 * 아예 안 그린다. 엉뚱한 낱말을 보여주는 것보다 없는 편이 낫다.
 */

/** 지문에 보여줄 최대 길이. 이 글자 수와 사진 넉 장이 한 화면에 같이 선다 */
export const PROMPT_MAX = 300

/** 낱말 가운데를 자르지 않으려고 뒤로 물러설 수 있는 한도 */
const BACKOFF = 40

/**
 * 지문을 {@link PROMPT_MAX} 자로 끊는다. 짧으면 그대로 돌려준다.
 *
 * 끊은 자리는 `…` 로 표시한다 — 여기서 끝난 글이 아니라 잘린 글이라는 걸
 * 알려야 「왜 문장이 이러지」로 읽히지 않는다.
 * (`…` 는 꾹꾹체에 있는 글자다. `—` 와 달리 폭이 있다)
 */
export function clipPrompt(text: string, max = PROMPT_MAX): string {
  if (text.length <= max) return text

  const head = text.slice(0, max)
  /* 뒤에서부터 빈칸을 찾는다. 한국어는 띄어쓰기가 드물게 나오므로 못 찾으면
     그냥 자른다 - 낱말 보존보다 길이가 우선이다 */
  const cut = head.lastIndexOf(' ')
  const at = cut >= max - BACKOFF ? cut : max

  return head.slice(0, at).trimEnd() + '…'
}

/**
 * 지문에 실제로 들어 있는 단서만 남긴다.
 *
 * **비교는 보여주는 지문으로 한다.** 원문으로 걸러 놓고 잘린 지문에 칠하면,
 * 300자 뒤에 있던 낱말이 단서 칸에는 있는데 지문에서는 안 빛난다.
 */
export function visibleClues(shownPrompt: string, clues: readonly string[]): string[] {
  const hay = shownPrompt.toLowerCase()
  const seen = new Set<string>()

  return clues.filter((c) => {
    const key = c.trim().toLowerCase()
    if (!key || seen.has(key) || !hay.includes(key)) return false
    seen.add(key)
    return true
  })
}
