import { setupWorker } from 'msw/browser'
import { handlers } from './handlers'

export const worker = setupWorker(...handlers)

/** 개발 중에만 켠다. 프로덕션 번들에는 들어가지 않는다.
 *
 *  VITE_MSW=off 를 주면 목을 끄고 실제 백엔드로 나간다.
 *  로컬에 Spring Boot 를 띄웠을 때 쓴다. */
export async function startMocks() {
  if (!import.meta.env.DEV) return
  if (import.meta.env.VITE_MSW === 'off') return

  try {
    await worker.start({
      // 목이 없는 요청은 그냥 네트워크로 보낸다.
      // 콘솔이 경고로 뒤덮이면 진짜 문제를 못 본다.
      onUnhandledRequest: 'bypass',
      serviceWorker: { url: `${import.meta.env.BASE_URL}mockServiceWorker.js` },
      quiet: true,
    })
    return
  } catch {
    // 서비스 워커를 못 쓰는 환경이 있다. 내장 브라우저·일부 프리뷰 도구가 그렇다.
    // 목 없이 뜨면 화면이 전부 비어서 확인 자체가 안 되므로 fetch 를 직접 가로챈다.
    installFetchFallback()
    console.info('[msw] 서비스 워커를 못 써서 fetch 가로채기로 대체했다')
  }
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
