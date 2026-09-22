import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { RouterProvider } from 'react-router'
import { router } from './app/router'
import { retryQuery, setAuthLostHandler } from './shared/api/client'
import { meQueryKey } from './features/account/model/session'
import { Intro } from './features/landing/ui/Intro'
import './index.css'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      // 창을 다시 볼 때마다 전부 다시 부르면 목록이 튄다.
      refetchOnWindowFocus: false,
      // 4xx 는 다시 안 부른다. retryQuery 주석 참조 — 배경 탭에서 화면이 멈췄다
      retry: retryQuery,
    },
  },
})

/** MSW 는 반드시 동적으로 불러온다.
 *
 *  정적 import 로 두면 startMocks() 가 프로덕션에서 아무것도 안 해도
 *  msw 패키지 전체가 번들에 들어간다. 실제로 그렇게 만들었다가 잡았다.
 *  import.meta.env.DEV 는 빌드 시 false 로 치환되므로 이 블록째로 사라진다. */
/** 목이 안 떠도 앱은 뜬다. **던지는 경우와 안 끝나는 경우를 둘 다 막는다.**
 *
 *  MSW 는 서비스 워커라 `start()` 가 워커 준비를 기다린다. 등록이 사라졌는데
 *  `navigator.serviceWorker.controller` 만 남은 상태(포트를 바꿔 띄우거나
 *  워커를 수동으로 해제한 뒤에 생긴다)에서는 이 약속이 영영 안 풀린다.
 *  그러면 예외가 없으니 catch 에도 안 걸리고 화면만 백지로 남는다. */
/* **화면을 여기 얼마나 붙잡아 둘 것인가.**
 *
 * 워커가 따뜻하면 `start()` 는 수십 ms 에 끝난다. 3초가 걸리는 경우는
 * 크롬이 워커 프로세스를 죽여놔서 새로 띄울 때뿐인데, **그 3초 동안
 * 화면에 아무것도 없다.** 새로고침이 굼뜨게 느껴지던 몫이 이것이다.
 *
 * 그 경우는 이제 스스로 낫는다(아래 `invalidateQueries`). 그러니 오래
 * 붙잡아 둘 이유가 없어서 1초로 줄인다. 따뜻할 때는 어차피 안 기다린다.
 *
 * ⚠ 0 으로 두지는 않는다. 목보다 먼저 그리면 첫 요청이 프록시로 새어
 *   502 가 되고, 그 사이 오류 화면이 한 번 번쩍인 뒤에 낫는다. 1초면
 *   따뜻한 경우를 전부 덮으므로 그 번쩍임이 안 보인다. */
const MOCK_BOOT_TIMEOUT_MS = 1000

/* 늦게 뜬 목을 기다리지 않되, **떴을 때 스스로 낫게 한다.**
 *
 * 위 시간을 넘기면 목 없이 그린다. 그러면 `/api/*` 가 전부 Vite 프록시로 새어
 * 나가 502 가 되고, 4xx·5xx 한 번씩 재시도하고 끝난다 — 화면은 오류로
 * 굳는다. 실제로 「사진이 안 보이는데 새로고침하면 뜬다」가 이것이었다.
 *
 * 워커가 4초쯤에 붙어도 이미 실패한 쿼리는 저절로 다시 안 불린다. 그래서
 * 늦게라도 뜨면 `invalidateQueries()` 를 한 번 돌린다. 새로고침이 필요없다.
 *
 * ⚠ 늦게 뜬 워커가 **이 판을 잡는다**는 전제다. `mockServiceWorker.js` 가
 *   `skipWaiting` + `clients.claim()` 을 하고 있어서 성립한다. */
async function prepare(): Promise<void> {
  if (!import.meta.env.DEV) return

  let booting: Promise<unknown>
  try {
    const { startMocks, keepMocksAlive } = await import('./mocks/browser')
    booting = startMocks()
    /* 탭을 두고 왔다 오면 목이 죽어 있다. 되살아나면 그 사이 실패한
       요청을 다시 부른다 — 자세한 이유는 `mocks/browser` 주석 */
    keepMocksAlive(() => void queryClient.invalidateQueries())
  } catch (e) {
    console.warn('[msw] 목을 불러오지 못했다. 실제 네트워크로 나간다.', e)
    return
  }

  let finished = false
  const settled = booting
    .then(() => {
      finished = true
      return true
    })
    .catch((e) => {
      finished = true
      console.warn('[msw] 목 서버를 켜지 못했다. 실제 네트워크로 나간다.', e)
      return false
    })

  await Promise.race([settled, new Promise((r) => setTimeout(r, MOCK_BOOT_TIMEOUT_MS))])

  if (finished) return
  console.warn(`[msw] ${MOCK_BOOT_TIMEOUT_MS}ms 안에 못 떴다. 먼저 그리고, 뜨면 다시 부른다`)
  /* async 함수가 Promise를 반환하면 바깥 Promise가 그 값을 자동으로 펼친다.
     호출부로 settled를 넘겨 다시 기다리려 하면 완료 값(undefined)만 받게 된다.
     늦은 시작의 후속 처리는 여기서 직접 등록해야 한다. */
  void settled.then((started) => {
    if (started) void queryClient.invalidateQueries()
  })
}

/* 토큰 갱신까지 실패했을 때.
 *
 * **여기서 캐시를 통째로 비우면 안 된다.** clear() 는 붙어 있는 쿼리까지
 * 지우고, 지워진 쿼리는 곧바로 다시 부른다. 그 요청이 또 401 이라 여기로
 * 돌아오고 다시 비운다 — 실제로 /users/me 를 8 초에 197 번 불렀다.
 * 남의 데이터를 치우는 건 로그아웃 뮤테이션이 이미 하고 있다.
 *
 * 화면을 강제로 옮기지도 않는다. 보호된 경로는 라우터 가드가 비로그인을
 * 보고 알아서 로그인으로 보낸다 — 두 군데서 밀면 뒤로가기가 꼬인다. */
setAuthLostHandler(() => {
  queryClient.setQueryData(meQueryKey, null)
})

const root = document.getElementById('root')
if (!root) throw new Error('#root 를 찾을 수 없다')

// 목 서버가 준비되기 전에 렌더하면 첫 요청이 그냥 네트워크로 새어나간다.
prepare().then(() => {
  createRoot(root).render(
    <StrictMode>
      <QueryClientProvider client={queryClient}>
        {/* 입구.
            **랜딩이 아니라 여기서 감싼다.** 랜딩에만 달아두면 `/gallery` 나
            작품 링크로 바로 들어온 사람은 문을 못 지난다. 한 탭에 한 번만
            돌고(localStorage `arc:entered`), 움직임을 끈 사람에게는 안 돈다.
            다시 보려면 콘솔에서 `localStorage.removeItem('arc:entered')`

            ⚠ 2026-09-21 에 **자동 재생에서 누르는 화면으로 바꿨다.**
              예전 3D 입구(`Entrance.tsx` + `landing/three/`)는 8.35 초를
              혼자 돌았다. 지금은 문 앞에 서 있다가 「아크크 입장하기」나
              마스코트를 누르면 걸어 들어간다.
              **예전 파일은 안 지웠다** — 여기를 `<Entrance>` 로 되돌리면
              그대로 돈다. 아무도 안 부를 뿐이다 */}
        <Intro>
          <RouterProvider router={router} />
        </Intro>
      </QueryClientProvider>
    </StrictMode>,
  )
})
