/* 코칭 mock — BE 프록시가 붙기 전까지 화면을 만들기 위한 고정 응답.
 *
 * **값은 지어낸 게 아니라 05_ML 에서 실제로 받아온 것이다.**
 * 질문 문구·선택지·「왜 묻는지」가 전부 `coaching/taxonomy.py` 의 실물이라,
 * 화면에서 길이와 말투를 진짜와 같게 볼 수 있다.
 *
 * `src/mocks/` 에 두지 않은 이유 — 거기는 공용 폴더라 동시에 작업하는
 * 다른 파트와 충돌한다. 이 기능 안에 두면 이 폴더만 지우면 사라진다.
 *
 * 월요일에 `client.ts` 로 갈아끼운다. 그때 지울 파일이다.
 */
import type {
  Assembled,
  Classify,
  CoachAxis,
  CoachOption,
  Composed,
  Parsed,
  SubjectAsk,
  SubjectCount,
  Taxonomy,
} from './schema'

const wait = (ms: number) => new Promise((r) => setTimeout(r, ms))

/** 선택지 중에는 **카테고리를 타는 것**이 있다. 「자는」은 동물에만, 「앉은」은 사람에만.
 *  서버가 `options_for(ax, category)` 로 걸러서 주므로 화면은 이 필드를 못 본다 */
type MockOption = CoachOption & { categories?: string[] }
type MockAxis = Omit<CoachAxis, 'options'> & { options: MockOption[] }

/** 기준 자체가 카테고리를 타는 것. **선택지의 categories 와는 다른 층이다** —
 *  이쪽은 질문을 통째로 뺀다. 서버 `QUESTIONS[ax]["categories"]` 와 같은 값 */
const AXIS_CATEGORIES: Record<string, string[]> = {
  expression: ['person'],
  pose: ['person', 'animal'],
  material: ['object', 'animal', 'architecture'],
  count: ['person', 'animal', 'object'],
  crowd: ['person', 'animal', 'object'],
  weather: ['landscape', 'architecture'],
}

const AXIS_KO: Record<string, string> = {
  style: '화풍',
  lighting: '조명',
  environment: '배경',
  expression: '표정',
  composition_angle: '보는 높이',
  pose: '자세 · 동작',
  material: '재질',
  count: '주인공 수',
  crowd: '주변 사람',
  mood: '색 · 분위기',
  weather: '날씨',
}

/* 서버가 주는 순서는 `priority` 다. 같은 값이면 이름 순 — `axes_for()` 가
   `sorted()` 로 정렬하므로 여기서도 같은 규칙을 쓴다.
   실제 기준은 인물 11개까지 있는데, **여기는 화면을 그려보기 위한 것**이라
   카테고리마다 갈리는 게 보일 만큼만 옮겼다. */
