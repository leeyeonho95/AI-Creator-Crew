import { http, HttpResponse, delay } from 'msw'
import type { Me } from '@/shared/api/schema'
import { RANKING_THRESHOLD, tierOf } from '@/shared/lib/rating'
import {
  DAILY_REWARD_CAP,
  MIN_WORKS_TO_PLAY,
  MY_HANDLE,
  STUDIO_MODELS,
  STYLES,
  WORKS,
  addStyle,
  adminDashboard,
  adminStyles,
  adminUsers,
  answerPrompt,
  answerRating,
  answerThread,
  askMentor,
  classify,
  classifyFile,
  createJob,
  createSession,
  currentMonth,
  isMentorHandle,
  decideReview,
  drawPairs,
  finishSession,
  getSession,
  jobStatus,
  ledger,
  maxPairsFor,
  mentorInbox,
  mentorList,
  mentorProfile,
  mentoringThread,
  monthlyEntered,
  myMentorings,
  myProfile,
  myWorks,
  promptQuiz,
  publicProfile,
  rankCreators,
  rankMonthlyCreators,
  rankMonthlyWorks,
  rankWorks,
  rateThread,
  ratingQuiz,
  resolveStyleAppeal,
  respondToRequest,
  reviewQueue,
  sanctionUser,
  seasonLogCsv,
  seasons,
  setStyleActive,
  setThreadArchived,
  settings,
  startPromptGame,
  startRatingGame,
  studioCreations,
  workDetail,
  workReport,
} from './fixtures'
import { realGenHandlers } from './realGen'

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
/* 잔액은 한 군데서만 센다.
 *
 * 토큰 내역이 240 인데 네브바가 1,240 이면 어느 쪽을 믿어야 할지 알 수 없다.
 * 원장의 마지막 잔액에서 시작해서, 생성으로 차감되면 여기가 같이 줄어든다. */
let mockBalance = ledger[0]?.balanceAfter ?? 0

/* 로그인한 사람의 역할.
 *
 * 운영 화면(§8.10)은 관리자로 들어가야 보인다. 파일을 고쳐 다시 띄우면
 * 확인할 때마다 서버를 재시작해야 하므로 **런타임에 바꾼다.**
 * 목에만 있는 스위치다 — 목 자체가 개발 빌드에만 붙는다. */
const ROLE_KEY = 'mock:role'

/** 처음 들어왔을 때의 역할. 운영 화면을 보려면 아래 `POST /__dev/role` 로
 *  ADMIN 으로 바꾼다 — 세션 저장소에 남아서 새로고침을 넘긴다 */
const DEFAULT_ROLE: Me['role'] = 'USER'

/** 새로고침을 넘겨야 쓸모가 있다. 관리자로 바꾼 뒤 화면을 다시 그리려면
 *  어차피 한 번 새로 뜨는데, 그때 되돌아가면 영영 못 들어간다 */
function storedRole(): Me['role'] {
  try {
    const saved = globalThis.sessionStorage?.getItem(ROLE_KEY)
    return saved === 'ADMIN' || saved === 'USER' ? saved : DEFAULT_ROLE
  } catch {
    return DEFAULT_ROLE
  }
}

let mockRole: Me['role'] = storedRole()

/* 로그인 상태.
 *
 * ── 브라우저에서는 **로그아웃이 기본이다** ────────────────
 *
 * 처음 온 사람이 보는 화면이 기본이어야 한다. 전에는 주소를 치면 곧바로
 * 로그인 상태였는데, 그러면 랜딩의 「계정 만들기」도 네브바의 「로그인」도
 * 영영 안 보인다 — 실제로 못 보고 지나쳤다.
 *
 * **테스트에서는 반대로 로그인이 기본이다.** 400개가 넘는 테스트가 그 전제
 * 위에 서 있고, 로그인 흐름을 보는 테스트는 제가 알아서 로그아웃시킨다.
 * `import.meta.env.TEST` 는 vitest 가 넣어준다.
 *
 * **새로고침을 넘겨야 한다.** 모듈 변수로만 들고 있으면 목이 다시 뜨면서
 * 상태가 되돌아간다 — 로그인하고 새로고침했더니 다시 나가 있는 꼴이라,
 * 확인할 수가 없다. 새 탭에서 작품을 열어도 로그인 상태가 이어져야 하므로
 * localStorage 에 적는다. 실서비스에서는 서버의 인증 쿠키가 이 역할을 한다.
 *
 * 콘솔에서 상태를 뒤집을 수 있다.
 *
 *     localStorage.setItem('mock:loggedIn','1'); location.reload()
 *
 * (2026-09-18 전에는 지갑 없는 브라우저에서 로그아웃하면 다시 못 들어왔다 —
 *  로그인 화면이 게이트에 막혔다. 게이트를 걷어내서 이제 그냥 들어간다.)
 */
const IN_KEY = 'mock:loggedIn'

/** 테스트는 로그인, 브라우저는 로그아웃이 기본이다 */
const DEFAULT_LOGGED_OUT = !import.meta.env.TEST

function readLoggedOut() {
  try {
    const v = globalThis.localStorage?.getItem(IN_KEY)
    if (v === '1') return false
    if (v === '0') return true
    return DEFAULT_LOGGED_OUT
  } catch {
    return DEFAULT_LOGGED_OUT
  }
}

let loggedOut = readLoggedOut()

function setLoggedOut(v: boolean) {
  loggedOut = v
  try {
    // 기본값과 같아도 **적어 둔다.** 안 적으면 새로고침에 되돌아간다
    globalThis.localStorage?.setItem(IN_KEY, v ? '0' : '1')
  } catch {
    // 저장소가 막혀 있으면 현재 문서에서만 산다
  }
}

