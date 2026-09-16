import type { PlayMode } from '@/shared/api/schema'

/** 섞는 방식 이름. **고르는 화면과 진행 화면이 같은 말을 써야 한다** —
 *  시작에서 「추천」을 골랐는데 진행에서 다른 이름이 뜨면 뭘 고른 건지 모른다 */
export const PLAY_MODE_LABEL: Record<PlayMode, string> = {
  recommended: '추천',
  recent: '최신',
  top: '상위',
}

/** 몇 쌍을 고른 건지. null 은 「계속」이다 */
export function pairsLabel(targetPairs: number | null): string {
  return targetPairs === null ? '계속' : `${targetPairs}쌍`
}
