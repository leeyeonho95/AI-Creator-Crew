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

/* ── 스튜디오 ─────────────────────────────────────────────────
 *
 * 작품이 들어오는 유일한 입구다. 만들기와 올리기가 분류 확인에서 합류한다. §8.5
 *
 * 🟡 아래 값들은 BE 답을 기다린다. BE-협의사항 ★스튜디오 E~J 참조.
 *    목이 내려주는 단가·규격은 잠정값이다.
 */

/** 생성 비율. 모델이 지원하는 것만 고를 수 있어야 한다 — BE 협의 F */
export const AspectSchema = z.enum(['1:1', '4:5', '3:2', '16:9', '9:16'])
export type Aspect = z.infer<typeof AspectSchema>

export const ResolutionSchema = z.union([z.literal(1024), z.literal(1536), z.literal(2048)])
export type Resolution = z.infer<typeof ResolutionSchema>

/** GET /api/studio/models
 *
 *  **이름과 단가만 보여준다.** 설명을 안 붙인다 — 아는 사람은 이름만으로 알고,
 *  모르는 사람은 한 줄 설명으로 어차피 판단 못 한다. SC-12 */
export const StudioModelSchema = z.object({
  id: z.string(),
  name: z.string(),
  priceToken: z.number(),
  sortOrder: z.number(),
  isActive: z.boolean(),
  /** 이 모델이 지원하는 비율·해상도. 지원 안 하는 조합을 고르면 생성이 실패한다 */
  aspects: z.array(AspectSchema),
  resolutions: z.array(ResolutionSchema),
})
export type StudioModel = z.infer<typeof StudioModelSchema>
export const StudioModelListSchema = z.array(StudioModelSchema)

/** 지갑 서명이 필요한 행위.
 *
 *  **쓰는 것만 서명한다.** 버는 쪽(세션 보상)은 오라클이 대신 호출하므로
 *  유저 서명이 없다 — 10쌍마다 팝업이 뜨면 투표가 안 굴러간다.
 *  블록체인 2차 회신 B-2 */
export const ChainActionSchema = z.enum(['STUDIO_GENERATE', 'MENTORING_ESCROW', 'PROMPT_PURCHASE'])
export type ChainAction = z.infer<typeof ChainActionSchema>

/** GET /api/chain/sign-payload?action=…&amount=…
 *
 *  **domain·types·nonce 를 프론트가 조립하지 않는다.** 필드 하나만 어긋나도
 *  서명 검증이 실패하고 원인을 찾기 어렵다. 서버가 완성본을 내려준다.
 *  받은 그대로 `signTypedData` 에 넘긴다. 블록체인 2차 회신 B-1·B-3 */
export const SignPayloadSchema = z.object({
  domain: z.object({
    name: z.string(),
    version: z.string(),
    chainId: z.number(),
    /** 행위마다 다르다 — 차감은 CrewToken, 멘토링은 MentoringEscrow */
    verifyingContract: z.string(),
  }),
  types: z.record(z.string(), z.array(z.object({ name: z.string(), type: z.string() }))),
  primaryType: z.string(),
  message: z.record(z.string(), z.unknown()),
})
export type SignPayload = z.infer<typeof SignPayloadSchema>

/** POST /api/chain/relay — 항상 Spring 으로. Node 로 직접 보내지 않는다.
 *
 *  **즉시 확정이 아니다.** `TX_PENDING` 이 먼저 오고 블록에 들어가면 바뀐다
 *  (Sepolia 약 12초). 화면은 낙관적으로 반영하고 나중에 정정한다. */
export const RelayAckSchema = z.object({
  status: z.enum(['TX_PENDING', 'CONFIRMED', 'FAILED']),
  txHash: z.string().nullable(),
})

/** POST /api/studio/generate → 202 */
export const GenerateAckSchema = z.object({
  jobId: z.string(),
  /** 서버가 잡아둔 금액. 프론트가 빼서 계산하지 않는다 —
   *  다른 탭에서 동시에 쓰면 어긋난다. BE 협의 ★스튜디오 E-1 */
  holdAmount: z.number(),
  balanceAfterHold: z.number(),
})

/** POST /api/studio/jobs/:id/settle — 소각 트랜잭션 보고 후의 확정 결과.
 *
 *  **즉시 확정이 아닐 수 있다.** 서버가 영수증을 기다리는 동안 `PENDING` 이 온다.
 *  화면은 낙관적으로 넘어가고 잔액은 서버 값으로 정정한다. */
