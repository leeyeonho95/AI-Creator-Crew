/* AI 코칭 — 서버 응답 타입.
 *
 * **05_ML 의 실제 응답에서 뽑았다.** 손으로 상상해 쓴 게 아니라
 * `/coach/*` 를 실제로 불러 나온 키를 옮긴 것이라, 월요일에 mock 을
 * client 로 갈아끼울 때 모양이 안 어긋난다.
 *
 * 서버가 **무상태**라는 점이 이 타입들의 성격을 정한다 — 세션을 서버가
 * 기억하지 않으므로, 지금까지 고른 것을 화면이 들고 있다가 매 요청에
 * 통째로 보낸다. 그래서 `AssembleIn.axes` 가 「전부」를 받는 모양이다.
 *
 * 정본은 `05_ML/coaching/router.py` 와 `coaching/taxonomy.py` 다.
 * 여기 값을 화면에 박지 않는다 — 기준·표현은 `/coach/taxonomy` 로 받는다.
 */

/** 표현 하나. 사전에 있으면 `verified: true` 로 「검증됨」 배지가 붙는다 */
export interface CoachOption {
  ko: string
  term: string
  /** 문장에 끼울 형태. `term` 은 짧은 표현이고 이건 구절이다 */
  clause: string
  verified: boolean
}

/** 기준 하나 = 질문 하나 */
export interface CoachAxis {
  name: string
  ko: string
  /** 화면에 그대로 띄우는 질문 문구 */
  question: string | null
  /** 막연한 답(`level: 1`)일 때 되비추는 문구. `{value}` 자리에 사용자가 한 말이 들어간다 —
   *  「분위기를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요」
   *
   *  **화면이 지어 쓰면 안 된다.** 사전을 고쳐도 화면이 안 따라와 두 벌이 된다 */
  question_vague?: string | null
  /** 왜 묻는지 한 줄. 되묻기가 잔소리로 읽히지 않게 하는 장치다 */
  why: string | null
  priority: number | null
  /** 성격이 비슷한 기준끼리의 묶음. **1 장면 · 2 구도 · 3 분위기.**
   *
   *  한 턴에 무엇을 같이 물을지를 정한다. 없으면 `priority` 순으로 그냥 잘리는데,
   *  그러면 자세(장면)와 앵글(구도)이 한 턴에 섞여 지금 무엇을 정하는 중인지 흐려진다 */
  group?: number | null
  options: CoachOption[]
}

/** 프롬프트로 **못 고치는** 한계. 되묻지 않고 미리 알린다 */
export interface KnownHard {
  ko: string
  /** 사용자 문장에 이 낱말이 있으면 그 한계로 본다 */
  hints: string[]
  msg: string
}

/** `GET /coach/taxonomy?category=` */
export interface Taxonomy {
  /** 카테고리 이름 -> 한글. `animal` -> 「동물」.
   *
   *  ⚠️ **배열이 아니라 맵이다.** 처음에 `string[]` 로 적어뒀었는데 실제 응답을
   *     확인해보니 객체였다 — 안 쓰고 있어서 안 터졌을 뿐이다 */
  categories: Record<string, string>
  /** 기준 이름 -> 한글. `composition_angle` -> 「보는 높이」 */
  axis_ko: Record<string, string>
  /** **묻는 순서.** 카테고리마다 다르다 — 표정은 인물에만 묻는다 */
  order: string[]
  axes: CoachAxis[]
  known_hard: Record<string, KnownHard>
  /** 막연한 표현 목록. 「고화질로」 같은 것 */
  vague_ko: string[]
}

/** 되묻기. 모델이 못 만들면 서버가 사전에서 채운다 (`source: "dict"`) */
export interface Askback {
  question: string
  options: { ko: string; en: string }[]
  source?: string
}

/** `POST /coach/classify` — 답변 한 줄을 네 갈래로 가른다
 *
 *  A 알려진 한계  `hard_limit` 이 차 있다 -> 되묻지 않고 알린다
 *  B 사전 매칭    `entry` 가 차 있다 -> 「검증됨」
 *  C 번역        `extra` 가 차 있다 -> 사전 밖이지만 방향은 있다
 *  D 되묻기       `askback` 이 차 있다 -> 선택지를 주고 다시 묻는다
 */
export interface Classify {
  hard_limit: string | null
  axis: string | null
  entry: CoachOption | null
  extra: string
  /** 방향이 있는 말인가. 막연하면 false 가 되고 되묻기로 간다 */
  direction: boolean
  askback: Askback | null
  original: string
  /** **버린 이유가 여기 담겨 온다.** 조용히 버리면 품질이 나빠져도 모른다 */
  notes: string[]
}

/** 첫 입력에서 각 기준이 **얼마나 채워졌나.**
 *
 *  ⚠️ 이 숫자가 「무엇을 물을지」를 정한다.
 *    0 언급 없음 · 1 **막연함** · 2 구체적
 *
 *  ⚠️ **서버는 1 을 내지 않는다.** 「분위기 있는 여자」의 「분위기 있는」을 되물어 봐야
 *     고를 답이 없어서(분위기 선택지는 색감뿐) 되묻기를 접고 **주제 영어에 녹인다** —
 *     `a woman with a moody atmosphere`. 타입은 남겨 둔다. 판정을 되돌릴 때
 *     화면을 안 고쳐도 되고, 목은 이 길을 아직 태워 본다.
 */