const ALL_AXES: MockAxis[] = [
  {
    name: 'style',
    ko: '화풍',
    question: '어떤 그림체로 만들까요?',
    why: '사진인지 그림인지에 따라 나머지 선택의 뜻이 달라집니다',
    priority: 0,
    question_vague: '화풍을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 1,
    options: [
      { ko: '사진', term: 'photograph', clause: 'A photograph', verified: true },
      { ko: '일러스트', term: 'illustration', clause: 'An illustration', verified: true },
      {
        ko: '수채화',
        term: 'watercolour painting',
        clause: 'A watercolour painting',
        verified: true,
      },
      { ko: '애니', term: 'anime style', clause: 'An anime style illustration', verified: true },
      { ko: '3D 렌더', term: '3d render', clause: 'A 3d render', verified: true },
      { ko: '픽셀 아트', term: 'pixel art', clause: 'Pixel art', verified: true },
    ],
  },
  {
    name: 'lighting',
    ko: '조명',
    question: '빛은 어떤 느낌인가요?',
    why: '공식 가이드 네 곳이 모두 조명을 별도 항목으로 둡니다',
    priority: 1,
    question_vague: '빛을 더 구체적으로 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 1,
    options: [
      { ko: '노을빛', term: 'golden hour', clause: 'bathed in golden hour light', verified: true },
      { ko: '역광', term: 'backlit', clause: 'backlit', verified: true },
      { ko: '네온 · 간판빛', term: 'neon lighting', clause: 'lit by neon signs', verified: true },
      {
        ko: '부드러운 확산광',
        term: 'soft diffused light',
        clause: 'in soft diffused light',
        verified: true,
      },
      {
        ko: '극적인 명암',
        term: 'dramatic lighting',
        clause: 'with dramatic lighting',
        verified: true,
      },
    ],
  },
  {
    name: 'environment',
    ko: '배경',
    question: '어디에서 본 장면인가요?',
    why: '비워두면 모델이 임의로 채워서 산만해져요',
    priority: 2,
    question_vague: '배경을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 1,
    options: [
      { ko: '좁은 골목', term: 'narrow alley', clause: 'in a narrow alley', verified: true },
      { ko: '도시 거리', term: 'city street', clause: 'on a city street', verified: true },
      {
        ko: '실내 창가',
        term: 'by a window indoors',
        clause: 'by a window indoors',
        verified: true,
      },
      { ko: '숲', term: 'forest', clause: 'in a forest', verified: true },
      {
        ko: '단색 배경',
        term: 'plain background',
        clause: 'against a plain background',
        verified: true,
      },
    ],
  },
  {
    name: 'expression',
    ko: '표정',
    question: '어떤 표정인가요?',
    why: '인물 이미지에서 가장 크게 바뀌는 부분입니다',
    priority: 2,
    question_vague: '표정을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 1,
    options: [
      { ko: '웃는', term: 'smiling', clause: 'smiling', verified: false },
      {
        ko: '무표정',
        term: 'neutral expression',
        clause: 'with a neutral expression',
        verified: false,
      },
      { ko: '진지한', term: 'serious', clause: 'looking serious', verified: false },
      { ko: '생각에 잠긴', term: 'thoughtful', clause: 'looking thoughtful', verified: false },
    ],
  },
  /* **보는 거리.** 목에 이게 없어서 「동작이 들어 있어요」 안내와 「추천」 표시가
     테스트에서 한 번도 안 돌아봤다 — 목이 실서버와 어긋나면 버그가 테스트를
     통과한다 (2026-09-26). 값은 `05_ML/coaching/taxonomy.py` 실물 그대로다 */
  {
    name: 'composition_shot',
    ko: '보는 거리',
    question: '얼마나 가까이서 본 장면인가요?',
    why: '피사체가 화면에서 차지하는 크기가 정해집니다',
    priority: 4,
    question_vague: '거리를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 2,
    options: [
      {
        ko: '아주 넓게',
        term: 'extreme wide shot',
        clause: 'in an extreme wide shot',
        verified: true,
      },
      { ko: '넓게', term: 'wide shot', clause: 'in a wide shot', verified: true },
      { ko: '상반신', term: 'medium shot', clause: 'in a medium shot', verified: true },
      { ko: '얼굴 클로즈업', term: 'close-up', clause: 'in a close-up', verified: true },
      { ko: '접사', term: 'macro', clause: 'in extreme macro detail', verified: true },
      {
        ko: '거대해 보이게',
        term: 'towering',
        clause: 'towering over the frame',
        verified: true,
      },
      { ko: '아주 작게', term: 'tiny', clause: 'tiny within a vast space', verified: true },
    ],
  },
  {
    name: 'composition_angle',
    ko: '보는 높이',
    question: '어느 높이에서 본 장면인가요?',
    why: '안 적으면 대체로 눈높이로 수렴합니다',
    priority: 3,
    question_vague: '각도를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 2,
    options: [
      { ko: '눈높이', term: 'eye level', clause: 'at eye level', verified: true },
      { ko: '아래에서 올려다봄', term: 'low angle', clause: 'from a low angle', verified: true },
      { ko: '위에서 내려다봄', term: 'high angle', clause: 'from a high angle', verified: true },
      { ko: '기울여서', term: 'dutch angle', clause: 'at a dutch angle', verified: true },
    ],
  },
  /* **선택지가 카테고리를 타는 기준.** 사람에게 「웅크린」을, 고양이에게 「기대선」을
     보여주면 안 된다. 서버가 걸러서 주는 걸 mock 도 그대로 한다 */
  {
    name: 'material',
    ko: '재질',
    question: '무엇으로 만들어졌나요?',
    why: '재질이 사물의 인상을 거의 결정합니다',
    priority: 3,
    question_vague: '재질을 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 1,
    options: [
      {
        ko: '부드러운 털',
        term: 'soft fluffy fur',
        clause: 'with soft fluffy fur',
        verified: false,
        categories: ['animal'],
      },
      {
        ko: '짧은 털',
        term: 'short smooth fur',
        clause: 'with short smooth fur',
        verified: false,
        categories: ['animal'],
      },
      {
        ko: '깃털',
        term: 'sleek feathers',
        clause: 'with sleek feathers',
        verified: false,
        categories: ['animal'],
      },
      {
        ko: '금속',
        term: 'brushed metal',
        clause: 'in brushed metal',
        verified: false,
        categories: ['object'],
      },
      {
        ko: '유리',
        term: 'clear glass',
        clause: 'in clear glass',
        verified: false,
        categories: ['object'],
      },
    ],
  },
  {
    name: 'pose',
    ko: '자세 · 동작',
    question: '어떤 자세나 동작인가요?',
    why: '비워두면 정면으로 서 있는 모습에 수렴합니다',
    priority: 3,
    question_vague: '자세를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 1,
    options: [
      {
        ko: '서 있는',
        term: 'standing',
        clause: 'standing',
        verified: false,
        categories: ['person'],
      },
      { ko: '앉은', term: 'sitting', clause: 'sitting', verified: false, categories: ['person'] },
      { ko: '걷는', term: 'walking', clause: 'walking', verified: false, categories: ['person'] },
      {
        ko: '기대선',
        term: 'leaning against a wall',
        clause: 'leaning against a wall',
        verified: false,
        categories: ['person'],
      },
      {
        ko: '웅크린',
        term: 'curled up',
        clause: 'curled up',
        verified: false,
        categories: ['animal'],
      },
      {
        ko: '자는',
        term: 'asleep',
        clause: 'fast asleep',
        verified: false,
        categories: ['animal'],
      },
      {
        ko: '뛰는',
        term: 'mid-leap',
        clause: 'caught mid-leap',
        verified: false,
        categories: ['animal'],
      },
      {
        ko: '하품하는',
        term: 'yawning',
        clause: 'yawning',
        verified: false,
        categories: ['animal'],
      },
    ],
  },
  {
    name: 'count',
    ko: '주인공 수',
    question: '주인공이 몇이나 나오나요?',
    why: '하나둘은 잘 맞지만 여럿은 대략적으로 나옵니다',
    priority: 5,
    question_vague: '주인공 수를 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 2,
    /* ⚠️ **`clause` 는 비어 있다. 실서버가 그렇다.**
       개수는 서술형 문장에 따로 안 들어가고 **주어가 말한다**
       (`assemble.py`: 「clause 가 빈 기준(개수)은 서술형 문장에 넣지 않는다」).
       주어를 복수로 바꾸는 건 `/coach/subject-count` 의 몫이다.

       전에는 여기에 `'two subjects'` 를 채워놨었다. 그래서 주어가 단수인 채로
       남는 버그가 **mock 에서는 안 보였다** — 개수가 문장에 직접 들어갔으니까.
       화면에서만 드러났다 (2026-09-23) */
    options: [
      { ko: '하나', term: 'a single subject', clause: '', verified: true },
      { ko: '둘', term: 'two subjects', clause: '', verified: true },
      { ko: '셋', term: 'three subjects', clause: '', verified: true },
      { ko: '여럿 (대략)', term: 'several subjects', clause: '', verified: true },
    ],
  },
  /* `count` 와 짝이지만 **건드리는 곳이 반대다.** 위는 clause 가 비어 주어를
     고치고, 여기는 주어를 그대로 두고 장소 문장에 한 구절을 더한다.

     전에는 이 기준이 없어서 「주사 맞는 아이」에 「여럿」을 고른 사용자가
     **주변에 사람이 여럿** 있기를 뜻했는데 **주사 맞는 아이가 여럿**이 됐다
     (2026-09-26) */
  {
    name: 'crowd',
    ko: '주변 사람',
    question: '주인공 말고 주변에 사람이 있나요?',
    why: '주변에 사람이 있는지가 장면의 느낌을 크게 바꿉니다',
    priority: 6,
    question_vague: '주변 사람을 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 2,
    options: [
      { ko: '혼자', term: 'alone', clause: 'alone, with no one else around', verified: true },
      {
        ko: '몇 명 더',
        term: 'a few others',
        clause: 'with a few other people around in the background',
        verified: true,
      },
      { ko: '붐비게', term: 'a crowd', clause: 'in a crowd of people', verified: true },
    ],
  },
  /* **`level: 1`(막연함) 을 화면에서 실제로 보려고 넣었다.** 아래 `parse` 가
     「분위기」라는 말에 이 기준을 level 1 로 채운다. 이게 mock 에 없으면
     막연한 답을 되비추는 길이 화면에서 한 번도 안 돌아본 채로 남는다 */
  {
    name: 'mood',
    ko: '색 · 분위기',
    question: '어떤 색감과 기분인가요?',
    why: '비워두면 모델 기본값이 나옵니다',
    priority: 5,
    question_vague: '분위기를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 3,
    options: [
      { ko: '차분한', term: 'muted', clause: 'in a muted palette', verified: true },
      { ko: '쨍하고 선명한', term: 'vibrant', clause: 'in vibrant colors', verified: true },
      { ko: '무겁고 음울한', term: 'moody', clause: 'with a moody atmosphere', verified: true },
      { ko: '흑백', term: 'black and white', clause: 'in black and white', verified: true },
      { ko: '향수 어린', term: 'nostalgic', clause: 'with a nostalgic feel', verified: true },
    ],
  },
  {
    name: 'weather',
    ko: '날씨',
    question: '날씨는 어떤가요?',
    why: '풍경의 공기와 빛을 함께 바꿉니다',
    priority: 6,
    question_vague: '날씨를 더 정해볼까요? 지금은 {value} 라고만 적혀 있어요',
    group: 3,
    options: [
      { ko: '맑음', term: 'clear sky', clause: 'under a clear sky', verified: false },
      { ko: '흐림', term: 'overcast', clause: 'on an overcast day', verified: false },
      { ko: '비', term: 'rain', clause: 'in the rain', verified: false },
      { ko: '눈', term: 'snowfall', clause: 'in falling snow', verified: false },
      { ko: '안개', term: 'fog', clause: 'wrapped in fog', verified: false },
    ],
  },
]

