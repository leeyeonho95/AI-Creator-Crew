import { http, HttpResponse, delay } from 'msw'
import type { Me } from '@/shared/api/schema'
import { RANKING_THRESHOLD, tierOf } from '@/shared/lib/rating'
import {
  createSession,
  drawPairs,
  finishSession,
  getSession,
  DAILY_REWARD_CAP,
  MIN_WORKS_TO_PLAY,
  STUDIO_MODELS,
  classify,
  createJob,
  jobStatus,
  maxPairsFor,
  myWorks,
  workReport,
  rankCreators,
  rankWorks,
  studioCreations,
  STYLES,
  WORKS,
  workDetail,
} from './fixtures'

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

/** 목 안에서만 움직이는 값. 홀드가 잔액에 반영되는 걸 보려면 어딘가 들고 있어야 한다 */
let mockBalance = 1240
/** 목에서도 "저장 → 다시 읽기" 흐름을 재현한다. 연결 전에는 null 이다 */
let mockWalletAddress: string | null = null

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
    return HttpResponse.json({
      ...MOCK_ME,
      tokenBalance: mockBalance,
      walletAddress: mockWalletAddress,
    })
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

  /* ── 투표 ─────────────────────────────────────────────── */

  http.get(url('/play/availability'), () => {
    // 스타일 8종을 한 번에 준다. 하나씩 부르면 SC-06 이 8번 호출해야 한다
    return HttpResponse.json(
      STYLES.map((s) => {
        const n = WORKS.filter((w) => w.styleId === s.id).length
        return {
          styleId: s.id,
          workCount: n,
          maxPairs: maxPairsFor(s.id),
          playable: n >= MIN_WORKS_TO_PLAY,
          reason: n >= MIN_WORKS_TO_PLAY ? null : `작품 ${MIN_WORKS_TO_PLAY - n}장이 더 필요합니다`,
        }
      }),
    )
  }),

  http.get(url('/play/today'), () =>
    // DAILY_REWARD_CAP = 100 T. 하루 5판 = 50쌍 = 100 T 가 상한이다
    HttpResponse.json({
      pairsDone: 30,
      tokensEarned: 60,
      dailyRewardCap: DAILY_REWARD_CAP,
      limitReached: false,
    }),
  ),

  http.post(url('/play/start'), async ({ request }) => {
    const body = (await request.json()) as {
      styleId: string
      mode: string
      targetPairs: number | null
    }
    const n = WORKS.filter((w) => w.styleId === body.styleId).length
    if (n < MIN_WORKS_TO_PLAY) {
      return HttpResponse.json(
        { code: 'NOT_ENOUGH_WORKS', message: '작품이 부족합니다', detail: { workCount: n } },
        { status: 409 },
      )
    }
    const s = createSession(body.styleId, body.mode, body.targetPairs)
    return HttpResponse.json({
      sessionId: s.sessionId,
      styleId: s.styleId,
      mode: s.mode,
      targetPairs: s.targetPairs,
      donePairs: 0,
    })
  }),

  http.get(url('/play/:sid/next'), async ({ params, request }) => {
    const s = getSession(String(params['sid']))
    if (!s) {
      return HttpResponse.json(
        { code: 'SESSION_EXPIRED', message: '세션이 만료되었습니다' },
        { status: 410 },
      )
    }
    const count = Number(new URL(request.url).searchParams.get('count') ?? 1)
    await delay(120)
    return HttpResponse.json({ pairs: drawPairs(s, Math.min(count, 5)) })
  }),

  http.post(url('/play/:sid/pick'), async ({ params, request }) => {
    const s = getSession(String(params['sid']))
    if (!s) {
      return HttpResponse.json(
        { code: 'SESSION_EXPIRED', message: '세션이 만료되었습니다' },
        { status: 410 },
      )
    }
    const body = (await request.json()) as { winnerId: string }
    s.picks.push(body.winnerId)
    return HttpResponse.json({ donePairs: s.picks.length })
  }),

  /* ── 스튜디오 ─────────────────────────────────────────── */

  http.get(url('/studio/models'), () =>
    HttpResponse.json([...STUDIO_MODELS].sort((a, b) => a.sortOrder - b.sortOrder)),
  ),

  /** 서버가 완성된 EIP-712 payload 를 내려준다. 프론트는 조립하지 않는다.
   *  블록체인 2차 회신 B-1·B-3 */
  http.post(url('/studio/generate'), async ({ request }) => {
    const b = (await request.json()) as { modelId: string; prompt: string }
    const model = STUDIO_MODELS.find((m) => m.id === b.modelId)
    if (!model) {
      return HttpResponse.json(
        { code: 'VALIDATION_ERROR', message: '없는 모델입니다' },
        { status: 400 },
      )
    }
    if (model.priceToken > mockBalance) {
      return HttpResponse.json(
        {
          code: 'INSUFFICIENT_TOKEN',
          message: '토큰이 부족합니다',
          detail: { required: model.priceToken, balance: mockBalance },
        },
        { status: 409 },
      )
    }

    // 오프체인 홀드. 잔액에서 뺀 것처럼 보인다
    mockBalance -= model.priceToken
    const job = createJob(model.priceToken, b.prompt, model.name)
    await delay(300)

    return HttpResponse.json(
      { jobId: job.jobId, holdAmount: model.priceToken, balanceAfterHold: mockBalance },
      { status: 202 },
    )
  }),

  http.get(url('/studio/jobs/:id'), ({ params }) => {
    const s = jobStatus(String(params['id']))
    if (!s) {
      return HttpResponse.json({ code: 'NOT_FOUND', message: '없는 작업입니다' }, { status: 404 })
    }
    return HttpResponse.json(s)
  }),

  // 소각 확정. 실서버는 txHash 로 영수증을 확인하고 pending 홀드를 확정 차감으로
  // 바꾼다(기술 스펙 6-3-1 의 4a). 목에서는 홀드 시점에 이미 잔액을 뺐으므로
  // 확인만 하고 같은 잔액을 돌려준다 — 두 번 빼면 화면이 어긋난다
  // 지갑 주소 연결 (Jira -219). 실서버 계약은
  // 02_Backend/docs/features/wallet-address-design.md §6 이다.
  // 성공은 204, 본문 없음. 같은 주소 재요청도 204(멱등)
  http.patch(url('/users/me/wallet'), async ({ request }) => {
    const b = (await request.json()) as { walletAddress?: string }
    const addr = b.walletAddress ?? ''

    if (!/^0x[0-9a-f]{40}$/.test(addr)) {
      return HttpResponse.json(
        { code: 'VALIDATION_ERROR', message: '지갑 주소 형식이 올바르지 않습니다' },
        { status: 400 },
      )
    }

    await delay(200)
    mockWalletAddress = addr
    return new HttpResponse(null, { status: 204 })
  }),

  http.post(url('/studio/jobs/:id/settle'), async ({ request }) => {
    const b = (await request.json()) as { txHash?: string }
    if (!b.txHash?.startsWith('0x')) {
      return HttpResponse.json(
        { code: 'VALIDATION_ERROR', message: 'txHash 가 필요합니다' },
        { status: 400 },
      )
    }
    await delay(300)
    return HttpResponse.json({ status: 'CONFIRMED', balanceAfterSpend: mockBalance })
  }),

  http.get(url('/studio/creations'), () => HttpResponse.json(studioCreations)),

  http.post(url('/studio/upload'), async () => {
    await delay(700)
    // 업로드한 그림 대신 목 작품 하나를 돌려준다. 화면 흐름만 보면 된다
    const w = WORKS[(studioCreations.length * 7 + 3) % WORKS.length]!
    return HttpResponse.json({
      workId: w.workId,
      mediumUrl: w.thumbUrl,
      width: w.width,
      height: w.height,
    })
  }),

  http.get(url('/studio/works/:id/classification'), async ({ params }) => {
    await delay(900)
    return HttpResponse.json(classify(String(params['id'])))
  }),

  http.post(url('/studio/works/:id/submit'), async ({ params }) => {
    const found = studioCreations.find((c) => c.workId === String(params['id']))
    if (found) found.submitted = true
    await delay(400)
    return HttpResponse.json({ workId: String(params['id']), submitted: true })
  }),

  http.post(url('/play/:sid/finish'), async ({ params }) => {
    const s = getSession(String(params['sid']))
    if (!s) {
      return HttpResponse.json(
        { code: 'SESSION_ALREADY_FINISHED', message: '이미 끝난 세션입니다' },
        { status: 409 },
      )
    }
    const r = finishSession(s)
    await delay(150)
    return HttpResponse.json({ ...r, tokenBalance: 1240 + r.tokensEarned, withheldReason: null })
  }),

  /* ── 인증 ─────────────────────────────────────────────── */

  http.get(url('/auth/check-id'), ({ request }) => {
    const v = new URL(request.url).searchParams.get('value') ?? ''
    const taken = ['admin', 'nightwalker', 'test'].includes(v.toLowerCase())
    return HttpResponse.json({
      available: !taken,
      reason: taken ? '이미 쓰는 아이디입니다' : null,
    })
  }),

  http.get(url('/auth/check-nickname'), ({ request }) => {
    const v = new URL(request.url).searchParams.get('value') ?? ''
    const taken = ['도시산책', '관리자'].includes(v)
    return HttpResponse.json({
      available: !taken,
      reason: taken ? '이미 쓰는 닉네임입니다' : null,
    })
  }),

  /** 소셜 로그인.
   *
   *  실서버에서는 제공자로 리다이렉트하고 콜백에서 세션이 만들어진다.
   *  목에서는 화면 흐름만 볼 수 있으면 되므로 바로 로그인 상태를 준다.
   *  BE-협의사항 참고 — 토큰은 프론트로 내려오지 않고 httpOnly 쿠키여야 한다. */
  http.post(url('/auth/oauth/:provider'), async ({ params }) => {
    const provider = String(params['provider'])
    await delay(500)
    return HttpResponse.json({
      me: {
        id: '98',
        handle: `${provider}_user`,
        nickname: provider === 'kakao' ? '카카오사용자' : '구글사용자',
        role: 'USER',
        tokenBalance: 100,
        profileImage: null,
        walletAddress: null,
      },
      grantedTokens: 100,
      isNewAccount: true,
    })
  }),

  http.post(url('/auth/signup'), async ({ request }) => {
    const b = (await request.json()) as { handle: string; nickname: string }
    await delay(300)
    return HttpResponse.json({
      me: {
        id: '99',
        handle: b.handle,
        nickname: b.nickname,
        role: 'USER',
        tokenBalance: 100,
        profileImage: null,
        walletAddress: null,
      },
      grantedTokens: 100,
    })
  }),

  http.post(url('/auth/login'), async ({ request }) => {
    const b = (await request.json()) as { handle: string; password: string }
    await delay(300)
    if (b.password !== 'password1') {
      return HttpResponse.json(
        { code: 'UNAUTHORIZED', message: '아이디 또는 비밀번호가 맞지 않습니다' },
        { status: 401 },
      )
    }
    return HttpResponse.json({ me: { ...MOCK_ME, handle: b.handle }, grantedTokens: null })
  }),

  /* ── 체험 투표 ─────────────────────────────────────────
   * 로그인 없이 돈다. 브라켓을 만들지 않고 랜덤 쌍을 준다. SC-01 */

  http.get(url('/play/demo'), () => {
    const pool = WORKS.slice(0, 20)
    const pairs = []
    for (let i = 0; i < 5; i++) {
      const a = pool[i * 2]!
      const b = pool[i * 2 + 1]!
      pairs.push({
        pairId: `demo-${i}`,
        a: { workId: a.workId, mediumUrl: a.thumbUrl, width: a.width, height: a.height },
        b: { workId: b.workId, mediumUrl: b.thumbUrl, width: b.width, height: b.height },
      })
    }
    return HttpResponse.json({ pairs })
  }),

  /* ── 랭킹 ─────────────────────────────────────────────── */

  http.get(url('/rank/works'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const style = q.get('style')
    const limit = Number(q.get('limit') ?? PAGE_SIZE)
    const cursor = Number(q.get('cursor') ?? 0)

    const rows = rankWorks(style)
    const slice = rows.slice(cursor, cursor + limit)
    const next = cursor + limit
    await delay(150)

    return HttpResponse.json({
      items: slice.map((w, i) => {
        const d = workDetail(w.workId)!
        return {
          rank: cursor + i + 1,
          workId: w.workId,
          thumbUrl: w.thumbUrl,
          width: w.width,
          height: w.height,
          rating: w.rating,
          matchCount: w.matchCount,
          winRate: d.winRate,
          creatorHandle: d.creator.handle,
          creatorNickname: d.creator.nickname,
          tier: tierOf(w.rating),
        }
      }),
      nextCursor: next < rows.length ? String(next) : null,
      hasNext: next < rows.length,
      total: rows.length,
    })
  }),

  http.get(url('/rank/users'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const rows = rankCreators(q.get('style'))
    const cursor = Number(q.get('cursor') ?? 0)
    const slice = rows.slice(cursor, cursor + PAGE_SIZE)
    await delay(150)

    return HttpResponse.json({
      items: slice.map((c, i) => ({ ...c, rank: cursor + i + 1 })),
      nextCursor: cursor + PAGE_SIZE < rows.length ? String(cursor + PAGE_SIZE) : null,
      hasNext: cursor + PAGE_SIZE < rows.length,
      total: rows.length,
    })
  }),

  /** 내 위치. **절대 순위보다 변화량을 앞에 둔다.** §7.4 */
  http.get(url('/rank/me'), async ({ request }) => {
    const style = new URL(request.url).searchParams.get('style')
    const rows = rankWorks(style)
    const mine = myWorks().filter((w) => !style || w.styleId === style)

    let best: unknown = null
    for (const w of mine) {
      const at = rows.findIndex((r) => r.workId === w.workId)
      if (at < 0) continue
      const cur = best as { rank: number } | null
      if (!cur || at + 1 < cur.rank) {
        best = {
          workId: w.workId,
          thumbUrl: w.thumbUrl,
          rank: at + 1,
          total: rows.length,
          rating: w.rating,
          // 지난주 대비. 목이라 작품 번호로 만들어낸다
          delta: (Number(w.workId) % 3) - 1 === 0 ? null : ((Number(w.workId) * 7) % 41) - 20,
        }
      }
    }

    const waiting = mine.filter((w) => w.matchCount < RANKING_THRESHOLD)
    await delay(150)

    return HttpResponse.json({
      best,
      pending: {
        works: waiting.length,
        matchesNeeded: waiting.reduce((s, w) => s + (RANKING_THRESHOLD - w.matchCount), 0),
      },
    })
  }),

  /* ── 내 작품 ──────────────────────────────────────────── */

  /* 내 작품. **여기만 번호 페이지다** — 남이 끼어들지 않는 목록이라 offset 이 안전하다.
   * 상태와 스타일로 거를 수 있다. §8.5 SC-15 */
  http.get(url('/me/works'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const tab = q.get('tab') === 'archive' ? 'archive' : 'submitted'
    // 보관함은 아직 출품 전이라 상태가 하나뿐이다. 걸러봐야 의미가 없고,
    // 다른 탭에서 걸어둔 필터가 주소에 남아 따라오면 빈 화면만 나온다
    const filter = tab === 'archive' ? 'all' : (q.get('filter') ?? 'all')
    const style = tab === 'archive' ? null : q.get('style')
    const size = Math.min(Number(q.get('size') ?? 10), 50)
    const page = Math.max(1, Number(q.get('page') ?? 1))

    // 보관함은 스튜디오에서 만들고 아직 출품하지 않은 것
    const archived = new Set(studioCreations.filter((c) => !c.submitted).map((c) => c.workId))

    const rows = myWorks()
      .filter((w) => (tab === 'archive' ? archived.has(w.workId) : !archived.has(w.workId)))
      .map((w) => {
        const d = workDetail(w.workId)!
        const i = Number(w.workId) - 1000
        // 보관함 작품은 리그에 올라간 적이 없다. 레이팅도 경기도 없어야 한다
        const kept = tab === 'archive'
        return {
          workId: w.workId,
          thumbUrl: w.thumbUrl,
          width: w.width,
          height: w.height,
          styleId: w.styleId,
          // 상태 네 가지가 다 화면에 나오게 갈라둔다
          status: kept
            ? 'approved'
            : i % 19 === 5
              ? 'review'
              : i % 31 === 7
                ? 'analyzing'
                : 'approved',
          rating: kept ? null : d.rating,
          matchCount: kept ? 0 : w.matchCount,
          styleRank: kept ? null : d.styleRank,
          isHidden: kept ? false : i % 23 === 11,
          createdAt: d.createdAt,
        }
      })
      .filter((r) => !style || r.styleId === style)
      .filter((r) => {
        switch (filter) {
          case 'ranked':
            return r.matchCount >= RANKING_THRESHOLD && !r.isHidden && r.status === 'approved'
          case 'measuring':
            return r.rating === null
          case 'review':
            return r.status !== 'approved'
          case 'hidden':
            return r.isHidden
          default:
            return true
        }
      })

    // 걸러낸 뒤 페이지가 범위를 벗어나면 마지막 페이지로 당긴다.
    // 3페이지를 보다가 필터를 걸면 빈 화면이 나오는 걸 막는다
    const last = Math.max(1, Math.ceil(rows.length / size))
    const at = Math.min(page, last)

    await delay(200)
    return HttpResponse.json({
      items: rows.slice((at - 1) * size, at * size),
      total: rows.length,
      page: at,
      size,
    })
  }),

  /** SC-16 성적 리포트. 계산은 전부 서버 몫이다 — 프론트가 경기 로그를 집계하지 않는다 */
  http.get(url('/me/works/:id/report'), async ({ params }) => {
    const r = workReport(String(params['id']))
    await delay(250)
    return r ? HttpResponse.json(r) : notFound()
  }),

  http.post(url('/me/works/:id/hidden'), async ({ request }) => {
    const b = (await request.json()) as { isHidden: boolean }
    await delay(250)
    return HttpResponse.json({ isHidden: b.isHidden })
  }),
]
