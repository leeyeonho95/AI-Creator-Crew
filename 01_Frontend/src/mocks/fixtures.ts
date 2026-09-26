import type { Style, WorkCard, WorkDetail } from '@/shared/api/schema'
import { MEASURING_THRESHOLD, RANKING_THRESHOLD, tierOf } from '@/shared/lib/rating'
import { clearlyAbove, clearlyBelow } from '@/shared/lib/wilson'

/* 목 데이터.
 *
 * 이미지는 SVG data URI 다. 외부 CDN 을 쓰지 않는 이유는
 * 네트워크가 없어도 배치를 검증할 수 있어야 하기 때문이다.
 * 비율은 일부러 극단까지 흩뿌린다 — 잘리지 않는지가 이 화면의 요구사항이다.
 */

/* 화풍 7종. 팀에서 확정한 목록이다.
 *
 * ⚠ **화면에 실제로 뜨는 것은 서버의 `GET /api/styles` 다.** 여기 목록은
 *   목이 돌 때만 쓰인다 — 실서버 시드가 아직 옛 8종이라 목을 켜고 볼 때와
 *   실서버에 붙었을 때 이름이 다르게 나온다. BE 시드가 바뀌어야 맞춰진다. */
export const STYLES: Style[] = [
  '사실적',
  '애니',
  '일러스트',
  '수채화',
  '3D 렌더',
  '그래픽',
  '픽셀아트',
].map((name, i) => ({
  id: String(i + 1),
  name,
  slug: `style-${i + 1}`,
  sortOrder: i,
  isActive: true,
  workCount: 30,
}))

const TAG_POOL = [
  '야경',
  '도시',
  '네온',
  '장노출',
  '인물',
  '흑백',
  '숲',
  '안개',
  '바다',
  '노을',
  '골목',
  '비',
  '겨울',
  '창가',
  '고양이',
]

/** 원본 비율. 정사각·가로·세로·극단 비율을 섞는다 */
const RATIOS: Array<[number, number]> = [
  [1024, 1024],
  [1024, 1536],
  [1536, 1024],
  [1024, 1280],
  [1280, 1024],
  [896, 1600],
  [1600, 896],
  [1024, 1024],
  [960, 1440],
  [1440, 960],
]

const SWATCH = ['#D8C4AC', '#C8A49F', '#E6DACB', '#B6A48F', '#CBB6A6', '#A8938A']

/** 목 데이터용 실제 그림.
 *
 *  `src/mocks/images/` 는 .gitignore 에 있다 — 레포에 4MB 를 올리지 않는다.
 *  그래서 **파일이 없는 게 정상 상태 중 하나다.** 글롭으로 읽으면 없을 때
 *  빈 객체가 되고, 아래에서 도형 플레이스홀더로 떨어진다.
 *  경로를 문자열로 박으면 그 자리가 404 로 깨진다.
 *
 *  ComfyUI 출력물이 전부 1024×1024 라 위 RATIOS 에 맞춰 잘라 만들었다.
 *  스타일 배정도 `(i % STYLES.length) + 1` 규칙을 그대로 따라서, 화면에 뜨는 그림이
 *  그 작품의 스타일과 실제로 맞는다.
 *  원본·생성 스크립트는 저장소 밖 assets/comfyui/ 에 있다. */
const REAL: Record<string, string> = import.meta.glob('./images/*.webp', {
  eager: true,
  query: '?url',
  import: 'default',
})

function image(seed: number, w: number, h: number): string {
  return REAL[`./images/w${1000 + seed}.webp`] ?? placeholder(seed, w, h)
}

/** 그림이 없는 자리를 채우는 도형. */
function placeholder(seed: number, w: number, h: number): string {
  const a = SWATCH[seed % SWATCH.length]!
  const b = SWATCH[(seed * 3 + 2) % SWATCH.length]!
  const svg =
    `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}">` +
    `<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">` +
    `<stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/>` +
    `</linearGradient></defs>` +
    `<rect width="100%" height="100%" fill="url(#g)"/>` +
    `<circle cx="${w * (0.3 + (seed % 5) * 0.1)}" cy="${h * (0.3 + (seed % 3) * 0.15)}" ` +
    `r="${Math.min(w, h) * 0.18}" fill="#4D0E13" opacity="0.14"/>` +
    `</svg>`
  return `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`
}

/** 로컬 화면 확인용 멘토 사진. 폴더 자체는 Git에서 제외한다.
 * 파일이 없는 dev·다른 팀원 환경에서는 null이 되어 빈 프로필로 보인다. */
const LOCAL_MENTOR_AVATAR: Record<string, string> = import.meta.glob('./mentor-avatars/*.webp', {
  eager: true,
  query: '?url',
  import: 'default',
})

const DEMO_MENTOR_AVATAR: Record<string, string> = {
  creator1: './mentor-avatars/city-walk.webp',
  creator2: './mentor-avatars/night-texture.webp',
  creator3: './mentor-avatars/four-pm.webp',
  creator4: './mentor-avatars/nameless.webp',
}

/** 프로필 사진.
 *
 *  **전원에게 주지 않는다.** 안 올린 사람이 더 많은 게 실제 모습이고,
 *  Avatar 의 「닉네임 첫 글자」 갈래도 화면에 같이 떠야 한다. 셋 중 하나는
 *  비운다. 그림은 작품과 같은 도형 플레이스홀더를 쓴다 — 목인 게 보여야 한다 */
export function avatarOf(handle: string): string | null {
  const mentorAvatar = DEMO_MENTOR_AVATAR[handle]
  if (mentorAvatar) return LOCAL_MENTOR_AVATAR[mentorAvatar] ?? null
  const n = Number(handle.replace(/\D/g, '')) || 0
  return n % 3 === 2 ? null : placeholder(n * 5 + 1, 96, 96)
}

/** 작품 i 의 k 번째 해시태그.
 *
 *  **`(i * 5 + k * 7) % 15` 로 뽑으면 안 된다.** 태그가 i mod 15 로 결정돼서
 *  조합이 15가지뿐이고, 한 태그는 늘 같은 두 태그와만 붙어 다닌다.
 *  그러면 성적 리포트의 리프트(§6.7.5)가 세 태그 모두 같은 값으로 나와서
 *  약점 목록이 똑같은 줄 세 개가 된다.
 *
 *  주기가 긴 해시로 흩어서 태그끼리 독립적으로 붙게 한다. */
function tagAt(i: number, k: number): string {
  let h = ((i + 1) * 2654435761 + k * 40503) >>> 0
  h = (h ^ (h >>> 13)) >>> 0
  return TAG_POOL[h % TAG_POOL.length]!
}

/* 작품 이름.
 *
 * 서버가 `@NotBlank` 로 받는 값이라 빈 것이 없다. 목도 빈 것을 두지 않는다 —
 * 「제목 없음」이 섞이면 화면에서 그 갈래를 확인하게 되는데 실서버에는
 * 없는 갈래다.
 *
 * **15자를 넘기지 않는다.** 올리기 화면이 거기서 자른다. 목이 더 긴 이름을
 * 주면 줄 넘침을 실제보다 심하게 보게 된다. */
const TITLE_HEAD = [
  '젖은 골목',
  '해질녘 시장',
  '유리 체스',
  '절벽과 바다',
  '밤의 항구',
  '겹치는 원',
  '검을 든 사람',
  '빈 의자',
  '물비늘',
  '오래된 계단',
  '안개 낀 다리',
  '종이 비행기',
]
const TITLE_TAIL = ['', '', '', ' 둘', ' 셋', ' 아침', ' 밤', ' 습작']

function titleAt(i: number) {
  const head = TITLE_HEAD[(i * 7 + 3) % TITLE_HEAD.length]!
  const tail = TITLE_TAIL[(i * 5 + 1) % TITLE_TAIL.length]!
  return `${head}${tail}`
}

/** 결정적으로 생성한다. 새로고침마다 목록이 바뀌면 확인이 안 된다. */
function makeWorks(count: number) {
  const works: Array<WorkCard & { tags: string[]; rating: number; matchCount: number }> = []

  for (let i = 0; i < count; i++) {
    const [w, h] = RATIOS[i % RATIOS.length]!
    const styleId = String((i % STYLES.length) + 1)

    const tags: string[] = []
    for (let k = 0; k < 3; k++) {
      const t = tagAt(i, k)
      if (!tags.includes(t)) tags.push(t)
    }

    works.push({
      workId: String(1000 + i),
      title: titleAt(i),
      thumbUrl: image(i, w, h),
      width: w,
      height: h,
      styleId,
      tags,
      rating: 820 + ((i * 137) % 560) + SKILL[creatorAt(i) - 1]!,
      // 일부러 경기 수가 낮은 작품을 흩뿌린다. 「측정 중」과 「순위 대기」가
      // 어느 창작자에게나 나와야 초보 배려 표시(§7.4)가 화면에서 확인된다
      matchCount:
        i < 4 || i % 17 === 3 ? i % 9 : i % 11 === 4 ? 10 + (i % 9) : 12 + ((i * 31) % 180),
    })
  }
  return works
}

/* 창작자 배정.
 *
 * **균등하게 나누면 랭킹 화면이 규칙을 못 보여준다.** 7명에게 240장을 고르게
 * 주면 전원이 모든 스타일에서 다이아가 되고, 창작자 랭킹과 올라운더가 같은
 * 목록이 된다. 「상위 3개 평균」도 「작품 3장 이상」도 아무것도 안 걸린다.
 *
 * 그래서 소수의 다작 창작자와 다수의 소작 창작자로 기울여 둔다.
 * 실제 서비스의 분포도 이쪽에 가깝다.
 */
const CREATORS = [
  '도시산책',
  '밤의결',
  '오후네시',
  '무명',
  '레인',
  '초록빛',
  '한겨울',
  '물비늘',
  '해질녘',
  '모래알',
  '먼지구름',
  '새벽두시',
  '흰여울',
  '바람길',
] as const

/** 앞쪽 창작자일수록 많이 가져간다. 합이 240 을 넘게 두고 나머지 연산으로 감는다 */
const SHARE = [34, 30, 26, 22, 19, 17, 15, 13, 12, 11, 10, 9, 8, 7]

/** 창작자마다 실력이 다르다. 이게 없으면 상위 3개 평균이 전부 비슷해져서
 *  티어가 하나로 뭉치고, 티어 배지도 올라운더 조건도 화면에서 확인이 안 된다 */
const SKILL = [260, 210, 170, 130, 90, 50, 20, -10, -40, -70, -110, -150, -200, -260]

function creatorAt(i: number): number {
  let at = i % SHARE.reduce((a, b) => a + b, 0)
  for (let c = 0; c < SHARE.length; c++) {
    if (at < SHARE[c]!) return c + 1
    at -= SHARE[c]!
  }
  return SHARE.length
}

/* 배지·멘토 자격 (-167 확정, 2026-09-16).
 *
 * 예전에는 「누적 레이팅 1200 이상 작품이 두 장」이었다. 누적값은 그 시즌
 * 로그만으로 재계산할 수 없어서, 봉인된 데이터로 자격을 검증한다는 전제가
 * 시즌 2부터 깨진다. 그래서 시즌별 상위 비율로 바꿨다. */

/** 배지는 랭킹 대상의 상위 10% 에게 준다 */
export const BADGE_TOP_RATIO = 0.1
/** 자격을 볼 때 거슬러 보는 시즌 수 */
export const MENTOR_BADGE_WINDOW = 12
/** 그 안에서 필요한 배지 수. **같은 스타일 안에서** 센다. 같은 작품이 여러 시즌 받아도 각각 센다 */
export const MENTOR_BADGE_MIN = 3
/** 해당 스타일 최소 작품 수 */
export const MENTOR_MIN_WORKS = 3

/** 인덱스로 작품을 모은다. `workDetail` 을 부르면 안 된다 — 그쪽이
 *  `isMentor` 를 물어보므로 서로를 부르게 된다 */
function worksByCreatorIndex(c: number) {
  return WORKS.filter((_, i) => creatorAt(i) === c)
}

/** 작품이 누구 것인지. **`workDetail` 을 거치지 않는다** — 위와 같은 이유다.
 *
 *  랭킹 집계(byCreator·rankMonthlyCreators)가 창작자를 얻는 유일한 길이다.
 *  workDetail 을 쓰면 isMentor → 멘토 자격 → 랭킹 → workDetail 로 돈다.
 *
 *  처음 물을 때 한 번 만든다. WORKS 보다 먼저 평가되면 안 되기 때문이다 */
let creatorIndex: Map<string, { handle: string; nickname: string }> | null = null

function creatorOfWork(workId: string) {
  if (!creatorIndex) {
    creatorIndex = new Map()
    WORKS.forEach((w, i) => {
      const c = creatorAt(i)
      creatorIndex!.set(w.workId, { handle: `creator${c}`, nickname: CREATORS[c - 1]! })
    })
  }
  return creatorIndex.get(workId)!
}

const credentialCache = new Map<string, MentorCredentialRow[]>()

interface MentorCredentialRow {
  styleId: string
  tier: ReturnType<typeof tierOf>
  works: number
  /** 최근 MENTOR_BADGE_WINDOW 시즌 동안 이 스타일에서 받은 배지 수 */
  badges: number
  score: number
}

/* 작품이 최근 시즌들에서 받은 배지 수.
 *
 * **목에는 시즌이 없다.** 실제로는 시즌이 봉인될 때 「그 시즌 랭킹 대상의
 * 상위 10%」 로 확정되는데, 목 데이터는 누적 레이팅 한 벌뿐이다. 그래서
 * 현재 스타일 내 순위로 최근 시즌치를 결정적으로 지어낸다 — 위쪽일수록
 * 여러 시즌 받은 것으로 둔다.
 *
 * 서버가 올라오면 이 함수는 통째로 없어진다. 지어낸 값이라는 것을 잊지 않도록
 * 한 곳에 몰아둔다. */
const badgeCache = new Map<string, number>()

function buildBadges() {
  for (const s of STYLES) {
    const ranked = WORKS.filter((w) => w.styleId === s.id && w.matchCount >= RANKING_THRESHOLD)
      .slice()
      .sort((a, b) => b.rating - a.rating || Number(a.workId) - Number(b.workId))

    const cut = Math.max(1, Math.ceil(ranked.length * BADGE_TOP_RATIO))
    ranked.forEach((w, i) => {
      const n = Number(w.workId)
      let badges = 0
      if (i < cut)
        badges = 3 + (n % 3) // 3~5 — 꾸준히 상위권
      else if (i < cut * 2) badges = 1 + (n % 2) // 1~2 — 몇 번 들었다
      badgeCache.set(w.workId, Math.min(badges, MENTOR_BADGE_WINDOW))
    })
  }
}

