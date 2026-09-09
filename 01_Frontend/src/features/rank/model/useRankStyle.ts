import { useSearchParams } from 'react-router'
import { useStyles } from '@/features/gallery/api/queries'

/** 랭킹의 스타일 선택.
 *
 *  **「전체」가 없다.** 투표는 같은 스타일 안에서만 짝을 짓기 때문에, 서로 한
 *  경기도 안 한 두 스타일의 레이팅을 한 줄로 세우면 「다른 리그 승점 비교」가
 *  된다. 명세도 §6.4·§6.5 를 전부 스타일별로 정의한다.
 *
 *  그래서 스타일은 **항상 하나가 골라져 있다.** 주소에 없으면 첫 스타일이다.
 *  주소에 두는 이유는 「사이버·SF 랭킹 좀 봐」라고 링크를 줄 수 있어야 하고,
 *  탭을 오갈 때 고른 스타일이 유지돼야 하기 때문이다.
 *
 *  목록이 오기 전에는 `null` 이다. 이때 조회를 걸면 스타일 없는 전체 집계를
 *  한 번 받아왔다가 곧바로 버리게 되므로, 화면은 `styleId` 가 정해질 때까지
 *  기다린다. */
export function useRankStyle() {
  const [params, setParams] = useSearchParams()
  const styles = useStyles()

  const fromUrl = params.get('style')
  const known = styles.data?.some((s) => s.id === fromUrl) ?? false
  // 없는 스타일 id 가 주소에 박혀 있어도 첫 스타일로 흘려보낸다
  const styleId = known ? fromUrl : (styles.data?.[0]?.id ?? null)

  const setStyle = (id: string) => {
    const next = new URLSearchParams(params)
    next.set('style', id)
    setParams(next, { replace: true })
  }

  return { styleId, setStyle }
}
