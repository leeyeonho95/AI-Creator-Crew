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
  workCount: [41, 33, 28, 22, 19, 17, 14, 9][i]!,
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

function image(seed: number, w: number, h: number): string {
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

export const WORKS = makeWorks(84)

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

interface MockSession {
  sessionId: string
  styleId: string
  mode: string
  targetPairs: number | null
  picks: string[]
  seen: Set<string>
  seq: number
}

const sessions = new Map<string, MockSession>()

export function createSession(styleId: string, mode: string, targetPairs: number | null) {
  const sessionId = `s${Date.now()}${sessions.size}`
  sessions.set(sessionId, {
    sessionId,
    styleId,
    mode,
    targetPairs,
    picks: [],
    seen: new Set(),
    seq: 0,
  })
  return sessions.get(sessionId)!
}

export function getSession(id: string) {
  return sessions.get(id) ?? null
}

/** 쌍을 미리 만들어두지 않는다. 부를 때마다 그 자리에서 뽑는다. §6.2 */
export function drawPairs(s: MockSession, count: number) {
  const pool = WORKS.filter((w) => w.styleId === s.styleId)
  const pairs = []

  for (let n = 0; n < count; n++) {
    // 노출 균등화 대신 목에서는 단순 순환으로 충분하다.
    // 같은 쌍이 세션 안에서 두 번 나오지 않게만 막는다
    let a = pool[(s.seq * 2) % pool.length]!
    let b = pool[(s.seq * 2 + 1 + (s.seq % 3)) % pool.length]!
    let guard = 0
    while (
      (a.workId === b.workId || s.seen.has(key(a.workId, b.workId))) &&
      guard++ < pool.length
    ) {
      b = pool[(s.seq * 2 + 1 + guard) % pool.length]!
    }
    s.seen.add(key(a.workId, b.workId))

    // 좌우는 무작위로 섞는다. 항상 같은 자리에 두면 위치 선호가 결과에 섞인다
    if (s.seq % 2 === 1) [a, b] = [b, a]

    pairs.push({
      pairId: `${s.sessionId}-${s.seq}`,
      a: { workId: a.workId, mediumUrl: a.thumbUrl, width: a.width, height: a.height },
      b: { workId: b.workId, mediumUrl: b.thumbUrl, width: b.width, height: b.height },
    })
    s.seq++
  }
  return pairs
}

function key(x: string, y: string) {
  return [x, y].sort().join('-')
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
