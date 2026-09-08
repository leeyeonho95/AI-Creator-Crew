import { z } from 'zod'

/* 응답 스키마.
 *
 * BE 가 확정될 때까지는 이게 계약서 역할을 한다.
 * 실제 응답이 달라지면 client.ts 가 콘솔에 어긋난 필드를 찍는다.
 *
 * 필드 근거는 docs/design/BE-협의사항.md §2-1 노출표 참조.
 */

export const RoleSchema = z.enum(['USER', 'ADMIN'])
export type Role = z.infer<typeof RoleSchema>

export const TierSchema = z.enum(['BRONZE', 'SILVER', 'GOLD', 'PLATINUM', 'DIAMOND'])

/** GET /api/me */
export const MeSchema = z.object({
  id: z.string(),
  handle: z.string(),
  nickname: z.string(),
  role: RoleSchema,
  tokenBalance: z.number(),
  profileImage: z.string().nullable(),
  walletAddress: z.string().nullable(),
})
export type Me = z.infer<typeof MeSchema>

/** 갤러리 목록의 카드 한 장.
 *  창작자와 레이팅이 없다. 카드에 안 그리므로 응답에서도 뺀다. §2-1 */
export const WorkCardSchema = z.object({
  workId: z.string(),
  thumbUrl: z.string(),
  width: z.number(),
  height: z.number(),
  styleId: z.string(),
})
export type WorkCard = z.infer<typeof WorkCardSchema>

/** 투표 중에 내려오는 작품. 넷뿐이다. §7.1 블라인드 */
export const BlindWorkSchema = z.object({
  workId: z.string(),
  mediumUrl: z.string(),
  width: z.number(),
  height: z.number(),
})
export type BlindWork = z.infer<typeof BlindWorkSchema>

/** 프롬프트 공개 정책. 판매 중이면 값 대신 가격만 온다. */
export const PromptSchema = z.discriminatedUnion('visibility', [
  z.object({ visibility: z.literal('public'), text: z.string(), model: z.string().nullable() }),
  z.object({ visibility: z.literal('for_sale'), price: z.number() }),
  z.object({ visibility: z.literal('private') }),
])
export type Prompt = z.infer<typeof PromptSchema>

/** GET /api/works/:id */
export const WorkDetailSchema = z.object({
  workId: z.string(),
  mediumUrl: z.string(),
  originalUrl: z.string().nullable(),
  width: z.number(),
  height: z.number(),

  creator: z.object({
    handle: z.string(),
    nickname: z.string(),
    profileImage: z.string().nullable(),
    tier: TierSchema.nullable(),
    isMentor: z.boolean(),
  }),

  styleId: z.string(),
  /** 최대 2개. 표시용이고 레이팅은 대표 스타일에만 쌓인다. WRK-06 */
  subStyleIds: z.array(z.string()).max(2),
  hashtags: z.array(z.string()),
  description: z.string().nullable(),

  /** 경기 10회 미만이면 rating 이 null 이다. 서버가 안 내려준다 */
  rating: z.number().nullable(),
  matchCount: z.number(),
  winRate: z.number().nullable(),
  styleRank: z.number().nullable(),

  prompt: PromptSchema,

  /** 검수 상태. 숨김은 여기 안 들어간다 — 직교하는 개념이라 따로 뺀다.
   *  블록체인 스펙 v8 §3-3 */
  status: z.enum(['pending', 'approved', 'rejected', 'review_needed']),
  /** 창작자가 숨긴 작품. 리그에서 빠지되 경기 기록은 남는다. WRK-12 */
  isHidden: z.boolean(),

  /** 본인 작품이면 편집·숨김이 열린다 */
  isMine: z.boolean(),
  createdAt: z.string(),
})
export type WorkDetail = z.infer<typeof WorkDetailSchema>

/** 커서 페이지네이션. 모든 목록이 이 모양이다. §2-4 */
export function pageOf<T extends z.ZodTypeAny>(item: T) {
  return z.object({
    items: z.array(item),
    nextCursor: z.string().nullable(),
    hasNext: z.boolean(),
    /** 검색바 우측에 상시 표시한다. SC-04 */
    total: z.number(),
  })
}

export const WorkPageSchema = pageOf(WorkCardSchema)
export type WorkPage = z.infer<typeof WorkPageSchema>

export const StyleSchema = z.object({
  id: z.string(),
  name: z.string(),
  slug: z.string(),
  // color 는 없다. 스타일을 색으로 구분하지 않는다. 명세 §7.3
  sortOrder: z.number(),
  isActive: z.boolean(),
  workCount: z.number(),
})
export type Style = z.infer<typeof StyleSchema>
export const StyleListSchema = z.array(StyleSchema)

/** GET /api/tags/suggest?with=밤,도시
 *  현재 선택된 태그와 **함께 쓰인** 태그를 빈도순으로. SC-04 */
export const TagSuggestionSchema = z.object({ tag: z.string(), count: z.number() })
export const TagSuggestionListSchema = z.array(TagSuggestionSchema)
export type TagSuggestion = z.infer<typeof TagSuggestionSchema>

