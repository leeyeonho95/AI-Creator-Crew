import type { Style, WorkCard, WorkDetail } from '@/shared/api/schema'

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

/** 결정적으로 생성한다. 새로고침마다 목록이 바뀌면 확인이 안 된다. */
function makeWorks(count: number) {
  const works: Array<WorkCard & { tags: string[]; rating: number; matchCount: number }> = []

  for (let i = 0; i < count; i++) {
    const [w, h] = RATIOS[i % RATIOS.length]!
    const styleId = String((i % 8) + 1)

    const tags: string[] = []
    for (let k = 0; k < 3; k++) {
      const t = TAG_POOL[(i * 5 + k * 7) % TAG_POOL.length]!
      if (!tags.includes(t)) tags.push(t)
    }

    works.push({
      workId: String(1000 + i),
      thumbUrl: image(i, w, h),
      width: w,
      height: h,
      styleId,
      tags,
      rating: 900 + ((i * 137) % 800),
      // 앞쪽 몇 개는 일부러 경기 수를 낮춰 「측정 중」을 확인할 수 있게 둔다
      matchCount: i < 4 ? i * 2 : 12 + ((i * 31) % 180),
    })
  }
  return works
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
      handle: `creator${(i % 7) + 1}`,
      nickname: ['도시산책', '밤의결', '오후네시', '무명', '레인', '초록빛', '한겨울'][i % 7]!,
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