const KNOWN_HARD: Taxonomy['known_hard'] = {
  hands: {
    ko: '손 · 손가락',
    hints: ['손가락', '손 모양', '손모양', '핸드', '손이 이상'],
    msg: '손 모양은 문장으로 고치기 어려운 편이에요. 시드를 바꿔 여러 장 뽑는 쪽이 빠릅니다.',
  },
  text: {
    ko: '화면 속 글자',
    hints: ['글자', '글씨', '텍스트', '로고', '간판'],
    msg: '그림 속 글자는 거의 깨집니다. 글자는 나중에 직접 올리는 쪽을 권합니다.',
  },
}

const VAGUE_KO = ['고화질로', '분위기 있게', '예쁘게', '퀄리티 좋게', '자연스럽게']

const CATEGORIES: Record<string, string> = {
  person: '인물',
  animal: '동물',
  object: '사물',
  landscape: '풍경',
  architecture: '건축',
}

/** 카테고리에서 묻는 기준만, 선택지도 걸러서.
 *  **서버 `axes_for()` · `options_for()` 를 합친 것과 같은 규칙이다** */
function axesFor(category?: string): CoachAxis[] {
  return (
    ALL_AXES.filter((a) => {
      const cats = AXIS_CATEGORIES[a.name]
      return !cats || !category || cats.includes(category)
    })
      .map((a) => ({
        ...a,
        options: a.options
          .filter((o) => !o.categories || !category || o.categories.includes(category))
          .map(({ categories: _drop, ...o }) => o),
      }))
      /* 선택지가 하나도 안 남은 기준은 물을 게 없다 — 사람에게 재질을 묻는 경우다 */
      .filter((a) => a.options.length > 0)
  )
}

