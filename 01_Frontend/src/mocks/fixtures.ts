import type { Style, WorkCard, WorkDetail } from '@/shared/api/schema'
import { MEASURING_THRESHOLD, RANKING_THRESHOLD, tierOf } from '@/shared/lib/rating'
import { clearlyAbove, clearlyBelow } from '@/shared/lib/wilson'

/* 목 데이터.
 *
 * 이미지는 SVG data URI 다. 외부 CDN 을 쓰지 않는 이유는
 * 네트워크가 없어도 배치를 검증할 수 있어야 하기 때문이다.
 * 비율은 일부러 극단까지 흩뿌린다 — 잘리지 않는지가 이 화면의 요구사항이다.
 */

export const STYLES: Style[] = [
  '사실적',
  '일러스트',
  '애니메이션풍',
  '3D 렌더',
  '수채·회화',
  '미니멀·그래픽',
  '사이버·SF',
  '빈티지·레트로',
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
 *  스타일 배정도 `(i % 8) + 1` 규칙을 그대로 따라서, 화면에 뜨는 그림이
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

/** 결정적으로 생성한다. 새로고침마다 목록이 바뀌면 확인이 안 된다. */
function makeWorks(count: number) {
  const works: Array<WorkCard & { tags: string[]; rating: number; matchCount: number }> = []

  for (let i = 0; i < count; i++) {
    const [w, h] = RATIOS[i % RATIOS.length]!
    const styleId = String((i % 8) + 1)

    const tags: string[] = []
    for (let k = 0; k < 3; k++) {
      const t = tagAt(i, k)
      if (!tags.includes(t)) tags.push(t)
    }

    works.push({
      workId: String(1000 + i),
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

export const WORKS = makeWorks(240)

export function workDetail(id: string): WorkDetail | null {
  const w = WORKS.find((x) => x.workId === id)
  if (!w) return null

  const i = Number(id) - 1000
  const measuring = w.matchCount < 10

  return {
    workId: w.workId,
    mediumUrl: w.thumbUrl,
    originalUrl: w.thumbUrl,
    width: w.width,
    height: w.height,
    creator: {
      handle: `creator${creatorAt(i)}`,
      nickname: CREATORS[creatorAt(i) - 1]!,
      profileImage: null,
      tier: measuring ? null : (['SILVER', 'GOLD', 'PLATINUM', 'DIAMOND'] as const)[i % 4]!,
      isMentor: i % 5 === 0,
    },
    styleId: w.styleId,
    subStyleIds: i % 3 === 0 ? [String(((i + 3) % 8) + 1)] : [],
    hashtags: w.tags,
    description:
      i % 4 === 0 ? null : '비 온 뒤 골목의 반사광을 살리고 싶었습니다. 세 번째 시도입니다.',
    rating: measuring ? null : w.rating,
    matchCount: w.matchCount,
    winRate: measuring ? null : 0.4 + ((i * 7) % 40) / 100,
    styleRank: measuring ? null : 1 + (i % 40),
    prompt:
      i % 3 === 0
        ? {
            visibility: 'public',
            text: 'a rainy alley at night, neon reflections, 35mm',
            model: 'FLUX.1 dev',
          }
        : i % 3 === 1
          ? { visibility: 'for_sale', price: 80 }
          : { visibility: 'private' },
    status: 'approved',
    isHidden: false,
    isMine: i === 2,
    createdAt: new Date(Date.UTC(2026, 7, 1 + (i % 28), 3, 0, 0)).toISOString(),
  }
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
      creatorHandle: d.creator.handle,
      creatorNickname: d.creator.nickname,
      creatorIsMentor: d.creator.isMentor,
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

  // 아주 가끔 AI 가 아예 판단을 못 한다. 그 갈래도 화면에서 확인돼야 한다
  const failed = i % 17 === 5
  const sure = !failed && i % 5 !== 3
  const verdict = i % 11 === 7 ? 'review' : i % 23 === 19 ? 'block' : 'pass'

  return {
    primary: failed ? null : { styleId, confidence: sure ? 0.86 + (i % 12) / 100 : 0.41 },
    candidates:
      sure || failed
        ? []
        : [
            { styleId, confidence: 0.41 },
            { styleId: String(((i + 2) % 8) + 1), confidence: 0.33 },
            { styleId: String(((i + 5) % 8) + 1), confidence: 0.26 },
          ],
    secondary: i % 3 === 0 ? [String(((i + 3) % 8) + 1)] : [],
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
    const d = workDetail(w.workId)!
    const cur = map.get(d.creator.handle) ?? { nickname: d.creator.nickname, works: [] }
    cur.works.push(w)
    map.set(d.creator.handle, cur)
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

export function rankCreators(styleId: string | null) {
  const out = []
  for (const [handle, { nickname, works }] of byCreator(styleId)) {
    const score = topThreeAverage(works)
    if (score === null) continue
    const top = [...works].sort((a, b) => b.rating - a.rating)[0]!
    out.push({
      handle,
      nickname,
      score,
      tier: tierOf(score),
      countedWorks: works.length,
      topWorkId: top.workId,
      topThumbUrl: top.thumbUrl,
    })
  }
  return out.sort((a, b) => b.score - a.score)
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
  return WORKS.filter((w) => workDetail(w.workId)!.creator.handle === MY_HANDLE)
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
    creatorHandle: d.creator.handle,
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
  const trend = bouts
    .filter((_, i) => i % step === 0)
    .map((b, i) => ({ at: i * step, rating: b.myThen }))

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
