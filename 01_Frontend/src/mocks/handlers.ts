import { http, HttpResponse, delay } from 'msw'
import type { Me } from '@/shared/api/schema'
import { STYLES, WORKS, workDetail } from './fixtures'

/* 목 핸들러.
 *
 * BE 미결 2번(필드 노출표)이 안 닫혀서 실제 API 에 못 붙는다.
 * 그동안 이걸로 전 화면을 만든다. BE 가 붙으면 아래 핸들러만 지운다.
 *
 * 규칙 — 여기 응답은 BE-협의사항.md §2-1 노출표를 그대로 따른다.
 * 목이 노출표보다 관대하면 나중에 실 API 로 바꿀 때 화면이 깨진다.
 * 그래서 갤러리 목록에서 창작자·레이팅을 빼고 내려준다.
 */

const BASE = import.meta.env.VITE_API_BASE ?? '/api'
const url = (path: string) => `${BASE}${path}`

const PAGE_SIZE = 24

/** 로그인 상태를 바꿔가며 확인할 때 이 값을 손으로 고친다. */
const MOCK_ME: Me | null = {
  id: '1',
  handle: 'nightwalker',
  nickname: '도시산책',
  role: 'USER',
  tokenBalance: 1240,
  profileImage: null,
  walletAddress: null,
}

function notFound() {
  return HttpResponse.json({ code: 'NOT_FOUND', message: '없는 작품입니다' }, { status: 404 })
}

export const handlers = [
  http.get(url('/me'), () => {
    if (!MOCK_ME) {
      return HttpResponse.json(
        { code: 'UNAUTHORIZED', message: '로그인이 필요합니다' },
        { status: 401 },
      )
    }
    return HttpResponse.json(MOCK_ME)
  }),

  http.get(url('/styles'), () => HttpResponse.json(STYLES)),

  http.get(url('/works'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const style = q.get('style')
    const tags = (q.get('tags') ?? '').split(',').filter(Boolean)
    const sort = q.get('sort') === 'rating' ? 'rating' : 'recent'
    const cursor = q.get('cursor')

    let rows = WORKS
    if (style) rows = rows.filter((w) => w.styleId === style)
    // 태그는 AND 다. 겹칠수록 결과가 줄어든다. SC-04
    if (tags.length > 0) rows = rows.filter((w) => tags.every((t) => w.tags.includes(t)))

    rows = [...rows].sort((a, b) =>
      sort === 'rating' ? b.rating - a.rating : Number(b.workId) - Number(a.workId),
    )

    const start = cursor ? Number(cursor) : 0
    const slice = rows.slice(start, start + PAGE_SIZE)
    const next = start + PAGE_SIZE

    // 무한 스크롤이 실제로 도는지 보려면 약간의 지연이 필요하다
    await delay(250)

    return HttpResponse.json({
      // 노출표대로 카드에 필요한 것만 내린다
      items: slice.map(({ workId, thumbUrl, width, height, styleId }) => ({
        workId,
        thumbUrl,
        width,
        height,
        styleId,
      })),
      nextCursor: next < rows.length ? String(next) : null,
      hasNext: next < rows.length,
      total: rows.length,
    })
  }),

  http.get(url('/works/:id'), async ({ params }) => {
    await delay(200)
    const detail = workDetail(String(params['id']))
    return detail ? HttpResponse.json(detail) : notFound()
  }),

  http.get(url('/tags/suggest'), ({ request }) => {
    const q = new URL(request.url).searchParams
    const withTags = (q.get('with') ?? '').split(',').filter(Boolean)

    // 지금 고른 태그가 붙은 작품들에서, 같이 쓰인 다른 태그를 빈도순으로
    const pool = withTags.length
      ? WORKS.filter((w) => withTags.every((t) => w.tags.includes(t)))
      : WORKS

    const count = new Map<string, number>()
    for (const w of pool) {
      for (const t of w.tags) {
        if (withTags.includes(t)) continue
        count.set(t, (count.get(t) ?? 0) + 1)
      }
    }

    const top = [...count.entries()]
      .sort((a, b) => b[1] - a[1])
      .slice(0, 5)
      .map(([tag, n]) => ({ tag, count: n }))

    return HttpResponse.json(top)
  }),
]
