import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it } from 'vitest'
import { http, HttpResponse } from 'msw'
import { setupServer } from 'msw/node'
import { z } from 'zod'
import { ApiError, request, retryQuery, setAuthLostHandler } from './client'
import { pageOf } from './schema'

/* API 클라이언트가 MR !23 계약을 지키는지.
 *
 * **이 파일이 없으면 다음에 또 조용히 어긋난다.** 이번에 실제로 그랬다 —
 * 서버는 RESOURCE_NOT_FOUND 를 보내는데 화면은 NOT_FOUND 로 분기하고 있어서
 * 조건문 서른한 개가 그냥 안 타는 상태였고, 화면은 멀쩡해 보였다.
 *
 * jsdom 의 origin 은 localhost:3000 이라 상대 경로로 부른다.
 */

const server = setupServer()

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }))

/* 「갱신 포기」는 모듈 수준 상태라 테스트 사이에 남는다.
   통하는 응답이 하나 오면 풀리므로 매번 200 을 한 번 태워서 초기화한다 —
   프로덕션에서 로그인이 되면 저절로 풀리는 것과 같은 경로다 */
beforeEach(async () => {
  server.use(http.get('/api/__reset', () => HttpResponse.json({ nickname: 'r' })))
  await request('/__reset', Body).catch(() => null)
  server.resetHandlers()
})

afterEach(() => {
  server.resetHandlers()
  document.cookie = 'AICC_XSRF_TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT'
})
afterAll(() => server.close())

const Body = z.object({ nickname: z.string() })

describe('성공 응답', () => {
  it('{data} 껍데기를 벗겨서 스키마에 넘긴다', async () => {
    server.use(http.get('/api/users/me', () => HttpResponse.json({ data: { nickname: '레인' } })))
    await expect(request('/users/me', Body)).resolves.toEqual({ nickname: '레인' })
  })

  it('껍데기가 없는 응답도 그대로 통과시킨다 — 목이 아직 안 감싼 것이 많다', async () => {
    server.use(http.get('/api/users/me', () => HttpResponse.json({ nickname: '레인' })))
    await expect(request('/users/me', Body)).resolves.toEqual({ nickname: '레인' })
  })
})

describe('오류 응답', () => {
  it('서버 코드를 화면 코드로 옮긴다', async () => {
    server.use(
      http.get('/api/works/9', () =>
        HttpResponse.json(
          { code: 'RESOURCE_NOT_FOUND', message: '없습니다', traceId: 'abc', fields: [] },
          { status: 404 },
        ),
      ),
    )

    const e = await request('/works/9', Body).catch((x: unknown) => x)
    expect(e).toBeInstanceOf(ApiError)
    const err = e as ApiError
    // 화면 서른한 곳이 이 이름으로 분기한다
    expect(err.code).toBe('NOT_FOUND')
    // 서버가 실제로 보낸 값도 잃지 않는다. 문의·로그에 쓴다
    expect(err.serverCode).toBe('RESOURCE_NOT_FOUND')
    expect(err.traceId).toBe('abc')
  })

  it('모르는 코드는 UNKNOWN 으로 떨어뜨린다', async () => {
    server.use(
      http.get('/api/works/9', () =>
        HttpResponse.json({ code: 'SOMETHING_NEW', message: '' }, { status: 400 }),
      ),
    )
    const err = (await request('/works/9', Body).catch((x: unknown) => x)) as ApiError
    expect(err.code).toBe('UNKNOWN')
    expect(err.serverCode).toBe('SOMETHING_NEW')
  })
})