export const SettleAckSchema = z.object({
  status: z.enum(['CONFIRMED', 'PENDING']),
  balanceAfterSpend: z.number().nullable(),
})

/** GET /api/studio/jobs/:id — 2초 간격 폴링, 120초 상한. BE 협의 2-12 */
export const GenerateJobSchema = z.discriminatedUnion('status', [
  z.object({ status: z.literal('running'), progress: z.number(), etaSec: z.number().nullable() }),
  z.object({
    status: z.literal('done'),
    workId: z.string(),
    mediumUrl: z.string(),
    width: z.number(),
    height: z.number(),
  }),
  z.object({
    status: z.literal('failed'),
    code: z.string(),
    /** 사용자가 제일 먼저 묻는 게 이거다 */
    refunded: z.boolean(),
  }),
])
export type GenerateJob = z.infer<typeof GenerateJobSchema>

/** 스튜디오에서 만들었지만 아직 출품하지 않은 것 포함. SC-13 「오늘 만든 것」 */
export const StudioCreationSchema = z.object({
  workId: z.string(),
  mediumUrl: z.string(),
  width: z.number(),
  height: z.number(),
  prompt: z.string(),
  modelName: z.string(),
  createdAt: z.string(),
  /** 출품했는지. 만든 걸 전부 리그에 올리게 강제하면 실험을 안 하게 된다 */
  submitted: z.boolean(),
})
export type StudioCreation = z.infer<typeof StudioCreationSchema>
export const StudioCreationListSchema = z.array(StudioCreationSchema)

/** GET /api/studio/works/:id/classification — SC-14
 *
 *  확신도 임계값은 **서버가 판단한다.** 낮으면 `candidates` 를 채워 보낸다.
 *  프론트가 숫자를 들고 있으면 모델이 바뀔 때 양쪽을 고쳐야 한다.
 *  BE 협의 ★스튜디오 G-1 */
export const ClassificationSchema = z.object({
  /** null 이면 **AI 가 판단하지 못한 것**이다. 이때는 사용자가 직접 고르고
   *  그 선택은 변경 횟수를 소모하지 않는다. 명세 §8.5 엣지 */
  primary: z.object({ styleId: z.string(), confidence: z.number() }).nullable(),
  /** 확신도가 낮을 때만. 비어 있으면 서버가 확신한 것이다 */
  candidates: z.array(z.object({ styleId: z.string(), confidence: z.number() })),
  secondary: z.array(z.string()),
  tags: z.array(z.string()),
  safety: z.object({
    verdict: z.enum(['pass', 'review', 'block']),
    reason: z.string().nullable(),
  }),
  /** 대표 스타일은 1회만 바꿀 수 있다. 무제한이면 레이팅 세탁에 쓰인다. §8.5 */
  styleChangeLeft: z.number(),
})
export type Classification = z.infer<typeof ClassificationSchema>

/** POST /api/studio/upload → 업로드 직후. 분류는 아직 안 끝났다 */
export const UploadAckSchema = z.object({
  workId: z.string(),
  mediumUrl: z.string(),
  width: z.number(),
  height: z.number(),
})

/* ── 랭킹 · 내 작품 ───────────────────────────────────────────
 *
 * **기본 단위는 작품이다.** 레이팅이 작품마다 쌓이므로 순위도 작품으로 나오는
 * 게 맞다. 창작자 순위는 그것을 집계한 파생 지표라 탭으로 분리한다. SC-17
 */

/** 작품 랭킹 한 줄. 랜딩의 상위 5작도 이걸 쓴다.
 *
 *  **승률은 정렬 기준이 아니다.** 3전 3승이 100% 로 1등이 되면 안 된다.
 *  참고용으로만 보여준다. SC-17 */
export const RankRowSchema = z.object({
  rank: z.number(),
  workId: z.string(),
  thumbUrl: z.string(),
  width: z.number(),
  height: z.number(),
  rating: z.number(),
  matchCount: z.number(),
  winRate: z.number().nullable(),
  creatorHandle: z.string(),
  creatorNickname: z.string(),
  tier: TierSchema,
})
export const RankPageSchema = pageOf(RankRowSchema)
export type RankRow = z.infer<typeof RankRowSchema>

