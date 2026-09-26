import type { ZodType } from 'zod'

/* API 클라이언트.
 *
 * 규격은 02_Backend/docs/frontend-api-contract.md (MR !23) 가 정본이다.
 *
 * 네 가지를 이 층에서 끝낸다. 화면은 아무것도 몰라도 된다.
 *   1. 성공 응답의 `{data:…}` 껍데기를 벗긴다
 *   2. 상태 변경 요청에 CSRF 헤더를 붙인다
 *   3. 401 이면 토큰을 한 번 갱신하고 한 번만 재시도한다
 *   4. 서버 오류 코드를 우리 코드로 옮긴다
 */

const BASE = import.meta.env.VITE_API_BASE ?? '/api'

/** 브라우저를 직접 보내야 하는 자리(OAuth 시작)에서 쓴다 */
export const API_BASE = BASE

/** 화면이 분기에 쓰는 코드. 서버 코드와 이름이 다르므로 아래에서 옮겨 적는다. */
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
  /** 관리자가 자기 자신에게 제재를 걸려 했다(6단계 정책 7). 등급과 상관없이 막는다 */
  | 'SELF_SANCTION_FORBIDDEN'
  | 'UNAUTHORIZED'
  | 'FORBIDDEN'
  | 'NOT_FOUND'
  | 'VALIDATION_ERROR'
  /** 위 목록에 없는 것. 서버가 새 코드를 추가하면 여기로 떨어진다 */
  | 'UNKNOWN'

/* 서버 코드 → 화면 코드.
 *
 * **31 군데가 이미 왼쪽 이름으로 분기하고 있다.** 그 31 곳을 고치는 대신
 * 경계에서 한 번 옮긴다. 이름이 달라진 것을 모르고 지나가면 조건문이
 * 조용히 죽는다 — 화면은 멀쩡해 보이고 분기만 안 탄다.
 *
 * 새 코드가 생기면 여기 한 줄만 추가한다. */
const CODE_MAP: Record<string, ApiErrorCode> = {
  UNAUTHENTICATED: 'UNAUTHORIZED',
  ACCESS_DENIED: 'FORBIDDEN',
  RESOURCE_NOT_FOUND: 'NOT_FOUND',
  VALIDATION_FAILED: 'VALIDATION_ERROR',
  INVALID_REQUEST: 'VALIDATION_ERROR',
  NICKNAME_ALREADY_EXISTS: 'VALIDATION_ERROR',
  INSUFFICIENT_BALANCE: 'INSUFFICIENT_TOKEN',
  VOTE_SESSION_EXPIRED: 'SESSION_EXPIRED',
}

const KNOWN = new Set<string>([
  'INSUFFICIENT_TOKEN',
  'DUPLICATE_IMAGE',
  'SESSION_EXPIRED',
  'SESSION_ALREADY_FINISHED',
  'STYLE_CHANGE_USED',
  'DAILY_QUOTA_EXCEEDED',
  'NOT_ENOUGH_WORKS',
  'MENTORING_EXPIRED',
  // 지갑 연결 (Jira -219). 서버가 이 이름 그대로 내려주므로 CODE_MAP 이 아니라 여기다
  'WALLET_ALREADY_LINKED',
  'WALLET_MISMATCH',
  'SELF_SANCTION_FORBIDDEN',
  'UNAUTHORIZED',
  'FORBIDDEN',
  'NOT_FOUND',
  'VALIDATION_ERROR',
])

function normalizeCode(raw: unknown): ApiErrorCode {
  if (typeof raw !== 'string') return 'UNKNOWN'
  if (raw in CODE_MAP) return CODE_MAP[raw]!
  if (KNOWN.has(raw)) return raw as ApiErrorCode
  return 'UNKNOWN'
}

export class ApiError extends Error {
  // erasableSyntaxOnly 때문에 생성자 파라미터 프로퍼티를 쓸 수 없다. 필드를 따로 선언한다.
  readonly status: number
  readonly code: ApiErrorCode
  /** 서버가 실제로 보낸 코드. 옮겨 적기 전 값이라 문의·로그에 쓴다 */
  readonly serverCode: string
  /** 폼 입력 오류. 필드별 메시지를 그대로 화면에 붙일 수 있다 */
  readonly fields: unknown[]
  /** 백엔드 로그와 이어붙이는 값. 문의가 오면 이걸로 찾는다 */
  readonly traceId?: string
  readonly detail?: unknown

