/* 입장 연출의 길이. **TS 와 CSS 가 같은 숫자를 본다.**
 *
 * `Intro.tsx` 가 이 값으로 타이머를 걸고, 같은 값을 CSS 변수로 내려보낸다.
 * 두 벌로 적어두면 언젠가 한쪽만 고친다 — 그러면 마스코트가 문에 닿기도
 * 전에 커튼이 걷히거나, 다 들어가고도 한참 서 있는다.
 *
 * 자동 재생이던 예전 3D 입구(`entranceTimeline.ts`)는 8.35 초였다.
 * 여기는 **누른 뒤에** 도는 연출이라 짧아야 한다 — 누른 사람은 이미
 * 들어가기로 마음먹었고, 그때부터는 기다림이다.
 */

/** 마스코트가 문까지 걸어가는 구간. */
export const INTRO_WALK_MS = 1600
/** 문턱을 넘어 사라지는 구간. */
export const INTRO_ENTER_MS = 600
/** 빛이 터지고 커튼이 걷히는 구간. */
export const INTRO_REVEAL_MS = 900

export const INTRO_ENTER_AT = INTRO_WALK_MS
export const INTRO_REVEAL_AT = INTRO_ENTER_AT + INTRO_ENTER_MS
export const INTRO_DONE_AT = INTRO_REVEAL_AT + INTRO_REVEAL_MS

/** 유휴 → 걷기 → 문 통과 → 빛 → 끝. 되돌아가지 않는다.
 *
 *  `Intro.tsx` 가 이 값을 `data-phase` 로 내걸고 `Intro.css` 가 그걸 보고
 *  그린다. 타입을 여기 두는 이유는 `Intro` ↔ `IntroStage` 가 서로를
 *  import 하지 않게 하려는 것뿐이다. */
export type IntroPhase = 'idle' | 'walking' | 'entering' | 'revealing' | 'done'