/** 실서버(`client.ts`)와 **모양을 맞추기 위한** 비동기 래퍼.
 *  이게 없으면 `useCoach` 가 mock 인지 실서버인지 알아야 한다.
 *
 *  ⚠️ **카테고리를 반드시 반영한다.** 예전 mock 은 이걸 무시하고 늘 같은 기준을 줬는데,
 *     그러면 「고양이에게 표정을 묻는다」 같은 게 화면에서 안 잡히고 실서버에서만 드러난다 */
export async function taxonomy(category?: string): Promise<Taxonomy> {
  await wait(120)
  const axes = axesFor(category)
  return {
    categories: CATEGORIES,
    axis_ko: AXIS_KO,
    order: axes.map((a) => a.name),
    axes,
    known_hard: KNOWN_HARD,
    vague_ko: VAGUE_KO,
  }
}

/** 전체 기준(카테고리를 안 걸렀을 때). `classify` 와 테스트가 본다 */
export const MOCK_TAXONOMY: Taxonomy = {
  categories: CATEGORIES,
  axis_ko: AXIS_KO,
  order: ALL_AXES.map((a) => a.name),
  axes: axesFor(),
  known_hard: KNOWN_HARD,
  vague_ko: VAGUE_KO,
}

/* 주제가 사람인지 동물인지에 따라 **묻는 것이 달라진다.**
   서버는 LLM 이 판정한다. mock 은 낱말로 흉내만 낸다 — 정확도가 아니라
   「카테고리가 갈리면 화면이 달라지는가」를 보기 위한 것이다. */