describe('CSRF', () => {
  it('상태를 바꾸는 요청에만 붙인다', async () => {
    document.cookie = 'AICC_XSRF_TOKEN=tok-123'
    const seen: Record<string, string | null> = {}

    server.use(
      http.get('/api/x', ({ request: r }) => {
        seen['get'] = r.headers.get('X-XSRF-TOKEN')
        return HttpResponse.json({ nickname: 'a' })
      }),
      http.post('/api/x', ({ request: r }) => {
        seen['post'] = r.headers.get('X-XSRF-TOKEN')
        return HttpResponse.json({ nickname: 'a' })
      }),
    )

    await request('/x', Body)
    await request('/x', Body, { method: 'POST' })

    // 조회에 붙이면 캐시가 갈린다
    expect(seen['get']).toBeNull()
    expect(seen['post']).toBe('tok-123')
  })
})

describe('401 처리', () => {
  it('갱신에 성공하면 원래 요청을 한 번만 다시 보낸다', async () => {
    let meCalls = 0
    let refreshCalls = 0

    server.use(
      http.get('/api/users/me', () => {
        meCalls += 1
        if (meCalls === 1) {
          return HttpResponse.json({ code: 'UNAUTHENTICATED', message: '' }, { status: 401 })
        }
        return HttpResponse.json({ data: { nickname: '레인' } })
      }),
      http.post('/api/auth/refresh', () => {
        refreshCalls += 1
        return new HttpResponse(null, { status: 204 })
      }),
    )

    await expect(request('/users/me', Body)).resolves.toEqual({ nickname: '레인' })
    expect(refreshCalls).toBe(1)
    // 처음 한 번 + 갱신 뒤 한 번. 세 번이면 재시도가 새는 것이다
    expect(meCalls).toBe(2)
  })

  it('동시에 터진 401 이 갱신을 한 번만 부른다', async () => {
    let refreshCalls = 0
    const failed = new Set<string>()

    server.use(
      http.get('/api/a', () => {
        if (!failed.has('a')) {
          failed.add('a')
          return HttpResponse.json({ code: 'UNAUTHENTICATED', message: '' }, { status: 401 })
        }
        return HttpResponse.json({ nickname: 'a' })
      }),
      http.get('/api/b', () => {
        if (!failed.has('b')) {
          failed.add('b')
          return HttpResponse.json({ code: 'UNAUTHENTICATED', message: '' }, { status: 401 })
        }
        return HttpResponse.json({ nickname: 'b' })
      }),
      http.post('/api/auth/refresh', async () => {
        refreshCalls += 1
        return new HttpResponse(null, { status: 204 })
      }),
    )

    await Promise.all([request('/a', Body), request('/b', Body)])

    // 각자 쏘면 서버가 세션을 그만큼 회전시키고 마지막 것만 살아남는다
    expect(refreshCalls).toBe(1)
  })

  it('갱신이 한 번 실패하면 이후 요청은 갱신을 다시 두드리지 않는다', async () => {
    setAuthLostHandler(() => {})
    let refreshCalls = 0

    server.use(
      http.get('/api/users/me', () =>
        HttpResponse.json({ code: 'UNAUTHENTICATED', message: '' }, { status: 401 }),
      ),
      http.post('/api/auth/refresh', () => {
        refreshCalls += 1
        return new HttpResponse(null, { status: 401 })
      }),
    )

    // 비로그인 상태로 화면을 돌아다니는 상황. 실제로 재보니 232 번을 쐈다
    for (let i = 0; i < 5; i++) await request('/users/me', Body).catch(() => null)

    expect(refreshCalls).toBe(1)
  })

  it('통하는 응답이 하나라도 오면 갱신을 다시 시도한다', async () => {
    setAuthLostHandler(() => {})
    let refreshCalls = 0
    let ok = false

    server.use(
      http.get('/api/ping', () => HttpResponse.json({ nickname: 'a' })),
      http.get('/api/users/me', () => {
        if (ok) return HttpResponse.json({ data: { nickname: '레인' } })
        return HttpResponse.json({ code: 'UNAUTHENTICATED', message: '' }, { status: 401 })
      }),
      http.post('/api/auth/refresh', () => {
        refreshCalls += 1
        if (!ok) return new HttpResponse(null, { status: 401 })
        return new HttpResponse(null, { status: 204 })
      }),
    )

    await request('/users/me', Body).catch(() => null)
    expect(refreshCalls).toBe(1)

    // 로그인이 되면 여기가 통한다. 포기 상태가 풀려야 한다
    await request('/ping', Body)
    ok = true
    await request('/users/me', Body).catch(() => null)

    expect(refreshCalls).toBe(1)
  })

  it('갱신까지 실패하면 앱에 알리고 401 을 그대로 던진다', async () => {
    let lost = 0
    setAuthLostHandler(() => {
      lost += 1
    })

    server.use(
      http.get('/api/users/me', () =>
        HttpResponse.json({ code: 'UNAUTHENTICATED', message: '' }, { status: 401 }),
      ),
      http.post('/api/auth/refresh', () => new HttpResponse(null, { status: 401 })),
    )

    const err = (await request('/users/me', Body).catch((x: unknown) => x)) as ApiError
    expect(err.status).toBe(401)
    expect(err.code).toBe('UNAUTHORIZED')
    expect(lost).toBe(1)

    setAuthLostHandler(() => {})
  })
})