export function seasonBadges(workId: string): number {
  if (badgeCache.size === 0) buildBadges()
  return badgeCache.get(workId) ?? 0
}

/** 멘토 자격 (-167 확정).
 *
 *      해당 스타일에 작품 3장 이상
 *      최근 12개 시즌 중 **그 스타일에서** 배지 3개 이상
 *
 *  배지 자체가 「그 시즌 경기 20회 이상」을 이미 요구하므로, 작품 3장에는
 *  경기 수 조건을 걸지 않는다. 조건을 두 번 거는 셈이 된다.
 *
 *  **배지는 스타일 안에서만 센다.** 3D 에서 2개, 사실적에서 1개면 합쳐서 3개지만
 *  어느 쪽도 멘토가 아니다 — 멘토는 「그 스타일을 잘한다」는 자격이라 섞으면
 *  뜻이 깨진다. */
export function mentorCredentials(handle: string): MentorCredentialRow[] {
  const cached = credentialCache.get(handle)
  if (cached) return cached

  const c = Number(handle.replace(/^creator/, ''))
  const out: MentorCredentialRow[] = []

  if (Number.isFinite(c)) {
    const mine = worksByCreatorIndex(c)
    for (const s of STYLES) {
      const pool = mine.filter((w) => w.styleId === s.id)
      if (pool.length < MENTOR_MIN_WORKS) continue
      const badges = pool.reduce((sum, w) => sum + seasonBadges(w.workId), 0)
      if (badges < MENTOR_BADGE_MIN) continue

      const top = [...pool].sort((a, b) => b.rating - a.rating).slice(0, 3)
      const score = Math.round(top.reduce((sum, w) => sum + w.rating, 0) / top.length)
      out.push({ styleId: s.id, tier: tierOf(score), works: pool.length, badges, score })
    }
    out.sort((a, b) => b.score - a.score)
  }

  credentialCache.set(handle, out)
  return out
}

export function isMentorHandle(handle: string) {
  return mentorCredentials(handle).length > 0
}

export const WORKS = makeWorks(240)

/* 작품마다 다른 프롬프트를 만든다.
 *
 * 전에는 공개 프롬프트가 전부 같은 한 문장이었다. 갤러리에서는 안 보이지만
 * **프롬프트 맞히기(SC-10)가 성립하지 않는다** — 네 선택지가 같은 문제를
 * 들고 있으면 고를 근거가 없다. 태그와 스타일에서 뽑아 쉼표로 끊는다.
 * 조각 하나가 말이 돼야 한다. 단서는 그중 태그 둘이다(`promptCluesOf`). */
const PROMPT_MOOD = ['이른 새벽', '늦은 오후', '해질 무렵', '한밤중', '비 갠 직후', '눈 내린 아침']
const PROMPT_SHOT = [
  '35mm 광각',
  '85mm 인물 렌즈',
  '로우앵글 구도',
  '부감 시점',
  '얕은 심도',
  '역광 실루엣',
]
/* 장면을 채우는 말. **길어야 문제가 된다** — 「이른 새벽의 골목」 만으로는
   넷 중 둘이 다 해당해서 고를 근거가 없다. 무엇이 있고 무엇을 하고 있는지가
   들어가야 그림과 맞춰볼 수 있다 */
const PROMPT_SUBJECT = [
  '우산을 든 사람이 혼자 걸어가고',
  '가판대에 과일이 쌓여 있고',
  '창가에 고양이가 웅크려 있고',
  '자전거 한 대가 벽에 기대 있고',
  '계단 끝에서 누군가 내려다보고',
  '빨래가 줄에 널려 흔들리고',
  '오토바이가 물웅덩이를 지나가고',
]
const PROMPT_DETAIL = [
  '바닥에 반사된 간판 글씨가 번져 보인다',
  '멀리 안개가 건물 아래를 덮고 있다',
  '전선이 하늘을 가로질러 지나간다',
  '유리창에 맞은편 풍경이 겹쳐 비친다',
  '바람에 천막이 한쪽으로 밀려 있다',
  '그림자가 길게 늘어져 화면을 가른다',
]
const STYLE_WORD = [
  '사진 같은 질감',
  '펜선 일러스트',
  '셀 애니메이션 채색',
  '3D 렌더 조명',
  '수채 번짐',
  '납작한 도형과 여백',
  '네온 사이버펑크',
  '필름 그레인 빈티지',
]

/* 지문에서 **그림과 실제로 엮인 조각**. 이게 단서가 된다.
 *
 * 나머지 조각(무드·주제·디테일·렌즈)은 인덱스에서 나온 장식이라 그림과
 * 무관하다. 그걸 단서라고 짚으면 **없는 것을 있다고 말하게 된다.**
 * 태그는 그 작품에 실제로 붙어 있어서 갤러리 상세에서 확인된다. */
export function promptCluesOf(tags: string[]) {
  return [tags[0] ?? '골목', tags[1] ?? '빛']
}

function promptTextOf(i: number, styleId: string, tags: string[]) {
  const mood = PROMPT_MOOD[i % PROMPT_MOOD.length]!
  const shot = PROMPT_SHOT[(i * 3) % PROMPT_SHOT.length]!
  const style = STYLE_WORD[Number(styleId) - 1] ?? STYLE_WORD[0]!
  const subject = PROMPT_SUBJECT[(i * 5 + 2) % PROMPT_SUBJECT.length]!
  const detail = PROMPT_DETAIL[(i * 7 + 1) % PROMPT_DETAIL.length]!
  const [a, b] = promptCluesOf(tags)

  /* 조각 하나하나가 말이 돼야 한다. **단서는 `a`·`b` 둘뿐이다** — 나머지는
     인덱스에서 나온 장식이라 그림과 무관하고, 화풍·렌즈는 넷이 같은
     스타일이라 가려낼 힘이 없다 */
  return `${mood}의 ${a}, ${subject} ${b} 위로 번지는 빛, ${detail}, ${style}, ${shot}`
}

export function workDetail(id: string): WorkDetail | null {
  const w = WORKS.find((x) => x.workId === id)
  if (!w) return null

  const i = Number(id) - 1000
  const measuring = w.matchCount < 10

  return {
    workId: w.workId,
    title: w.title,
    mediumUrl: w.thumbUrl,
    originalUrl: w.thumbUrl,
    width: w.width,
    height: w.height,
    /* **계약이 주는 넷만 담는다.** `handle` 과 `tier` 는 서버가 안 준다
       (frontend-api-contract.md 「공개 작품 계약」). 목이 더 주고 있으면
       화면이 그걸 쓰게 되고, 실서버에 붙는 날 조용히 빈다 */
    creator: {
      userId: `creator${creatorAt(i)}`,
      nickname: CREATORS[creatorAt(i) - 1]!,
      profileImage: avatarOf(`creator${creatorAt(i)}`),
      isMentor: isMentorHandle(`creator${creatorAt(i)}`),
    },
    styleId: w.styleId,
    subStyleIds: i % 3 === 0 ? [String(((i + 3) % STYLES.length) + 1)] : [],
    hashtags: w.tags,
    description:
      i % 4 === 0 ? null : '비 온 뒤 골목의 반사광을 살리고 싶었습니다. 세 번째 시도입니다.',
    rating: measuring ? null : w.rating,
    matchCount: w.matchCount,
    winRate: measuring ? null : 0.4 + ((i * 7) % 40) / 100,
    styleRank: measuring ? null : 1 + (i % 40),
    /* **주인은 공개 범위와 무관하게 본문을 받는다.**
       공개 범위는 남에게 감추는 규칙이지 주인에게 감추는 규칙이 아니다
       (`ArtworkCatalogService` 의 `forOwner`). 목이 이걸 안 따르면
       등록 확인 화면의 모델·프롬프트 미리 채우기를 시험할 수 없다 */
    prompt: (() => {
      const mine = `creator${creatorAt(i)}` === MY_HANDLE
      const text = promptTextOf(i, w.styleId, w.tags)
      const visibility = i % 3 === 0 ? 'public' : i % 3 === 1 ? 'for_sale' : 'private'
      if (visibility === 'public') return { visibility, text, model: 'FLUX.1 dev' } as const
      if (visibility === 'for_sale') {
        return mine
          ? ({ visibility, price: '80', text, model: 'FLUX.1 dev' } as const)
          : ({ visibility, price: '80' } as const)
      }
      return mine ? ({ visibility, text, model: 'FLUX.1 dev' } as const) : ({ visibility } as const)
    })(),
    status: 'approved',
    isHidden: false,
    /* **창작자가 나면 내 작품이다.** 전에는 `i === 2` 한 장만 내 것으로
       박아놔서, 내 작품 목록(`myWorks()` — 창작자 기준)에서 들어간 작품이
       상세에서는 남의 작품으로 뜨고 프롬프트 「사는 칸」이 보였다.
       두 곳이 같은 규칙을 봐야 한다 */
    isMine: `creator${creatorAt(i)}` === MY_HANDLE,
    createdAt: new Date(Date.UTC(2026, 7, 1 + (i % 28), 3, 0, 0)).toISOString(),
  }
}

/* 파일로 올린 그림의 분류.
 *
 * 스튜디오 경로는 작품 번호가 있어서 `classify(workId)` 로 갈랐다. 파일로
 * 바로 올리는 길에는 번호가 아직 없다 — **출품하기 전에 분류가 나와야
 * 대표 스타일을 화면에 적을 수 있다.**
 *
 * 2026-09-22 부터 서버에도 있다 — `POST /api/studio/classify` 가 파일을 받아
 * CLIP 으로 돌린다. 목은 파일 이름으로 값을 만들어서 새로고침해도 같은 결과가
 * 나오게 한다 — 누를 때마다 화풍이 바뀌면 「AI 가 정한다」는 말이 거짓말이 된다.
 *
 * **styleId 는 숫자 문자열이다**(`/api/styles` 의 id). 서버도 같은 값을 준다 —
 * 확인 화면이 `Number()` 로 바꿔 `primaryStyleId` 로 보내기 때문이다.
 */
export function classifyFile(filename: string) {
  let h = 0
  for (const ch of filename) h = (h * 31 + ch.charCodeAt(0)) % 100_000
  return classify(String(1000 + (h % 200)))
}

/* ── 투표 세션 ───────────────────────────────────────────────
 *
 * 메모리에만 산다. 새로고침하면 사라지는데, 실제 서버는 DB에 들고 있다.
 * 목에서까지 영속화할 이유가 없다.
 */

export const MIN_WORKS_TO_PLAY = 8

/** 하루에 받을 수 있는 토큰 상한. 투표와 안목 게임을 합산한다.
 *  블록체인 스펙 v8 §0 — 5판 = 50쌍 = 100 T */
export const DAILY_REWARD_CAP = 100
export const TOKENS_PER_PAIR = 2

type PoolWork = (typeof WORKS)[number]

interface MockSession {
  sessionId: string
  styleId: string
  mode: string
  /** 실제로 성사된 쌍 수. 요청보다 작을 수 있다 — 작품이 모자라면 줄인다 */
  targetPairs: number
  requestedPairs: number | null
  /** 세션 시작할 때 통째로 뽑아둔 대진표 */
  deck: Array<[PoolWork, PoolWork]>
  picks: string[]
  seq: number
}

const sessions = new Map<string, MockSession>()

/** 이 스타일로 만들 수 있는 최대 쌍 수. 한 작품은 세션에 한 번만 나온다 */
export function maxPairsFor(styleId: string) {
  return Math.floor(WORKS.filter((w) => w.styleId === styleId).length / 2)
}

/** 세션을 만들면서 **대진표를 통째로 뽑는다.**
 *
 *  10쌍이면 20장을 무작위로 골라 두 장씩 묶는다. 한 작품이 세션 안에서
 *  두 번 나오지 않는다 — 이겼다고 다음 판에 다시 올라오는 구조가 아니다.
 *  토너먼트로 오해되면 「이긴 쪽이 강하다」는 정보가 새고, 그게 다음 판
 *  선택에 섞여서 Elo 가 오염된다.
 *
 *  작품이 모자라면 요청보다 적은 쌍으로 시작한다. 모자란 만큼 같은 작품을
 *  다시 넣는 것보다 짧게 끝내는 편이 정직하다. */
export function createSession(styleId: string, mode: string, requestedPairs: number | null) {
  const pool = shuffle(WORKS.filter((w) => w.styleId === styleId))
  const targetPairs = Math.min(requestedPairs ?? pool.length, Math.floor(pool.length / 2))

  const deck: Array<[PoolWork, PoolWork]> = []
  for (let i = 0; i < targetPairs; i++) {
    // 좌우도 섞는다. 항상 같은 자리에 두면 위치 선호가 결과에 섞인다
    const pair: [PoolWork, PoolWork] = [pool[i * 2]!, pool[i * 2 + 1]!]
    if (Math.random() < 0.5) pair.reverse()
    deck.push(pair)
  }

  const sessionId = `s${Date.now()}${sessions.size}`
  sessions.set(sessionId, {
    sessionId,
    styleId,
    mode,
    targetPairs,
    requestedPairs,
    deck,
    picks: [],
    seq: 0,
  })
  return sessions.get(sessionId)!
}

export function getSession(id: string) {
  return sessions.get(id) ?? null
}

/** 미리 뽑아둔 대진표에서 앞에서부터 꺼내 준다. */
export function drawPairs(s: MockSession, count: number) {
  const slice = s.deck.slice(s.seq, s.seq + count)
  const pairs = slice.map(([a, b], k) => ({
    pairId: `${s.sessionId}-${s.seq + k}`,
    a: { workId: a.workId, mediumUrl: a.thumbUrl, width: a.width, height: a.height },
    b: { workId: b.workId, mediumUrl: b.thumbUrl, width: b.width, height: b.height },
  }))
  s.seq += slice.length
  return pairs
}

function shuffle<T>(xs: T[]): T[] {
  const out = [...xs]
  for (let i = out.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1))
    ;[out[i], out[j]] = [out[j]!, out[i]!]
  }
  return out
}