  constructor(init: {
    status: number
    code: ApiErrorCode
    serverCode: string
    message: string
    fields?: unknown[]
    traceId?: string
    detail?: unknown
  }) {
    super(init.message)
    this.name = 'ApiError'
    this.status = init.status
    this.code = init.code
    this.serverCode = init.serverCode
    this.fields = init.fields ?? []
    this.traceId = init.traceId
    this.detail = init.detail
  }
}

/** react-query 에 넘기는 재시도 판단.
 *
 * **기본값(`retry: 1`)이 화면을 멈춘 적이 있다.** react-query 는 재시도를
 * 미룰 때 `canContinue()` 로 창을 보는데, 거기에
 * `document.visibilityState !== 'hidden'` 이 들어 있다. 배경 탭이면
 * 재시도가 「보류」로 들어가고 탭을 다시 볼 때까지 안 깨어난다. 그동안
 * 쿼리는 `pending` 이라 화면은 로딩 뼈대로 남는다 — 없는 작품·없는 사람
 * 주소를 배경 탭으로 열면 404 화면이 영영 안 떴다.
 *
 * **4xx 는 한 번 더 불러도 같은 답이 온다.** 재시도할 이유가 없으니 바로
 * 오류로 끝낸다. 그러면 보류 구간 자체가 안 생긴다. 서버가 넘어졌거나
 * 네트워크가 끊긴 것(5xx·`TypeError`)만 한 번 더 부른다. */
export function retryQuery(failureCount: number, error: unknown) {
  if (error instanceof ApiError && error.status >= 400 && error.status < 500) return false
  return failureCount < 1
}

/** 정말로 「없는 것」인가.
 *
 * **오류를 전부 없음으로 말하면 안 된다.** 서버가 잠깐 넘어졌을 때
 * 「없는 사용자입니다」라고 하면, 사용자는 계정이 사라진 줄 안다. 그리고
 * 개발 중에는 목 서버가 이 판을 못 잡으면 `/api/*` 가 전부 프록시로 새어
 * 502 가 되는데, 그때도 같은 말이 떴다 — 새로고침하면 낫는 그 증상이다.
 *
 * 404 만 없음이다. 나머지는 「불러오지 못했습니다」로 말하고 다시 시도를 준다. */
export function isNotFound(error: unknown) {
  return error instanceof ApiError && error.status === 404
}

/** 오류 응답. **성공과 달리 껍데기가 없다** — 최상위에 code 가 온다 */
function parseErrorBody(body: unknown) {
  const b = (typeof body === 'object' && body !== null ? body : {}) as Record<string, unknown>
  return {
    serverCode: typeof b['code'] === 'string' ? b['code'] : '',
    code: normalizeCode(b['code']),
    message: typeof b['message'] === 'string' ? b['message'] : '',
    fields: Array.isArray(b['fields']) ? b['fields'] : [],
    traceId: typeof b['traceId'] === 'string' ? b['traceId'] : undefined,
    detail: b['details'] ?? b['detail'],
  }
}

/** 성공 응답은 `{data:…}` 로 감싸여 온다. 벗겨서 스키마에 넘긴다. */
function unwrap(json: unknown): unknown {
  if (typeof json === 'object' && json !== null && 'data' in json) {
    return (json as { data: unknown }).data
  }
  return json
}

