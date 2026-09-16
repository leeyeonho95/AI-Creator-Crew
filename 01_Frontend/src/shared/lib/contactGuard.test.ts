import { describe, expect, it } from 'vitest'
import { findContacts, hasContact } from './contactGuard'

/* SC-20 외부 연락처 차단.
 *
 * 두 방향을 다 지켜야 한다 —
 * **무심코 적은 연락처를 잡는 것**과 **멀쩡한 질문을 막지 않는 것.**
 * 후자가 더 위험하다. 질문이 반려되면 사용자는 이유를 모른 채 떠난다.
 */

describe('연락처를 잡는다', () => {
  it.each([
    ['이메일', 'me@example.com 로 보내주세요'],
    ['공백 섞인 이메일', 'me @ example . com'],
    ['골뱅이', 'hello 골뱅이 naver 점 com'],
    ['전화번호', '010-1234-5678 로 연락 주세요'],
    ['붙여 쓴 번호', '01012345678'],
    ['점으로 끊은 번호', '010.1234.5678'],
    ['011 번호', '011 234 5678'],
    ['http 링크', 'https://open.kakao.com/o/abcd 여기로'],
    ['www 링크', 'www.mysite.kr 참고하세요'],
    ['도메인만', 'notion.site 에 정리해뒀습니다'],
    ['카톡', '카톡 아이디 알려드릴게요'],
    ['오픈채팅', '오픈 채팅방으로 오세요'],
    ['디스코드', 'discord 로 얘기하죠'],
    ['인스타', '인스타 디엠 주세요'],
  ])('%s', (_, text) => {
    expect(hasContact(text)).toBe(true)
  })

  it('무엇이 걸렸는지 알려준다 — 「입력할 수 없습니다」만 뜨면 못 고친다', () => {
    const hits = findContacts('010-1234-5678 이나 me@example.com 으로 주세요')
    expect(hits.map((h) => h.kind).sort()).toEqual(['email', 'phone'])
    expect(hits.find((h) => h.kind === 'phone')!.text).toBe('010-1234-5678')
  })

  it('같은 것이 두 번 나와도 한 번만 센다', () => {
    expect(findContacts('카톡 카톡 카톡')).toHaveLength(1)
  })
})

describe('멀쩡한 질문을 막지 않는다', () => {
  it.each([
    '색이 탁해 보이는데 어디를 손봐야 할까요',
    '35mm 로 찍은 느낌을 내려면 어떻게 해야 하나요',
    '레이팅 1200 에서 더 안 오릅니다. 20경기쯤 했습니다',
    '해상도를 1024x1024 에서 1536 으로 올렸더니 손이 망가집니다',
    '3.5 버전과 4.0 버전 중 어느 쪽이 나을까요',
    '작품 1130 과 1226 을 비교해주세요',
    'FLUX.1 dev 를 쓰고 있습니다',
  ])('%s', (text) => {
    expect(findContacts(text)).toEqual([])
  })

  it('버전 번호를 도메인으로 오인하지 않는다', () => {
    // `FLUX.1 dev` 처럼 점이 붙은 말은 흔하다. 알려진 TLD 만 본다
    expect(hasContact('v1.5 와 v2.0 을 비교했습니다')).toBe(false)
  })
})