export function finishSession(s: MockSession) {
  const picked = s.picks.map((id) => {
    const w = WORKS.find((x) => x.workId === id)!
    const d = workDetail(id)!
    return {
      workId: w.workId,
      thumbUrl: w.thumbUrl,
      width: w.width,
      height: w.height,
      creator: {
        userId: d.creator.userId,
        nickname: d.creator.nickname,
        isMentor: d.creator.isMentor,
      },
      rating: d.rating,
    }
  })

  // 쌍당 2 T. 10쌍 = 20 T. 중간 이탈이면 비례 지급. 블록체인 스펙 v8 §0
  const tokensEarned = s.picks.length * TOKENS_PER_PAIR
  sessions.delete(s.sessionId)

  return { pairsDone: s.picks.length, tokensEarned, picked }
}

/* ── 스튜디오 ─────────────────────────────────────────────────
 *
 * 🟡 단가는 잠정값이다. 블록체인 스펙 v8 의 `SDXL Turbo 10 … DALL·E 3 40` 을
 *    그대로 옮겼고, BE 확정을 기다린다. BE-협의사항 ★스튜디오 F
 *
 * 기준은 명세 §6.8 — **투표 한 세션에 이미지 한 장.** 10쌍이 20 T 이므로
 * 중간 단가가 20 근처여야 그 비율이 성립한다.
 */

export const STUDIO_MODELS = [
  { id: 'sdxl-turbo', name: 'SDXL Turbo', priceToken: 10, sortOrder: 0 },
  { id: 'sdxl', name: 'SDXL 1.0', priceToken: 16, sortOrder: 1 },
  { id: 'flux-schnell', name: 'FLUX.1 schnell', priceToken: 18, sortOrder: 2 },
  { id: 'flux-dev', name: 'FLUX.1 dev', priceToken: 24, sortOrder: 3 },
  { id: 'sd35-large', name: 'Stable Diffusion 3.5 Large', priceToken: 30, sortOrder: 4 },
  { id: 'dalle3', name: 'DALL·E 3', priceToken: 40, sortOrder: 5 },
].map((m) => ({
  ...m,
  isActive: true,
  /* **기준 그림에서 고칠 수 있는 모델이 하나는 있어야 한다.**
     가이드를 켜면 화면이 그런 모델을 기본으로 잡는데, mock 에 하나도 없으면
     그 분기가 한 번도 안 돌아본다. 호스팅 모델이라 실물과도 결이 맞는다 */
  canEdit: m.id === 'dalle3',
  // DALL·E 3 만 지원 비율이 좁다. 「모델이 지원 안 하는 조합」이 실제로 있는
  // 상태를 만들어둬야 그 분기가 화면에서 확인된다
  aspects:
    m.id === 'dalle3'
      ? (['1:1', '16:9', '9:16'] as const).slice()
      : (['1:1', '4:5', '3:2', '16:9', '9:16'] as const).slice(),
  resolutions:
    m.id === 'sdxl-turbo' ? [1024 as const] : [1024 as const, 1536 as const, 2048 as const],
}))

/* ── 스튜디오 생성 잡 ─────────────────────────────────────────
 *
 * 메모리에만 산다. 실제 서버는 큐와 DB 를 쓴다.
 * 🟡 홀드·확정·해제 규격이 안 와서 프론트 가정대로 만들었다. BE 협의 ★스튜디오 E
 */

interface MockJob {
  jobId: string
  startedAt: number
  holdAmount: number
  prompt: string
  modelName: string
  /** 몇 번째 잡인지. 결과 그림을 돌려쓰는 데 쓴다 */
  seq: number
}

const jobs = new Map<string, MockJob>()
let jobSeq = 0

/** 생성이 끝나는 데 걸리는 시간. 폴링이 실제로 도는 걸 보려면 즉시 끝나면 안 된다 */
const JOB_MS = 6000

export function createJob(holdAmount: number, prompt: string, modelName: string) {
  const jobId = `j${Date.now()}${jobs.size}`
  jobs.set(jobId, { jobId, startedAt: Date.now(), holdAmount, prompt, modelName, seq: jobSeq++ })
  return jobs.get(jobId)!
}

export function jobStatus(jobId: string) {
  const j = jobs.get(jobId)
  if (!j) return null

  const elapsed = Date.now() - j.startedAt
  if (elapsed < JOB_MS) {
    return {
      status: 'running' as const,
      progress: Math.min(95, Math.round((elapsed / JOB_MS) * 100)),
      etaSec: Math.max(1, Math.ceil((JOB_MS - elapsed) / 1000)),
    }
  }

  // 결과는 목 그림에서 가져온다. 새 작품을 만들지 않고 기존 것을 빌린다 —
  // 생성 결과가 갤러리에도 뜨면 목 데이터가 꼬인다
  const w = WORKS[(j.seq * 13) % WORKS.length]!
  studioCreations.unshift({
    workId: w.workId,
    mediumUrl: w.thumbUrl,
    width: w.width,
    height: w.height,
    prompt: j.prompt,
    modelName: j.modelName,
    createdAt: new Date().toISOString(),
    submitted: false,
  })
  jobs.delete(jobId)

  return {
    status: 'done' as const,
    workId: w.workId,
    mediumUrl: w.thumbUrl,
    width: w.width,
    height: w.height,
  }
}

/** 오늘 만든 것. 새로 만들수록 앞에 쌓인다 */
export const studioCreations: Array<{
  workId: string
  mediumUrl: string
  width: number
  height: number
  prompt: string
  modelName: string
  createdAt: string
  submitted: boolean
}> = []

/** 분류 결과.
 *
 *  작품 번호로 결과를 갈라서 **확신·불확신·경계·차단이 전부 화면에서 확인되게** 한다.
 *  하나만 만들어두면 나머지 분기가 도는지 알 수 없다. */
export function classify(workId: string) {
  const w = WORKS.find((x) => x.workId === workId)
  const i = Number(workId) - 1000
  const styleId = w?.styleId ?? '1'

  /* **분류기는 언제나 답을 낸다.** 예전엔 `i % 17 === 5` 로 「판단 실패」를
     섞어서 primary 가 null 인 갈래를 만들었다. 그 갈래에서는 화면이 화풍
     이름 대신 「AI 가 분류합니다」만 띄웠는데, 확인 화면에 왔으면 **무엇으로
     분류됐는지가 적혀 있어야 한다.** 실제 분류기도 확신이 낮을 뿐 argmax 는
     늘 있다 — 확신도로만 갈린다 */
  const sure = i % 5 !== 3
  const verdict = i % 11 === 7 ? 'review' : i % 23 === 19 ? 'block' : 'pass'

  return {
    primary: { styleId, confidence: sure ? 0.86 + (i % 12) / 100 : 0.41 },
    candidates: sure
      ? []
      : [
          { styleId, confidence: 0.41 },
          { styleId: String(((i + 2) % STYLES.length) + 1), confidence: 0.33 },
          { styleId: String(((i + 5) % STYLES.length) + 1), confidence: 0.26 },
        ],
    secondary: i % 3 === 0 ? [String(((i + 3) % STYLES.length) + 1)] : [],
    tags: w?.tags ?? ['야경', '골목'],
    safety: {
      verdict,
      reason:
        verdict === 'review'
          ? '사람이 한 번 더 봅니다'
          : verdict === 'block'
            ? '폭력적 요소로 판단되었습니다'
            : null,
    },
    styleChangeLeft: 1,
  }
}

/* ── 랭킹 ─────────────────────────────────────────────────────
 *
 * 값을 손으로 박지 않고 WORKS 에서 실제로 집계한다. 규칙이 화면과 맞물려
 * 도는지 보려면 계산이 실제로 일어나야 한다 — 상위 3개 평균, 20경기 미만
 * 제외, 작품 3장 미만 제외가 전부 여기서 걸린다. §6.4 · §6.6
 */

/** 작품 하나가 랭킹에 오를 자격. 경기가 모자라면 아직 안 센다 */
const ranked = (w: (typeof WORKS)[number]) => w.matchCount >= RANKING_THRESHOLD

/** 창작자별로 묶는다. workDetail 이 handle 을 만들어주므로 그걸 따른다 */
function byCreator(styleId: string | null) {
  const map = new Map<string, { nickname: string; works: typeof WORKS }>()

  for (const w of WORKS) {
    if (!ranked(w)) continue
    if (styleId && w.styleId !== styleId) continue
    const { handle, nickname } = creatorOfWork(w.workId)
    const cur = map.get(handle) ?? { nickname, works: [] }
    cur.works.push(w)
    map.set(handle, cur)
  }
  return map
}

/** 상위 3개 작품 레이팅의 평균. 3장이 안 되면 자격 없음 */
function topThreeAverage(works: typeof WORKS): number | null {
  if (works.length < 3) return null
  const top = [...works].sort((a, b) => b.rating - a.rating).slice(0, 3)
  return Math.round(top.reduce((s, w) => s + w.rating, 0) / top.length)
}

export function rankWorks(styleId: string | null) {
  let rows = WORKS.filter(ranked)
  if (styleId) rows = rows.filter((w) => w.styleId === styleId)
  return [...rows].sort((a, b) => b.rating - a.rating)
}

/* **캐시가 필요하다.** 멘토 자격이 랭킹에서 나오게 되면서 호출이 폭증했다 —
   자격 한 번 판정에 스타일 8종 × 지난 12달을 훑는데, 그 안쪽이 전부 이 함수다.
   그냥 두면 목 응답이 5초를 넘겨서 테스트가 타임아웃으로 떨어진다.
   입력이 고정 픽스처뿐이라 한 번 센 값은 안 바뀐다 */
const creatorRankCache = new Map<string, ReturnType<typeof computeCreatorRank>>()

export function rankCreators(styleId: string | null) {
  const key = styleId ?? '*'
  const cached = creatorRankCache.get(key)
  if (cached) return cached

  const out = computeCreatorRank(styleId)
  creatorRankCache.set(key, out)
  return out
}

function computeCreatorRank(styleId: string | null) {
  const out = []
  for (const [handle, { nickname, works }] of byCreator(styleId)) {
    const score = topThreeAverage(works)
    if (score === null) continue
    const top = [...works].sort((a, b) => b.rating - a.rating)[0]!
    out.push({
      handle,
      nickname,
      // 서버 `RankedCreatorResponse` 와 같은 모양. `handle` 컬럼이 없어 객체다
      creator: { userId: handle, nickname, isMentor: isMentorHandle(handle) },
      score,
      tier: tierOf(score),
      countedWorks: works.length,
      profileImage: avatarOf(handle),
      topWorkId: top.workId,
      topThumbUrl: top.thumbUrl,
    })
  }
  return out.sort((a, b) => b.score - a.score)
}

/* ── 월별 랭킹 ───────────────────────────────────────────────
 *
 * 누적과 **세는 값이 다르다.** 누적은 평생 레이팅이고 월별은 **그 달 경기만으로
 * 전원 1000 부터 다시 계산한 Elo** 다.
 *
 * ⚠ **표 수 기준이었다가 뒤집혔다 (2026-09-18).** 표 수는 `승률 × 경기 수` 라
 *   많이 나온 작품이 이긴다. 정렬 규칙이 체인의 `rankingHash` 에 봉인돼 있어
 *   사실상 못 바꾼다 — 목이 다른 순서를 내면 목만 틀린 것이다.
 *
 *     정렬      그 달 Elo 내림차순 → 같으면 workId 오름차순
 *     최소 경기  그 달 20회 이상 (이걸 안 걸면 순위가 체인과 어긋난다)
 *
 * 목에는 시즌별 경기 로그가 없다. 그래서 그 달 Elo 를 **작품 번호로 지어낸다** —
 * 1000 언저리에서 흩어지게 만들고 누적 레이팅과 일부러 어긋나게 둔다. 두
 * 랭킹이 같은 순서로 나오면 화면을 둘로 나눈 의미가 안 보인다.
 */

/** 이 달의 성적 한 벌.
 *
 *  `rating` 은 그 달 Elo(1000 에서 출발해 흩어진 값), `matches` 6~45,
 *  `votes` 는 승률 25~79% 로 환산한 값이다. 셋 다 지어낸 값이다. */
export function monthlyOf(workId: string) {
  const n = Number(workId)
  const matches = ((n * 13) % 40) + 6
  const votes = Math.round(matches * (0.25 + ((n * 7) % 55) / 100))
  /* 1000 을 가운데 두고 ±420 으로 흩는다. 누적 레이팅과 다른 씨앗을 써서
     두 랭킹의 순서가 겹치지 않게 한다 */
  const rating = 1000 + (((n * 37) % 841) - 420)
  return { matches, votes, rating }
}

/** 집계 월. 목이라 오늘이 속한 달이고, 그래서 늘 진행 중이다 */
export function currentMonth() {
  const now = new Date()
  const month = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
  return { month, ongoing: true }
}

/** 월별 랭킹에 오르는 최소 경기. 누적과 같은 20 이고, 체인이 그 값으로 봉인돼 있다 */
export const MONTHLY_THRESHOLD = RANKING_THRESHOLD

/** 그 달에 한 번이라도 겨룬 작품 수. 서버의 `entered` 와 같은 값이다 —
 *  「겨룬 적이 없다」와 「20경기를 못 채웠다」를 화면이 갈라 말하려면 필요하다 */
export function monthlyEntered(styleId: string | null) {
  return (styleId ? WORKS.filter((w) => w.styleId === styleId) : WORKS).length
}

export function rankMonthlyWorks(styleId: string | null) {
  const pool = styleId ? WORKS.filter((w) => w.styleId === styleId) : WORKS
  return pool
    .map((w) => ({ work: w, ...monthlyOf(w.workId) }))
    .filter((r) => r.matches >= MONTHLY_THRESHOLD)
    .sort((a, b) => b.rating - a.rating || Number(a.work.workId) - Number(b.work.workId))
}

/* 월별 창작자 점수.
 *
 * **서버(`MonthlyCreatorScorer`)와 같은 식이다.** 다르면 목만 틀린 것이다.
 *
 *     score = (그 달 20경기↑ 작품의 상위 3작 Elo, 모자란 자리는 1000) / 3
 *     자격  = 20경기↑ 작품 1개 이상
 *
 * ⚠ **빈 자리를 1000 으로 채우는 게 핵심이다.** 그냥 있는 것만 평균 내면
 *   한 작품 1300 인 사람이 세 작품 1150 인 사람을 이긴다. 1000 은 Elo
 *   출발점이라 「아직 근거 없음」이라는 뜻이 된다.
 *
 *     한 작품 1300  ->  (1300 + 1000 + 1000) / 3 = 1100
 *     세 작품 1150  ->  (1150 + 1150 + 1150) / 3 = 1150   이쪽이 이긴다
 *
 * ⚠ 누적 창작자 랭킹은 「3작 미만 제외」인데 월별은 그걸 못 쓴다. 한 달 안에
 *   20경기짜리를 셋 채운 사람이 스타일마다 두셋뿐이라 목록이 성립을 안 한다.
 */