/* CSRF 쿠키를 찾는다.
 *
 * ⚠ **이름이 환경마다 다르다.** 기본값은 `AICC_XSRF_TOKEN` 인데 dev 배포는
 *   `CSRF_COOKIE_NAME=AICC_DEV_XSRF_TOKEN` 으로 덮어쓴다
 *   (`06_Infra/docker-compose.dev.yml`). dev 와 prod 가 같은 도메인
 *   `j15a302.p.ssafy.io` 에 `/dev` 와 `/` 로 같이 올라가서 쿠키가 섞이기
 *   때문이다.
 *
 *   이름을 하나로 박아두면 **dev 배포에서 상태를 바꾸는 요청이 전부 403** 이
 *   된다. 로그인도 투표도 업로드도 안 된다. 실제로 그랬다.
 *
 * 그래서 `*XSRF_TOKEN` 으로 끝나는 쿠키를 찾는다. 정확한 이름이 있으면 그걸
 * 먼저 쓰고, 없으면 접두어가 붙은 것을 받아들인다. 새 환경이 생겨도 안 깨진다.
 *
 * ⚠⚠ **둘이 동시에 보일 수 있다.** prod 쿠키는 `Path=/` 라 `/dev` 페이지에서도
 *   `document.cookie` 에 같이 나온다(dev 쿠키는 `Path=/dev` 라 반대는 아니다).
 *   그래서 `AICC_XSRF_TOKEN` 을 먼저 찾으면 **dev 화면이 prod 토큰을 dev 서버로
 *   보낸다.** 가입도 로그인도 투표도 전부 403 이다.
 *
 *   `/` 를 먼저 열어본 사람에게만 생기고, prod 가 아직 안 떠 있으면 드러나지도
 *   않는다. master 머지 직후부터 터진다.
 *
 *   그래서 **지금 서빙되는 경로에 맞는 이름을 먼저 본다.** `BASE_URL` 이
 *   `/dev/` 면 `AICC_DEV_XSRF_TOKEN` 이 우리 것이다 — 인프라가 그 규칙으로
 *   이름을 지었다(`06_Infra/docker-compose.dev.yml`). */
const CSRF_EXACT = 'AICC_XSRF_TOKEN'
const CSRF_SUFFIX = 'XSRF_TOKEN'

/** 서브경로로 서빙 중이면 그 이름이 붙은 쿠키가 우리 것이다. `/dev/` → `AICC_DEV_XSRF_TOKEN` */
const CSRF_SCOPED: string | null = (() => {
  const seg = (import.meta.env.BASE_URL ?? '/').split('/').filter(Boolean)[0]
  return seg ? `AICC_${seg.toUpperCase()}_${CSRF_SUFFIX}` : null
})()

function readCookie(name: string): string | null {
  const hit = document.cookie.split('; ').find((c) => c.startsWith(name + '='))
  return hit ? decodeURIComponent(hit.slice(name.length + 1)) : null
}

function readCsrf(): string | null {
  // 내 경로의 것을 먼저. 루트 배포(`/`)에는 이 이름이 없다
  if (CSRF_SCOPED) {
    const scoped = readCookie(CSRF_SCOPED)
    if (scoped) return scoped
  } else {
    const exact = readCookie(CSRF_EXACT)
    if (exact) return exact
  }

  /* 이름이 바뀌어도 살아남게 두는 자리. 다만 서브경로에 있는 동안에는
     루트 쿠키를 집으면 안 된다 — 그게 위에 적은 403 이다 */
  for (const raw of document.cookie.split('; ')) {
    const eq = raw.indexOf('=')
    if (eq < 0) continue
    const key = raw.slice(0, eq)
    if (CSRF_SCOPED && key === CSRF_EXACT) continue
    if (key.endsWith(CSRF_SUFFIX)) return decodeURIComponent(raw.slice(eq + 1))
  }
  return null
}

/** 상태를 바꾸는 요청에만 CSRF 를 붙인다. 조회에 붙이면 캐시가 갈린다 */
const SAFE = new Set(['GET', 'HEAD', 'OPTIONS'])

/* 토큰 갱신.
 *
 * **동시에 터진 401 을 하나로 합친다.** 화면 하나가 대여섯 개를 같이 부르는데
 * 각자 refresh 를 쏘면 서버가 세션을 그만큼 회전시키고, 마지막 것만 살아남아
 * 나머지가 다시 401 이 된다. */
let refreshing: Promise<boolean> | null = null

/* **한 번 실패하면 다시 두드리지 않는다.**
 *
 * 단일 비행은 동시에 터진 401 만 묶는다. 비로그인 상태로 화면을 돌아다니면
 * 요청마다 401 → 갱신 → 401 이 새로 돈다. 실제로 재보니 232 번을 쐈다.
 * 서버 입장에서는 로그인도 안 한 브라우저가 갱신을 난사하는 꼴이다.
 *
 * 성공한 응답이 하나라도 오면 푼다 — 로그인하면 저절로 풀린다는 뜻이라
 * 로그인 성공 자리에 따로 배선할 게 없다. */
let gaveUp = false