/* ── 투표 ─────────────────────────────────────────────────────
 *
 * 블라인드가 여기 걸려 있다. next 응답에는 workId·mediumUrl·width·height 넷뿐이다.
 * 창작자·레이팅·티어·해시태그·프롬프트는 **응답에 없어야 한다.** §7.1
 */

export const PlayModeSchema = z.enum(['recommended', 'recent', 'top'])
export type PlayMode = z.infer<typeof PlayModeSchema>

/** GET /api/play/availability — 스타일 8종을 한 번에. BE 협의 §2-10 */
export const AvailabilitySchema = z.array(
  z.object({
    styleId: z.string(),
    workCount: z.number(),
    /** 이 스타일로 만들 수 있는 최대 쌍 수.
     *  한 작품은 세션에 한 번만 나오므로 작품 수의 절반이다.
     *  횟수 선택지를 이 값으로 막는다 — 20쌍을 골랐는데 15쌍에서 끝나면 속은 기분이 든다 */
    maxPairs: z.number(),
    playable: z.boolean(),
    /** playable 이 false 일 때만. 「작품 3장 · 8장부터 열립니다」 */
    reason: z.string().nullable(),
  }),
)
export type Availability = z.infer<typeof AvailabilitySchema>

/** GET /api/play/today — 오늘 현황. SC-06
 *
 *  한도를 **토큰 하나로** 센다. 투표와 안목 게임을 합산한다.
 *  화면은 각자 편한 단위(쌍·세트)로 표시하고 한도만 토큰으로 본다.
 *  「판·세트·쌍」 단위 논쟁이 이걸로 끝났다. 블록체인 스펙 v8 §0 */
export const TodayStatSchema = z.object({
  pairsDone: z.number(),
  /** 오늘 받은 토큰. 투표 + 게임 합산 */
  tokensEarned: z.number(),
  /** DAILY_REWARD_CAP = 100 T */
  dailyRewardCap: z.number(),
  limitReached: z.boolean(),
})

/** POST /api/play/start */
export const PlaySessionSchema = z.object({
  sessionId: z.string(),
  styleId: z.string(),
  mode: PlayModeSchema,
  /** null 이면 「계속」 */
  targetPairs: z.number().nullable(),
  donePairs: z.number(),
})
export type PlaySession = z.infer<typeof PlaySessionSchema>

export const PairSchema = z.object({
  pairId: z.string(),
  a: BlindWorkSchema,
  b: BlindWorkSchema,
})
export type Pair = z.infer<typeof PairSchema>

/** GET /api/play/:sid/next?count=3 — 왕복 대기를 없애려고 여러 쌍을 한 번에 받는다 */
export const PairBatchSchema = z.object({ pairs: z.array(PairSchema) })

/** POST /api/play/:sid/finish — 여기서 처음 창작자가 공개된다. SC-08 */
export const PlayResultSchema = z.object({
  pairsDone: z.number(),
  tokensEarned: z.number(),
  tokenBalance: z.number(),
  /** 어뷰징 판정 등으로 지급이 안 된 경우의 사유. 비난하지 않는 문구 */
  withheldReason: z.string().nullable(),
  picked: z.array(
    z.object({
      workId: z.string(),
      thumbUrl: z.string(),
      width: z.number(),
      height: z.number(),
      creatorHandle: z.string(),
      creatorNickname: z.string(),
      creatorIsMentor: z.boolean(),
      rating: z.number().nullable(),
    }),
  ),
})
export type PlayResult = z.infer<typeof PlayResultSchema>

/* ── 인증 ─────────────────────────────────────────────────── */

export const AvailabilityCheckSchema = z.object({
  available: z.boolean(),
  /** 쓸 수 없을 때의 이유. 「이미 쓰는 아이디입니다」 */
  reason: z.string().nullable(),
})

/** POST /api/auth/signup · /api/auth/login — 둘 다 가입/로그인 직후 상태를 준다 */
export const AuthResultSchema = z.object({
  me: MeSchema,
  /** 가입 보상. 로그인이면 null */
  grantedTokens: z.number().nullable(),
  /** 소셜에서 방금 계정이 만들어졌는지. 소셜은 로그인과 가입을 구분하지 않아서
   *  서버만 알 수 있다. 첫 진입이면 안내를 다르게 해야 한다 */
  isNewAccount: z.boolean().default(false),
})
export type AuthResult = z.infer<typeof AuthResultSchema>

/** 붙일 소셜 제공자. 늘어나면 여기만 고친다 */
export const OAuthProviderSchema = z.enum(['google', 'kakao'])
export type OAuthProvider = z.infer<typeof OAuthProviderSchema>

/* ── 랭킹 (미리보기용 최소 형태) ─────────────────────────────
 * 188 에서 확장한다. 랜딩이 상위 5작을 보여줘야 해서 먼저 만든다. */

export const RankRowSchema = z.object({
  rank: z.number(),
  workId: z.string(),
  thumbUrl: z.string(),
  width: z.number(),
  height: z.number(),
  rating: z.number(),
  matchCount: z.number(),
  creatorNickname: z.string(),
  tier: TierSchema,
})
export const RankPageSchema = pageOf(RankRowSchema)
export type RankRow = z.infer<typeof RankRowSchema>