const CATEGORY_HINTS: [string, string[]][] = [
  ['animal', ['고양이', '강아지', '개', '새', '토끼', '호랑이', '동물', '말']],
  ['landscape', ['풍경', '산', '바다', '하늘', '들판', '노을 지는 산', '계곡']],
  ['architecture', ['건물', '건축', '집', '카페', '성당', '탑']],
  ['object', ['컵', '의자', '병', '가방', '시계', '사물', '자동차']],
]

function categoryOf(text: string): string {
  for (const [cat, words] of CATEGORY_HINTS) {
    if (words.some((w) => text.includes(w))) return cat
  }
  return 'person'
}

/* 첫 입력을 분석한 결과. **이미 채워진 축만큼 덜 묻는다** —
   「노을 지는 골목의 여자」라고 쓰면 조명·배경이 차서 질문이 둘 줄어든다. */
export async function parse(text: string): Promise<Parsed> {
  await wait(700)
  const category = categoryOf(text)

  /* **모든 기준을 `level: 0` 으로 채워 보낸다.** 서버가 그렇게 한다 —
     채워진 것만 오는 게 아니다. mock 이 느슨하면 화면이 「없으면 안 물음」처럼
     짜여도 mock 에서는 통과하고 실서버에서 깨진다 */
  const axes: Parsed['axes'] = {}
  for (const a of ALL_AXES) {
    axes[a.name] = { level: 0, value_ko: null }
  }
  if (text.includes('노을')) axes.lighting = { level: 2, value_ko: '노을빛' }
  if (text.includes('골목')) axes.environment = { level: 2, value_ko: '좁은 골목' }
  /* **사전 밖 값도 온다.** 서버가 「이미 말한 것은 다시 묻지 않는다」로 바뀌면서
     사전에 없는 말(「사무실」)도 `value_en` 과 함께 level 2 로 내려온다.
     여기에 이 경우가 없어서 **한국어가 프롬프트에 그대로 실리는 버그**가
     테스트를 그냥 통과했다 (2026-09-23) */
  if (text.includes('사무실')) {
    axes.environment = { level: 2, value_ko: '사무실', value_en: 'in an office' }
  }
  /* 「분위기 있게」는 **말은 했지만 방향이 없다** — level 1 이라 여전히 묻는다 */
  if (text.includes('분위기')) axes.mood = { level: 1, value_ko: '분위기 있게' }

  /* ⚠️ **「잠자는 고양이」라고 써도 `pose` 는 level 0 으로 둔다.**
     실서버가 실제로 그렇다 — 자세를 주제 문장에 통째로 넣고 축은 안 채운다.
     여기서 친절하게 채워주면 화면의 보정(`useCoach` 의 「주제 안에 있는 말」)이
     mock 에서 한 번도 안 돌아보고, 실서버에서만 또 묻는 일이 생긴다 */

  /* **동작을 쓰면 주제 영어에도 담는다.** 실서버가 그렇게 준다 —
     `has_action` 은 이 영어에서 뽑는 값이라, 여기서 주제만 `a cat` 으로 두면
     mock 에서는 거리 안내가 한 번도 안 뜬다 */
  const doing = /먹|자는|걷|읽|뛰|맞는/.test(text)
  const base = category === 'animal' ? 'a cat' : 'a woman'
  axes.subject = {
    level: 2,
    value_ko: text,
    value_en: doing ? `${base} eating` : base,
    subject_count: 1,
  }

  return { category, axes, has_action: doing, notes: [] }
}

