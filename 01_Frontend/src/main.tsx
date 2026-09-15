import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { RouterProvider } from 'react-router'
import { router } from './app/router'
import { ThemeSwitch } from './shared/ui/ThemeSwitch'
import './index.css'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      // 창을 다시 볼 때마다 전부 다시 부르면 목록이 튄다.
      refetchOnWindowFocus: false,
      retry: 1,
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
const MOCK_BOOT_TIMEOUT_MS = 3000

async function prepare() {
  if (!import.meta.env.DEV) return
  try {
    const { startMocks } = await import('./mocks/browser')
    await Promise.race([
      startMocks(),
      new Promise((_, reject) =>
        setTimeout(() => reject(new Error('시간 초과')), MOCK_BOOT_TIMEOUT_MS),
      ),
    ])
  } catch (e) {
    console.warn('[msw] 목 서버를 켜지 못했다. 실제 네트워크로 나간다.', e)
  }
}

const root = document.getElementById('root')
if (!root) throw new Error('#root 를 찾을 수 없다')

// 목 서버가 준비되기 전에 렌더하면 첫 요청이 그냥 네트워크로 새어나간다.
prepare().then(() => {
  createRoot(root).render(
    <StrictMode>
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
        {/* 시안 전환기. 목과 같이 개발 빌드에만 붙는다 */}
        {import.meta.env.DEV && <ThemeSwitch />}
      </QueryClientProvider>
    </StrictMode>,
  )
})