/** 창작자 랭킹.
 *
 *  점수는 **상위 3개 작품 레이팅의 평균**이다. §6.4
 *  전체 평균이면 실험작을 올릴 때마다 깎여서 아무도 안 올린다.
 *  최고 1개면 운으로 하나 잘 나온 사람이 위로 온다. */
export const CreatorRankRowSchema = z.object({
  rank: z.number(),
  handle: z.string(),
  nickname: z.string(),
  /** 상위 3개 평균 */
  score: z.number(),
  tier: TierSchema,
  /** 집계에 들어간 작품 수 (20경기 이상인 것만) */
  countedWorks: z.number(),
  /** 대표작 썸네일 */
  topWorkId: z.string(),
  topThumbUrl: z.string(),
})
export const CreatorRankPageSchema = pageOf(CreatorRankRowSchema)
export type CreatorRankRow = z.infer<typeof CreatorRankRowSchema>

/** 올라운더. §6.6
 *
 *  **탭은 없앴다.** 순위를 하나 더 만드는 것보다 프로필과 창작자 목록에
 *  칭호 뱃지로 붙이는 게 낫다고 판단했다. 규칙과 타입은 그대로 둔다 —
 *  뱃지를 붙일 때 계산이 그대로 필요하다.
 *
 *  점수 = 골드 이상 티어를 보유한 스타일 개수, 동점이면 그 스타일들의 점수 합. */
export const AllroundRowSchema = z.object({
  rank: z.number(),
  handle: z.string(),
  nickname: z.string(),
  /** 골드 이상인 스타일 수 */
  goldStyles: z.number(),
  /** 동점 가름용 합계 */
  totalScore: z.number(),
  /** 스페셜리스트 = 한 스타일 다이아 · 올라운더 = 세 스타일 이상 골드 */
  titles: z.array(z.enum(['SPECIALIST', 'ALLROUNDER'])),
  /** 어느 스타일에서 골드 이상인지 */
  styleIds: z.array(z.string()),
})
export type AllroundRow = z.infer<typeof AllroundRowSchema>

/** GET /api/rank/me?style=…
 *
 *  **절대 순위보다 변화량을 앞에 둔다.** 「전체 84등」이 아니라
 *  「지난주 대비 +23」이다. 명세 §7.4 초보 배려 */
export const MyRankSchema = z.object({
  /** 랭킹에 오른 작품이 하나도 없으면 null */
  best: z
    .object({
      workId: z.string(),
      thumbUrl: z.string(),
      rank: z.number(),
      total: z.number(),
      rating: z.number(),
      /** 지난주 대비. 처음이면 null */
      delta: z.number().nullable(),
    })
    .nullable(),
  /** 아직 랭킹 조건을 못 채운 작품 수와 필요한 경기 수 */
  pending: z.object({ works: z.number(), matchesNeeded: z.number() }),
})
export type MyRank = z.infer<typeof MyRankSchema>

/** 작품 상태. 블록체인 스펙 v8 의 4-status 를 그대로 쓴다 */
export const WorkStatusSchema = z.enum(['analyzing', 'review', 'approved', 'blocked'])
export type WorkStatus = z.infer<typeof WorkStatusSchema>

/** GET /api/me/works?tab=submitted|archive — SC-15 */
export const MyWorkRowSchema = z.object({
  workId: z.string(),
  thumbUrl: z.string(),
  width: z.number(),
  height: z.number(),
  styleId: z.string(),
  status: WorkStatusSchema,
  /** 경기 10회 미만이면 null. 서버가 안 내려준다 */
  rating: z.number().nullable(),
  matchCount: z.number(),
  styleRank: z.number().nullable(),
  isHidden: z.boolean(),
  createdAt: z.string(),
})
export type MyWorkRow = z.infer<typeof MyWorkRowSchema>

/** 내 작품 목록에서 거를 수 있는 상태. §8.5 SC-15 「상태별 필터」 */
export const MyWorkFilterSchema = z.enum(['all', 'ranked', 'measuring', 'review', 'hidden'])
export type MyWorkFilter = z.infer<typeof MyWorkFilterSchema>

/** 내 작품만 **번호 페이지**다.
 *
 *  갤러리와 랭킹은 커서를 쓴다 — 상시 업로드라 목록이 밀리기 때문이다.
 *  내 작품은 내가 올린 것만 있어서 남이 끼어들 일이 없고, 그래서 offset 이
 *  안전하다. 커서로는 「5페이지로 건너뛰기」를 만들 수 없다. */