/** 목에서도 "저장 → 다시 읽기" 흐름을 재현한다. 연결 전에는 null 이다 (Jira -219) */
let mockWalletAddress: string | null = null

/** 로그인 상태를 바꿔가며 확인할 때 이 값을 손으로 고친다. */
const MOCK_ME: Me | null = {
  /* **작품의 `creator.userId` 와 같아야 한다.** `'1'` 로 두고 있었는데 목의
     작품은 전부 `creator5` 가 그린 것이라, 공개 프로필을 `userId` 로 열면
     내 프로필만 「없는 사용자」가 됐다. 목에서는 id 와 handle 이 같은 값이다 */
  id: MY_HANDLE,
  // 로그인한 사람은 MY_HANDLE 한 명이다. 네브바는 「도시산책」인데 내 프로필은
  // 「레인」이면 같은 화면 안에서 사람이 둘이 된다
  handle: MY_HANDLE,
  nickname: '레인',
  role: 'USER',
  // tokenBalance 는 넣지 않는다. 실제 서버가 안 주는 값이라, 목에만 있으면
  // 목에서는 되고 배포본에서는 안 되는 일이 생긴다 — 실제로 그랬다
  profileImage: null,
  walletAddress: null,
}

/** BE `play.max-prefetch` 와 같은 값. 한 요청에 이만큼까지만 준다 */
const MAX_PREFETCH = 3

function notFound() {
  return HttpResponse.json({ code: 'NOT_FOUND', message: '없는 작품입니다' }, { status: 404 })
}

/** 운영 API 는 권한이 없으면 **404** 다. 403 은 화면의 존재를 알려준다 */
function adminNotFound() {
  return HttpResponse.json({ code: 'NOT_FOUND', message: '없는 경로입니다' }, { status: 404 })
}

/** 이미 쓰는 닉네임. 중복 확인과 닉네임 수정이 **같은 목록을 봐야 한다** —
 *  갈라두면 확인은 통과하고 저장에서 409 가 나는 화면이 만들어진다 */
const TAKEN_NICKNAMES = new Set(['도시산책', '관리자'])
/** 서버 `NicknameAvailabilityResponse` 의 문구 그대로 */
const NICKNAME_TAKEN_REASON = '이미 사용 중인 닉네임입니다.'

/** 준비된 업로드 수. 목 workId 를 겹치지 않게 만드는 데만 쓴다 */
let pendingUploads = 0

