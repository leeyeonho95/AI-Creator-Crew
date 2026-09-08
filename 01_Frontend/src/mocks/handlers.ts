import { http, HttpResponse } from 'msw'
import type { Me, Style } from '@/shared/api/schema'

/* 목 핸들러.
 *
 * BE 미결 2번(필드 노출표)이 안 닫혀서 실제 API 에 못 붙는다.
 * 그동안 이걸로 전 화면을 만든다. BE 가 붙으면 아래 핸들러만 지운다.
 *
 * 규칙 — 여기 응답은 BE-협의사항.md §2-1 노출표를 그대로 따른다.
 * 목이 노출표보다 관대하면 나중에 실 API 로 바꿀 때 화면이 깨진다.
 */

const BASE = import.meta.env.VITE_API_BASE ?? '/api'
const url = (path: string) => `${BASE}${path}`

/** 로그인 상태를 바꿔가며 확인할 때 이 값을 손으로 고친다. */
const MOCK_ME: Me | null = {
  id: '1',
  handle: 'nightwalker',
  nickname: '도시산책',
  role: 'USER',
  tokenBalance: 1240,
  profileImage: null,
  walletAddress: null,
}

/** 명세 §6.0 의 8종. 미결 1번이 닫히면 확정된다. */
const MOCK_STYLES: Style[] = [
  '사실적',
  '일러스트',
  '애니메이션풍',
  '3D 렌더',
  '수채·회화',
  '미니멀·그래픽',
  '사이버·SF',
  '빈티지·레트로',
].map((name, i) => ({
  id: String(i + 1),
  name,
  slug: `style-${i + 1}`,
  sortOrder: i,
  isActive: true,
}))

export const handlers = [
  http.get(url('/me'), () => {
    if (!MOCK_ME) {
      return HttpResponse.json(
        { code: 'UNAUTHORIZED', message: '로그인이 필요합니다' },
        { status: 401 },
      )
    }
    return HttpResponse.json(MOCK_ME)
  }),

  http.get(url('/styles'), () => HttpResponse.json(MOCK_STYLES)),
]