/** 주인공 되묻기. **실서버는 LLM 이 그때그때 만든다** — 주제마다 물어볼 게 다르다.
 *  mock 은 「고양이」 하나만 흉내 낸다. 화면이 「받으면 다음 턴으로 끼운다」를
 *  제대로 하는지 보는 게 목적이지 판정 품질이 아니다. */
export async function subjectAsk(
  valueKo: string,
  _category?: string,
  _valueEn?: string,
): Promise<SubjectAsk> {
  await wait(900) // 실서버는 LLM 을 타서 느리다. 그래서 **뒤에서** 부른다
  if (!valueKo.includes('고양이') || valueKo.length > 8) {
    return { needed: false, question: '', options: [] }
  }
  return {
    needed: true,
    question: '어떤 고양이인가요?',
    options: [
      { ko: '샴', en: 'a siamese cat' },
      { ko: '턱시도', en: 'a tuxedo cat' },
      { ko: '치즈 태비', en: 'an orange tabby cat' },
      { ko: '검은 고양이', en: 'a black cat' },
    ],
  }
}

/** 주어를 개수에 맞춰 다시 옮긴다.
 *
 *  실서버는 LLM 이 한다 — 복수형이 불규칙해서(person/people) 코드로 하면 틀린다.
 *  목은 **개수가 실제로 주어를 바꾼다**는 것만 보이면 된다. */
export async function subjectCount(valueKo: string, countKo: string): Promise<SubjectCount> {
  await wait(500)
  const n = countKo.includes('둘')
    ? 'two'
    : countKo.includes('셋')
      ? 'three'
      : countKo.includes('여럿') || countKo.includes('대략')
        ? 'several'
        : ''
  return { en: n ? `${n} EN(${valueKo})` : null }
}

/* 답변 한 줄을 네 갈래(A/B/C/D)로 가른다.
   mock 이라 규칙이 거칠지만 **네 갈래가 다 나오게** 해뒀다 —
   화면이 네 경우를 다 그려봐야 한다. */
export async function classify(text: string, askedAxis: string | null): Promise<Classify> {
  await wait(600)
  const base = {
    hard_limit: null as string | null,
    axis: askedAxis,
    entry: null as Classify['entry'],
    extra: '',
    direction: true,
    askback: null as Classify['askback'],
    original: text,
    notes: [] as string[],
  }

  // A — 알려진 한계
  for (const [key, hard] of Object.entries(KNOWN_HARD)) {
    if (hard.hints.some((h) => text.includes(h))) return { ...base, hard_limit: key }
  }

  // D — 막연한 말이면 되묻는다
  if (VAGUE_KO.some((v) => text.includes(v.slice(0, 2)))) {
    const ax = MOCK_TAXONOMY.axes.find((a) => a.name === askedAxis)
    return {
      ...base,
      direction: false,
      askback: {
        question: ax?.question ?? '조금 더 구체적으로 알려주실 수 있을까요?',
        options: (ax?.options ?? []).slice(0, 4).map((o) => ({ ko: o.ko, en: o.term })),
        source: 'dict',
      },
    }
  }

  // B — 사전에 있는 표현
  const ax = MOCK_TAXONOMY.axes.find((a) => a.name === askedAxis)
  const hit = ax?.options.find((o) => text.includes(o.ko))
  if (hit) return { ...base, entry: hit }

  // C — 사전 밖이지만 방향은 있다
  return { ...base, extra: text.trim(), notes: ['사전 밖 표현 구제 -> extra'] }
}

