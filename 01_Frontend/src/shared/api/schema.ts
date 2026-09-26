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

/** GET /api/users/me — 로그인 상태의 기준이다. 401 이면 비로그인.
 *
 *  **서버가 보장하는 건 위 넷뿐이다** (MR !23 계약). handle·tokenBalance·
 *  profileImage·walletAddress 는 아직 백엔드 사용자 계약이 아니라서 선택으로 둔다.
 *  없으면 화면이 그 부분만 접고 나머지는 그대로 돈다 — 필수로 두면 실서버에
 *  붙는 순간 파싱이 통째로 깨진다.
 *
 *  ⚠ 서버가 필드를 채우기 시작하면 하나씩 필수로 되돌린다. 지갑은 BE -219. */
export const MeSchema = z.object({
  id: z.string(),
  nickname: z.string(),
  role: RoleSchema,
  status: z.enum(['ACTIVE', 'SUSPENDED', 'DELETED']).optional(),

  handle: z.string().optional(),
  /* **`tokenBalance` 는 여기 없다.** 서버가 안 주고, 줘서도 안 된다 — 모든 화면이
     세션 판정에 쓰는 경로라 체인을 물리면 RPC 가 흔들릴 때 전원이 로그아웃된다.
     잔액은 `/api/tokens/balance`(`useTokenBalance`) 로 따로 읽는다.

     선언만 optional 로 남겨 뒀더니 세 화면이 이걸 읽었고, 늘 undefined 라
     `?? 0` 이 0 이 되어 **멘토링 요청이 통째로 막혀 있었다.** 지웠다 */
  profileImage: z.string().nullable().optional(),
  walletAddress: z.string().nullable().optional(),
})
export type Me = z.infer<typeof MeSchema>

/** 갤러리 목록의 카드 한 장.
 *  창작자와 레이팅이 없다. 카드에 안 그리므로 응답에서도 뺀다. §2-1 */
export const WorkCardSchema = z.object({
  workId: z.string(),
  /** 올린 사람이 붙인 이름. 서버가 `@NotBlank` 로 받으므로 늘 있다 */
  title: z.string(),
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
  /* ⚠ **빠진 키와 null 을 둘 다 받는다.** 서버 `PromptResponse` 에
     `@JsonInclude(NON_NULL)` 이 걸려 있어서, 값이 없으면 키 자체가 안 온다.
     `nullable()` 만 두면 키가 없을 때 파싱이 통째로 실패하고 작품 상세가
     빈 화면이 된다 — 프롬프트 한 줄 때문에 페이지를 날릴 이유가 없다 */
  z.object({
    visibility: z.literal('public'),
    text: z.string().nullish(),
    model: z.string().nullish(),
  }),
  /* **가격은 문자열이다.** 계약 「bigint ID와 token 최소 단위 값은 JSON에서
     문자열로 취급한다」 — 숫자로 받으면 JSON.parse 단계에서 이미 정밀도가
     깨져서 우리가 손쓸 수가 없다(2^53 초과).

     🟡 서버가 **최소 단위**(1e18)로 주는지 **T 단위**로 주는지는 미결이다.
        지금은 받은 숫자를 그대로 T 로 읽는다. BE-협의사항 T 절 */
  /* **문자열로 확정됐다** (BE 합의, 2026-09-18). 서버가 BigDecimal 을
     문자열로 내린다 — 숫자로 내리면 큰 값이나 소수에서 JS 쪽 정밀도가 깎인다.
     화면도 트랜잭션 조립도 문자열 그대로 들고 간다.

     ⚠ `z.number()` 를 남겨 둔다. 아직 숫자로 내리는 서버(구버전 dev)가 있고,
       그때 파싱이 통째로 실패하면 작품 상세가 빈 화면이 된다 */
  z.object({
    visibility: z.literal('for_sale'),
    price: z.union([z.string(), z.number()]).transform(String),
    /* **주인에게만 온다.** 아래 `private` 과 같은 이유다 */
    text: z.string().nullish(),
    model: z.string().nullish(),
  }),
  /* **`private` 인데 본문이 올 수 있다 — 주인이 볼 때다.**
     공개 범위는 남에게 감추는 규칙이지 주인에게 감추는 규칙이 아니다.
     (`ArtworkCatalogService` 의 `forOwner`)

     ⚠ **이 두 줄이 없으면 값이 조용히 사라진다.** zod 의 discriminated union 은
       스키마에 없는 키를 **버린다** — 던지지 않는다. 그래서 서버가 채워 보내도
       화면에는 안 온다. 실제로 그래서 스튜디오 등록 화면의 모델·프롬프트 칸이
       비어 있었다 */
  z.object({
    visibility: z.literal('private'),
    text: z.string().nullish(),
    model: z.string().nullish(),
  }),
])
export type Prompt = z.infer<typeof PromptSchema>

