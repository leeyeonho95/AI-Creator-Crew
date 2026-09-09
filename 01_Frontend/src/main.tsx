import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { RouterProvider } from 'react-router'
import { router } from './app/router'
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
async function prepare() {
  if (!import.meta.env.DEV) return
  try {
    const { startMocks } = await import('./mocks/browser')
    await startMocks()
  } catch (e) {
    // 목 서버가 안 떠도 앱은 떠야 한다.
    // 여기서 던지면 아래 render 가 실행되지 않아 화면이 통째로 비어버린다.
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
      </QueryClientProvider>
    </StrictMode>,
  )
})