const MONTHLY_BASE_RATING = 1000
const MONTHLY_TOP_N = 3

export function rankMonthlyCreators(styleId: string | null) {
  const map = new Map<
    string,
    {
      nickname: string
      votes: number
      matches: number
      works: number
      ratings: number[]
      top: (typeof WORKS)[number]
    }
  >()

  for (const { work, votes, matches, rating } of rankMonthlyWorks(styleId)) {
    const { handle, nickname } = creatorOfWork(work.workId)
    const cur = map.get(handle)
    if (!cur) {
      // 목록이 레이팅 순이므로 처음 만난 것이 그 달 최고작이다
      map.set(handle, { nickname, votes, matches, works: 1, ratings: [rating], top: work })
      continue
    }
    cur.votes += votes
    cur.matches += matches
    cur.works += 1
    cur.ratings.push(rating)
  }

  const scoreOf = (ratings: number[]) => {
    const top = [...ratings].sort((a, b) => b - a).slice(0, MONTHLY_TOP_N)
    while (top.length < MONTHLY_TOP_N) top.push(MONTHLY_BASE_RATING)
    // 서버가 정수 나눗셈(0 방향 절단)이다. 소수가 남으면 커서 페이징이 어긋난다
    return Math.trunc(top.reduce((a, b) => a + b, 0) / MONTHLY_TOP_N)
  }

  return [...map]
    .map(([handle, v]) => ({
      handle,
      nickname: v.nickname,
      score: scoreOf(v.ratings),
      votes: v.votes,
      matches: v.matches,
      works: v.works,
      profileImage: avatarOf(handle),
      topWorkId: v.top.workId,
      topThumbUrl: v.top.thumbUrl,
    }))
    .sort((a, b) => b.score - a.score || a.handle.localeCompare(b.handle))
}

/** 골드 이상 티어를 가진 스타일 개수로 센다. 동점이면 점수 합이 큰 쪽.
 *
 *  올라운더 **탭은 없앴고** 나중에 칭호 뱃지로 붙인다. 규칙이 명세 §6.6 이고
 *  테스트가 이 함수를 지키고 있으므로 계산은 남겨둔다. */
export function rankAllround() {
  const perCreator = new Map<
    string,
    { nickname: string; gold: string[]; diamond: number; sum: number }
  >()

  for (const s of STYLES) {
    for (const c of rankCreators(s.id)) {
      const cur = perCreator.get(c.handle) ?? { nickname: c.nickname, gold: [], diamond: 0, sum: 0 }
      if (c.tier === 'GOLD' || c.tier === 'PLATINUM' || c.tier === 'DIAMOND') {
        cur.gold.push(s.id)
        cur.sum += c.score
      }
      if (c.tier === 'DIAMOND') cur.diamond++
      perCreator.set(c.handle, cur)
    }
  }

  const out = []
  for (const [handle, v] of perCreator) {
    if (v.gold.length === 0) continue
    const titles: Array<'SPECIALIST' | 'ALLROUNDER'> = []
    if (v.diamond > 0) titles.push('SPECIALIST')
    if (v.gold.length >= 3) titles.push('ALLROUNDER')
    out.push({
      handle,
      nickname: v.nickname,
      goldStyles: v.gold.length,
      totalScore: v.sum,
      titles,
      styleIds: v.gold,
    })
  }
  return out.sort((a, b) => b.goldStyles - a.goldStyles || b.totalScore - a.totalScore)
}

/** 내 작품.
 *
 *  목에서는 `creator5`(레인) 를 나로 본다. 1등도 꼴찌도 아닌 중간이라야
 *  「측정 중」과 순위가 한 화면에 같이 나온다 — 다작 1위를 나로 잡으면
 *  전부 랭킹에 올라 있어서 대기 상태를 확인할 수 없다. */
export const MY_HANDLE = 'creator5'

export function myWorks() {
  return WORKS.filter((w) => workDetail(w.workId)!.creator.userId === MY_HANDLE)
}

/* 보관함에 몇 장 넣어둔다.
 *
 * `studioCreations` 는 스튜디오에서 만들 때 채워지는 런타임 배열이라 처음에는
 * 비어 있다. 그러면 보관함 탭이 언제나 빈 화면이라 **거기 무엇이 어떻게 보이는지
 * 확인할 수가 없다.** 만들어보고 출품은 안 한 상태를 목에서도 만들어둔다.
 *
 * 이 작품들은 출품 목록에서는 빠진다. 아직 리그에 올리지 않았으니 맞다. */
for (const w of myWorks().slice(-4)) {
  studioCreations.push({
    workId: w.workId,
    mediumUrl: w.thumbUrl,
    width: w.width,
    height: w.height,
    prompt: '늦은 오후의 골목, 젖은 바닥에 비친 간판',
    modelName: 'FLUX.1 dev',
    createdAt: new Date(Date.UTC(2026, 8, 1 + (Number(w.workId) % 8), 5, 0, 0)).toISOString(),
    submitted: false,
  })
}

/* ── 작품 성적 리포트 ─────────────────────────────────────────
 *
 * **경기 로그를 지어낸 다음 거기서 집계한다.** 천적·리프트·접전 패배를
 * 손으로 박아 넣으면 화면은 그럴듯해도 규칙이 도는지 알 수 없다.
 * §6.7 의 정의를 그대로 계산해야 조건(3회 이상, 5회 이상, 리프트 1.3)이
 * 실제로 걸리는지 눈으로 확인된다.
 */

interface Bout {
  opp: (typeof WORKS)[number]
  myThen: number
  oppThen: number
  iWon: boolean
  /** 그 경기를 치른 시각. 추이 그래프의 가로축이다 */
  at: string
}

/** 태그가 나를 상대로 갖는 유불리.
 *
 *  **이게 없으면 리프트가 전부 1.0 이 된다.** 승패가 태그와 무관하면
 *  「진 상대 중 T 비율」과 「전체 상대 중 T 비율」이 같아지기 때문이다.
 *  약점 패턴이란 이 숨은 항을 리포트가 찾아내는 것이므로, 목에도 실제로
 *  넣어둬야 §6.7.5 가 도는지 확인할 수 있다. */
function tagBias(meId: number, tag: string): number {
  let h = meId
  for (let i = 0; i < tag.length; i++) h = (h * 31 + tag.charCodeAt(i)) % 1009
  return ((h % 7) - 3) * 25
}

/** 한 작품의 경기 기록. 결정적으로 만든다 — 새로고침마다 분석이 바뀌면 확인이 안 된다 */
function matchLog(me: (typeof WORKS)[number]): Bout[] {
  // 투표는 같은 스타일 안에서만 짝을 짓는다. 상대 풀이 곧 그 스타일이다
  const pool = WORKS.filter((w) => w.styleId === me.styleId && w.workId !== me.workId)
  if (pool.length === 0) return []

  const seed = Number(me.workId)
  const out: Bout[] = []

  /* 경기 시각. **올린 날부터 오늘까지 고르게 흩뿌린다.**
     한 점에 몰아두면 추이 그래프의 가로축이 눈금 한 칸으로 찌그러져서
     시간축으로 바꾼 의미가 화면에서 안 보인다 */
  const from = Date.parse(workDetail(me.workId)!.createdAt)
  const to = Date.now()
  const at = (i: number) =>
    new Date(from + ((to - from) * i) / Math.max(1, me.matchCount - 1)).toISOString()

  for (let i = 0; i < me.matchCount; i++) {
    const opp = pool[(i * 7 + seed) % pool.length]!

    // 낮은 데서 시작해 지금 값으로 오르되 잔물결을 준다.
    // `(i * 53) % 120` 같은 나머지 연산은 톱니를 그린다 — 끝에서 수직으로
    // 떨어져서 추이 그래프가 고장난 것처럼 보인다.
    // 1000 에서 선형으로 끌어올리는 것도 안 된다. 초반 경기가 전부 패배로
    // 찍혀 승률이 실제보다 훨씬 나빠진다
    const t = me.matchCount > 1 ? i / (me.matchCount - 1) : 1
    const myThen = Math.round(me.rating - 90 + 90 * t + Math.sin(i / 2.7) * 22)

    // 상대의 태그가 나에게 유리하게 작용한다. 레이팅에 안 드러나는 항이다
    const bias = opp.tags.reduce((sum, t) => sum + tagBias(seed, t), 0)

    // 잡음이 좁으면 레이팅 낮은 상대에게 지는 경기가 아예 안 나온다.
    // 그러면 §6.7.4 의 「나보다 200 낮은 상대에게 패배」 구간이 늘 0 이다
    const noise = ((i * 37 + Number(opp.workId) * 11) % 600) - 300

    out.push({
      opp,
      myThen,
      oppThen: opp.rating,
      iWon: myThen - (opp.rating + bias) + noise > 0,
      at: at(i),
    })
  }
  return out
}

/** 상대 작품을 화면에 실을 모양으로. 숨긴 작품은 썸네일을 빼고 전적만 남긴다 */
function asOpponent(w: (typeof WORKS)[number]) {
  const d = workDetail(w.workId)!
  const hidden = (Number(w.workId) - 1000) % 23 === 11
  return {
    workId: w.workId,
    thumbUrl: hidden ? null : w.thumbUrl,
    creatorHandle: d.creator.userId,
    creatorNickname: d.creator.nickname,
  }
}

/** 해시태그별 강약. §6.7.5
 *
 *  **리프트 임계값(1.3 / 0.7)으로 자르면 안 된다.** 30경기에서 16패면
 *  리프트가 1.4 로 나오지만 신뢰구간이 [36%, 70%] 라 동전 던지기와 구분이
 *  안 된다. 그런 값을 소수점까지 찍으면 정밀해 보여서 더 나쁘다.
 *
 *  그래서 **전체 패율을 기준선으로 두고 신뢰구간이 그 위/아래에 통째로
 *  있는 것만** 남긴다. 표본이 작으면 구간이 넓어져 저절로 걸러진다.
 *
 *  리프트는 판정이 아니라 **크기를 말하는 용도로만** 남긴다.
 *
 *  🟡 해시태그는 상대가 직접 입력한 라벨이라 이미지의 실제 특성이 아니다.
 *     밝기·대비·채도 같은 이미지 통계로 바꾸는 것이 맞다 — 후속 개발 참조. */
function patterns(bouts: Bout[]) {
  const losses = bouts.filter((b) => !b.iWon).length
  if (losses === 0 || bouts.length === 0) return { weak: [], strong: [] }

  // 이 작품의 평균 패율. 태그별 패율을 여기에 견준다
  const baseline = losses / bouts.length

  const stat = new Map<string, { met: number; lost: number }>()
  for (const b of bouts) {
    for (const tag of b.opp.tags) {
      const cur = stat.get(tag) ?? { met: 0, lost: 0 }
      cur.met++
      if (!b.iWon) cur.lost++
      stat.set(tag, cur)
    }
  }

  const weak = []
  const strong = []
  for (const [tag, t] of stat) {
    const lift = t.lost / losses / (t.met / bouts.length)
    const row = {
      tag,
      lift: Math.round(lift * 100) / 100,
      wins: t.met - t.lost,
      losses: t.lost,
    }
    if (clearlyAbove(t.lost, t.met, baseline)) weak.push(row)
    else if (clearlyBelow(t.lost, t.met, baseline)) strong.push(row)
  }

  return {
    weak: weak.sort((a, b) => b.lift - a.lift),
    strong: strong.sort((a, b) => a.lift - b.lift),
  }
}

export function workReport(workId: string) {
  const me = WORKS.find((w) => w.workId === workId)
  if (!me) return null

  const bouts = matchLog(me)
  const wins = bouts.filter((b) => b.iWon).length
  const losses = bouts.length - wins
  const analyzed = me.matchCount >= RANKING_THRESHOLD

  // 레이팅 추이는 12점이면 충분하다. 경기마다 찍으면 선이 아니라 얼룩이 된다
  const step = Math.max(1, Math.floor(bouts.length / 12))
  const trend = bouts.filter((_, i) => i % step === 0).map((b) => ({ at: b.at, rating: b.myThen }))

  const lost = bouts.filter((b) => !b.iWon)

  // 레이팅이 비슷한데 졌다는 건 실력 차가 아니라 그 한 장에서 갈렸다는 뜻이다
  const close = lost.filter((b) => Math.abs(b.myThen - b.oppThen) <= 50)

  const perOpp = new Map<string, { w: (typeof WORKS)[number]; met: number; lost: number }>()
  for (const b of bouts) {
    const cur = perOpp.get(b.opp.workId) ?? { w: b.opp, met: 0, lost: 0 }
    cur.met++
    if (!b.iWon) cur.lost++
    perOpp.set(b.opp.workId, cur)
  }

  const { weak, strong } = patterns(bouts)

  return {
    workId: me.workId,
    thumbUrl: me.thumbUrl,
    styleId: me.styleId,
    rating: me.matchCount < MEASURING_THRESHOLD ? null : me.rating,
    matchCount: me.matchCount,

    analyzed,
    matchesNeeded: Math.max(0, RANKING_THRESHOLD - me.matchCount),
    // 20경기로 단정적인 문구를 쓰면 과신이다
    lowSample: analyzed && me.matchCount < 50,

    wins,
    losses,
    trend: analyzed ? trend : [],

    // **분석 전에는 전부 비운다.** 화면이 안 쓰더라도 내려주면
    // 「분석하지 않는다」(§6.7.1)를 어기는 응답이 된다
    closeLosses: analyzed
      ? {
          count: close.length,
          // 한 상대가 여러 번 나오지 않게 접는다
          opponents: [...new Map(close.map((b) => [b.opp.workId, b.opp])).values()]
            .slice(0, 6)
            .map(asOpponent),
        }
      : { count: 0, opponents: [] },

    weaknesses: analyzed ? weak : [],
    strengths: analyzed ? strong : [],

    /* 숫자로 못 하는 말을 이미지가 한다.
     *
     * 태그 리프트는 대부분 표본이 모자라 아무 말도 못 한다. 그때도 창작자는
     * 「내가 어떤 그림에 지고 어떤 그림에 이겼나」를 알고 싶다. 그건 계산이
     * 필요 없고, 그림 보는 사람에게는 숫자보다 빠르다. */
    beat: analyzed
      ? [...new Map(bouts.filter((b) => b.iWon).map((b) => [b.opp.workId, b.opp])).values()]
          .slice(-4)
          .map(asOpponent)
      : [],
    lostTo: analyzed
      ? [...new Map(lost.map((b) => [b.opp.workId, b.opp])).values()].slice(-4).map(asOpponent)
      : [],

    // 한 번 지고 천적이라 부를 수 없다
    nemeses: analyzed
      ? [...perOpp.values()]
          .filter((o) => o.met >= 3 && o.lost > 0)
          .sort((a, b) => b.lost - a.lost || b.lost / b.met - a.lost / a.met)
          .slice(0, 5)
          .map((o) => ({ ...asOpponent(o.w), met: o.met, lost: o.lost }))
      : [],

    bands: analyzed
      ? {
          below: lost.filter((b) => b.oppThen <= b.myThen - 200).length,
          near: lost.filter((b) => Math.abs(b.oppThen - b.myThen) < 200).length,
          above: lost.filter((b) => b.oppThen >= b.myThen + 200).length,
        }
      : { below: 0, near: 0, above: 0 },

    head2head: analyzed
      ? [...perOpp.values()]
          .sort((a, b) => b.met - a.met)
          .map((o) => ({ ...asOpponent(o.w), won: o.met - o.lost, lost: o.lost }))
      : [],
  }
}