/** GET /api/works/:id */
export const WorkDetailSchema = z.object({
  workId: z.string(),
  /* **올린 사람이 붙인 이름.** 서버는 처음부터 내려주고 있었는데 화면이
     안 읽어서, 갤러리도 상세도 랭킹도 전부 「작품 1224」로 나왔다 —
     올리기 화면에서 제목을 받아놓고 아무 데서도 안 보여줬다.

     ⚠ 랭킹 줄(`RankRowSchema`)에는 아직 없다. `RankedWorkResponse` 가
       안 보낸다. BE 요청 건 */
  title: z.string(),
  mediumUrl: z.string(),
  originalUrl: z.string().nullable(),
  width: z.number(),
  height: z.number(),

  /* **계약이 정한 넷뿐이다.** `02_Backend/docs/frontend-api-contract.md`
     「공개 작품 계약」—

       창작자는 내부 관계용 `userId`, 표시용 `nickname`, Mentor 여부인
       `isMentor` 를 제공한다. **`handle` 과 `tier` 는 포함하지 않는다.**

     전에는 `handle` 과 `tier` 로 짜여 있었다. 프론트 목에만 있던 값이라
     실서버에 붙는 순간 공개 프로필 링크가 `/u/undefined` 가 됐을 것이다 */
  creator: z.object({
    userId: z.string(),
    nickname: z.string(),
    profileImage: z.string().nullable(),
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

/* PATCH /api/users/me/works/:id — 수정 후의 실제 값.
 *
 * **보낸 것과 다를 수 있다.** 해시태그는 서버가 정규화한다(`#새벽 ` → `새벽`).
 * 그래서 응답을 그대로 그려야 화면과 DB 가 어긋나지 않는다.
 *
 * `promptVisibility` 는 **소문자**다 — 요청은 대문자 enum 인데 응답만 소문자인 것이
 * 헷갈리지만 `PromptSchema` 와 같은 규칙이다. */
export const WorkPatchSchema = z.object({
  workId: z.string(),
  description: z.string().nullish(),
  hashtags: z.array(z.string()),
  /** 생성 정보가 없는 작품은 서버가 null 을 준다 */
  promptVisibility: z.enum(['public', 'for_sale', 'private']).nullish(),
  promptPrice: z.string().nullish(),
})
export type WorkPatch = z.infer<typeof WorkPatchSchema>

/** 커서 페이지네이션. 모든 목록이 이 모양이다. §2-4 */
export function pageOf<T extends z.ZodTypeAny>(item: T) {
  return z.object({
    items: z.array(item),
    nextCursor: z.string().nullable(),
    hasNext: z.boolean(),
    /** 검색바 우측에 상시 표시한다. SC-04
     *
     *  **선택이다.** 서버의 `CursorPageResponse` 가 `total` 에
     *  `@JsonInclude(NON_NULL)` 을 걸어서, 세지 않은 응답에는 **키가 통째로
     *  빠진다.** 필수로 두면 그때마다 스키마 경고가 뜨고 개수만 못 그리면
     *  되는 자리에서 콘솔이 오염된다. 쓰는 쪽은 이미 없는 경우를 받는다 */
    total: z.number().optional(),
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

/* 섞는 방식.
 *
 * **대문자다.** 서버 enum 표기 관례가 대문자라(`role: USER`) 프론트가 맞춘다.
 * 소문자로 보내면 `POST /api/play/start` 가 `INVALID_REQUEST`(400)로 떨어진다.
 * `02_Backend/docs/features/evaluation/api.md` 2.3 · 10절 */
export const PlayModeSchema = z.enum(['RECOMMENDED', 'RECENT', 'TOP'])
export type PlayMode = z.infer<typeof PlayModeSchema>

/** GET /api/play/availability — 스타일 8종을 한 번에. BE 협의 §2-10 */
export const AvailabilitySchema = z.array(
  z.object({
    styleId: z.string(),
    /** 서버가 스타일 이름도 같이 준다. 화면은 `/api/styles` 목록을 이미
     *  들고 있어서 안 쓰지만, 계약에 있는 값이라 적어둔다 */
    displayName: z.string().optional(),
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
      /* **평면 필드가 아니라 객체다.** `creatorHandle`·`creatorNickname`·
         `creatorIsMentor` 로 펼쳐 놓고 있었는데, 서버는 갤러리 상세와 **같은
         창작자 객체**를 준다. `handle` 컬럼이 아예 없어서 `creatorHandle` 은
         영영 안 온다 — 공개 프로필 링크를 걸려면 `userId` 를 써야 한다.
         `02_Backend/docs/features/evaluation/artwork-integration.md` 1.1 */
      creator: z.object({
        userId: z.string(),
        nickname: z.string(),
        isMentor: z.boolean(),
      }),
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
  /** 가입·로그인 응답에서는 null. 가입 보상은 지갑 연결 시 별도 체인 경로로 지급한다. */
  grantedTokens: z.number().nullable(),
  /** 소셜에서 방금 계정이 만들어졌는지. 소셜은 로그인과 가입을 구분하지 않아서
   *  서버만 알 수 있다. 첫 진입이면 안내를 다르게 해야 한다 */
  isNewAccount: z.boolean().default(false),
})
export type AuthResult = z.infer<typeof AuthResultSchema>

/** 붙일 제공자. 늘어나면 여기만 고친다.
 *  ssafy 가 1차 경로다 — 교육생 계정이 이미 있으므로 가입 절차가 없다 */
export const OAuthProviderSchema = z.enum(['ssafy', 'google', 'kakao'])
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
  /** **기준 그림에서 고칠 수 있나.**
   *
   *  켜져 있으면 고쳐가기가 그림을 같이 보내고, 그 그림을 고친다 — 구도가 남는다.
   *  꺼져 있으면 시드만 물려주는데, 그걸로는 구도가 안 남았다 (2026-09-26 실측).
   *
   *  **옛 서버는 안 준다.** 그래서 기본값이 `false` 다 */
  canEdit: z.boolean().default(false),
})
export type StudioModel = z.infer<typeof StudioModelSchema>
export const StudioModelListSchema = z.array(StudioModelSchema)

/** GET /api/tokens/balance — 온체인 토큰 잔액.
 *
 *  **`null` 과 0 은 다르다.** 0 은 「없다」이고 `null` 은 「모른다」다(지갑 미연결·
 *  주소 미설정). 갈라 그려야 한다 — 지갑을 안 연결한 사람에게 「0 T · 부족」이라고 하면
 *  투표하러 보내게 되는데 정작 필요한 건 지갑 연결이다.
 *
 *  `available` 은 생성 중 잡아둔 홀드를 뺀 값이다. 프론트가 빼지 않는다 —
 *  다른 탭에서 동시에 만들면 어긋난다. */
export const TokenBalanceSchema = z.object({
  balance: z.number().nullable(),
  held: z.number(),
  available: z.number().nullable(),
  provider: z.enum(['chain', 'none']),
  asOf: z.string(),
})
export type TokenBalance = z.infer<typeof TokenBalanceSchema>

/** 지갑 서명이 필요한 행위.
 *
 *  **쓰는 것만 서명한다.** 버는 쪽(세션 보상)은 오라클이 대신 호출하므로
 *  유저 서명이 없다 — 10쌍마다 팝업이 뜨면 투표가 안 굴러간다.
 *  블록체인 2차 회신 B-2 */
export const ChainActionSchema = z.enum(['STUDIO_GENERATE', 'MENTORING_ESCROW', 'PROMPT_PURCHASE'])
export type ChainAction = z.infer<typeof ChainActionSchema>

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
    /** 이 그림을 만든 시드.
     *
     *  **같은 시드·같은 설정이면 같은 그림이 나온다** — 디퓨전 모델은 시드로 초기
     *  노이즈를 정하고 거기서 결정론적으로 푼다. SDXL 에서 두 번 뽑아 파일 해시가
     *  같은 것까지 확인했다.
     *
     *  ⚠️ **zod 는 모르는 키를 조용히 버린다**(`passthrough` 를 안 쓴다). 그래서
     *     서버가 실어 보내도 여기 적어두지 않으면 화면까지 오지 않는다.
     *
     *  지금은 생성 서비스가 아직 없어서 `optional` 이다. 들어오기 시작하면
     *  「같은 그림 다시」와 「토큰으로 프롬프트 열람」이 성립하고,
     *  AI 가이드는 비교용 장수를 2에서 1로 줄일 수 있다 (`useRevise` 의 `SHOTS`) */
    seed: z.number().optional(),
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

/** POST /api/studio/upload → 업로드 직후. 분류는 아직 안 끝났다.
 *
 *  ⚠ **이 경로는 스튜디오 전용이고 아직 서버에 없다.** 파일로 올리는 길은
 *  아래 presigned 3단계다. */
export const UploadAckSchema = z.object({
  workId: z.string(),
  mediumUrl: z.string(),
  width: z.number(),
  height: z.number(),
})

/* ── 작품 등록: presigned 3단계 ───────────────────────────────
 *
 * 이미지 바이너리를 우리 서버로 multipart 로 보내지 않는다.
 *
 *   1. POST /api/works                     UPLOAD_PENDING 작품 + Presigned PUT URL
 *   2. PUT  <presigned url>                브라우저가 Storage 로 직접 올린다
 *   3. POST /api/works/{id}/upload-complete 서버가 객체를 검증하고 ACTIVE 로
 *
 * 2번은 **우리 서버가 아니다.** 쿠키도 CSRF 헤더도 붙이면 안 되고, 헤더는
 * 서버가 준 `requiredHeaders` 를 그대로 쓴다(고정 목록으로 가정하지 않는다).
 * `02_Backend/docs/frontend-api-contract.md` 「Artwork Presigned upload」
 */

/** 1단계 응답. `upload.url` 의 유효시간은 15분이다 */
export const PrepareUploadSchema = z.object({
  workId: z.string(),
  status: z.string(),
  upload: z.object({
    method: z.string(),
    url: z.string(),
    expiresAt: z.string(),
    requiredHeaders: z.record(z.string(), z.string()),
  }),
})
export type PrepareUpload = z.infer<typeof PrepareUploadSchema>

/** 3단계 응답. 크기는 **실제 Storage 객체에서 검증한 값**이다 */
export const CompleteUploadSchema = z.object({
  workId: z.string(),
  status: z.string(),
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
  /** 작품 이름. **번호를 이름 자리에 적지 않는다** — 「작품 124」는 아무 말도 아니다.
   *
   *  씨딩 작품은 제목이 한국어 한 줄이고, 줄이 좁아 화면에서 끊는다 */
  title: z.string(),
  thumbUrl: z.string(),
  width: z.number(),
  height: z.number(),
  rating: z.number(),
  matchCount: z.number(),
  winRate: z.number().nullable(),
  /** 갤러리 상세·투표 결과와 **같은 창작자 객체**다. 평면 필드로 펼치지 않는다.
   *  `handle` 컬럼이 없어 공개 프로필 링크는 `userId` 로 건다.
   *  `02_Backend/docs/features/evaluation/api.md` 1절 · 3.2 */
  creator: z.object({ userId: z.string(), nickname: z.string(), isMentor: z.boolean() }),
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
  /* **여기도 창작자 객체다.** 명세 초안(3.3)은 `handle`·`nickname` 을 평면으로
     뒀는데 `users` 에 `handle` 컬럼이 없다. 서버가 `RankedCreatorResponse` 를
     만들면서 갤러리와 같은 객체로 맞췄다 — 공개 프로필 링크는 `userId` 로 건다.
     `02_Backend` `RankedCreatorResponse` 주석 참조 */
  creator: z.object({ userId: z.string(), nickname: z.string(), isMentor: z.boolean() }),
  /** 상위 3개 평균 */
  score: z.number(),
  tier: TierSchema,
  /** 집계에 들어간 작품 수 (20경기 이상인 것만). 지금 규칙에서는 늘 3이다 */
  countedWorks: z.number(),
  /** 프로필 사진. **서버가 아직 안 준다** — 없으면 닉네임 첫 글자로 떨어진다 */
  profileImage: z.string().nullable().optional(),
  /** 대표작. 자격 작품이 전부 숨김·내려간 상태면 null 이다 */
  topWorkId: z.string().nullable(),
  topThumbUrl: z.string().nullable(),
})
export const CreatorRankPageSchema = pageOf(CreatorRankRowSchema)
export type CreatorRankRow = z.infer<typeof CreatorRankRowSchema>

/* ── 월별 랭킹 ───────────────────────────────────────────────
 *
 * 누적과 **세는 값이 다르다.** 누적은 평생 레이팅이고 월별은 **그 달 경기만으로
 * 전원 1000 부터 다시 계산한 Elo** 다. 같은 `rating` 이라는 이름을 쓰지만
 * 다른 숫자라 행 모양을 따로 둔다.
 *
 * ⚠ **표 수 기준이었다가 뒤집혔다 (2026-09-18).** 표 수는 `승률 × 경기 수` 라
 *   많이 나온 작품이 유리했다. 시연 데이터에서 승률 89%(28경기)가 표 수 10위,
 *   승률 66%(38경기)가 7위로 나왔다. Elo 로 바꾸니 89% 가 2위가 됐다.
 *
 * ⛔ **이 기준은 사실상 못 바꾼다.** 정렬 규칙이 `rankingHash` 로 시즌 4건에
 *   봉인돼 있다(`03_Chain/verify/lib/ranking.js`). 화면이 다른 순서를 내면
 *   체인 검증이 깨진다.
 *
 *     정렬      그 달 Elo 내림차순 → 같으면 workId 오름차순
 *     최소 경기  그 달 20회 이상
 *     표·경기    정렬에 안 쓴다. 「25표 / 30전」으로 보여주기만 한다
 *
 * 규칙 전문은 02_Backend/docs/랭킹_기준.md §12~14
 */

export const MonthlyRankRowSchema = z.object({
  rank: z.number(),
  workId: z.string(),
  /** 작품 이름. 누적 랭킹과 같은 자리다 */
  title: z.string(),
  thumbUrl: z.string(),
  width: z.number(),
  height: z.number(),
  /** **그 달 경기만으로 1000 부터 다시 계산한 Elo.** 이게 정렬 기준이다.
   *  누적 랭킹의 `rating` 과 이름은 같지만 다른 숫자다 */
  rating: z.number(),
  /** 이 달에 받은 표. **정렬에 안 쓴다** — 보조 지표다 */
  votes: z.number(),
  /** 이 달에 치른 경기. 20회를 채워야 순위에 오른다 */
  matches: z.number(),
  creator: z.object({ userId: z.string(), nickname: z.string(), isMentor: z.boolean() }),
})
export type MonthlyRankRow = z.infer<typeof MonthlyRankRowSchema>

/* 월별 창작자.
 *
 * ⚠ **`handle` 을 안 쓴다 (2026-09-21).** `users` 에 그 컬럼이 없어서, 화면이
 *   그걸로 프로필 링크를 걸면 서버를 붙이는 순간 깨진다. 누적 창작자 랭킹과
 *   같이 `creator.userId` 로 건다.
 *
 * ⚠ **`rating` 이 아니라 `score` 다.** 작품은 Elo 그 자체지만 창작자는
 *   상위 3작 평균이라 Elo 가 아니다. 누적 창작자 랭킹도 `score` 를 쓴다. */
export const MonthlyCreatorRankRowSchema = z.object({
  rank: z.number(),
  creator: z.object({ userId: z.string(), nickname: z.string(), isMentor: z.boolean() }),
  /** 그 달 20경기↑ 작품의 상위 3작 평균. **모자란 자리는 1000(출발점)으로 채운다** —
   *  한 작품만 잘 나온 사람이 꾸준한 사람을 이기지 않게 한다 */
  score: z.number(),
  /** 이 달에 그 사람 작품들이 받은 표의 합. 정렬에 안 쓴다 */
  votes: z.number(),
  matches: z.number(),
  /** 그 달 20경기를 채운 작품 수. 평균에 들어간 수가 아니다 */
  works: z.number(),
  /** 프로필 사진. 누적 창작자 랭킹과 같이 선택이다 */
  profileImage: z.string().nullable().optional(),
  /** 대표작. **누적 창작자 랭킹과 같이 null 이 올 수 있다.**
   *
   *  그 사람의 1위 작품이 숨겨졌거나 공개 대상이 아니면 서버가 null 을 준다. 여기만
   *  필수로 두는 바람에 스무 명 중 일곱이 걸려 **콘솔에 스키마 경고가 계속 찍혔다** —
   *  화면은 이 값을 쓰지도 않는데 매번 열 때마다 오염됐다 */
  topWorkId: z.string().nullable(),
  topThumbUrl: z.string().nullable(),
})
export type MonthlyCreatorRankRow = z.infer<typeof MonthlyCreatorRankRowSchema>

/** 어느 달인지를 같이 내려준다. **끝난 달인지가 중요하다** —
 *  집계 중인 달의 순위로 자격을 말하면 내일 바뀐다 */
const monthlyMeta = {
  /** 집계 월. `YYYY-MM` */
  month: z.string(),
  /** 아직 진행 중인 달인가. 달이 끝나 확정되면 false */
  ongoing: z.boolean(),
  /* 그 달에 **한 번이라도 겨룬** 작품 수. `total` 은 그중 20경기를 채운 수다.
   *
   * ⚠ **둘이 다른 수다.** 달 초에는 겨룬 작품은 많은데 20경기를 채운 게
   *   없을 수 있다. 그때 「이번 달에 겨룬 작품이 없습니다」라고 하면 거짓말이다.
   *   빈 화면 문구를 이 둘로 가른다. */
  entered: z.number(),
}

export const MonthlyRankPageSchema = pageOf(MonthlyRankRowSchema).extend(monthlyMeta)
export const MonthlyCreatorRankPageSchema = pageOf(MonthlyCreatorRankRowSchema).extend(monthlyMeta)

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

/** GET /api/rankings/me?style=…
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
  /** 작품 제목. **화풍만 보여주고 있었다** — 「사실적」이 열 줄 이어지면 어느 그림인지
   *  알 수가 없다 (2026-09-23 피드백). 갤러리·순위표는 진작 제목을 쓰고 있었다 */
  title: z.string(),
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
  /** 레이팅 추이.
   *
   *  `at` 은 **그 경기를 치른 시각**(ISO)이다. 전에는 경기 번호였는데,
   *  그러면 가로축이 「몇 번째 경기」라서 **몰아서 한 날에 치른 20경기와
   *  두 달에 걸친 20경기가 똑같은 모양으로 그려졌다.** 레이팅이 언제
   *  움직였는지를 보는 그림이므로 가로는 시간이어야 한다.
   *
   *  🟡 BE 에 이 모양으로 요청해야 한다. `/me/works/:id/report` 는 아직
   *     서버에 없다 */
  trend: z.array(z.object({ at: z.string(), rating: z.number() })),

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

/* ── 계정 · 프로필 · 토큰 ───────────────────────────────────
 *
 * SC-24 내 프로필 · SC-25 공개 프로필 · SC-26 토큰 내역 · SC-27 내 정보
 */

/** 한 스타일에서의 내 성적 */
export const StyleStandingSchema = z.object({
  styleId: z.string(),
  tier: TierSchema,
  /** 상위 3개 작품 평균. §6.4 */
  score: z.number(),
  rank: z.number().nullable(),
  total: z.number(),
  /** 지난주 대비. 처음이면 null */
  delta: z.number().nullable(),
  works: z.number(),
})
export type StyleStanding = z.infer<typeof StyleStandingSchema>

/** GET /api/users/me/profile — SC-24 */
export const MyProfileSchema = z.object({
  handle: z.string(),
  nickname: z.string(),
  profileImage: z.string().nullable(),
  /** 가장 높은 스타일의 티어. 없으면 null */
  topTier: TierSchema.nullable(),
  /** 온체인 잔액. **모르면 null** — 지갑 미연결·조회 실패다. 0(없다)과 다르게 그린다 */
  tokenBalance: z.number().nullable(),
  standings: z.array(StyleStandingSchema),
  activity: z.object({
    /** 내가 비교한 쌍 수 */
    comparedPairs: z.number(),
    works: z.number(),
    /** **요청과 답변을 나눈다.** 한 숫자면 「내가 물어본 것」인지 「내가 답해준 것」인지
     *  알 수가 없다 (2026-09-23 피드백). 전에는 서버가 0 을 박아 보냈다 */
    mentoringsAsked: z.number(),
    mentoringsAnswered: z.number(),
    joinedAt: z.string(),
  }),
  /** 최근 올린 작품 */
  recentWorks: z.array(
    z.object({
      workId: z.string(),
      title: z.string(),
      thumbUrl: z.string(),
      styleId: z.string(),
    }),
  ),
})
export type MyProfile = z.infer<typeof MyProfileSchema>

/** GET /api/users/:handle — SC-25. **로그인 없이 열린다** */
export const PublicProfileSchema = z.object({
  handle: z.string(),
  nickname: z.string(),
  profileImage: z.string().nullable(),

  /** **숫자가 아니라 문장으로.**
   *
   *  「레이팅 1840」 은 처음 보는 사람에게 아무 의미가 없다. 발주자나 채용
   *  담당이 보는 화면이라 설명이 붙어야 한다. 문장은 서버가 만든다 —
   *  상위 몇 %인지는 전체 분포를 알아야 나온다. */
  headline: z.string(),

  standings: z.array(StyleStandingSchema),
  /** 레이팅 상위 6작 */
  bestWorks: z.array(
    z.object({
      workId: z.string(),
      title: z.string(),
      thumbUrl: z.string(),
      styleId: z.string(),
      rating: z.number(),
    }),
  ),
  activity: z.object({
    matches: z.number(),
    works: z.number(),
    joinedAt: z.string(),
  }),
  /** 멘토 자격이 있고 본인이 켜둔 경우에만 */
  mentor: z.object({ price: z.number() }).nullable(),
  /** 이 숫자가 조작이 아님을 확인하는 시즌 */
  verify: z.object({ styleSlug: z.string(), seasonNo: z.number() }).nullable(),
})
export type PublicProfile = z.infer<typeof PublicProfileSchema>

/** 토큰이 움직인 이유. 화면 문구는 프론트가 정한다 */
export const LedgerReasonSchema = z.enum([
  'SIGNUP',
  'VOTE_SESSION',
  'GAME',
  'STUDIO_GENERATE',
  'MENTORING_PAY',
  'MENTORING_EARN',
  'PROMPT_BUY',
  'PROMPT_SELL',
])
export type LedgerReason = z.infer<typeof LedgerReasonSchema>

export const LedgerRowSchema = z.object({
  id: z.string(),
  reason: LedgerReasonSchema,
  /** 받으면 양수, 쓰면 음수 */
  amount: z.number(),
  balanceAfter: z.number(),
  at: z.string(),
  /** 온체인에 올라간 것만. 없으면 오프체인 적립 */
  txHash: z.string().nullable(),
})
export type LedgerRow = z.infer<typeof LedgerRowSchema>

/** GET /api/users/me/wallet — SC-26. 내 작품과 같은 번호 쪽이다 */
export const WalletSchema = z.object({
  /** 온체인 잔액. **모르면 null** — 지갑을 안 붙였거나 조회에 실패한 것이다.
   *
   *  0 으로 그리면 「받은 것 +1,574」 옆에 「잔액 0 T」가 서서 토큰이 사라진 것으로
   *  읽힌다. 네브바·작업실은 이미 `—` 로 그린다 */
  balance: z.number().nullable(),
  earned: z.number(),
  spent: z.number(),
  walletAddress: z.string().nullable(),
  items: z.array(LedgerRowSchema),
  total: z.number(),
  page: z.number(),
  size: z.number(),
  /** 응답하지 않은 내역 조각(사유 이름, 해시 조회 실패는 `CHAIN_HASH`). 비어 있지 않으면 목록·합계가 일부만이다 */
  unavailable: z.array(z.string()).default([]),
})
export type Wallet = z.infer<typeof WalletSchema>

/** GET·PATCH /api/users/me/settings — SC-27 */
export const SettingsSchema = z.object({
  nickname: z.string(),
  handle: z.string(),
  profileImage: z.string().nullable(),

  /** 공개 범위 */
  publicProfile: z.boolean(),
  /** **꺼도 레이팅은 쌓인다.** 이름만 순위표에서 빠진다 */
  rankVisible: z.boolean(),
  promptDefault: z.enum(['public', 'for_sale', 'private']),

  /** 멘토 자격은 자동으로 열린다. 없으면 이 칸이 아예 안 나온다 */
  mentor: z
    .object({
      active: z.boolean(),
      price: z.number(),
      dailyLimit: z.number(),
    })
    .nullable(),

  notify: z.object({
    mentoringRequest: z.boolean(),
    mentoringAnswer: z.boolean(),
    tierChange: z.boolean(),
    weeklyDigest: z.boolean(),
  }),
})
export type Settings = z.infer<typeof SettingsSchema>

/* ── 안목 게임 ──────────────────────────────────────────────
 *
 * **진행 중인 투표의 결과를 맞히는 게임이 아니다.** 이미 확정된 과거
 * 레이팅만 쓴다. 「지금 투표 중인 쌍을 맞혀라」로 만들면 사람들이 자기
 * 취향이 아니라 다수를 찍기 시작해 데이터가 오염된다. §8.4
 */

export const GameDifficultySchema = z.enum(['easy', 'normal', 'hard'])
export type GameDifficulty = z.infer<typeof GameDifficultySchema>

/** SC-09 어느 쪽이 레이팅이 높을까 */
export const RatingQuizSchema = z.object({
  quizId: z.string(),
  index: z.number(),
  total: z.number(),
  difficulty: GameDifficultySchema,
  reward: z.number(),
  /** 정답은 안 내려온다. 채점은 서버가 한다 */
  works: z.tuple([
    z.object({ workId: z.string(), mediumUrl: z.string(), width: z.number(), height: z.number() }),
    z.object({ workId: z.string(), mediumUrl: z.string(), width: z.number(), height: z.number() }),
  ]),
})
export type RatingQuiz = z.infer<typeof RatingQuizSchema>

/** 채점 응답에 같이 실려 오는 판 전체 진행 상황.
 *
 *  **결과 조회를 따로 두지 않는다.** 마지막 문제를 채점한 응답이 곧
 *  최종 성적이다. 한 번 더 부르면 라운드가 끝난 게임을 다시 물어야 한다. */
export const GameTallySchema = z.object({
  /** 지금까지 맞힌 수 */
  correctCount: z.number(),
  /** 이번 판에서 번 토큰 누계 */
  totalEarned: z.number(),
  /** 이번 판의 총 문제 수 */
  total: z.number(),
  /** 마지막 문제였다. 화면이 결과로 넘어간다 */
  done: z.boolean(),
})
export type GameTally = z.infer<typeof GameTallySchema>

export const RatingAnswerSchema = GameTallySchema.extend({
  correct: z.boolean(),
  winnerId: z.string(),
  /** 정답 공개 시 실제 레이팅과 차이를 보여준다 */
  ratings: z.record(z.string(), z.number()),
  gap: z.number(),
  /** 이번 문제로 번 토큰 */
  earned: z.number(),
  streak: z.number(),
})
export type RatingAnswer = z.infer<typeof RatingAnswerSchema>

/** SC-10 이 프롬프트의 결과는 */
export const PromptQuizSchema = z.object({
  quizId: z.string(),
  index: z.number(),
  total: z.number(),
  reward: z.number(),
  /** 원문 그대로. 모노스페이스로 보여준다 */
  prompt: z.string(),
  /** 정답 1 + 같은 스타일 오답 3. 순서는 서버가 섞는다 */
  choices: z.array(z.object({ workId: z.string(), thumbUrl: z.string() })),
})
export type PromptQuiz = z.infer<typeof PromptQuizSchema>

export const PromptAnswerSchema = GameTallySchema.extend({
  correct: z.boolean(),
  answerId: z.string(),
  /** **어느 단어가 단서였는지.** 이게 없으면 그냥 찍기 게임이다 §8.4 */
  clues: z.array(z.string()),
  /** 전체 정답률 */
  accuracy: z.number(),
  /** 이번 문제로 번 토큰 */
  earned: z.number(),
})
export type PromptAnswer = z.infer<typeof PromptAnswerSchema>

/* ── 멘토링 ────────────────────────────────────────────────
 *
 * 초보가 사고 고수가 판다. §8.7 SC-18 ~ SC-23
 *
 * **연락은 플랫폼 안에서만 한다.** 밖에서 거래하면 수수료도 못 받고,
 * 돈만 받고 잠수해도 못 막고, 응답률 지표도 안 쌓인다. SC-20
 */

/** 멘토 자격 근거. **숫자로 보여준다** — 「고수입니다」는 아무 말도 아니다 */
export const MentorCredentialSchema = z.object({
  styleId: z.string(),
  tier: TierSchema,
  /** 이 스타일 작품 수 */
  works: z.number(),
  /** 최근 12개 시즌 동안 받은 배지 수 (-167 확정). 같은 작품이 여러 시즌 받아도 각각 센다 */
  badges: z.number(),
  /** 상위 3작 평균. §6.4 와 같은 계산 */
  score: z.number(),
})
export type MentorCredential = z.infer<typeof MentorCredentialSchema>

/** 목록 카드 한 장. SC-18 */
export const MentorCardSchema = z.object({
  userId: z.string(),
  handle: z.string(),
  nickname: z.string(),
  profileImage: z.string().nullable(),
  topTier: TierSchema,
  /** 가르치는 스타일 */
  styleIds: z.array(z.string()),
  price: z.number(),
  /** 0~1. 거절은 여기 안 들어간다 — 거절도 응답이다 */
  responseRate: z.number(),
  /** 시간 단위. 아직 답한 적 없으면 null */
  responseHours: z.number().nullable(),
  answered: z.number(),
  works: z.array(z.object({ workId: z.string(), thumbUrl: z.string() })),
  /** 지금 물어볼 수 있는가. 멘토가 정한 하루 한도를 넘겼으면 false.
   *
   *  **목록에서 제일 먼저 읽히는 값이다** — 고르고 눌렀는데 「오늘 마감」이면
   *  그 한 번이 헛걸음이다. 프로필에만 있던 것을 카드로 끌어올렸다.
   *  🟡 아직 백엔드 계약이 아니라서 선택으로 둔다. 안 오면 열린 것으로 본다 */
  acceptingToday: z.boolean().optional(),
  /** **추천 이유.** 내 투표 기록에서 나온다. 없으면 null
   *
   *  「최근 투표에서 3번 고른 창작자입니다」 — 이미 그 감각을 좋아한다는 게
   *  데이터로 증명된 상태다. 가장 전환율이 높을 경로다. SC-18 */
  pickedByMe: z.number().nullable(),
})
export type MentorCard = z.infer<typeof MentorCardSchema>

export const MentorSortSchema = z.enum(['rating', 'response'])
export type MentorSort = z.infer<typeof MentorSortSchema>

/** GET /api/mentors?style=…&sort=… — SC-18 */
export const MentorListSchema = z.object({
  /** 추천을 목록과 나눠서 내려준다. 섞으면 왜 위에 있는지가 안 보인다 */
  recommended: z.array(MentorCardSchema),
  items: z.array(MentorCardSchema),
  total: z.number(),
})
export type MentorList = z.infer<typeof MentorListSchema>

/** 과거 답변 미리보기. 공개에 동의한 것만 */
export const MentorAnswerPreviewSchema = z.object({
  threadId: z.string(),
  styleId: z.string(),
  question: z.string(),
  excerpt: z.string(),
  helpful: z.boolean().nullable(),
  at: z.string(),
})
export type MentorAnswerPreview = z.infer<typeof MentorAnswerPreviewSchema>

/** GET /api/mentors/:userId — SC-19 */
export const MentorProfileSchema = z.object({
  userId: z.string(),
  handle: z.string(),
  nickname: z.string(),
  profileImage: z.string().nullable(),
  /** 예치를 걸 상대. **화면이 이 주소로 트랜잭션을 보낸다.**
   *
   *  `MentoringEscrow.request(mentor, styleId)` 의 첫 인자다. 멘토가 지갑을 안
   *  연결했으면 null 이고, 그때는 요청 버튼을 막아야 한다 — 예치할 곳이 없다 */
  walletAddress: z.string().nullable(),
  price: z.number(),
  responseRate: z.number(),
  responseHours: z.number().nullable(),
  answered: z.number(),
  /** 자격 근거. 스타일별로 한 줄씩 */
  credentials: z.array(MentorCredentialSchema),
  /** 자격을 볼 때 거슬러 보는 시즌 수 (-167 확정) */
  badgeWindow: z.number(),
  /** 그 안에서 필요한 배지 수 */
  badgesRequired: z.number(),
  bestWorks: z.array(
    z.object({
      workId: z.string(),
      title: z.string(),
      thumbUrl: z.string(),
      styleId: z.string(),
      rating: z.number(),
    }),
  ),
  answers: z.array(MentorAnswerPreviewSchema),
  /** 오늘 더 받을 수 있는가. 멘토가 정한 하루 한도 */
  acceptingToday: z.boolean(),
})
export type MentorProfile = z.infer<typeof MentorProfileSchema>

/** POST /api/mentorings — SC-20 */
export const MentorAskResultSchema = z.object({
  threadId: z.string(),
  /** 예치된 토큰. 거절·72시간 초과 시 돌아온다 */
  escrowed: z.number(),
  balanceAfter: z.number(),
  expiresAt: z.string(),
})
export type MentorAskResult = z.infer<typeof MentorAskResultSchema>

export const MentoringStatusSchema = z.enum([
  /** 예치 완료, 멘토 응답 대기 */
  'PENDING',
  /** 멘토가 수락. 답변 작성 중 */
  'ACCEPTED',
  'ANSWERED',
  'DECLINED',
  /** 72시간 초과. 자동 반환 */
  'EXPIRED',
])
export type MentoringStatus = z.infer<typeof MentoringStatusSchema>

/** 받은 요청 한 건. SC-21 */
export const MentoringRequestSchema = z.object({
  threadId: z.string(),
  status: MentoringStatusSchema,
  asker: z.object({ handle: z.string(), nickname: z.string() }),
  styleId: z.string(),
  question: z.string(),
  /** 질문에 붙인 작품. 안 붙일 수도 있다 */
  work: z.object({ workId: z.string(), thumbUrl: z.string() }).nullable(),
  price: z.number(),
  askedAt: z.string(),
  /** 남은 시간(분). 지나면 자동 반환이라 멘토가 알아야 한다 */
  minutesLeft: z.number(),
  /** 거절 서명에 쓴다 */
  escrowRequestId: z.string().nullable(),
})
export type MentoringRequest = z.infer<typeof MentoringRequestSchema>

/** GET /api/mentorings/inbox — SC-21 */
export const MentorInboxSchema = z.object({
  items: z.array(MentoringRequestSchema),
  /** 오늘 받은 수 / 하루 한도 */
  todayCount: z.number(),
  dailyLimit: z.number(),
  responseRate: z.number(),
})
export type MentorInbox = z.infer<typeof MentorInboxSchema>

/** GET /api/mentorings/:id — SC-22 */
export const MentoringThreadSchema = z.object({
  threadId: z.string(),
  status: MentoringStatusSchema,
  /** 내가 어느 쪽인가. 화면이 통째로 갈린다 */
  myRole: z.enum(['asker', 'mentor']),
  mentor: z.object({ userId: z.string(), handle: z.string(), nickname: z.string() }),
  asker: z.object({ handle: z.string(), nickname: z.string() }),
  styleId: z.string(),
  question: z.string(),
  work: z
    .object({ workId: z.string(), thumbUrl: z.string(), width: z.number(), height: z.number() })
    .nullable(),
  price: z.number(),
  askedAt: z.string(),

  answer: z
    .object({
      text: z.string(),
      /** 멘토가 직접 고쳐 본 것. **말보다 이게 빠를 때가 있다** */
      images: z.array(z.object({ url: z.string(), caption: z.string() })),
      at: z.string(),
    })
    .nullable(),

  /** 요청자가 남긴 평가. 아직이면 null */
  helpful: z.boolean().nullable(),
  /** 공개 아카이브 전환 동의. 요청자만 바꿀 수 있다 */
  archived: z.boolean(),
  /** 🟡 미결 13 — 수익 분배 비율. 서버가 확정값을 내려준다 */
  archiveShare: z.object({ mentor: z.number(), asker: z.number() }),
  minutesLeft: z.number().nullable(),
  /** 컨트랙트가 발급한 예치 번호.
   *
   *  **멘토가 거절할 때 필요하다** — `decline(id)` 는 멘토 본인만 부를 수 있어서
   *  서버가 대신 못 한다. 화면이 이 번호로 서명한다 */
  escrowRequestId: z.string().nullable(),
})
export type MentoringThread = z.infer<typeof MentoringThreadSchema>

/* ── 운영 ──────────────────────────────────────────────────
 *
 * §8.10 SC-29 ~ SC-32.
 *
 * **집계를 고치는 응답은 없다.** 컨트랙트에 그런 함수가 없으므로 API 에도
 * 화면에도 없어야 한다. 이 원칙이 깨지면 「우리도 못 고칩니다」가 거짓말이
 * 된다. 제재는 앞으로를 막는 것이지 지난 기록을 지우는 것이 아니다.
 */

/** 스타일 한 줄의 운영 지표 */
export const AdminStyleStatSchema = z.object({
  styleId: z.string(),
  works: z.number(),
  /** Evaluation 이 응답하지 않으면 null — 0 경기가 아니다 */
  matches: z.number().nullable(),
  avgRating: z.number().nullable(),
  /** AI 분류 정확도. **이게 나빠지면 레이팅이 엉뚱한 스타일에 쌓인다**
   *
   *  **null 은 「분석 결과가 없다」는 뜻이다.** 0 으로 내려받으면 화면이 0.85 미만을
   *  빨갛게 칠해서, 아직 한 장도 분석하지 않은 화풍이 망가진 것처럼 보인다 */
  accuracy: z.number().nullable(),
  appeals: z.number(),
  isActive: z.boolean(),
  /** 응답하지 않은 조각(서비스). 비어 있으면 전부 받았다. 그 조각의 칸은 0 이 아니라 null 로 온다(6단계 정책 6) */
  unavailable: z.array(z.string()).default([]),
})
export type AdminStyleStat = z.infer<typeof AdminStyleStatSchema>

/** 어뷰징 의심 한 줄. 근거는 **문장으로** 온다 */
export const AbuseSuspectSchema = z.object({
  handle: z.string(),
  nickname: z.string(),
  /** 「작품 0개, 투표 1,904회, 골드 통과율 38%…」 */
  reason: z.string(),
  status: z.enum(['REVIEW', 'REWARD_BLOCKED', 'SUSPENDED']),
})
export type AbuseSuspect = z.infer<typeof AbuseSuspectSchema>

/** GET /api/admin/dashboard — SC-29 */
export const AdminDashboardSchema = z.object({
  /** 맨 위에 강조한다. **대기열을 비우러 오는 화면이다** */
  queue: z.object({
    /** 칸마다 따로 받는다. 그 서비스가 응답하지 않으면 null — 0 이 아니다 */
    review: z.number().nullable(),
    reports: z.number(),
    appeals: z.number().nullable(),
  }),
  today: z.object({
    signups: z.number(),
    uploads: z.number().nullable(),
    sessions: z.number().nullable(),
    generates: z.number().nullable(),
  }),
  styles: z.array(AdminStyleStatSchema),
  abuse: z.array(AbuseSuspectSchema),
  season: z.object({
    no: z.number(),
    /** 마감까지 남은 일수 */
    daysLeft: z.number(),
    sealAt: z.string(),
  }),
  /** 응답하지 않은 조각(서비스). 비어 있으면 전부 받았다. 그 조각의 칸은 0 이 아니라 null 로 온다(6단계 정책 6) */
  unavailable: z.array(z.string()).default([]),
})
export type AdminDashboard = z.infer<typeof AdminDashboardSchema>

/** 반려 사유. **반드시 고르게 한다** — 창작자에게 이유가 가고,
 *  이의신청 때 판단 근거가 남는다. SC-30 */
export const RejectReasonSchema = z.enum([
  'SEXUAL',
  'VIOLENCE',
  'HATE',
  'COPYRIGHT',
  'NOT_AI',
  'DUPLICATE',
  'OTHER',
])
export type RejectReason = z.infer<typeof RejectReasonSchema>

export const ReviewTabSchema = z.enum(['pending', 'appeal', 'done'])
export type ReviewTab = z.infer<typeof ReviewTabSchema>

/** 검수 한 건. SC-30 */
export const ReviewItemSchema = z.object({
  workId: z.string(),
  mediumUrl: z.string(),
  width: z.number(),
  height: z.number(),
  creator: z.object({ handle: z.string(), nickname: z.string() }),
  styleId: z.string(),
  /** 스튜디오에서 만든 것인지 밖에서 올린 것인지 */
  source: z.enum(['STUDIO', 'UPLOAD']),
  /** 자동 판정. **경계 구간만 사람에게 온다** — 0~1 */
  scores: z.object({ sexual: z.number(), violence: z.number(), hate: z.number() }),
  /** 이 창작자의 이전 반려 수. 반복인지 처음인지가 판단을 바꾼다 */
  priorRejections: z.number(),
  submittedAt: z.string(),
  /** 이의신청 탭에서만. 창작자가 쓴 반론 */
  appeal: z
    .object({ text: z.string(), at: z.string(), rejectedFor: RejectReasonSchema })
    .nullable(),
  /** 처리함 탭에서만 */
  decision: z
    .object({
      approved: z.boolean(),
      reason: RejectReasonSchema.nullable(),
      note: z.string(),
      at: z.string(),
    })
    .nullable(),
})
export type ReviewItem = z.infer<typeof ReviewItemSchema>

/** GET /api/admin/works?tab=… */
export const ReviewQueueSchema = z.object({
  items: z.array(ReviewItemSchema),
  counts: z.object({ pending: z.number(), appeal: z.number(), done: z.number() }),
})
export type ReviewQueue = z.infer<typeof ReviewQueueSchema>

export const AdminUserStatusSchema = z.enum(['NORMAL', 'REVIEW', 'REWARD_BLOCKED', 'SUSPENDED'])
export type AdminUserStatus = z.infer<typeof AdminUserStatusSchema>

/** 유저 한 줄. SC-31 */
export const AdminUserSchema = z.object({
  handle: z.string(),
  nickname: z.string(),
  joinedAt: z.string(),
  /** Artwork·Evaluation 이 응답하지 않으면 null — 0 이 아니다 */
  works: z.number().nullable(),
  votes: z.number().nullable(),
  /** 골드 스탠다드 통과율. **어뷰징 판정의 핵심 숫자다** */
  goldPassRate: z.number().nullable(),
  /** 쌍당 평균 초. 너무 빠르면 안 보고 찍는 것이다 */
  secPerPair: z.number().nullable(),
  status: AdminUserStatusSchema,
  /** 판정 근거. **라벨만으로는 판단을 못 한다** */
  note: z.string().nullable(),
  /** 응답하지 않은 조각(서비스). 비어 있으면 전부 받았다. 그 조각의 칸은 0 이 아니라 null 로 온다(6단계 정책 6) */
  unavailable: z.array(z.string()).default([]),
})
export type AdminUser = z.infer<typeof AdminUserSchema>

export const AdminUserListSchema = z.object({
  items: z.array(AdminUserSchema),
  total: z.number(),
  /** 응답하지 않은 조각(서비스). 비어 있으면 전부 받았다. 그 조각의 칸은 0 이 아니라 null 로 온다(6단계 정책 6) */
  unavailable: z.array(z.string()).default([]),
})
export type AdminUserList = z.infer<typeof AdminUserListSchema>

/** 분류 이의신청. **창작자가 대표 스타일 변경 1회를 이미 쓴 뒤의 마지막 경로다** */
export const StyleAppealSchema = z.object({
  appealId: z.string(),
  workId: z.string(),
  thumbUrl: z.string(),
  fromStyleId: z.string(),
  toStyleId: z.string(),
  creator: z.string(),
  reason: z.string(),
  /** AI 가 매긴 두 스타일의 점수. 사람이 판단할 근거다 */
  confidence: z.object({ from: z.number(), to: z.number() }),
  at: z.string(),
})
export type StyleAppeal = z.infer<typeof StyleAppealSchema>

/* ── 보상 청구 운영 재처리(결정 #33) ─────────────────────────
 *
 * 투표·게임 보상 청구마다 결과 상태가 있다. 일시 장애는 재전송 worker 가 알아서 다시 보내고,
 * 영구 거절·재시도 한도 초과만 FAILED 로 멈춘다. 운영자는 FAILED 를 보고 **같은 청구 번호로**
 * 다시 보낸다 — 새 번호를 만들지 않으므로 두 번 지급되지 않는다. */

export const RewardKindSchema = z.enum(['SESSION', 'GAME'])
export type RewardKind = z.infer<typeof RewardKindSchema>

export const RewardClaimStatusSchema = z.enum([
  'FAILED',
  'PENDING',
  'DELIVERED',
  'WITHHELD_SANCTION',
  'WALLET_NOT_LINKED',
  'INACTIVE_MEMBER',
])
export type RewardClaimStatus = z.infer<typeof RewardClaimStatusSchema>

/** 보상 청구 한 줄 */
export const AdminRewardClaimSchema = z.object({
  kind: RewardKindSchema,
  claimId: z.number(),
  userId: z.number(),
  amount: z.number(),
  attempts: z.number(),
  /** 마지막 실패 사유. 서버 오류 코드·메시지 그대로다 */
  lastError: z.string().nullable(),
  closedAt: z.string().nullable(),
  status: z.string(),
})
export type AdminRewardClaim = z.infer<typeof AdminRewardClaimSchema>

/** GET /api/admin/rewards?kind=session|game&status=&page=&size= */
export const AdminRewardPageSchema = z.object({
  items: z.array(AdminRewardClaimSchema),
  total: z.number(),
})
export type AdminRewardPage = z.infer<typeof AdminRewardPageSchema>

/** POST /api/admin/rewards/{kind}/{claimId}/retry.
 *  REQUEUED 는 재전송 worker 가 곧 보낸다, ALREADY_ACCEPTED 는 이미 접수돼 있어 전달로 닫았다 */
export const RewardRetrySchema = z.object({
  claimId: z.number(),
  result: z.enum(['REQUEUED', 'ALREADY_ACCEPTED']),
  blockchainStatus: z.string().nullable(),
})
export type RewardRetry = z.infer<typeof RewardRetrySchema>

/** GET /api/admin/styles — SC-32 */
export const AdminStylesSchema = z.object({
  styles: z.array(AdminStyleStatSchema),
  appeals: z.array(StyleAppealSchema),
  /** 응답하지 않은 조각(서비스). 비어 있으면 전부 받았다. 그 조각의 칸은 0 이 아니라 null 로 온다(6단계 정책 6) */
  unavailable: z.array(z.string()).default([]),
})
export type AdminStyles = z.infer<typeof AdminStylesSchema>