/* 커서 페이지 껍데기.
 *
 * 서버의 `CursorPageResponse` 는 `total` 에 `@JsonInclude(NON_NULL)` 이 걸려
 * 있어서 세지 않은 응답에는 **키가 통째로 빠진다.** 목은 늘 채워 보내므로
 * 목만 보고는 이걸 못 잡는다 — 여기서 직접 없는 응답을 만들어 본다.
 */
describe('pageOf', () => {
  const Page = pageOf(z.object({ id: z.string() }))

  it('total 이 없어도 통과한다 — 서버가 안 셀 때가 있다', () => {
    const r = Page.safeParse({ items: [{ id: 'a' }], nextCursor: null, hasNext: false })
    expect(r.success).toBe(true)
    expect(r.data?.total).toBeUndefined()
  })

  it('있으면 그대로 받는다', () => {
    const r = Page.parse({ items: [], nextCursor: null, hasNext: false, total: 12 })
    expect(r.total).toBe(12)
  })

  it('나머지 셋은 여전히 필수다 — 껍데기가 바뀌면 알아야 한다', () => {
    expect(Page.safeParse({ items: [], nextCursor: null }).success).toBe(false)
  })
})

/* 다시 부를지 말지.
 *
 * **재시도가 화면을 멈춘 적이 있다.** react-query 는 재시도를 미룰 때
 * `document.visibilityState` 를 같이 보는데, 배경 탭이면 「보류」로 두고
 * 탭을 다시 볼 때까지 안 깨운다. 없는 작품 주소를 배경 탭으로 열면
 * 404 화면 대신 로딩 뼈대가 그대로 남았다 (2026-09-19).
 *
 * 404 를 한 번 더 부를 이유가 없으니 4xx 는 애초에 재시도하지 않는다.
 */
describe('retryQuery', () => {
  const apiError = (status: number) =>
    new ApiError({ status, code: 'UNKNOWN', serverCode: '', message: '' })

  it('4xx 는 다시 안 부른다 — 같은 답이 온다', () => {
    expect(retryQuery(0, apiError(404))).toBe(false)
    expect(retryQuery(0, apiError(401))).toBe(false)
    expect(retryQuery(0, apiError(400))).toBe(false)
  })

  it('5xx 는 한 번 더 부른다', () => {
    expect(retryQuery(0, apiError(500))).toBe(true)
    expect(retryQuery(0, apiError(503))).toBe(true)
  })

  it('네트워크가 끊긴 것도 한 번 더 부른다 — ApiError 가 아니다', () => {
    expect(retryQuery(0, new TypeError('Failed to fetch'))).toBe(true)
  })

  it('두 번까지 가지 않는다', () => {
    expect(retryQuery(1, apiError(500))).toBe(false)
    expect(retryQuery(1, new TypeError('Failed to fetch'))).toBe(false)
  })
})