/* ── 계정 · 프로필 · 토큰 ───────────────────────────────────
 *
 * 프로필 숫자도 WORKS 에서 실제로 집계한다. 손으로 박으면 랭킹 화면과
 * 프로필의 숫자가 서로 어긋나도 알아채지 못한다.
 */

/** 한 사람의 스타일별 성적. 랭킹과 같은 규칙(§6.4)으로 계산한다 */
export function standingsOf(handle: string) {
  const out = []
  for (const s of STYLES) {
    const board = rankCreators(s.id)
    const at = board.findIndex((c) => c.handle === handle)
    if (at < 0) continue
    const me = board[at]!
    out.push({
      styleId: s.id,
      tier: me.tier,
      score: me.score,
      rank: at + 1,
      total: board.length,
      // 지난주 대비. 목이라 핸들과 스타일로 만들어낸다
      delta: (Number(s.id) + handle.length) % 4 === 0 ? null : ((Number(s.id) * 7) % 15) - 6,
      works: me.countedWorks,
    })
  }
  return out.sort((a, b) => b.score - a.score)
}

function worksOf(handle: string) {
  return WORKS.filter((w) => workDetail(w.workId)!.creator.userId === handle)
}

export function myProfile() {
  const mine = worksOf(MY_HANDLE)
  const standings = standingsOf(MY_HANDLE)

  return {
    handle: MY_HANDLE,
    nickname: workDetail(mine[0]!.workId)!.creator.nickname,
    profileImage: null,
    topTier: standings[0]?.tier ?? null,
    // 실제 값은 핸들러가 살아 있는 잔액으로 덮는다. 여기는 모양만 맞춘다
    tokenBalance: ledger[0]?.balanceAfter ?? 0,
    standings,
    activity: {
      comparedPairs: 348,
      works: mine.length,
      mentoringsAsked: 3,
      mentoringsAnswered: 1,
      joinedAt: new Date(Date.UTC(2026, 6, 12)).toISOString(),
    },
    // 최근 순 — 목에서는 번호가 곧 순서다
    recentWorks: [...mine]
      .reverse()
      .slice(0, 6)
      .map((w) => ({
        workId: w.workId,
        title: workDetail(w.workId)!.title,
        thumbUrl: w.thumbUrl,
        styleId: w.styleId,
      })),
  }
}

const TIER_KO: Record<string, string> = {
  BRONZE: '브론즈',
  SILVER: '실버',
  GOLD: '골드',
  PLATINUM: '플래티넘',
  DIAMOND: '다이아',
}

/** 백분율을 쓸 수 있는 조건.
 *
 *  **「상위 75%」는 자랑이 아니다.** 4명 중 3등을 그렇게 쓰면 자랑처럼
 *  읽히는데 실제로는 하위권이고, 애초에 모수 4명에서 백분율은 의미가 없다.
 *  밖에 보내는 포트폴리오라 이런 문장이 나가면 안 된다. */
const MIN_POOL = 10
const TOP_CUT = 30

/** 문장형 실적. §8 SC-25
 *
 *  숫자가 아니라 문장으로 보여준다 — 「레이팅 1840」 은 처음 보는 사람에게
 *  아무 의미가 없다. 발주자나 채용 담당이 보는 화면이라 **무엇을 근거로 한
 *  숫자인지**가 같이 가야 한다. */
function headlineOf(
  matches: number,
  styleName: string,
  best: { tier: string; rank: number | null; total: number } | undefined,
  works: number,
) {
  if (!best) return `아직 순위에 오르지 않았습니다 · ${works}작 출품`

  const base = `${matches.toLocaleString()}경기 블라인드 평가 기준 ${styleName} 스타일`
  const pct = best.rank !== null ? Math.max(1, Math.round((best.rank / best.total) * 100)) : 101

  // 모수가 충분하고 실제로 상위일 때만 백분율을 쓴다
  if (best.total >= MIN_POOL && pct <= TOP_CUT) return `${base} 상위 ${pct}%`
  return `${base} ${TIER_KO[best.tier] ?? best.tier}`
}

export function publicProfile(handle: string) {
  const mine = worksOf(handle)
  if (mine.length === 0) return null

  const d = workDetail(mine[0]!.workId)!
  const standings = standingsOf(handle)
  const best = standings[0]
  const matches = mine.reduce((sum, w) => sum + w.matchCount, 0)

  const styleName = best ? (STYLES.find((s) => s.id === best.styleId)?.name ?? '') : ''
  const headline = headlineOf(matches, styleName, best, mine.length)

  return {
    handle,
    nickname: d.creator.nickname,
    profileImage: avatarOf(handle),
    headline,
    standings,
    bestWorks: [...mine]
      .sort((a, b) => b.rating - a.rating)
      .slice(0, 6)
      .map((w) => ({
        workId: w.workId,
        title: workDetail(w.workId)!.title,
        thumbUrl: w.thumbUrl,
        styleId: w.styleId,
        rating: w.rating,
      })),
    activity: {
      matches,
      works: mine.length,
      joinedAt: new Date(Date.UTC(2026, 5, 1 + (handle.length % 20))).toISOString(),
    },
    mentor: d.creator.isMentor ? { price: 120 } : null,
    // 이 숫자가 조작이 아님을 확인하는 곳
    verify: best
      ? { styleSlug: STYLES.find((s) => s.id === best.styleId)!.slug, seasonNo: 1 }
      : null,
  }
}

/* 토큰 내역.
 *
 * **버는 것과 쓰는 것이 섞여 있어야 한다.** 한쪽만 있으면 부호와 색이
 * 도는지 확인이 안 되고, 사유 필터도 걸어볼 수가 없다. */
const LEDGER_KINDS = [
  { reason: 'VOTE_SESSION', amount: 20 },
  { reason: 'STUDIO_GENERATE', amount: -30 },
  { reason: 'GAME', amount: 5 },
  { reason: 'VOTE_SESSION', amount: 20 },
  { reason: 'MENTORING_PAY', amount: -120 },
  { reason: 'VOTE_SESSION', amount: 20 },
  { reason: 'PROMPT_SELL', amount: 80 },
  { reason: 'STUDIO_GENERATE', amount: -40 },
  { reason: 'GAME', amount: 5 },
  { reason: 'MENTORING_EARN', amount: 120 },
  { reason: 'PROMPT_BUY', amount: -80 },
  { reason: 'VOTE_SESSION', amount: 20 },
] as const

export const ledger = (() => {
  const rows = []
  let balance = 40
  rows.push({
    id: 'L0',
    reason: 'SIGNUP' as const,
    amount: 40,
    balanceAfter: balance,
    at: new Date(Date.UTC(2026, 6, 12, 2, 0)).toISOString(),
    // 가입 시점이 아니라 지갑 연결 뒤 온체인 지급이 확정된 시각의 기록이다.
    txHash: `0x${'40'.padStart(64, '0')}`,
  })

  for (let i = 0; i < 46; i++) {
    const k = LEDGER_KINDS[i % LEDGER_KINDS.length]!
    balance += k.amount
    rows.push({
      id: `L${i + 1}`,
      reason: k.reason,
      amount: k.amount,
      balanceAfter: balance,
      at: new Date(Date.UTC(2026, 6, 13 + Math.floor(i / 2), 3 + (i % 12), 0)).toISOString(),
      // 지갑 연결 전 적립분은 오프체인 원장에만 있다. 블록체인 협의 B-2
      txHash: i < 6 ? null : `0x${(0xa1b2c3 + i * 7919).toString(16).padStart(64, '0')}`,
    })
  }

  /* 가입 보상을 100 → 40 으로 바로잡아도 오래 활동한 목 계정의 현재 잔액까지
     60 줄어들면 220 T 멘토링 시나리오가 막힌다. 가입 보상으로 메우지 않고,
     실제 규칙인 10쌍 완주 × 2 T 세 번으로 번 내역을 둔다. */
  for (let i = 0; i < 3; i++) {
    balance += 20
    rows.push({
      id: `L${47 + i}`,
      reason: 'VOTE_SESSION' as const,
      amount: 20,
      balanceAfter: balance,
      at: new Date(Date.UTC(2026, 7, 6 + i, 3, 0)).toISOString(),
      txHash: `0x${(0xb1c2d3 + i * 7919).toString(16).padStart(64, '0')}`,
    })
  }
  // 최근 것이 위로
  return rows.reverse()
})()

/** 목 설정. PATCH 가 여기에 그대로 반영된다 */
export const settings = {
  nickname: '레인',
  handle: MY_HANDLE,
  profileImage: null as string | null,
  publicProfile: true,
  rankVisible: true,
  promptDefault: 'public' as 'public' | 'for_sale' | 'private',
  // 멘토 자격은 자동으로 열린다. 목에서는 열려 있는 쪽을 본다
  mentor: { active: false, price: 120, dailyLimit: 3 },
  notify: {
    mentoringRequest: true,
    mentoringAnswer: true,
    tierChange: true,
    weeklyDigest: false,
  },
}

/* ── 투명성 검증 ─────────────────────────────────────────────
 *
 * **경기 로그를 실제로 만들어낸다.** 검증 화면은 이 CSV 로 머클 루트와 Elo 를
 * 다시 계산해 체인 값과 대조한다. 로그가 가짜면 화면이 돌아가는 것처럼 보여도
 * 재계산이 맞는지 알 수 없다. §6.7 의 matchLog 와 같은 규칙으로 만든다.
 */

export interface SeasonRow {
  styleId: string
  styleSlug: string
  styleName: string
  seasonNo: number
  /** 봉인 전이면 null. 체인 조회는 sealedAt 0 을 돌려준다 */
  sealedAt: string | null
  txHash: string | null
  matchCount: number
}

export function seasons(): SeasonRow[] {
  return STYLES.map((s, i) => {
    const works = WORKS.filter((w) => w.styleId === s.id)
    const matchCount = works.reduce((n, w) => n + w.matchCount, 0)
    // 앞 두 스타일만 봉인됐다고 본다. 나머지는 「봉인 대기 중」이 화면에 나와야 한다
    const sealed = i < 2
    return {
      styleId: s.id,
      styleSlug: s.slug,
      styleName: s.name,
      seasonNo: 1,
      sealedAt: sealed ? new Date(Date.UTC(2026, 8, 1, 0, 0)).toISOString() : null,
      txHash: sealed ? `0x${(0xbeef + i).toString(16).padStart(64, '0')}` : null,
      matchCount,
    }
  })
}

/** 시즌 경기 로그 CSV. 헤더 한 줄 + `match_id,work_a,work_b,choice,voted_at`
 *
 *  **snake_case 다.** 백엔드_검증_요청.md §2 가 고정한 컬럼명이고 CLI(verify/lib/csv.js)
 *  도 이 이름만 받는다. 목이 camelCase 였을 때는 rootFromCsv 가 헤더를 안 봐서
 *  안 드러났다 — 실서버 CSV 로 바꾸는 순간 터졌을 자리다. (2026-09-16) */
export function seasonLogCsv(styleSlug: string): string | null {
  const style = STYLES.find((s) => s.slug === styleSlug)
  if (!style) return null

  const lines = ['match_id,work_a,work_b,choice,voted_at']
  let id = 1

  for (const me of WORKS.filter((w) => w.styleId === style.id)) {
    for (const b of matchLog(me)) {
      // workA < workB 로 정규화한다. 내보내기 시점 규칙이다 §4-3
      const x = Number(me.workId)
      const y = Number(b.opp.workId)
      // 같은 경기가 양쪽에서 두 번 나오지 않게 한쪽만 쓴다
      if (x > y) continue

      const aWon = b.iWon
      lines.push(
        [
          id++,
          x,
          y,
          aWon ? 0 : 1,
          Math.floor(Date.UTC(2026, 7, 1 + (id % 28), id % 24) / 1000),
        ].join(','),
      )
    }
  }
  return lines.join('\n')
}

/* ── 안목 게임 ──────────────────────────────────────────────
 *
 * **확정된 데이터로만 출제한다.** 경기 20회를 채운 작품만 쓴다 — 아직
 * 측정 중인 작품으로 문제를 내면 「정답」이 나중에 바뀐다.
 *
 * 난이도를 레이팅 차로 가른다. 섞어서 내야 쉬운 문제만 나오지 않는다.
 */

export const RATING_QUIZ_COUNT = 7
export const PROMPT_QUIZ_COUNT = 5

/** 레이팅 차가 클수록 쉽고, 쉬울수록 덜 준다. §8.4 SC-09 */
export function difficultyOf(gap: number) {
  if (gap >= 600) return { difficulty: 'easy' as const, reward: 2 }
  if (gap >= 200) return { difficulty: 'normal' as const, reward: 5 }
  return { difficulty: 'hard' as const, reward: 9 }
}

/** 게임 한 판. 서버가 정답을 들고 있고 프론트에는 안 준다 */
interface RatingGame {
  gameId: string
  pairs: Array<{ a: string; b: string }>
  answers: string[]
  at: number
  correct: number
  streak: number
  earned: number
}
const ratingGames = new Map<string, RatingGame>()

