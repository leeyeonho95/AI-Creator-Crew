/* 외부 연락처 차단. 기능명세서 §8.7 SC-20
 *
 * **밖으로 나가면 우리가 할 수 있는 게 아무것도 없다.**
 *
 *   수수료  밖에서 거래하면 우리 몫이 없다
 *   분쟁    돈만 받고 잠수해도 못 막는다
 *   평판    응답률 지표를 못 쌓는다
 *
 * **완벽하게 막을 수는 없다.** 「카톡 아이디는 쩜 하나 빼고…」처럼 쓰면
 * 어떤 정규식도 못 잡는다. 그래서 목표를 「전부 차단」이 아니라
 * **「무심코 적는 것을 막고, 일부러 하는 사람에게는 규칙을 알린다」**로 둔다.
 * 작정한 우회는 신고와 제재로 다룰 일이지 입력 검사로 다룰 일이 아니다.
 *
 * 무엇이 걸렸는지 같이 돌려준다. 「입력할 수 없습니다」만 뜨면 사용자가
 * 어디를 고쳐야 할지 모른 채 같은 것을 다시 붙여넣는다.
 */

export type ContactKind = 'email' | 'phone' | 'link' | 'messenger'

export interface ContactHit {
  kind: ContactKind
  /** 실제로 걸린 조각. 화면에 그대로 보여준다 */
  text: string
}

const LABEL: Record<ContactKind, string> = {
  email: '이메일',
  phone: '전화번호',
  link: '외부 링크',
  messenger: '메신저 아이디',
}

export function contactLabel(kind: ContactKind) {
  return LABEL[kind]
}

const RULES: ReadonlyArray<readonly [ContactKind, RegExp]> = [
  ['email', /[\w.+-]+\s*(?:@|골뱅이|\(at\))\s*[\w-]+(?:\s*(?:\.|점|dot)\s*[\w-]+)+/gi],
  // 하이픈·점·공백으로 끊어 적어도 잡는다. 010 뿐 아니라 011·016~019 까지
  ['phone', /\b01[016-9][\s.-]?\d{3,4}[\s.-]?\d{4}\b/g],
  ['link', /\b(?:https?:\/\/|www\.)\S+/gi],
  ['link', /\b[\w-]+\.(?:com|net|kr|io|me|gg|link|site|shop|xyz)\b(?:\/\S*)?/gi],
  [
    'messenger',
    /(카카오톡|카카오|카톡|오픈\s*채팅|오픈카톡|kakao|open\s*chat|디스코드|discord|텔레그램|telegram|인스타|instagram|라인\s*아이디|line\s*id)/gi,
  ],
]

/** 찾은 것을 전부 돌려준다. 하나만 알려주면 고치고 또 걸리고를 반복한다.
 *
 *  **한 번 걸린 자리는 지우고 다음 규칙으로 넘어간다.** `me@example.com` 은
 *  이메일이면서 도메인이기도 해서, 안 지우면 한 덩어리가 두 번 잡힌다. */
export function findContacts(text: string): ContactHit[] {
  const hits: ContactHit[] = []
  const seen = new Set<string>()
  let rest = text

  for (const [kind, re] of RULES) {
    const spans: Array<[number, number]> = []

    for (const m of rest.matchAll(re)) {
      spans.push([m.index, m.index + m[0].length])
      const found = m[0].trim()
      const key = `${kind}:${found.toLowerCase()}`
      if (seen.has(key)) continue
      seen.add(key)
      hits.push({ kind, text: found })
    }

    for (const [from, to] of spans.reverse()) {
      rest = rest.slice(0, from) + ' '.repeat(to - from) + rest.slice(to)
    }
  }

  return hits
}

export function hasContact(text: string) {
  return findContacts(text).length > 0
}
