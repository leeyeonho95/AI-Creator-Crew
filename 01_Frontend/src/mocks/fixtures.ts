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
    isMine: i === 2,
    createdAt: new Date(Date.UTC(2026, 7, 1 + (i % 28), 3, 0, 0)).toISOString(),
  }
}