export function startRatingGame(): RatingGame {
  // 확정된 것만. 측정 중인 작품이 섞이면 정답이 나중에 바뀐다
  const pool = shuffle(WORKS.filter((w) => w.matchCount >= RANKING_THRESHOLD))

  const pairs: Array<{ a: string; b: string }> = []
  const answers: string[] = []

  /* 난이도를 섞는다. 무작위로 두 장 뽑으면 대부분 차가 커서 쉬운 문제만
     나온다 — 어려운 문제가 있어야 보상 차등이 의미를 갖는다 */
  const want: Array<'easy' | 'normal' | 'hard'> = [
    'easy',
    'hard',
    'normal',
    'hard',
    'normal',
    'easy',
    'hard',
  ]

  for (const level of want.slice(0, RATING_QUIZ_COUNT)) {
    const found = pickPair(pool, level, pairs)
    if (!found) continue
    pairs.push(found)
    const [wa, wb] = [byId(found.a)!, byId(found.b)!]
    answers.push(wa.rating >= wb.rating ? wa.workId : wb.workId)
  }

  const game: RatingGame = {
    gameId: `G${ratingGames.size + 1}`,
    pairs,
    answers,
    at: 0,
    correct: 0,
    streak: 0,
    earned: 0,
  }
  ratingGames.set(game.gameId, game)
  return game
}

function byId(id: string) {
  return WORKS.find((w) => w.workId === id)
}

function pickPair(
  pool: typeof WORKS,
  level: 'easy' | 'normal' | 'hard',
  used: Array<{ a: string; b: string }>,
) {
  const seen = new Set(used.flatMap((p) => [p.a, p.b]))
  for (let i = 0; i < pool.length; i++) {
    for (let j = i + 1; j < pool.length; j++) {
      const a = pool[i]!
      const b = pool[j]!
      if (seen.has(a.workId) || seen.has(b.workId)) continue
      if (difficultyOf(Math.abs(a.rating - b.rating)).difficulty !== level) continue
      return { a: a.workId, b: b.workId }
    }
  }
  return null
}

export function ratingQuiz(gameId: string) {
  const g = ratingGames.get(gameId)
  if (!g || g.at >= g.pairs.length) return null

  const p = g.pairs[g.at]!
  const [a, b] = [byId(p.a)!, byId(p.b)!]
  const { difficulty, reward } = difficultyOf(Math.abs(a.rating - b.rating))

  return {
    quizId: `${gameId}-${g.at}`,
    index: g.at + 1,
    total: g.pairs.length,
    difficulty,
    reward,
    works: [
      { workId: a.workId, mediumUrl: a.thumbUrl, width: a.width, height: a.height },
      { workId: b.workId, mediumUrl: b.thumbUrl, width: b.width, height: b.height },
    ] as const,
  }
}

export function answerRating(gameId: string, pick: string) {
  const g = ratingGames.get(gameId)
  if (!g || g.at >= g.pairs.length) return null

  const p = g.pairs[g.at]!
  const winnerId = g.answers[g.at]!
  const [a, b] = [byId(p.a)!, byId(p.b)!]
  const gap = Math.abs(a.rating - b.rating)
  const { reward } = difficultyOf(gap)
  const correct = pick === winnerId

  g.at++
  if (correct) {
    g.correct++
    g.streak++
    g.earned += reward
  } else {
    g.streak = 0
  }

  return {
    correct,
    winnerId,
    // 정답 공개 시 실제 레이팅과 차이를 보여준다
    ratings: { [a.workId]: a.rating, [b.workId]: b.rating },
    gap,
    earned: correct ? reward : 0,
    streak: g.streak,
    correctCount: g.correct,
    done: g.at >= g.pairs.length,
    totalEarned: g.earned,
    total: g.pairs.length,
  }
}

/* 프롬프트 게임.
 *
 * **비공개 프롬프트를 게임으로 흘리면 안 된다.** 창작자가 공개를 꺼리게
 * 된다. `visibility === 'public'` 인 것만 출제한다. §8.4 SC-10 */
interface PromptGame {
  gameId: string
  items: Array<{ answer: string; choices: string[]; prompt: string; clues: string[] }>
  at: number
  correct: number
  earned: number
}
const promptGames = new Map<string, PromptGame>()

export const PROMPT_REWARD = 5

export function startPromptGame() {
  // 프롬프트가 공개된 작품만
  const open = WORKS.filter((w) => {
    const d = workDetail(w.workId)!
    return d.prompt.visibility === 'public'
  })

  const items: PromptGame['items'] = []
  for (const w of shuffle(open).slice(0, PROMPT_QUIZ_COUNT)) {
    const d = workDetail(w.workId)!
    // 프롬프트 글이 없으면 낼 문제가 없다. 스키마가 빈 값을 허용한다
    if (d.prompt.visibility !== 'public' || !d.prompt.text) continue
    const text = d.prompt.text

    // 오답은 같은 스타일에서. 다른 스타일이면 그림만 보고 걸러진다
    const wrong = shuffle(WORKS.filter((x) => x.styleId === w.styleId && x.workId !== w.workId))
      .slice(0, 3)
      .map((x) => x.workId)
    if (wrong.length < 3) continue

    items.push({
      answer: w.workId,
      choices: shuffle([w.workId, ...wrong]),
      prompt: text,
      // 단서는 태그 낱말이다. 쉼표 조각을 통째로 주면 지문의 42% 가 물들었다
      clues: promptCluesOf(w.tags),
    })
  }

  const game: PromptGame = {
    gameId: `P${promptGames.size + 1}`,
    items,
    at: 0,
    correct: 0,
    earned: 0,
  }
  promptGames.set(game.gameId, game)
  return game
}

export function promptQuiz(gameId: string) {
  const g = promptGames.get(gameId)
  if (!g || g.at >= g.items.length) return null
  const it = g.items[g.at]!

  return {
    quizId: `${gameId}-${g.at}`,
    index: g.at + 1,
    total: g.items.length,
    reward: PROMPT_REWARD,
    prompt: it.prompt,
    choices: it.choices.map((id) => ({ workId: id, thumbUrl: byId(id)!.thumbUrl })),
  }
}

export function answerPrompt(gameId: string, pick: string) {
  const g = promptGames.get(gameId)
  if (!g || g.at >= g.items.length) return null
  const it = g.items[g.at]!
  const correct = pick === it.answer

  g.at++
  if (correct) {
    g.correct++
    g.earned += PROMPT_REWARD
  }

  return {
    correct,
    answerId: it.answer,
    clues: it.clues,
    // 목이라 만들어낸 값이다. 실제로는 전체 응답에서 나온다
    accuracy: 0.38 + ((Number(it.answer) % 7) * 5) / 100,
    earned: correct ? PROMPT_REWARD : 0,
    correctCount: g.correct,
    done: g.at >= g.items.length,
    totalEarned: g.earned,
    total: g.items.length,
  }
}

/* ── 멘토링 ────────────────────────────────────────────────
 *
 * 초보가 사고 고수가 판다. §8.7
 *
 * **자격을 손으로 박지 않는다.** 전에는 `isMentor: i % 5 === 0` 이라
 * 작품 번호로 갈렸다 — 같은 사람이 작품마다 멘토였다 아니었다 했다.
 * 명세의 조건을 그대로 계산한다.
 */

export function mentorHandles() {
  return CREATORS.map((_, i) => `creator${i + 1}`).filter(isMentorHandle)
}

/** 가격은 실력을 따라간다. 목이라 만들어내되 **순서가 뒤집히면 안 된다** —
 *  정렬 화면에서 가격순과 레이팅순이 똑같이 나오면 정렬이 도는지 알 수 없으므로
 *  일부러 조금 흔든다 */
function mentorPriceOf(handle: string) {
  const best = mentorCredentials(handle)[0]
  if (!best) return 0
  const c = Number(handle.replace(/^creator/, ''))
  return Math.round((40 + (best.score - 1100) / 4 + ((c * 37) % 7) * 15) / 10) * 10
}

/** 응답 지표. **거절은 응답률을 깎지 않는다** — 거절도 응답이다.
 *  깎으면 멘토가 거절 대신 방치하게 되고, 그게 요청자에게 더 나쁘다 */
function responseStatsOf(handle: string) {
  const c = Number(handle.replace(/^creator/, ''))
  return {
    responseRate: Math.min(0.99, 0.72 + ((c * 17) % 28) / 100),
    responseHours: 3 + ((c * 11) % 38),
    answered: 4 + ((c * 13) % 37),
  }
}

/* 내가 투표에서 고른 창작자.
 *
 * **이미 그 사람 감각을 좋아한다는 게 데이터로 증명된 상태다.** 가장
 * 전환율이 높을 경로라 목록 맨 위로 올린다. SC-18
 *
 * 실제로는 투표 로그에서 나온다. 목에서는 고정해 둔다 — 로그를 뒤져 만들면
 * 새로고침마다 추천이 바뀌어서 화면 확인이 안 된다. */
const MY_PICKS: Record<string, number> = { creator2: 4, creator4: 3 }

function mentorCardOf(handle: string) {
  const creds = mentorCredentials(handle)
  const best = creds[0]!
  const c = Number(handle.replace(/^creator/, ''))
  const stats = responseStatsOf(handle)
  const mine = worksByCreatorIndex(c)

  return {
    userId: handle,
    handle,
    nickname: CREATORS[c - 1]!,
    profileImage: avatarOf(handle),
    topTier: best.tier,
    styleIds: creds.map((x) => x.styleId),
    price: mentorPriceOf(handle),
    ...stats,
    // 대표작 3장. 가르치는 스타일에서만 고른다 — 멘토 카드의 그림은 광고가
    // 아니라 자격 근거다
    works: [...mine]
      .filter((w) => creds.some((x) => x.styleId === w.styleId))
      .sort((a, b) => b.rating - a.rating)
      .slice(0, 3)
      .map((w) => ({ workId: w.workId, thumbUrl: w.thumbUrl })),
    // 프로필과 같은 규칙이어야 한다. 목록에서 「질문 가능」이라 해놓고
    // 들어가서 「오늘 마감」이면 그 한 번이 헛걸음이다
    acceptingToday: c !== 3,
    pickedByMe: MY_PICKS[handle] ?? null,
  }
}

export function mentorList(styleId: string | null, sort: 'rating' | 'response') {
  // 나 자신은 목록에 없다. 자기한테 물어볼 수는 없다
  let cards = mentorHandles()
    .filter((h) => h !== MY_HANDLE)
    .map(mentorCardOf)

  if (styleId) cards = cards.filter((c) => c.styleIds.includes(styleId))

  const score = (h: string) => mentorCredentials(h)[0]?.score ?? 0
  const by = {
    rating: (a: (typeof cards)[number], b: (typeof cards)[number]) =>
      score(b.handle) - score(a.handle),
    response: (a: (typeof cards)[number], b: (typeof cards)[number]) =>
      b.responseRate - a.responseRate,
  }[sort]

  const sorted = [...cards].sort(by)

  return {
    // 추천은 목록과 나눠서 내려준다. 섞으면 왜 위에 있는지가 안 보인다
    recommended: sorted.filter((c) => c.pickedByMe !== null),
    items: sorted,
    total: sorted.length,
  }
}

/** 하루 한도. 멘토가 설정에서 정한다 (SC-27 `mentor.dailyLimit`) */
const MENTOR_DAILY_LIMIT = 3

/* 과거 답변 미리보기.
 *
 * **공개에 동의한 것만 보인다.** 요청자 동의 없이 질문을 노출하면 아무도
 * 동의하지 않게 되고, 그러면 공개 아카이브 자체가 안 굴러간다. SC-22 */
const ANSWER_SEEDS = [
  {
    q: '색이 탁해 보이는데 어디를 손봐야 할까요',
    a: '탁한 게 아니라 중간 톤이 너무 넓습니다. 하이라이트와 그림자 폭을 각각 15%씩 밀어보세요. 채도를 올리는 건 그 다음입니다',
  },
  {
    q: '구도가 심심하다는 말을 자주 듣습니다',
    a: '주제가 정확히 가운데 있습니다. 한 칸만 옆으로 옮기고 시선이 빠져나갈 길을 한쪽에 비워두면 달라집니다',
  },
  {
    q: '같은 프롬프트인데 결과가 매번 다릅니다',
    a: '수식어를 앞에 몰아 쓰셨습니다. 모델은 뒤쪽 토큰을 약하게 봅니다 — 고정하고 싶은 것부터 적으세요',
  },
  {
    q: '인물 손이 계속 망가집니다',
    a: '손을 프롬프트로 고치려 하지 마세요. 손이 화면에서 차지하는 픽셀이 모자란 겁니다. 크롭을 줄이거나 부분 재생성으로 가세요',
  },
  {
    q: '제 그림이 왜 계속 지는지 모르겠습니다',
    a: '진 상대를 보면 전부 대비가 높습니다. 썸네일에서 먼저 눈에 들어오는 쪽이 이깁니다 — 본 크기가 아니라 작게 줄여놓고 비교해보세요',
  },
]

function answerPreviewsOf(handle: string) {
  const c = Number(handle.replace(/^creator/, ''))
  const creds = mentorCredentials(handle)
  const n = Math.min(3, 1 + (c % 3))

  return Array.from({ length: n }, (_, k) => {
    const seed = ANSWER_SEEDS[(c * 2 + k) % ANSWER_SEEDS.length]!
    return {
      threadId: `A${c}-${k}`,
      styleId: creds[k % creds.length]!.styleId,
      question: seed.q,
      excerpt: seed.a.slice(0, 70) + '…',
      helpful: k === 2 ? null : true,
      at: new Date(Date.UTC(2026, 7, 20 + k, 9, 0, 0)).toISOString(),
    }
  })
}

