import { useSearchParams } from 'react-router'

/* 갤러리 필터를 URL 에 둔다.
 *
 * 컴포넌트 state 로 두면 뒤로가기가 필터를 되돌리지 않고,
 * 「이 검색 결과 좀 봐」라고 링크를 줄 수도 없다.
 * 작품 상세에 들어갔다 돌아왔을 때 필터가 풀리는 것도 막는다.
 *
 *   /?style=3&tags=야경,네온&sort=rating
 */

export type SortKey = 'recent' | 'rating'

/* 레이팅순을 서버가 받는가.
 *
 * 한동안 `ArtworkCatalogService.getWorks` 가 `recent` 아니면 `INVALID_REQUEST`
 * 를 던져서 갤러리가 통째로 400 이 됐다. **커밋 7 에서 열렸다** — 이제
 * `recent`·`rating` 둘 다 받고, 레이팅순은 경기 20회 이상만 담는다(RTG-04).
 *
 * 플래그를 남겨두는 이유는 이 값이 **배포된 서버 버전에 달려 있기** 때문이다.
 * 옛 빌드에 붙으면 다시 400 이 난다. */
export const RATING_SORT_READY = true

export interface GalleryParams {
  styleId: string | null
  tags: string[]
  sort: SortKey
}

export function useGalleryParams() {
  const [params, setParams] = useSearchParams()

  const styleId = params.get('style')
  const rawTags = params.get('tags')
  const tags = rawTags ? rawTags.split(',').filter(Boolean) : []
  const sort: SortKey = RATING_SORT_READY && params.get('sort') === 'rating' ? 'rating' : 'recent'

  function patch(next: Partial<GalleryParams>) {
    setParams(
      (prev) => {
        const p = new URLSearchParams(prev)

        if ('styleId' in next) {
          if (next.styleId) p.set('style', next.styleId)
          else p.delete('style')
        }
        if ('tags' in next) {
          if (next.tags && next.tags.length > 0) p.set('tags', next.tags.join(','))
          else p.delete('tags')
        }
        if ('sort' in next) {
          // 기본값은 URL 에 남기지 않는다. 주소가 지저분해진다
          if (RATING_SORT_READY && next.sort === 'rating') p.set('sort', 'rating')
          else p.delete('sort')
        }
        return p
      },
      // 필터 변경은 히스토리를 쌓지 않는다.
      // 쌓으면 칩을 다섯 번 누른 뒤 뒤로가기를 다섯 번 눌러야 갤러리를 벗어난다.
      { replace: true },
    )
  }

  return {
    styleId,
    tags,
    sort,
    setStyle: (id: string | null) => patch({ styleId: id }),
    setSort: (s: SortKey) => patch({ sort: s }),
    addTag: (t: string) => {
      const normalized = normalizeTag(t)
      if (!normalized || tags.includes(normalized)) return
      patch({ tags: [...tags, normalized] })
    },
    removeTag: (t: string) => patch({ tags: tags.filter((x) => x !== t) }),
    clearTags: () => patch({ tags: [] }),
  }
}

/** 대소문자와 공백을 무시한다. `#야경` 과 `#야 경` 은 같다. SC-04 */
export function normalizeTag(raw: string): string {
  return raw.trim().replace(/^#/, '').replace(/\s+/g, '').toLowerCase()
}