function refreshOnce(): Promise<boolean> {
  if (gaveUp) return Promise.resolve(false)

  refreshing ??= (async () => {
    try {
      const csrf = readCsrf()
      const res = await fetch(`${BASE}/auth/refresh`, {
        method: 'POST',
        credentials: 'include',
        headers: csrf ? { 'X-XSRF-TOKEN': csrf } : {},
      })
      if (!res.ok) gaveUp = true
      return res.ok
    } catch {
      gaveUp = true
      return false
    } finally {
      /* **바로 비운다.** setTimeout 으로 미루면 그 사이에 온 401 이 방금의
         결과를 그대로 받아 간다. 성공을 물고 있으면 진짜로 만료된 다음 요청이
         갱신을 건너뛰고, 실패를 물고 있으면 멀쩡한 세션을 버린다.
         이미 기다리는 쪽은 약속을 들고 있으므로 변수를 비워도 안전하다 */
      refreshing = null
    }
  })()
  return refreshing
}

/** 갱신까지 실패했을 때 앱이 할 일. main 에서 캐시 비우기·로그인 이동을 꽂는다 */
let onAuthLost: (() => void) | null = null
export function setAuthLostHandler(fn: () => void) {
  onAuthLost = fn
}

interface RequestOptions extends Omit<RequestInit, 'body'> {
  body?: unknown
  query?: Record<string, string | number | boolean | undefined>
}

/** JSON 봉투가 아닌 공개 텍스트 응답을 읽는다. CSV처럼 원문이 계약인 조회에만 쓴다. */
export async function requestText(
  path: string,
  options: Pick<RequestOptions, 'query' | 'headers'> = {},
): Promise<string> {
  const url = new URL(`${BASE}${path}`, window.location.origin)
  for (const [key, value] of Object.entries(options.query ?? {})) {
    if (value !== undefined) url.searchParams.set(key, String(value))
  }

  const res = await fetch(url.toString(), {
    credentials: 'include',
    headers: options.headers,
  })
  if (!res.ok) {
    const raw: unknown = await res.json().catch(() => null)
    const e = parseErrorBody(raw)
    throw new ApiError({
      status: res.status,
      code: e.code,
      serverCode: e.serverCode,
      message: e.message || res.statusText,
      fields: e.fields,
      traceId: e.traceId ?? res.headers.get('X-Trace-Id') ?? undefined,
      detail: e.detail,
    })
  }

  return res.text()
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
  const method = (rest.method ?? 'GET').toUpperCase()

  async function send(): Promise<Response> {
    const csrf = SAFE.has(method) ? null : readCsrf()
    return fetch(url.toString(), {
      ...rest,
      // 인증은 httpOnly 쿠키다. 토큰을 자바스크립트로 읽거나 싣지 않는다
      credentials: 'include',
      headers: {
        ...(isFormData ? {} : body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(csrf ? { 'X-XSRF-TOKEN': csrf } : {}),
        ...headers,
      },
      body: isFormData ? body : body !== undefined ? JSON.stringify(body) : undefined,
    })
  }

  let res = await send()

  /* 401 이면 한 번만 갱신하고 한 번만 다시 보낸다.
     갱신 요청 자체는 이 경로를 타지 않는다 — 무한 반복이 된다 */
  if (res.status === 401 && !path.startsWith('/auth/refresh')) {
    const ok = await refreshOnce()
    if (ok) {
      res = await send()
    } else {
      onAuthLost?.()
    }
  }

  if (!res.ok) {
    const raw: unknown = await res.json().catch(() => null)
    const e = parseErrorBody(raw)
    throw new ApiError({
      status: res.status,
      code: e.code,
      serverCode: e.serverCode,
      message: e.message || res.statusText,
      fields: e.fields,
      traceId: e.traceId ?? res.headers.get('X-Trace-Id') ?? undefined,
      detail: e.detail,
    })
  }

  // 통하는 응답이 하나라도 오면 다시 갱신을 시도할 수 있게 푼다
  gaveUp = false

  if (res.status === 204) return schema.parse(undefined)

  const json: unknown = await res.json()
  const data = unwrap(json)
  const parsed = schema.safeParse(data)

  if (!parsed.success) {
    // 던지지 않는다. 목 데이터로 작업하는 동안 화면이 멈추면 안 된다.
    // 응답이 계약과 달라진 순간을 알아채는 게 목적이다.
    console.error(`[schema] ${path} 응답이 스키마와 다르다`, parsed.error.issues, data)
    return data as T
  }

  return parsed.data
}