export function mentorProfile(userId: string) {
  if (!isMentorHandle(userId)) return null

  const c = Number(userId.replace(/^creator/, ''))
  const creds = mentorCredentials(userId)
  const mine = worksByCreatorIndex(c)

  return {
    userId,
    handle: userId,
    nickname: CREATORS[c - 1]!,
    profileImage: avatarOf(userId),
    /* 예치를 걸 상대. 목에서는 사람마다 다른 가짜 주소를 준다 —
       하나로 두면 「남의 멘토에게 건 예치」를 가르는 시험을 못 쓴다 */
    walletAddress: `0x${String(c).padStart(40, '0')}`,
    price: mentorPriceOf(userId),
    ...responseStatsOf(userId),
    credentials: creds,
    badgeWindow: MENTOR_BADGE_WINDOW,
    badgesRequired: MENTOR_BADGE_MIN,
    bestWorks: [...mine]
      .filter((w) => creds.some((x) => x.styleId === w.styleId))
      .sort((a, b) => b.rating - a.rating)
      .slice(0, 6)
      .map((w) => ({
        workId: w.workId,
        title: workDetail(w.workId)!.title,
        thumbUrl: w.thumbUrl,
        styleId: w.styleId,
        rating: w.rating,
      })),
    answers: answerPreviewsOf(userId),
    // 하루 한도를 넘겼는지. 목에서는 한 명만 막아 두고 화면을 확인한다
    acceptingToday: c !== 3,
  }
}

/* ── 멘토링 대화 ───────────────────────────────────────────
 *
 * 메모리에만 산다. 투표 세션과 같다.
 *
 * **72시간이 이 화면의 축이다.** 예치한 토큰이 언제 돌아오는지, 멘토가
 * 언제까지 답해야 하는지가 전부 여기서 나온다. */

export const MENTORING_TTL_MIN = 72 * 60

interface Thread {
  threadId: string
  status: 'PENDING' | 'ACCEPTED' | 'ANSWERED' | 'DECLINED' | 'EXPIRED'
  mentorHandle: string
  askerHandle: string
  styleId: string
  question: string
  workId: string | null
  price: number
  askedAt: string
  /** 남은 분. 답이 끝났으면 null */
  minutesLeft: number | null
  answer: { text: string; images: Array<{ url: string; caption: string }>; at: string } | null
  helpful: boolean | null
  archived: boolean
}

/** 🟡 미결 13 — 수익 분배 비율. 목에서는 6:4 로 둔다 */
export const ARCHIVE_SHARE = { mentor: 60, asker: 40 }

const threads = new Map<string, Thread>()

const MY_INDEX = Number(MY_HANDLE.replace(/^creator/, ''))
/** 내 멘토링 단가. 나도 멘토라 받은 요청함이 빈 화면이 아니다 */
const MY_PRICE = mentorPriceOf(MY_HANDLE)

function seedThreads() {
  const mine = WORKS.filter((_, i) => creatorAt(i) === MY_INDEX)
  const day = (d: number) => new Date(Date.UTC(2026, 8, d, 10, 0, 0)).toISOString()

  const seeds: Thread[] = [
    /* 내가 물어본 것 — 답이 왔고 아직 평가를 안 남겼다.
       평가와 공개 동의를 확인할 수 있는 유일한 자리다 */
    {
      threadId: 'T1',
      status: 'ANSWERED',
      mentorHandle: 'creator2',
      askerHandle: MY_HANDLE,
      styleId: mine[0]?.styleId ?? '1',
      question:
        '같은 스타일인데 제 작품만 계속 집니다. 대비를 올려보라는 말을 들었는데 어디까지 올려야 할지 모르겠습니다.',
      workId: mine[0]?.workId ?? null,
      price: 190,
      askedAt: day(6),
      minutesLeft: null,
      answer: {
        text: '대비가 문제가 아닙니다. 주제와 배경의 밝기 차가 작습니다. 대비를 전체로 올리면 배경까지 같이 올라가서 그대로입니다.\n\n주제만 골라서 밝기를 한 단계 올리고 배경은 그대로 두세요. 아래는 그렇게 고쳐본 것입니다. 썸네일 크기로 줄여놓고 원본과 번갈아 보면 차이가 바로 보입니다.',
        images: [
          { url: mine[1]?.thumbUrl ?? '', caption: '주제만 +1스톱, 배경 그대로' },
          { url: mine[2]?.thumbUrl ?? '', caption: '전체 대비만 올린 것 — 이건 안 됩니다' },
        ],
        at: day(7),
      },
      helpful: null,
      archived: false,
    },

    /* 내가 물어봤고 아직 대기 중. 예치 상태와 남은 시간을 확인한다 */
    {
      threadId: 'T2',
      status: 'PENDING',
      mentorHandle: 'creator4',
      askerHandle: MY_HANDLE,
      styleId: '3',
      question: '애니로 넘어가려는데 선 두께를 어떻게 잡아야 할지 모르겠습니다.',
      workId: null,
      price: 150,
      askedAt: day(10),
      minutesLeft: 51 * 60 + 20,
      answer: null,
      helpful: null,
      archived: false,
    },

    /* 거절당한 것. 거절도 응답이라 멘토의 응답률은 안 깎인다 */
    {
      threadId: 'T3',
      status: 'DECLINED',
      mentorHandle: 'creator3',
      askerHandle: MY_HANDLE,
      styleId: '6',
      question: '미니멀 쪽은 아예 처음인데 뭐부터 보면 좋을까요.',
      workId: null,
      price: 220,
      askedAt: day(4),
      minutesLeft: null,
      answer: null,
      helpful: null,
      archived: false,
    },
  ]

  /* 내가 받은 것 — 나는 일러스트 멘토다.
     남은 시간이 제각각이라야 「곧 사라짐」 표시를 확인할 수 있다 */
  const inbound: Array<[string, string, string, number]> = [
    [
      'R1',
      '한겨울',
      '선이 자꾸 떨립니다. 태블릿 설정 문제일까요 아니면 그리는 방식일까요?',
      62 * 60,
    ],
    [
      'R2',
      '물비늘',
      '일러스트로 인물을 그리면 얼굴만 붕 뜹니다. 배경과 붙이는 요령이 있을까요?',
      9 * 60 + 40,
    ],
    ['R3', '모래알', '채색 단계에서 항상 탁해집니다. 레이어를 어떻게 나누시나요?', 47],
  ]

  for (const [id, who, q, left] of inbound) {
    const c = CREATORS.indexOf(who as (typeof CREATORS)[number]) + 1
    seeds.push({
      threadId: id,
      status: 'PENDING',
      mentorHandle: MY_HANDLE,
      askerHandle: `creator${c}`,
      styleId: '2',
      question: q,
      workId: WORKS.find((w, i) => creatorAt(i) === c && w.styleId === '2')?.workId ?? null,
      price: MY_PRICE,
      askedAt: day(11),
      minutesLeft: left,
      answer: null,
      helpful: null,
      archived: false,
    })
  }

  /* 내가 수락해서 답을 쓰는 중인 것. 답변 입력 화면을 확인하는 자리다 */
  seeds.push({
    threadId: 'R0',
    status: 'ACCEPTED',
    mentorHandle: MY_HANDLE,
    askerHandle: 'creator9',
    styleId: '2',
    question: '러프에서 선화로 넘어갈 때 인상이 무너집니다. 어디를 붙잡아야 하나요?',
    workId: WORKS.find((_, i) => creatorAt(i) === 9)?.workId ?? null,
    price: MY_PRICE,
    askedAt: day(9),
    minutesLeft: 28 * 60,
    answer: null,
    helpful: null,
    archived: false,
  })

  for (const t of seeds) threads.set(t.threadId, t)
}
seedThreads()

function nicknameOf(handle: string) {
  const c = Number(handle.replace(/^creator/, ''))
  return CREATORS[c - 1] ?? handle
}

function threadView(t: Thread) {
  const w = t.workId ? WORKS.find((x) => x.workId === t.workId) : undefined

  return {
    threadId: t.threadId,
    status: t.status,
    myRole: t.mentorHandle === MY_HANDLE ? ('mentor' as const) : ('asker' as const),
    mentor: {
      userId: t.mentorHandle,
      handle: t.mentorHandle,
      nickname: nicknameOf(t.mentorHandle),
    },
    asker: { handle: t.askerHandle, nickname: nicknameOf(t.askerHandle) },
    styleId: t.styleId,
    question: t.question,
    work: w ? { workId: w.workId, thumbUrl: w.thumbUrl, width: w.width, height: w.height } : null,
    price: t.price,
    askedAt: t.askedAt,
    answer: t.answer,
    helpful: t.helpful,
    archived: t.archived,
    archiveShare: ARCHIVE_SHARE,
    minutesLeft: t.minutesLeft,
    // 멘토의 거절 서명에 쓴다. 컨트랙트가 발급하는 번호라 목에서는 스레드 번호로 둔다
    escrowRequestId: t.threadId,
  }
}

export function mentoringThread(id: string) {
  const t = threads.get(id)
  return t ? threadView(t) : null
}

/** 멘토 입장의 받은 요청함. SC-21 */
export function mentorInbox() {
  const items = [...threads.values()]
    .filter((t) => t.mentorHandle === MY_HANDLE && t.status !== 'DECLINED')
    // 곧 사라지는 것이 위로. 72시간이 지나면 자동 반환이라 순서가 곧 우선순위다
    .sort((a, b) => (a.minutesLeft ?? Infinity) - (b.minutesLeft ?? Infinity))
    .map((t) => {
      const w = t.workId ? WORKS.find((x) => x.workId === t.workId) : undefined
      return {
        threadId: t.threadId,
        status: t.status,
        asker: { handle: t.askerHandle, nickname: nicknameOf(t.askerHandle) },
        styleId: t.styleId,
        question: t.question,
        work: w ? { workId: w.workId, thumbUrl: w.thumbUrl } : null,
        price: t.price,
        askedAt: t.askedAt,
        minutesLeft: t.minutesLeft ?? 0,
        // 거절 서명에 쓴다. 목에서는 스레드 번호를 그대로 쓴다
        escrowRequestId: t.threadId,
      }
    })

  return {
    items,
    todayCount: items.filter((i) => i.status === 'PENDING').length,
    dailyLimit: MENTOR_DAILY_LIMIT,
    responseRate: responseStatsOf(MY_HANDLE).responseRate,
  }
}

/** 내가 보낸 요청. 멘토 찾기 화면에서 진행 중으로 보여준다 */
export function myMentorings() {
  return [...threads.values()]
    .filter((t) => t.askerHandle === MY_HANDLE)
    .map((t) => ({
      threadId: t.threadId,
      status: t.status,
      mentorNickname: nicknameOf(t.mentorHandle),
      styleId: t.styleId,
      price: t.price,
      minutesLeft: t.minutesLeft,
    }))
}

let askSeq = 0

export function askMentor(input: {
  mentorId: string
  workId: string | null
  question: string
  styleId: string
}) {
  const price = mentorPriceOf(input.mentorId)
  const id = `Q${++askSeq}`

  threads.set(id, {
    threadId: id,
    status: 'PENDING',
    mentorHandle: input.mentorId,
    askerHandle: MY_HANDLE,
    styleId: input.styleId,
    question: input.question,
    workId: input.workId,
    price,
    askedAt: new Date().toISOString(),
    minutesLeft: MENTORING_TTL_MIN,
    answer: null,
    helpful: null,
    archived: false,
  })

  return {
    threadId: id,
    escrowed: price,
    expiresAt: new Date(Date.now() + MENTORING_TTL_MIN * 60_000).toISOString(),
  }
}

export function respondToRequest(id: string, accept: boolean) {
  const t = threads.get(id)
  if (!t || t.status !== 'PENDING') return null
  t.status = accept ? 'ACCEPTED' : 'DECLINED'
  // 거절하면 예치가 바로 돌아간다. 붙잡아 둘 이유가 없다
  if (!accept) t.minutesLeft = null
  return threadView(t)
}

export function answerThread(id: string, text: string) {
  const t = threads.get(id)
  if (!t || (t.status !== 'ACCEPTED' && t.status !== 'PENDING')) return null
  t.status = 'ANSWERED'
  t.minutesLeft = null
  t.answer = { text, images: [], at: new Date().toISOString() }
  return threadView(t)
}

export function rateThread(id: string, helpful: boolean) {
  const t = threads.get(id)
  if (!t || t.status !== 'ANSWERED') return null
  t.helpful = helpful
  return threadView(t)
}

export function setThreadArchived(id: string, archived: boolean) {
  const t = threads.get(id)
  if (!t || t.status !== 'ANSWERED') return null
  t.archived = archived
  return threadView(t)
}

/* ── 운영 ──────────────────────────────────────────────────
 *
 * §8.10. **집계를 고치는 함수를 두지 않는다.** 컨트랙트에 없으므로
 * 목에도 없어야 한다. 목에 있으면 언젠가 화면이 그걸 부른다.
 */

type RejectReasonId =
  'SEXUAL' | 'VIOLENCE' | 'HATE' | 'COPYRIGHT' | 'NOT_AI' | 'DUPLICATE' | 'OTHER'

interface Review {
  workId: string
  source: 'STUDIO' | 'UPLOAD'
  scores: { sexual: number; violence: number; hate: number }
  priorRejections: number
  submittedAt: string
  appeal: { text: string; at: string; rejectedFor: RejectReasonId } | null
  decision: { approved: boolean; reason: RejectReasonId | null; note: string; at: string } | null
}

/* 경계 구간만 사람에게 온다.
 *
 * **명백한 것은 자동으로 처리된다.** 전부 사람이 보면 감당이 안 되고 전부
 * 자동이면 오판이 안 걸러진다. 그래서 목의 점수도 0.4~0.7 에 몰아둔다 —
 * 0.95 짜리가 목록에 있으면 화면이 거짓말을 하는 것이다. */
const APPEAL_TEXTS = [
  '연출된 조명이지 폭력 묘사가 아닙니다. 같은 시리즈 앞 작품은 통과했습니다.',
  '실사 인물이 아니라 3D 렌더입니다. 자동 판정이 사람으로 본 것 같습니다.',
  '해당 문구는 작품 안의 간판 텍스트이고 혐오 표현이 아닙니다.',
]

const reviews = new Map<string, Review>()

