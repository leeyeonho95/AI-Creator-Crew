import type { ZodType } from 'zod'

/* API 클라이언트.
 *
 * 두 가지를 강제한다.
 *   1. 실패는 code 로 분기한다. message 를 화면에 그대로 뿌리지 않는다.
 *   2. 응답은 Zod 로 검증한다. 모양이 다르면 화면이 깨지기 전에 콘솔에 찍힌다.
 *
 * 규격은 docs/design/BE-협의사항.md §2-5, §2-6 참조.
 */

const BASE = import.meta.env.VITE_API_BASE ?? '/api'

/** BE 협의사항 §2-5 의 코드 목록. */
export type ApiErrorCode =
  | 'INSUFFICIENT_TOKEN'
  | 'DUPLICATE_IMAGE'
  | 'SESSION_EXPIRED'
  | 'SESSION_ALREADY_FINISHED'
  | 'STYLE_CHANGE_USED'
  | 'DAILY_QUOTA_EXCEEDED'
  | 'NOT_ENOUGH_WORKS'
  | 'MENTORING_EXPIRED'
  /** 지갑 연결 (Jira -219) — 다른 계정이 쓰는 주소 */
  | 'WALLET_ALREADY_LINKED'
  /** 지갑 연결 — 이 계정에 이미 다른 주소가 있다 */
  | 'WALLET_MISMATCH'
  | 'UNAUTHORIZED'
  | 'FORBIDDEN'
  | 'NOT_FOUND'
  | 'VALIDATION_ERROR'
  /** 위 목록에 없는 것. BE 가 새 코드를 추가하면 여기로 떨어진다 */
  | 'UNKNOWN'

export class ApiError extends Error {
  // erasableSyntaxOnly 때문에 생성자 파라미터 프로퍼티를 쓸 수 없다. 필드를 따로 선언한다.
  readonly status: number
  readonly code: ApiErrorCode
  readonly detail?: unknown

  constructor(status: number, code: ApiErrorCode, message: string, detail?: unknown) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.detail = detail
  }
}

/** 응답 본문이 협의된 에러 모양인지 본다. */
function parseErrorBody(body: unknown): { code: ApiErrorCode; message: string; detail?: unknown } {
  if (typeof body === 'object' && body !== null && 'code' in body) {
    const b = body as { code: unknown; message?: unknown; detail?: unknown }
    return {
      code: typeof b.code === 'string' ? (b.code as ApiErrorCode) : 'UNKNOWN',
      message: typeof b.message === 'string' ? b.message : '',
      detail: b.detail,
    }
  }
  return { code: 'UNKNOWN', message: '' }
}

interface RequestOptions extends Omit<RequestInit, 'body'> {
  body?: unknown
  /** 응답 스키마. 주면 검증하고, 안 주면 그대로 통과시킨다 */
  query?: Record<string, string | number | boolean | undefined>
}

export async function request<T>(
  path: string,
  schema: ZodType<T>,
  options: RequestOptions = {},
): Promise<T> {
  const { body, query, headers, ...rest } = options

  const url = new URL(`${BASE}${path}`, window.location.origin)
  if (query) {
    for (const [k, v] of Object.entries(query)) {
      if (v !== undefined) url.searchParams.set(k, String(v))
    }
  }

  const isFormData = body instanceof FormData

  const res = await fetch(url.toString(), {
    ...rest,
    // 인증은 httpOnly 쿠키다. 토큰을 헤더에 싣지 않는다. BE 협의 §2-6
    credentials: 'include',
    headers: {
      ...(isFormData ? {} : body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...headers,
    },
    body: isFormData ? body : body !== undefined ? JSON.stringify(body) : undefined,
  })

  if (!res.ok) {
    const raw = await res.json().catch(() => null)
    const { code, message, detail } = parseErrorBody(raw)
    throw new ApiError(res.status, code, message || res.statusText, detail)
  }

  if (res.status === 204) return schema.parse(undefined)

  const json: unknown = await res.json()
  const parsed = schema.safeParse(json)

  if (!parsed.success) {
    // 던지지 않는다. 목 데이터로 작업하는 동안 화면이 멈추면 안 된다.
    // BE 응답이 협의와 달라진 순간을 알아채는 게 목적이다.
    console.error(`[schema] ${path} 응답이 스키마와 다르다`, parsed.error.issues, json)
    return json as T
  }

  return parsed.data
}