export const MyWorkListSchema = z.object({
  items: z.array(MyWorkRowSchema),
  total: z.number(),
  /** 1 부터 센다 */
  page: z.number(),
  size: z.number(),
})
export type MyWorkList = z.infer<typeof MyWorkListSchema>

/* GET /api/me/works/:id/report — SC-16 작품 성적 리포트.
 *
 * **서버가 다 계산해서 내려준다.** 프론트가 경기 로그를 받아 집계하지 않는다.
 * 리프트도 천적도 §6.7 의 정의가 있고, 그 정의는 BE 와 한 벌이어야 한다.
 * 두 곳에서 각자 계산하면 반드시 갈라진다.
 */

/** 상대 작품 한 장. 숨김 처리된 상대는 썸네일이 없다 — 전적은 남긴다 */
export const OpponentSchema = z.object({
  workId: z.string(),
  thumbUrl: z.string().nullable(),
  creatorHandle: z.string(),
  creatorNickname: z.string(),
})

/** 해시태그 특성별 강약. §6.7.5
 *
 *  스타일은 특성이 될 수 없다 — 투표가 같은 스타일 안에서만 이뤄져서
 *  상대가 전부 나와 같은 스타일이라 리프트가 항상 1.0 이다.
 *
 *  **판정은 리프트가 아니라 신뢰구간으로 한다.** 리프트는 크기를 말하는
 *  용도로만 쓴다 — 자세한 이유는 shared/lib/wilson.ts 참조. */
export const PatternSchema = z.object({
  tag: z.string(),
  /** (진 상대 중 이 태그 비율) ÷ (전체 상대 중 이 태그 비율) */
  lift: z.number(),
  wins: z.number(),
  losses: z.number(),
})

export const WorkReportSchema = z.object({
  workId: z.string(),
  thumbUrl: z.string(),
  styleId: z.string(),
  rating: z.number().nullable(),
  matchCount: z.number(),

  /** 20경기를 채웠는가. false 면 아래 분석 항목이 전부 비어 있다 */
  analyzed: z.boolean(),
  /** 분석까지 남은 경기 수 */
  matchesNeeded: z.number(),
  /** 20~49경기. 「표본이 적어 참고용」을 붙인다 */
  lowSample: z.boolean(),

  wins: z.number(),
  losses: z.number(),
  /** 레이팅 추이. 경기 순서대로 */
  trend: z.array(z.object({ at: z.number(), rating: z.number() })),

  /** 접전 패배 — 레이팅 차 50 이내로 진 경기. §6.7.3 */
  closeLosses: z.object({
    count: z.number(),
    opponents: z.array(OpponentSchema),
  }),

  /** 패율의 신뢰구간이 평균보다 확실히 위인 태그 */
  weaknesses: z.array(PatternSchema),
  /** 확실히 아래인 태그. **패배만 나열하지 않는다** §6.7.6 */
  strengths: z.array(PatternSchema),

  /** 이긴 상대 · 진 상대 표본.
   *
   *  **태그 통계가 아무 말도 못 할 때가 대부분이다.** 그때도 창작자는 자기가
   *  어떤 그림에 지고 이겼는지 보고 싶다. 계산이 없어 거짓말할 여지가 없고,
   *  그림 보는 사람에게는 숫자보다 빠르다. */
  beat: z.array(OpponentSchema),
  lostTo: z.array(OpponentSchema),

  /** 3회 이상 붙어서 많이 진 상대. §6.7.2 */
  nemeses: z.array(
    OpponentSchema.extend({
      met: z.number(),
      lost: z.number(),
    }),
  ),

  /** 패배를 상대 레이팅 구간으로 나눈 것. §6.7.4 */
  bands: z.object({
    /** 나보다 200 이상 낮은 상대에게 진 것 — 많으면 인상이 일관되지 않다는 신호 */
    below: z.number(),
    near: z.number(),
    above: z.number(),
  }),

  /** 붙어본 작품별 전적 */
  head2head: z.array(OpponentSchema.extend({ won: z.number(), lost: z.number() })),
})
export type WorkReport = z.infer<typeof WorkReportSchema>
export type Opponent = z.infer<typeof OpponentSchema>
export type Pattern = z.infer<typeof PatternSchema>