function seedReviews() {
  const day = (d: number, h: number) => new Date(Date.UTC(2026, 8, d, h, 0, 0)).toISOString()
  // 경계 점수. 사람 손이 필요한 구간만 만든다
  const border = [
    { sexual: 0.62, violence: 0.11, hate: 0.04 },
    { sexual: 0.08, violence: 0.58, hate: 0.07 },
    { sexual: 0.41, violence: 0.44, hate: 0.39 },
    { sexual: 0.09, violence: 0.05, hate: 0.55 },
    { sexual: 0.67, violence: 0.22, hate: 0.03 },
    { sexual: 0.13, violence: 0.49, hate: 0.12 },
    { sexual: 0.05, violence: 0.07, hate: 0.61 },
  ]

  border.forEach((scores, k) => {
    const w = WORKS[30 + k * 11]!
    reviews.set(w.workId, {
      workId: w.workId,
      source: k % 3 === 0 ? 'UPLOAD' : 'STUDIO',
      scores,
      priorRejections: k % 4 === 0 ? 2 : k % 3 === 0 ? 1 : 0,
      submittedAt: day(11, 3 + k),
      appeal: null,
      decision: null,
    })
  })

  // 이의신청 — 반려된 뒤 창작자가 반론을 올린 것
  APPEAL_TEXTS.forEach((text, k) => {
    const w = WORKS[120 + k * 17]!
    reviews.set(w.workId, {
      workId: w.workId,
      source: 'STUDIO',
      scores: [
        { sexual: 0.12, violence: 0.66, hate: 0.05 },
        { sexual: 0.58, violence: 0.04, hate: 0.02 },
        { sexual: 0.03, violence: 0.09, hate: 0.64 },
      ][k]!,
      priorRejections: 1,
      submittedAt: day(9, 10 + k),
      appeal: {
        text,
        at: day(10, 11 + k),
        rejectedFor: (['VIOLENCE', 'SEXUAL', 'HATE'] as const)[k]!,
      },
      decision: null,
    })
  })

  // 처리함 — 지난 판단이 남아 있어야 이의신청 때 근거가 된다
  const doneSeeds: Array<[number, boolean, RejectReasonId | null, string]> = [
    [77, true, null, '경계였으나 연출로 판단'],
    [88, false, 'SEXUAL', '노출 수위가 기준을 넘음'],
    [99, false, 'NOT_AI', '실사 사진으로 보임'],
    [110, true, null, '간판 텍스트일 뿐 혐오 표현 아님'],
  ]
  for (const [i, approved, reason, note] of doneSeeds) {
    const w = WORKS[i]!
    reviews.set(w.workId, {
      workId: w.workId,
      source: 'STUDIO',
      scores: { sexual: 0.44, violence: 0.21, hate: 0.18 },
      priorRejections: approved ? 0 : 1,
      submittedAt: day(7, 12),
      appeal: null,
      decision: { approved, reason, note, at: day(8, 9) },
    })
  }
}
seedReviews()

function reviewView(r: Review) {
  const w = WORKS.find((x) => x.workId === r.workId)!
  const d = workDetail(r.workId)!

  return {
    workId: r.workId,
    mediumUrl: w.thumbUrl,
    width: w.width,
    height: w.height,
    creator: { handle: d.creator.userId, nickname: d.creator.nickname },
    styleId: w.styleId,
    source: r.source,
    scores: r.scores,
    priorRejections: r.priorRejections,
    submittedAt: r.submittedAt,
    appeal: r.appeal,
    decision: r.decision,
  }
}

export function reviewQueue(tab: 'pending' | 'appeal' | 'done') {
  const all = [...reviews.values()]
  const pending = all.filter((r) => !r.decision && !r.appeal)
  const appeal = all.filter((r) => !r.decision && r.appeal)
  const done = all.filter((r) => r.decision)

  const pick = { pending, appeal, done }[tab]

  return {
    // 오래 기다린 것이 위로. 대기열은 먼저 온 순서다
    items: [...pick].sort((a, b) => a.submittedAt.localeCompare(b.submittedAt)).map(reviewView),
    counts: { pending: pending.length, appeal: appeal.length, done: done.length },
  }
}

/** 승인·반려. **반려에는 사유가 반드시 붙는다** */
export function decideReview(
  workId: string,
  approved: boolean,
  reason: RejectReasonId | null,
  note: string,
) {
  const r = reviews.get(workId)
  if (!r) return null
  if (!approved && reason === null) return null

  r.decision = { approved, reason: approved ? null : reason, note, at: new Date().toISOString() }
  r.appeal = null
  return reviewView(r)
}

/* ── 유저 관리 ─────────────────────────────────────────────
 *
 * **판정 근거를 문장으로 만든다.** 「검토 대상」이라는 라벨만으로는 판단을
 * 못 한다. 숫자를 나열하는 것도 판단이 아니다 — 무엇이 이상한지를 말해야 한다. */

type UserStatus = 'NORMAL' | 'REVIEW' | 'REWARD_BLOCKED' | 'SUSPENDED'

interface AdminUserRow {
  handle: string
  nickname: string
  joinedAt: string
  works: number
  votes: number
  goldPassRate: number | null
  secPerPair: number | null
  status: UserStatus
}

/** 골드 스탠다드 통과율이 낮고 속도가 빠르면 안 보고 찍는 것이다.
 *
 *  두 숫자를 **같이** 봐야 한다. 느리면서 못 맞히는 사람은 초보일 뿐이고,
 *  빠르면서 잘 맞히는 사람은 그냥 잘하는 사람이다. */
function abuseNote(u: AdminUserRow): string | null {
  if (u.goldPassRate === null || u.secPerPair === null) return null

  const parts = [
    `작품 ${u.works}개`,
    `투표 ${u.votes.toLocaleString()}회`,
    `골드 스탠다드 통과율 ${Math.round(u.goldPassRate * 100)}%`,
    `쌍당 평균 ${u.secPerPair.toFixed(1)}초`,
  ].join(', ')

  if (u.goldPassRate < 0.5 && u.secPerPair < 1.5) {
    return `${parts}. 토큰 파밍으로 보입니다.`
  }
  if (u.goldPassRate < 0.6) {
    return `${parts}. 통과율이 낮아 검토가 필요합니다. 다만 속도는 정상 범위라 초보일 수 있습니다.`
  }
  if (u.secPerPair < 1.2) {
    return `${parts}. 속도가 빠르지만 통과율이 정상이라 어뷰징으로 보기 어렵습니다.`
  }
  return `${parts}. 특이사항 없습니다.`
}

const ADMIN_USERS: AdminUserRow[] = CREATORS.map((nickname, i) => {
  const handle = `creator${i + 1}`
  const works = WORKS.filter((_, k) => creatorAt(k) === i + 1).length
  const votes = 120 + ((i * 331) % 900)
  const gold = 0.58 + ((i * 13) % 40) / 100

  return {
    handle,
    nickname,
    joinedAt: new Date(Date.UTC(2026, 5, 1 + ((i * 5) % 28))).toISOString(),
    works,
    votes,
    goldPassRate: Math.min(0.98, gold),
    secPerPair: 1.4 + ((i * 7) % 30) / 10,
    status: 'NORMAL',
  }
})

/* 어뷰징 계정을 몇 개 섞는다. **없으면 그 화면이 무엇을 보여주는지 확인이
   안 된다.** 작품 0개에 투표만 수천 회인 쪽이 전형이다 */
ADMIN_USERS.push(
  {
    handle: 'farm01',
    nickname: '빠른손',
    joinedAt: new Date(Date.UTC(2026, 8, 2)).toISOString(),
    works: 0,
    votes: 1904,
    goldPassRate: 0.38,
    secPerPair: 0.6,
    status: 'REWARD_BLOCKED',
  },
  {
    handle: 'farm02',
    nickname: '무작위',
    joinedAt: new Date(Date.UTC(2026, 8, 5)).toISOString(),
    works: 0,
    votes: 812,
    goldPassRate: 0.44,
    secPerPair: 0.9,
    status: 'REVIEW',
  },
  {
    handle: 'newbie7',
    nickname: '이제막',
    joinedAt: new Date(Date.UTC(2026, 8, 8)).toISOString(),
    works: 2,
    votes: 96,
    goldPassRate: 0.55,
    secPerPair: 4.2,
    status: 'REVIEW',
  },
)

export function adminUsers(q: string, filter: 'all' | 'review' | 'blocked' | 'suspended') {
  let rows = ADMIN_USERS

  if (q.trim()) {
    const needle = q.trim().toLowerCase()
    rows = rows.filter(
      (u) => u.nickname.toLowerCase().includes(needle) || u.handle.toLowerCase().includes(needle),
    )
  }

  const want = { all: null, review: 'REVIEW', blocked: 'REWARD_BLOCKED', suspended: 'SUSPENDED' }[
    filter
  ]
  if (want) rows = rows.filter((u) => u.status === want)

  return {
    // 손볼 것이 위로. 정상 계정은 스크롤 아래에 있어도 된다
    items: [...rows]
      .sort((a, b) => Number(b.status !== 'NORMAL') - Number(a.status !== 'NORMAL'))
      .map((u) => ({ ...u, note: abuseNote(u) })),
    total: rows.length,
  }
}

/** 제재는 앞으로를 막는 것이다. **지난 집계는 건드리지 않는다** */
export function sanctionUser(handle: string, status: UserStatus) {
  const u = ADMIN_USERS.find((x) => x.handle === handle)
  if (!u) return null
  u.status = status
  return { ...u, note: abuseNote(u) }
}

/* ── 스타일 관리 ───────────────────────────────────────────
 *
 * **삭제가 없다.** 그 스타일에 쌓인 레이팅이 갈 곳이 없다. 비활성으로 두고
 * 신규 배정만 막는다. */

const styleActive = new Map<string, boolean>(STYLES.map((s) => [s.id, s.isActive]))

interface Appeal {
  appealId: string
  workId: string
  fromStyleId: string
  toStyleId: string
  reason: string
  confidence: { from: number; to: number }
  at: string
}

/* 사유와 스타일이 따로 놀면 안 된다.
 *
 * 전에는 목표 스타일을 번호로 돌려서 정했더니 셋 다 「→ 3D 렌더」가 되고
 * 문장은 딴 얘기를 했다. **화면을 보는 사람이 제일 먼저 읽는 게 이 문장이다.**
 * 사유에 적힌 두 스타일을 그대로 쓴다. */
const APPEAL_SEEDS: Array<{ from: string; to: string; reason: string }> = [
  {
    from: '5',
    to: '1',
    reason: '수채 번짐을 쓰긴 했지만 결과물은 사실적 사진에 가깝습니다. 분류가 뒤집힌 것 같습니다.',
  },
  {
    from: '2',
    to: '3',
    reason: '셀 애니메이션 채색인데 일러스트로 잡혔습니다. 같은 설정의 다른 작품은 애니입니다.',
  },
  {
    from: '6',
    to: '8',
    reason: '레트로 필름 그레인이 핵심인데 미니멀로 분류됐습니다.',
  },
]

const styleAppeals: Appeal[] = APPEAL_SEEDS.map((seed, k) => {
  // 실제로 그 스타일에 있는 작품을 골라야 화면의 그림과 문장이 맞는다
  const pool = WORKS.filter((w) => w.styleId === seed.from)
  const w = pool[k % pool.length]!

  return {
    appealId: `SA${k + 1}`,
    workId: w.workId,
    fromStyleId: seed.from,
    toStyleId: seed.to,
    reason: seed.reason,
    // 두 점수가 붙어 있을수록 사람이 볼 값이 있다
    confidence: { from: 0.52 - k * 0.04, to: 0.44 + k * 0.03 },
    at: new Date(Date.UTC(2026, 8, 8 + k, 14, 0, 0)).toISOString(),
  }
})

function styleStat(styleId: string) {
  const rows = WORKS.filter((w) => w.styleId === styleId)
  const ranked = rows.filter((w) => w.matchCount >= RANKING_THRESHOLD)
  const matches = rows.reduce((sum, w) => sum + w.matchCount, 0)

  return {
    styleId,
    works: rows.length,
    matches,
    avgRating: ranked.length
      ? Math.round(ranked.reduce((s, w) => s + w.rating, 0) / ranked.length)
      : 0,
    // 목이라 만들어낸다. 실제로는 이의신청 인용률에서 나온다
    accuracy: 0.82 + ((Number(styleId) * 17) % 15) / 100,
    appeals: styleAppeals.filter((a) => a.fromStyleId === styleId).length,
    isActive: styleActive.get(styleId) ?? true,
  }
}

export function adminStyles() {
  return {
    styles: STYLES.map((s) => styleStat(s.id)),
    appeals: styleAppeals.map((a) => ({
      ...a,
      thumbUrl: WORKS.find((w) => w.workId === a.workId)!.thumbUrl,
      creator: workDetail(a.workId)!.creator.nickname,
    })),
  }
}

/** 인용하면 스타일이 바뀐다. **변경 횟수를 소모하지 않는다** —
 *  창작자가 대표 스타일 변경 1회를 이미 쓴 뒤의 마지막 경로다 */
export function resolveStyleAppeal(appealId: string, accept: boolean) {
  const at = styleAppeals.findIndex((a) => a.appealId === appealId)
  if (at < 0) return null

  const a = styleAppeals[at]!
  if (accept) {
    const w = WORKS.find((x) => x.workId === a.workId)
    if (w) w.styleId = a.toStyleId
  }
  styleAppeals.splice(at, 1)
  return { appealId, accepted: accept }
}

/** 비활성만 있다. 삭제는 없다 */
export function setStyleActive(styleId: string, isActive: boolean) {
  const s = STYLES.find((x) => x.id === styleId)
  if (!s) return null
  styleActive.set(styleId, isActive)
  s.isActive = isActive
  return styleStat(styleId)
}

export function addStyle(name: string) {
  const id = String(STYLES.length + 1)
  STYLES.push({
    id,
    name,
    slug: `style-${id}`,
    sortOrder: STYLES.length,
    isActive: true,
    workCount: 0,
  })
  styleActive.set(id, true)
  return styleStat(id)
}

/* ── 대시보드 ──────────────────────────────────────────────
 *
 * **대기열을 비우러 오는 화면이다.** 지표를 위에 놓으면 매일 보기 좋은
 * 화면이 되지만 아무도 대기열을 안 비운다. */

export function adminDashboard() {
  const q = reviewQueue('pending')
  const users = adminUsers('', 'all').items

  return {
    queue: {
      review: q.counts.pending,
      // 신고는 별도 화면을 두지 않는다. 여기서 같이 처리한다 §7.3
      reports: 2,
      appeals: q.counts.appeal + styleAppeals.length,
    },
    today: { signups: 37, uploads: 118, sessions: 264, generates: 91 },
    styles: STYLES.map((s) => styleStat(s.id)),
    abuse: users
      .filter((u) => u.status !== 'NORMAL')
      .map((u) => ({
        handle: u.handle,
        nickname: u.nickname,
        reason: u.note ?? '',
        status: u.status as 'REVIEW' | 'REWARD_BLOCKED' | 'SUSPENDED',
      })),
    season: {
      no: 1,
      daysLeft: 12,
      sealAt: new Date(Date.UTC(2026, 8, 23, 15, 0, 0)).toISOString(),
    },
  }
}
