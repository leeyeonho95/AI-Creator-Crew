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

/** 커서 페이지네이션. 모든 목록이 이 모양이다. §2-4 */
export function pageOf<T extends z.ZodTypeAny>(item: T) {
  return z.object({
    items: z.array(item),
    nextCursor: z.string().nullable(),
    hasNext: z.boolean(),
  })
}

export const StyleSchema = z.object({
  id: z.string(),
  name: z.string(),
  slug: z.string(),
  // color 는 없다. 스타일을 색으로 구분하지 않는다. 명세 §7.3
  sortOrder: z.number(),
  isActive: z.boolean(),
})
export type Style = z.infer<typeof StyleSchema>
