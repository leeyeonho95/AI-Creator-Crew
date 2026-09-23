import { useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { StudioModelListSchema } from '@/shared/api/schema'

/** 생성 모델 목록. 자주 안 바뀌므로 오래 들고 있는다.
 *
 *  운영이 정한 순서를 서버가 `sortOrder` 로 준다. 프론트가 다시 정렬하지 않는다 —
 *  단가순으로 바꾸고 싶으면 운영이 값을 바꾸면 된다. BE 협의 ★스튜디오 F */
export function useStudioModels() {
  return useQuery({
    queryKey: ['studio', 'models'],
    queryFn: () => request('/studio/models', StudioModelListSchema),
    staleTime: 10 * 60 * 1000,
  })
}
