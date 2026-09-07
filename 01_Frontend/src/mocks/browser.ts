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

  await worker.start({
    // 목이 없는 요청은 그냥 네트워크로 보낸다.
    // 콘솔이 경고로 뒤덮이면 진짜 문제를 못 본다.
    onUnhandledRequest: 'bypass',
    serviceWorker: { url: `${import.meta.env.BASE_URL}mockServiceWorker.js` },
  })
}
