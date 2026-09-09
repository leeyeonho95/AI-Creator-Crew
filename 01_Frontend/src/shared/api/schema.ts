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
  subStyleIds: z.array(z.string()),
  hashtags: z.array(z.string()),
  description: z.string().nullable(),

  /** 경기 10회 미만이면 rating 이 null 이다. 서버가 안 내려준다 */
  rating: z.number().nullable(),
  matchCount: z.number(),
  winRate: z.number().nullable(),
  styleRank: z.number().nullable(),

  prompt: PromptSchema,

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