export const handlers = [
  /* **맨 앞이어야 한다.** msw 는 먼저 걸리는 핸들러가 이긴다 — 뒤에 두면 아래
     목이 먼저 잡아서 가짜 그림이 나온다. `VITE_REAL_GEN` 이 없으면 빈 배열이라
     아무것도 달라지지 않는다 (`mocks/realGen.ts`) */
  ...realGenHandlers,

  /* 로그인 상태의 기준. MR !23 계약대로 {data} 로 감싸고 코드도 서버 이름을 쓴다.
     나머지 목은 아직 껍데기가 없는데, 클라이언트가 data 키가 있을 때만 벗기므로
     둘 다 통과한다. 여기만 실제 모양으로 둬서 껍데기 경로를 실제로 태운다 */
  http.get(url('/users/me'), () => {
    if (!MOCK_ME || loggedOut) {
      return HttpResponse.json(
        { code: 'UNAUTHENTICATED', message: '로그인이 필요합니다', traceId: 'mock', fields: [] },
        { status: 401 },
      )
    }
    return HttpResponse.json({
      /* 사진은 설정에서 읽는다. 여기 따로 들고 있으면 프로필 사진을 바꿔도
         네브바 아바타만 옛것으로 남는다 — 실서버는 한 곳에서 오는 값이다 */
      data: {
        ...MOCK_ME,
        role: mockRole,
        tokenBalance: mockBalance,
        status: 'ACTIVE',
        profileImage: settings.profileImage,
        walletAddress: mockWalletAddress,
      },
    })
  }),

  /* 닉네임 수정. **구현된 API 다**(명세 2.3). 응답은 설정이 아니라
     `/users/me` 와 같은 `CurrentUserResponse` 다 — 목도 같은 모양으로 둔다 */
  http.patch(url('/users/me'), async ({ request }) => {
    const body = (await request.json()) as { nickname?: string }
    const nickname = (body.nickname ?? '').trim()

    if (nickname.length < 2 || nickname.length > 12) {
      return HttpResponse.json(
        {
          code: 'VALIDATION_FAILED',
          message: '요청 값이 올바르지 않습니다.',
          traceId: 'mock',
          fields: [{ field: 'nickname', message: '2~12자여야 합니다.' }],
        },
        { status: 400 },
      )
    }
    if (TAKEN_NICKNAMES.has(nickname) && nickname !== settings.nickname) {
      return HttpResponse.json(
        {
          code: 'NICKNAME_ALREADY_EXISTS',
          message: NICKNAME_TAKEN_REASON,
          traceId: 'mock',
          fields: [],
        },
        { status: 409 },
      )
    }

    settings.nickname = nickname
    await delay(200)
    return HttpResponse.json({
      data: {
        id: MOCK_ME?.id ?? '1',
        nickname,
        role: mockRole,
        status: 'ACTIVE',
        walletAddress: mockWalletAddress,
      },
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
      items: slice.map(({ workId, title, thumbUrl, width, height, styleId }) => ({
        workId,
        title,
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
    /* **서버 상한과 같아야 한다.** BE 는 `play.max-prefetch: 3` 으로 자른다.
       목만 5쌍을 주면 목에서는 큐가 넉넉하고 배포본에서는 안 넘쳐서, 화면이
       목에서만 통과하는 가정을 갖게 된다 — 실제로 그래서 판이 일찍 꺼졌다 */
    return HttpResponse.json({ pairs: drawPairs(s, Math.min(count, MAX_PREFETCH)) })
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

  /* 온체인 잔액. 스튜디오의 문·비용 패널·생성 게이트가 이 값 하나를 본다.
   *
   * 실서버는 `balance` 가 체인 값이고 `held` 가 생성 중 잡아둔 합계다. 목은 홀드 시점에
   * 이미 `mockBalance` 를 빼므로 held 를 0 으로 둔다 — 두 번 빼면 화면이 어긋난다.
   *
   * `provider: 'none'` + `balance: null` 이 「지갑 미연결」이다. 그 화면을 보려면
   * 아래 두 줄을 바꾼다. 0 으로 두면 「토큰 부족」이 되어 다른 안내가 뜬다 */
  http.get(url('/tokens/balance'), () =>
    HttpResponse.json({
      data: {
        balance: mockBalance,
        held: 0,
        available: mockBalance,
        provider: 'chain',
        asOf: new Date().toISOString(),
      },
    }),
  ),

  /* ── 스튜디오 ─────────────────────────────────────────── */

  http.get(url('/studio/models'), () =>
    HttpResponse.json([...STUDIO_MODELS].sort((a, b) => a.sortOrder - b.sortOrder)),
  ),

  /* 소각 확정. 실서버는 txHash 로 영수증을 확인하고 pending 홀드를 확정 차감으로
   * 바꾼다(기술 스펙 6-3-1 의 4a). 목에서는 홀드 시점에 이미 잔액을 뺐으므로
   * 확인만 하고 같은 잔액을 돌려준다 — 두 번 빼면 화면이 어긋난다 */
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

  /* ── 작품 등록: presigned 3단계 ─────────────────────────
   *
   * **실제로 구현된 길이다**(명세 2.1 `POST /api/works`).
   * 목도 세 걸음을 그대로 밟게 둔다 — 한 번에 끝내버리면 PUT 단계에서
   * 헤더를 빠뜨려도 여기서는 통과하고 실서버에서만 깨진다.
   */
  http.post(url('/works'), async ({ request }) => {
    const body = (await request.json()) as {
      title?: string
      prompt?: string
      model?: string
      primaryStyleId?: number
      file?: { filename: string; contentType: string; sizeBytes: number }
    }

    const missing = !body.title?.trim() || !body.prompt?.trim() || !body.model?.trim()
    if (missing || body.primaryStyleId == null) {
      return HttpResponse.json(
        {
          code: 'VALIDATION_FAILED',
          message: '요청 값이 올바르지 않습니다.',
          traceId: 'mock',
          fields: [],
        },
        { status: 400 },
      )
    }
    if ((body.file?.sizeBytes ?? 0) > 10 * 1024 * 1024) {
      return HttpResponse.json(
        { code: 'FILE_TOO_LARGE', message: '파일이 큽니다.', traceId: 'mock', fields: [] },
        { status: 413 },
      )
    }
    if (!['image/png', 'image/jpeg', 'image/webp'].includes(body.file?.contentType ?? '')) {
      return HttpResponse.json(
        {
          code: 'UNSUPPORTED_IMAGE_TYPE',
          message: '지원하지 않는 형식입니다.',
          traceId: 'mock',
          fields: [],
        },
        { status: 415 },
      )
    }

    pendingUploads += 1
    const workId = String(900000 + pendingUploads)
    await delay(300)
    return HttpResponse.json({
      data: {
        workId,
        status: 'UPLOAD_PENDING',
        upload: {
          method: 'PUT',
          // 실서버는 MinIO/S3 주소다. 목은 아래 PUT 핸들러가 받는다
          url: `${window.location.origin}/mock-storage/${workId}`,
          expiresAt: new Date(Date.now() + 15 * 60 * 1000).toISOString(),
          requiredHeaders: { 'Content-Type': body.file!.contentType },
        },
      },
    })
  }),

  /* 2단계. **우리 API 가 아니다** — `/api` 밑이 아니라 저장소 주소다.
     Content-Type 을 안 붙이고 오면 실서버 서명 검증이 깨지므로 여기서도 막는다 */
  http.put(`${window.location.origin}/mock-storage/:workId`, async ({ request }) => {
    if (!request.headers.get('Content-Type')) {
      return new HttpResponse(null, { status: 403 })
    }
    await delay(400)
    return new HttpResponse(null, { status: 200 })
  }),

  /* 재발급. **새 작품을 만들지 않는다** — 같은 workId 로 URL 만 다시 준다.
     실서버는 이미 ACTIVE 인 작품에 409 `UPLOAD_ALREADY_COMPLETED` 를 준다 */
  http.post(url('/works/:workId/upload-url'), async ({ params }) => {
    const workId = String(params['workId'])
    await delay(200)
    return HttpResponse.json({
      data: {
        workId,
        status: 'UPLOAD_PENDING',
        upload: {
          method: 'PUT',
          url: `${window.location.origin}/mock-storage/${workId}`,
          expiresAt: new Date(Date.now() + 15 * 60 * 1000).toISOString(),
          requiredHeaders: { 'Content-Type': 'image/png' },
        },
      },
    })
  }),

  /* 프롬프트 구매 보고. 실서버는 체인의 hasAccess 로 확인하고 기록한다 */
  http.post(url('/works/:workId/prompt-unlock'), () => HttpResponse.json({ data: null })),

  http.post(url('/works/:workId/upload-complete'), async ({ params }) => {
    const workId = String(params['workId'])
    // 올라간 그림 대신 목 작품 하나를 돌려준다. 화면 흐름만 보면 된다
    const w = WORKS[(Number(workId) * 7 + 3) % WORKS.length]!
    await delay(400)
    return HttpResponse.json({
      data: {
        workId,
        status: 'ACTIVE',
        mediumUrl: w.thumbUrl,
        width: w.width,
        height: w.height,
      },
    })
  }),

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

  /* 파일로 올린 그림의 분류. 확인 화면이 대표 스타일을 적으려면 출품 전에 나와야 한다.

     **multipart 다.** 전에는 `{ filename, sizeBytes }` 를 JSON 으로 받았는데, 그건
     목만 보고 만든 모양이라 바이트가 없었다 — 서버가 붙어도 분류가 될 수 없었다.
     지금은 `POST /api/studio/classify` 가 파일 파트를 받아 CLIP 으로 돌린다.
     목도 같은 모양으로 받아야 화면 코드가 양쪽에서 같게 동작한다. */
  http.post(url('/studio/classify'), async ({ request }) => {
    const form = await request.formData().catch(() => null)
    const file = form?.get('file')
    if (!(file instanceof File) || file.size === 0) {
      return HttpResponse.json(
        { code: 'INVALID_IMAGE', message: '이미지를 올려주세요.' },
        { status: 400 },
      )
    }
    // 실제 모델은 1~3초다. 그 사이 화면이 「분류하는 중」을 띄우는지 목에서도 보이게 한다.
    await delay(900)
    return HttpResponse.json(classifyFile(file.name))
  }),

  /* 출품. **확인 화면이 적어 보낸 것을 받아 적는다** — 목이 몸통을 버리면
     화면에서 프롬프트를 쓰고 있어도 안 보내는 걸 눈치챌 방법이 없다.
     보관함에서 바로 낼 때는 몸통이 비어 있고, 그때는 만들 때 쓴 값을 둔다 */
  http.post(url('/studio/works/:id/submit'), async ({ params, request }) => {
    const body = (await request.json().catch(() => ({}))) as {
      prompt?: string | null
      model?: string | null
    }
    const found = studioCreations.find((c) => c.workId === String(params['id']))
    if (found) {
      found.submitted = true
      if (body.prompt) found.prompt = body.prompt
      if (body.model) found.modelName = body.model
    }
    /* **제목은 여기 안 남긴다.** 보관함 계약(`StudioCreationSchema`)에 제목이 없다 —
       그 목록은 프롬프트를 이름 대신 쓴다. 서버는 받아서 `artworks.title` 에 넣고,
       그 값은 작품 상세·갤러리에서 보인다 */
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

  /* 구현된 API 다(명세 2.3). 껍데기와 문구를 서버와 같게 둔다 */
  http.get(url('/auth/check-nickname'), ({ request }) => {
    const v = new URL(request.url).searchParams.get('value') ?? ''
    const taken = TAKEN_NICKNAMES.has(v)
    return HttpResponse.json({
      data: { available: !taken, reason: taken ? NICKNAME_TAKEN_REASON : null },
    })
  }),

  /** 소셜 로그인.
   *
   *  실서버에서는 제공자로 리다이렉트하고 콜백에서 세션이 만들어진다.
   *  목에서는 화면 흐름만 볼 수 있으면 되므로 바로 로그인 상태를 준다.
   *  BE-협의사항 참고 — 토큰은 프론트로 내려오지 않고 httpOnly 쿠키여야 한다. */
  /* OAuth 시작. 실서버는 제공자로 리다이렉트하고 콜백 뒤 우리 주소로 돌려보낸다.
     목에는 제공자가 없으므로 곧바로 로그인 상태로 만들고 성공 쿼리를 붙여 되돌린다 */
  http.get(url('/auth/:provider/login'), ({ params }) => {
    const provider = String(params['provider'])
    setLoggedOut(false)
    return new HttpResponse(null, {
      status: 302,
      headers: { Location: `/login?result=success&provider=${provider}` },
    })
  }),

  http.post(url('/auth/signup'), async ({ request }) => {
    const b = (await request.json()) as { handle: string; nickname: string }
    await delay(300)
    setLoggedOut(false)
    return HttpResponse.json({
      me: {
        id: '99',
        handle: b.handle,
        nickname: b.nickname,
        role: 'USER',
        profileImage: null,
        walletAddress: null,
      },
      /* 가입만으로는 지급할 주소가 없다. 실제 서버도 null 을 주고, 사용자가
         지갑을 연결할 때 `/ops/reward/accrued` 로 40 T 를 지급한다. */
      grantedTokens: null,
      isNewAccount: true,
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
    setLoggedOut(false)
    return HttpResponse.json({ me: { ...MOCK_ME, handle: b.handle }, grantedTokens: null })
  }),

  /* 로그아웃.
   *
   * **실서버에서는 서버가 세션 쿠키를 지운다.** 프론트가 토큰을 들고
   * 있지 않으므로 지울 것도 프론트에는 없다. 목은 로그인 상태만 끈다 */
  http.post(url('/auth/logout'), async () => {
    setLoggedOut(true)
    await delay(150)
    return new HttpResponse(null, { status: 204 })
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

  http.get(url('/rankings/works'), async ({ request }) => {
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
          title: w.title,
          thumbUrl: w.thumbUrl,
          width: w.width,
          height: w.height,
          rating: w.rating,
          matchCount: w.matchCount,
          winRate: d.winRate,
          creator: {
            userId: d.creator.userId,
            nickname: d.creator.nickname,
            isMentor: d.creator.isMentor,
          },
          tier: tierOf(w.rating),
        }
      }),
      nextCursor: next < rows.length ? String(next) : null,
      hasNext: next < rows.length,
      total: rows.length,
    })
  }),

  http.get(url('/rankings/creators'), async ({ request }) => {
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

  /* 월별. **그 달 경기만으로 1000 부터 다시 계산한 Elo** 로 줄을 세운다.
     표 수가 아니다 — 그건 2026-09-18 에 뒤집혔고 지금 규칙은 체인에 봉인돼 있다.

     `entered`(겨룬 작품 수)와 `total`(20경기를 채운 수)을 둘 다 내려준다.
     달 초에는 둘이 크게 다르고, 화면이 빈 이유를 그 차이로 가른다 */
  http.get(url('/rankings/monthly/works'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const limit = Number(q.get('limit') ?? PAGE_SIZE)
    const cursor = Number(q.get('cursor') ?? 0)

    const rows = rankMonthlyWorks(q.get('style'))
    const slice = rows.slice(cursor, cursor + limit)
    const next = cursor + limit
    await delay(150)

    return HttpResponse.json({
      ...currentMonth(),
      entered: monthlyEntered(q.get('style')),
      items: slice.map(({ work, votes, matches, rating }, i) => {
        const d = workDetail(work.workId)!
        return {
          rank: cursor + i + 1,
          workId: work.workId,
          title: work.title,
          thumbUrl: work.thumbUrl,
          width: work.width,
          height: work.height,
          rating,
          votes,
          matches,
          creator: {
            userId: d.creator.userId,
            nickname: d.creator.nickname,
            isMentor: d.creator.isMentor,
          },
        }
      }),
      nextCursor: next < rows.length ? String(next) : null,
      hasNext: next < rows.length,
      total: rows.length,
    })
  }),

  http.get(url('/rankings/monthly/creators'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const rows = rankMonthlyCreators(q.get('style'))
    const cursor = Number(q.get('cursor') ?? 0)
    const slice = rows.slice(cursor, cursor + PAGE_SIZE)
    await delay(150)

    return HttpResponse.json({
      ...currentMonth(),
      entered: monthlyEntered(q.get('style')),
      /* `handle` 을 안 보낸다. `users` 에 그 컬럼이 없어서 서버가 못 만든다 —
         목이 보내면 화면이 그걸로 링크를 걸고 실서버에서 깨진다 */
      items: slice.map((c, i) => ({
        rank: cursor + i + 1,
        creator: { userId: c.handle, nickname: c.nickname, isMentor: isMentorHandle(c.handle) },
        score: c.score,
        votes: c.votes,
        matches: c.matches,
        works: c.works,
        profileImage: c.profileImage,
        topWorkId: c.topWorkId,
        topThumbUrl: c.topThumbUrl,
      })),
      nextCursor: cursor + PAGE_SIZE < rows.length ? String(cursor + PAGE_SIZE) : null,
      hasNext: cursor + PAGE_SIZE < rows.length,
      total: rows.length,
    })
  }),

  /** 내 위치. **절대 순위보다 변화량을 앞에 둔다.** §7.4 */
  http.get(url('/rankings/me'), async ({ request }) => {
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
  http.get(url('/users/me/works'), async ({ request }) => {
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
          title: d.title,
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
  http.get(url('/users/me/works/:id/report'), async ({ params }) => {
    const r = workReport(String(params['id']))
    await delay(250)
    return r ? HttpResponse.json(r) : notFound()
  }),

  /* ── 계정 · 프로필 · 토큰 ─────────────────────────────── */

  /* ── 안목 게임 ───────────────────────────────────────
   *
   * **확정된 과거 데이터로만 출제한다.** 진행 중인 투표를 맞히는 게임이
   * 아니다 — 그렇게 만들면 사람들이 취향이 아니라 다수를 찍는다. §8.4
   *
   * 정답은 내려주지 않는다. 채점은 서버가 한다 */

  http.post(url('/game/rating/start'), async () => {
    const g = startRatingGame()
    await delay(200)
    return HttpResponse.json({ gameId: g.gameId, total: g.pairs.length })
  }),

  http.get(url('/game/rating/:id/quiz'), async ({ params }) => {
    const q = ratingQuiz(String(params['id']))
    await delay(150)
    return q
      ? HttpResponse.json(q)
      : HttpResponse.json({ code: 'NOT_FOUND', message: '끝난 게임입니다' }, { status: 404 })
  }),

  http.post(url('/game/rating/:id/answer'), async ({ params, request }) => {
    const b = (await request.json()) as { workId: string }
    const r = answerRating(String(params['id']), b.workId)
    await delay(200)
    if (!r) {
      return HttpResponse.json({ code: 'NOT_FOUND', message: '끝난 게임입니다' }, { status: 404 })
    }
    // 번 만큼 잔액이 는다. 일일 한도는 투표와 합산한다 §6.8
    mockBalance += r.earned
    return HttpResponse.json(r)
  }),

  http.post(url('/game/prompt/start'), async () => {
    const g = startPromptGame()
    await delay(200)
    // 공개된 프롬프트가 모자라면 출제가 안 된다. 화면이 다른 게임을 안내한다
    return HttpResponse.json({ gameId: g.gameId, total: g.items.length })
  }),

  http.get(url('/game/prompt/:id/quiz'), async ({ params }) => {
    const q = promptQuiz(String(params['id']))
    await delay(150)
    return q
      ? HttpResponse.json(q)
      : HttpResponse.json({ code: 'NOT_FOUND', message: '끝난 게임입니다' }, { status: 404 })
  }),

  http.post(url('/game/prompt/:id/answer'), async ({ params, request }) => {
    const b = (await request.json()) as { workId: string }
    const r = answerPrompt(String(params['id']), b.workId)
    await delay(200)
    if (!r) {
      return HttpResponse.json({ code: 'NOT_FOUND', message: '끝난 게임입니다' }, { status: 404 })
    }
    mockBalance += r.earned
    return HttpResponse.json(r)
  }),

  /* ── 투명성 검증 ─────────────────────────────────────── */

  http.get(url('/verify/seasons'), async () => {
    await delay(150)
    return HttpResponse.json(seasons())
  }),

  /** 경기 로그. **JSON 이 아니라 CSV 다** — 내려받아서 직접 돌려볼 파일이다.
   *  BE 계약 §2 의 「파일 다운로드는 envelope 대상이 아니다」에 해당한다 */
  http.get(url('/verify/:slug/:no/log'), async ({ params }) => {
    const csv = seasonLogCsv(String(params['slug']))
    await delay(300)
    if (!csv) return HttpResponse.json({ code: 'NOT_FOUND', message: '없는 시즌' }, { status: 404 })
    return new HttpResponse(csv, {
      headers: {
        'Content-Type': 'text/csv; charset=utf-8',
        'Content-Disposition': `attachment; filename="${String(params['slug'])}-season${String(params['no'])}.csv"`,
      },
    })
  }),

  http.get(url('/users/me/profile'), async () => {
    await delay(180)
    return HttpResponse.json({
      ...myProfile(),
      tokenBalance: mockBalance,
      profileImage: settings.profileImage,
    })
  }),

  /** SC-25 공개 프로필. **로그인 없이 열린다** — 밖에 보내는 포트폴리오다 */
  http.get(url('/users/:userId'), async ({ params }) => {
    const p = publicProfile(String(params['userId']))
    await delay(180)
    return p
      ? HttpResponse.json(p)
      : HttpResponse.json({ code: 'NOT_FOUND', message: '없는 사용자입니다' }, { status: 404 })
  }),

  /** SC-26 토큰 내역. 내 작품과 같은 번호 쪽이다 */
  http.get(url('/users/me/wallet'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const reason = q.get('reason')
    const size = Math.min(Number(q.get('size') ?? 10), 50)
    const page = Math.max(1, Number(q.get('page') ?? 1))

    const rows = reason ? ledger.filter((r) => r.reason === reason) : ledger
    const last = Math.max(1, Math.ceil(rows.length / size))
    const at = Math.min(page, last)

    await delay(180)
    return HttpResponse.json({
      balance: mockBalance,
      earned: ledger.filter((r) => r.amount > 0).reduce((n, r) => n + r.amount, 0),
      spent: ledger.filter((r) => r.amount < 0).reduce((n, r) => n - r.amount, 0),
      walletAddress: '0x8f2a19c4b7e35d016a4f9c2e8b1d7053ac6e4f92',
      items: rows.slice((at - 1) * size, at * size),
      total: rows.length,
      page: at,
      size,
    })
  }),

  http.get(url('/users/me/settings'), async () => {
    await delay(150)
    return HttpResponse.json(settings)
  }),

  http.patch(url('/users/me/settings'), async ({ request }) => {
    const body = (await request.json()) as Record<string, unknown>
    // 목이라 얕게 덮는다. 중첩 객체는 통째로 받는다
    Object.assign(settings, body)
    await delay(250)
    return HttpResponse.json(settings)
  }),

  /* 프로필 사진. 고른 파일을 그대로 data URI 로 돌려준다 —
     저장소가 없는 목에서도 **올린 사진이 실제로 화면에 붙는 것**까지 봐야
     한다. 주소만 가짜로 주면 「올라갔다」는 글자만 보고 끝난다 */
  http.post(url('/users/me/profile-image'), async ({ request }) => {
    const form = await request.formData()
    const file = form.get('file')

    if (file instanceof File) {
      const buf = await file.arrayBuffer()
      let bin = ''
      const bytes = new Uint8Array(buf)
      for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]!)
      settings.profileImage = `data:${file.type};base64,${btoa(bin)}`
    }

    await delay(400)
    return HttpResponse.json(settings)
  }),

  /* 지우기. **설정 PATCH 가 아니다** - 거기서 null 은 「안 바꾼다」라서
     「비운다」를 표현할 수 없다(서버도 같은 이유로 제 엔드포인트를 뒀다) */
  http.delete(url('/users/me/profile-image'), async () => {
    settings.profileImage = null
    await delay(250)
    return HttpResponse.json(settings)
  }),

  http.post(url('/users/me/works/:id/hidden'), async ({ request }) => {
    const b = (await request.json()) as { isHidden: boolean }
    await delay(250)
    return HttpResponse.json({ isHidden: b.isHidden })
  }),

  /* 작품 메타데이터 수정. 서버 `MyArtworkService.updateWork` 와 같은 규칙으로 답한다.
   *
   * **해시태그를 정규화해서 돌려준다.** 서버가 `#새벽 ` → `새벽` 로 깎으므로
   * 보낸 문자열을 그대로 반사하면 목에서만 되는 화면이 된다 — 실서버에 붙는 순간
   * 저장된 코드와 화면이 어긋난다. */
  http.patch(url('/users/me/works/:id'), async ({ params, request }) => {
    const b = (await request.json()) as {
      description?: string
      hashtags?: string[]
      promptVisibility?: 'PUBLIC' | 'FOR_SALE' | 'PRIVATE'
      promptPriceRaw?: string
    }
    if (
      b.description === undefined &&
      b.hashtags === undefined &&
      b.promptVisibility === undefined &&
      !b.promptPriceRaw
    ) {
      return HttpResponse.json(
        { code: 'INVALID_REQUEST', message: '고칠 항목이 하나도 없습니다.' },
        { status: 400 },
      )
    }
    if (b.promptVisibility === 'FOR_SALE' && !/^[1-9][0-9]*$/.test(b.promptPriceRaw ?? '')) {
      return HttpResponse.json(
        { code: 'INVALID_REQUEST', message: '판매 Prompt 가격은 양의 정수여야 합니다.' },
        { status: 400 },
      )
    }
    await delay(300)
    return HttpResponse.json({
      workId: String(params['id']),
      description: b.description === undefined ? null : b.description.trim() || null,
      hashtags: (b.hashtags ?? []).map((t) =>
        t.trim().replace(/^#/, '').replace(/\s+/g, '').toLowerCase(),
      ),
      promptVisibility: b.promptVisibility?.toLowerCase() ?? null,
      promptPrice: b.promptVisibility === 'FOR_SALE' ? (b.promptPriceRaw ?? null) : null,
    })
  }),

  /* ── 멘토링 ──────────────────────────────────────────── */

  http.get(url('/mentors'), async ({ request }) => {
    const q = new URL(request.url).searchParams
    const sort = q.get('sort')
    await delay(200)
    return HttpResponse.json(mentorList(q.get('style'), sort === 'response' ? sort : 'rating'))
  }),

  http.get(url('/mentors/:userId'), async ({ params }) => {
    const p = mentorProfile(String(params['userId']))
    await delay(200)
    return p
      ? HttpResponse.json(p)
      : HttpResponse.json({ code: 'NOT_FOUND', message: '멘토가 아닙니다' }, { status: 404 })
  }),

  /* 요청하면 토큰을 **예치**한다. 멘토에게 바로 가지 않는다 —
     답변이 끝나야 넘어가고, 거절이나 72시간 초과면 돌아온다. SC-20 */
  http.post(url('/mentorings'), async ({ request }) => {
    const b = (await request.json()) as {
      mentorId: string
      workId: string | null
      question: string
      styleId: string
    }

    const mentor = mentorProfile(b.mentorId)
    if (!mentor) {
      return HttpResponse.json({ code: 'NOT_FOUND', message: '멘토가 아닙니다' }, { status: 404 })
    }
    if (mentor.price > mockBalance) {
      return HttpResponse.json(
        {
          code: 'INSUFFICIENT_TOKEN',
          message: '토큰이 모자랍니다',
          detail: { required: mentor.price, balance: mockBalance },
        },
        { status: 402 },
      )
    }

    const r = askMentor(b)
    mockBalance -= r.escrowed
    await delay(300)
    return HttpResponse.json({ ...r, balanceAfter: mockBalance })
  }),

  http.get(url('/mentorings/inbox'), async () => {
    await delay(200)
    return HttpResponse.json(mentorInbox())
  }),

  http.get(url('/mentorings/mine'), async () => {
    await delay(200)
    return HttpResponse.json({ items: myMentorings() })
  }),

  http.get(url('/mentorings/:id'), async ({ params }) => {
    const t = mentoringThread(String(params['id']))
    await delay(200)
    return t
      ? HttpResponse.json(t)
      : HttpResponse.json({ code: 'NOT_FOUND', message: '없는 대화입니다' }, { status: 404 })
  }),

  http.post(url('/mentorings/:id/respond'), async ({ params, request }) => {
    const b = (await request.json()) as { accept: boolean }
    const t = respondToRequest(String(params['id']), b.accept)
    await delay(250)
    if (!t) {
      return HttpResponse.json(
        { code: 'MENTORING_EXPIRED', message: '이미 처리된 요청입니다' },
        { status: 409 },
      )
    }
    // 거절하면 예치가 요청자에게 바로 돌아간다. 여기서는 남의 지갑이라 잔액이 안 변한다
    return HttpResponse.json(t)
  }),

  http.post(url('/mentorings/:id/answer'), async ({ params, request }) => {
    const b = (await request.json()) as { text: string }
    const t = answerThread(String(params['id']), b.text)
    await delay(300)
    if (!t) {
      return HttpResponse.json(
        { code: 'MENTORING_EXPIRED', message: '답변할 수 없는 상태입니다' },
        { status: 409 },
      )
    }
    // 답변이 끝나면 예치가 멘토에게 넘어온다
    mockBalance += t.price
    return HttpResponse.json(t)
  }),

  http.post(url('/mentorings/:id/rate'), async ({ params, request }) => {
    const b = (await request.json()) as { helpful: boolean }
    const t = rateThread(String(params['id']), b.helpful)
    await delay(200)
    return t
      ? HttpResponse.json(t)
      : HttpResponse.json({ code: 'NOT_FOUND', message: '평가할 수 없습니다' }, { status: 409 })
  }),

  http.post(url('/mentorings/:id/archive'), async ({ params, request }) => {
    const b = (await request.json()) as { archived: boolean }
    const t = setThreadArchived(String(params['id']), b.archived)
    await delay(250)
    return t
      ? HttpResponse.json(t)
      : HttpResponse.json({ code: 'NOT_FOUND', message: '바꿀 수 없습니다' }, { status: 409 })
  }),

  /** 목 전용 역할 전환. 운영 화면을 확인할 때 쓴다 */
  http.post(url('/__dev/role'), async ({ request }) => {
    const b = (await request.json()) as { role: Me['role'] }
    mockRole = b.role === 'ADMIN' ? 'ADMIN' : 'USER'
    try {
      globalThis.sessionStorage?.setItem(ROLE_KEY, mockRole)
    } catch {
      // 세션 저장소가 막힌 환경이면 이번 세션에만 산다
    }
    return HttpResponse.json({ role: mockRole })
  }),

  /* ── 운영 ────────────────────────────────────────────
   *
   * **권한 없으면 404 다. 403 이 아니다.** 403 은 「그 화면이 존재한다」를
   * 알려준다. 운영 화면의 목록이 노출될 이유가 없다. BE 협의 F-2 */

  http.get(url('/admin/dashboard'), async () => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    await delay(250)
    return HttpResponse.json(adminDashboard())
  }),

  http.get(url('/admin/works'), async ({ request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const tab = new URL(request.url).searchParams.get('tab')
    await delay(200)
    return HttpResponse.json(reviewQueue(tab === 'appeal' || tab === 'done' ? tab : 'pending'))
  }),

  http.post(url('/admin/works/:id/decide'), async ({ params, request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const b = (await request.json()) as {
      approved: boolean
      reason: string | null
      note: string
    }

    const r = decideReview(
      String(params['id']),
      b.approved,
      (b.reason ?? null) as never,
      b.note ?? '',
    )
    await delay(250)

    // 반려에 사유가 없으면 거절한다. 화면이 막고 있어도 서버가 다시 막는다
    return r
      ? HttpResponse.json(r)
      : HttpResponse.json(
          { code: 'VALIDATION_ERROR', message: '반려 사유가 필요합니다' },
          { status: 400 },
        )
  }),

  http.get(url('/admin/users'), async ({ request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const q = new URL(request.url).searchParams
    const f = q.get('filter')
    await delay(200)
    return HttpResponse.json(
      adminUsers(
        q.get('q') ?? '',
        f === 'review' || f === 'blocked' || f === 'suspended' ? f : 'all',
      ),
    )
  }),

  /* 제재는 앞으로를 막는 것이다.
   **집계를 고치는 엔드포인트는 없다.** 컨트랙트에 함수가 없다 */
  http.post(url('/admin/users/:handle/sanction'), async ({ params, request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const b = (await request.json()) as { status: string }
    const u = sanctionUser(String(params['handle']), b.status as never)
    await delay(250)
    return u ? HttpResponse.json(u) : adminNotFound()
  }),

  http.get(url('/admin/styles'), async () => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    await delay(200)
    return HttpResponse.json(adminStyles())
  }),

  http.post(url('/admin/styles/:id/active'), async ({ params, request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const b = (await request.json()) as { isActive: boolean }
    const s = setStyleActive(String(params['id']), b.isActive)
    await delay(250)
    return s ? HttpResponse.json(s) : adminNotFound()
  }),

  http.post(url('/admin/styles'), async ({ request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const b = (await request.json()) as { name: string }
    await delay(300)
    return HttpResponse.json(addStyle(b.name))
  }),

  http.post(url('/admin/style-appeals/:id'), async ({ params, request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const b = (await request.json()) as { accept: boolean }
    const r = resolveStyleAppeal(String(params['id']), b.accept)
    await delay(250)
    return r ? HttpResponse.json(r) : adminNotFound()
  }),

  /* 보상 청구 운영(결정 #33). 실패 두 건과 보내는 중 한 건을 둔다.
     다시 보내면 PENDING 으로 옮긴다 — 실서버는 재전송 worker 가 같은 청구 번호로 보낸다 */
  http.get(url('/admin/rewards'), async ({ request }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const q = new URL(request.url).searchParams
    const kind = (q.get('kind') ?? 'session').toUpperCase()
    const status = q.get('status') ?? 'FAILED'
    const items = mockRewardClaims.filter((c) => c.kind === kind && c.status === status)
    await delay(150)
    return HttpResponse.json({ items, total: items.length })
  }),

  http.post(url('/admin/rewards/:kind/:claimId/retry'), async ({ params }) => {
    if (mockRole !== 'ADMIN') return adminNotFound()
    const claim = mockRewardClaims.find(
      (c) =>
        c.kind === String(params['kind']).toUpperCase() && c.claimId === Number(params['claimId']),
    )
    await delay(200)
    if (!claim) return adminNotFound()
    if (claim.status !== 'FAILED') {
      return HttpResponse.json(
        { code: 'CONFLICT', message: '실패한 청구만 다시 보낼 수 있습니다.', fields: [] },
        { status: 409 },
      )
    }
    claim.status = 'PENDING'
    return HttpResponse.json({ claimId: claim.claimId, result: 'REQUEUED', blockchainStatus: null })
  }),
]

const mockRewardClaims: {
  kind: string
  claimId: number
  userId: number
  amount: number
  attempts: number
  lastError: string | null
  closedAt: string | null
  status: string
}[] = [
  {
    kind: 'SESSION',
    claimId: 9001,
    userId: 42,
    amount: 20,
    attempts: 30,
    lastError: 'RETRY_EXHAUSTED: EXTERNAL_SERVICE_UNAVAILABLE',
    closedAt: '2026-09-24T03:10:00Z',
    status: 'FAILED',
  },
  {
    kind: 'SESSION',
    claimId: 9002,
    userId: 43,
    amount: 10,
    attempts: 1,
    lastError: 'VALIDATION_FAILED',
    closedAt: '2026-09-24T04:00:00Z',
    status: 'FAILED',
  },
  {
    kind: 'GAME',
    claimId: 7001,
    userId: 42,
    amount: 5,
    attempts: 2,
    lastError: null,
    closedAt: null,
    status: 'PENDING',
  },
]
