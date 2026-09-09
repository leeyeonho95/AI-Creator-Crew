import type { ReactElement } from 'react'
import { render } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { createMemoryRouter, RouterProvider } from 'react-router'

/** 테스트용 렌더러.
 *
 *  라우터가 필요한 이유는 갤러리가 필터를 URL 에 두기 때문이다.
 *  MemoryRouter 대신 data router 를 쓴다 — useSearchParams 가 같은 경로로 동작한다. */
export function renderWithProviders(
  ui: ReactElement,
  /** `path` 는 라우트 패턴이다. useParams 를 쓰는 화면은 반드시 넘겨야 한다.
   *  `*` 로 두면 :id 가 안 잡혀서 쿼리가 영원히 대기한다 */
  { route = '/', path = '*' }: { route?: string; path?: string } = {},
) {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false, gcTime: 0, staleTime: 0 },
    },
  })

  const router = createMemoryRouter([{ path, element: ui }], {
    initialEntries: [route],
  })

  return {
    ...render(
      <QueryClientProvider client={queryClient}>
        <RouterProvider router={router} />
      </QueryClientProvider>,
    ),
    router,
    queryClient,
  }
}