export interface ParsedAxis {
  level: 0 | 1 | 2
  value_ko: string | null
  /** 주제에만 있다. 번역된 영어 */
  value_en?: string
  subject_count?: number
  /** **주제가 이미 말한 것.**
   *
   *  `level 2` 라 다시 묻지 않지만, 주제 영어에 그 뜻이 이미 들어 있어서
   *  문장에 또 넣으면 `a cat eating cat food, eating food` 가 된다.
   *  화면 머리줄에 「정해둠」으로만 보여준다 (2026-09-26) */
  in_subject?: boolean
}

/** `POST /coach/parse` — 첫 입력 분석. 주제 번역 + 카테고리 판정
 *
 *  ⚠️ **모든 기준이 다 들어온다.** 채워진 것만 오는 게 아니라 `level: 0` 으로
 *     전부 온다. 「채워진 것」은 `level === 2` 로 걸러야 한다.
 */
export interface Parsed {
  category: string | null
  axes: Record<string, ParsedAxis>
  /** **이 그림에 동작이 있나.**
   *
   *  동작은 얼굴과 손 사이 같은 작은 영역에서 일어나서, 멀리 잡으면 물리적으로
   *  안 보인다. 「밥 먹는 고양이」를 중간 거리로 뽑으면 밥그릇은 그려지는데
   *  먹지는 않는다 (2026-09-26 화면 확인).
   *
   *  화면이 **거리를 고를 때 미리 알리는 데** 쓴다. 막지는 않는다 */
  has_action?: boolean
  notes: string[]
  /** 호출 계측. 화면에서 안 쓴다 */
  meters?: unknown[]
}

/** `POST /coach/subject-ask` — **주인공을 되묻는다.**
 *
 *  「고양이」라고만 써도 주제는 확정으로 치고 조명·배경을 아홉 개나 물었는데,
 *  정작 품종·색·나이가 그림을 제일 크게 바꾼다.
 *
 *  축과 달리 사전을 못 만든다 — 주제마다 물어볼 게 다르다. 서버가 그때그때 만들고
 *  **3개 미만이면 통째로 버린다.** 이미 구체적이면 `needed: false` 다.
 *
 *  ⚠️ **`en` 은 조각이 아니라 완성된 주제다** — 「샴」이 아니라 `a siamese cat`.
 *     고른 뒤에 합치려고 서버를 또 부르지 않아도 된다. 화면이 첫 턴을 띄운 뒤
 *     뒤에서 가져오는 구조(대기 0)라 이게 중요하다. */
export interface SubjectAsk {
  needed: boolean
  question: string
  options: { ko: string; en: string }[]
}

/** `POST /coach/subject-count` — 주어를 개수에 맞춰 다시 옮긴다.
 *  복수형이 불규칙한 경우(person/people)가 많아 코드로 하면 틀린다 */
export interface SubjectCount {
  en: string | null
}

/** 화면이 들고 있다가 조립할 때 통째로 보내는 것.
 *
 *  ⚠️ **키 이름이 서버 계약이다.** `05_ML/coaching/assemble.py` 가 이 이름으로 읽는다.
 *     주제만 `value_en` · `value_ko` 이고 나머지 기준은 `entry` · `extra` 다 —
 *     주제는 번역된 영어를 그대로 문장 머리에 쓰고, 나머지는 사전 표현을 끼우기 때문이다.
 *     `en` 처럼 다른 이름으로 보내면 **조용히 빠지거나 KeyError 가 난다.**
 */
export interface ChosenAxis {
  entry?: CoachOption | null
  extra?: string
  /** 주제 전용 — 번역된 영어 */
  value_en?: string
  /** 주제 전용 — 원문. 번역이 없으면 `<한국어>` 로 남아 빠진 게 눈에 보인다 */
  value_ko?: string
  /** 건너뛴 기준. 서버가 `_live()` 로 걸러낸다 */
  skipped?: boolean
}

/** `POST /coach/assemble` — **LLM 을 안 부른다.** 순수 조립이라 빠르다
 *
 *  ⚠️ 프로토타입(JS)에도 같은 로직이 있지만 **서버 것을 쓴다.**
 *     두 벌이 되면 화면에 보이는 프롬프트와 저장되는 값이 어긋날 수 있다.
 */
export interface Assembled {
  prompt: string
  parts: Record<string, { term: string; clause: string; extra: string }>
  style: CoachOption | null
  /** 조립에 못 끼운 것들. 비어 있어야 정상이다 */
  unslotted: string[]
}

export type PromptStyle = 'narrative' | 'keyword'

/** `POST /coach/compose` — **대화형 스튜디오**의 한 턴.
 *
 *  가이드와 성격이 정반대다. 가이드는 빠진 것을 되묻지만 여기서는 **안 묻는다** —
 *  사용자가 한 말을 그대로 그림으로 옮기기만 한다. 그래서 응답에 질문도 선택지도 없다.
 *
 *  ⚠️ **실패해도 200 이다.** 모델이 한국어를 뱉거나 빈 값을 주면 서버가
 *     `prev_prompt` 를 그대로 돌려주고 `notes` 에 이유를 적는다. 대화 한 턴이
 *     통째로 죽는 것보다 한 장 더 그리는 편이 낫다. Ollama 에 못 닿은 경우만 502 다.
 */
export interface Composed {
  prompt: string
  /** 버린 이유. **비어 있는 게 정상이다** — 차 있으면 물러섰다는 뜻이다 */
  notes: string[]
  meter?: unknown
}