/* 조립. **서버는 LLM 을 안 부른다** — 순수 문자열 작업이라 빠르다.
 *
 * ⚠️ **키 이름을 서버와 똑같이 읽는다.** mock 이 느슨하면 mock 에서만 되는 코드가
 *    생기고, 실서버로 바꾸는 순간 `KeyError` 가 난다. 실제로 그렇게 한 번 터졌다 —
 *    주제를 `en` 으로 보냈는데 서버는 `value_en` 을 읽고 있었다. */
export async function assemble(axes: Record<string, unknown>): Promise<Assembled> {
  await wait(200)
  type Picked = {
    entry?: CoachOption | null
    extra?: string
    value_en?: string
    value_ko?: string
    skipped?: boolean
  }
  const parts: Assembled['parts'] = {}
  const clauses: string[] = []
  let style: Assembled['style'] = null

  for (const [name, v] of Object.entries(axes)) {
    const picked = v as Picked
    if (!picked || picked.skipped) continue
    if (name === 'style') {
      style = picked.entry ?? null
      continue
    }
    if (name === 'subject') continue
    const clause = picked.entry?.clause ?? picked.extra ?? ''
    if (!clause) continue
    parts[name] = { term: picked.entry?.term ?? '', clause, extra: picked.extra ?? '' }
    clauses.push(clause)
  }

  const s = axes.subject as Picked | undefined
  /* 번역이 없으면 `<한국어>` 로 남긴다 — 서버와 같은 방식이다.
     빈 문자열로 두면 빠진 게 안 보이고 문장만 어색해진다 */
  const subject = s?.value_en || `<${s?.value_ko ?? ''}>`
  const head = style?.clause ?? 'A photograph'
  return {
    prompt: `${head} of ${subject}${clauses.length ? ', ' + clauses.join(', ') : ''}.`,
    parts,
    style,
    unslotted: [],
  }
}

/* ── 대화형 스튜디오 ──────────────────────────────────────
 *
 * **LLM 이 하는 일을 흉내만 낸다.** 진짜로 문장 안에 녹이려면 모델이 필요한데,
 * 목의 목적은 「화면이 도는지」이지 「번역이 좋은지」가 아니다.
 *
 * 그래서 **녹이는 대신 이어 붙인다.** 실서버와 결과가 다르게 보이는 게 오히려 낫다 —
 * 목을 보고 번역 품질을 판단하면 안 되기 때문이다 (`SOURCE_LABEL` 이 그래서 있다). */

/** 몇 개는 진짜처럼 옮겨 준다. 화면에서 흐름을 볼 때 영어가 그럴듯해야 읽힌다 */
const MOCK_EN: Record<string, string> = {
  밝게: 'brightly lit',
  어둡게: 'in dim light',
  고양이: 'with a cat',
  강아지: 'with a dog',
  비: 'in the rain',
  노을: 'at sunset',
  골목: 'in an alley',
  여자: 'a woman',
  남자: 'a man',
}

export async function compose(
  instructionKo: string,
  prevPrompt = '',
  _prevFacts: Record<string, unknown> | null = null,
): Promise<Composed> {
  await wait(500)

  const hit = Object.keys(MOCK_EN).find((k) => instructionKo.includes(k))
  const piece = hit ? MOCK_EN[hit]! : `[${instructionKo}]`

  /* 첫 턴은 붙일 곳이 없다. 서버는 이때 순수 번역을 한다 */
  if (!prevPrompt) {
    return { prompt: `A photograph of ${piece}.`, notes: [] }
  }

  const base = prevPrompt.replace(/\.$/, '')
  return { prompt: `${base}, ${piece}.`, notes: [] }
}
