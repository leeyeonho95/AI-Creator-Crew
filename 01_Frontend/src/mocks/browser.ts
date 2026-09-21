import { setupWorker } from 'msw/browser'
import { handlers } from './handlers'

export const worker = setupWorker(...handlers)

const WORKER_OPTIONS = {
  // 목이 없는 요청은 그냥 네트워크로 보낸다.
  // 콘솔이 경고로 뒤덮이면 진짜 문제를 못 본다.
  onUnhandledRequest: 'bypass',
  serviceWorker: { url: `${import.meta.env.BASE_URL}mockServiceWorker.js` },
  quiet: true,
} as const

/** 서비스 워커로 붙었나. fetch 가로채기로 떨어졌으면 false — 그쪽은 안 죽는다 */
let onServiceWorker = false

/** 개발 중에만 켠다. 프로덕션 번들에는 들어가지 않는다.
 *
 *  VITE_MSW=off 를 주면 목을 끄고 실제 백엔드로 나간다.
 *  로컬에 Spring Boot 를 띄웠을 때 쓴다. */
export async function startMocks() {
  if (!import.meta.env.DEV) return
  if (import.meta.env.VITE_MSW === 'off') return

  try {
    await worker.start(WORKER_OPTIONS)
    onServiceWorker = true
    return
  } catch {
    // 서비스 워커를 못 쓰는 환경이 있다. 내장 브라우저·일부 프리뷰 도구가 그렇다.
    // 목 없이 뜨면 화면이 전부 비어서 확인 자체가 안 되므로 fetch 를 직접 가로챈다.
    installFetchFallback()
    console.info('[msw] 서비스 워커를 못 써서 fetch 가로채기로 대체했다')
  }
}

/* 탭을 두고 왔다 돌아오면 목이 죽어 있다.
 *
 * ── 왜 죽나 ──────────────────────────────────────────────
 *
 * 워커는 **어느 탭이 목을 켰는지를 제 메모리에만** 들고 있다
 * (`mockServiceWorker.js` 의 `activeClientIds`). 그 집합이 비면 워커는
 * 요청을 그냥 네트워크로 흘린다 — 우리 경우 Vite 프록시로 가서 502 다.
 *
 *   if (activeClientIds.size === 0) { return }
 *
 * 크롬은 **놀고 있는 서비스 워커를 30초면 죽인다.** MSW 는 페이지에서
 * 5초마다 KEEPALIVE_REQUEST 를 보내 그걸 막는데, **탭이 뒤로 가면 크롬이
 * 그 타이머를 1분에 한 번으로 늦춘다.** 그 틈에 워커가 죽고, 집합이
 * 비워지고, 페이지는 다시 켰다는 말을 안 해서 **새로고침 전까지 계속
 * 502** 다. 「가끔 없는 곳이라고 하는데 새로고침하면 낫는다」가 이것이다.
 *
 * ── 왜 start() 를 또 부르면 안 되나 ──────────────────────
 *
 * 이미 켜져 있으면 MSW 가 경고만 찍고 **그냥 리턴한다.** 다시 켜는
 * 신호(MOCK_ACTIVATE)가 안 나간다. 그래서 stop 먼저다.
 *
 * ⚠ fetch 가로채기로 떨어진 환경은 해당 없다. 거기엔 워커가 없다. */
const REVIVE_AFTER_MS = 15_000

export function keepMocksAlive(onRevived: () => void) {
  if (!import.meta.env.DEV) return
  if (import.meta.env.VITE_MSW === 'off') return

  let hiddenAt: number | null = null

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      hiddenAt = Date.now()
      return
    }

    const away = hiddenAt === null ? 0 : Date.now() - hiddenAt
    hiddenAt = null
    // 잠깐 다녀온 것으로는 안 죽는다. 매번 다시 켜면 그게 더 시끄럽다
    if (!onServiceWorker || away < REVIVE_AFTER_MS) return

    void (async () => {
      try {
        await worker.stop()
        await worker.start(WORKER_OPTIONS)
        onRevived()
      } catch (e) {
        console.warn('[msw] 목을 되살리지 못했다. 새로고침이 필요하다.', e)
      }
    })()
  })
}

/** 서비스 워커 없이 같은 핸들러를 태운다.
 *
 *  워커 방식과 달리 이미지·스크립트 같은 비 fetch 요청은 못 잡지만,
 *  우리 목은 전부 fetch API 라 문제가 없다. */
function installFetchFallback() {
  const original = window.fetch.bind(window)

  window.fetch = async (input, init) => {
    const request = new Request(input as RequestInfo, init)

    for (const handler of handlers) {
      const result = await handler.run({
        request: request.clone(),
        requestId: crypto.randomUUID(),
      })
      if (result?.response) return result.response
    }

    return original(input, init)
  }
}
