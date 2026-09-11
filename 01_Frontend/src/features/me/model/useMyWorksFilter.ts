import { useSearchParams } from 'react-router'
import { MyWorkFilterSchema, type MyWorkFilter } from '@/shared/api/schema'
import type { MyWorksTab } from '../api/queries'

/** 내 작품의 탭·필터·쪽을 주소에 둔다.
 *
 *  「검수 중인 것만 3쪽」을 보다가 작품 상세에 들어갔다 뒤로 오면 그 자리로
 *  돌아와야 한다. 상태로만 들고 있으면 매번 1쪽 전체로 튕긴다.
 *
 *  **필터를 바꾸면 쪽은 1로 되돌린다.** 3쪽을 보다 필터를 걸면 결과가 세 개뿐일
 *  수 있는데, 그때 3쪽에 남아 있으면 빈 화면이 된다. */
export function useMyWorksFilter() {
  const [params, setParams] = useSearchParams()

  const tab: MyWorksTab = params.get('tab') === 'archive' ? 'archive' : 'submitted'
  const filter: MyWorkFilter = MyWorkFilterSchema.safeParse(params.get('filter')).data ?? 'all'
  const styleId = params.get('style')
  const page = Math.max(1, Number(params.get('page') ?? 1) || 1)

  const patch = (next: URLSearchParams) => setParams(next, { replace: true })

  const set = (key: 'tab' | 'filter' | 'style', value: string | null) => {
    const next = new URLSearchParams(params)
    if (value === null || value === '' || (key === 'filter' && value === 'all')) next.delete(key)
    else next.set(key, value)
    // 목록의 내용이 바뀌었으니 쪽은 처음으로
    next.delete('page')
    patch(next)
  }

  return {
    tab,
    filter,
    styleId,
    page,
    /** 탭을 옮기면 필터를 버린다.
     *
     *  보관함에는 필터 자체가 없어서, 출품 탭에서 걸어둔 조건이 주소에 남아
     *  따라오면 「조건에 맞는 작품이 없습니다」만 뜬다. 보이지도 않는 필터
     *  때문에 빈 화면이 나오는 셈이라 무엇을 풀어야 할지 알 수 없다. */
    setTab: (v: MyWorksTab) => {
      const next = new URLSearchParams(params)
      next.delete('filter')
      next.delete('style')
      next.delete('page')
      if (v === 'submitted') next.delete('tab')
      else next.set('tab', v)
      patch(next)
    },
    setFilter: (v: MyWorkFilter) => set('filter', v),
    setStyle: (v: string | null) => set('style', v),
    setPage: (p: number) => {
      const next = new URLSearchParams(params)
      if (p <= 1) next.delete('page')
      else next.set('page', String(p))
      patch(next)
    },
  }
}
