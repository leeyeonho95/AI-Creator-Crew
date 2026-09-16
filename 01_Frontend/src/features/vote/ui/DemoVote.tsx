import { useState } from 'react'
import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { PairBatchSchema, type Pair } from '@/shared/api/schema'
import { Button } from '@/shared/ui/Button'
import { WorkCard } from '@/shared/ui/WorkCard'
import { PATH } from '@/shared/config/routes'
import { VoteArena } from './VoteArena'

/* 로그인 없이 돌리는 체험 투표. SC-01
 *
 * **브라켓을 만들지 않는다.** 대진표를 짜지 않기로 했으므로 여기도 랜덤 쌍이다.
 * 다섯 쌍을 끝내면 고른 것들을 모아 보여주고 가입을 권한다.
 *
 * 결과는 레이팅에 반영하지 않는다. 비로그인이라 어뷰징을 막을 수 없다.
 * 그래서 서버로 선택을 보내지도 않는다 — 화면 안에서만 산다.
 */

/** 체험판 높이. 랜딩 한복판에 끼는 것이라 화면 높이로 재면 안 된다 —
 *  스크롤 위치에 따라 이미지 크기가 달라진다 */
const DEMO_HEIGHT = 460

export function DemoVote() {
  const { data } = useQuery({
    queryKey: ['play', 'demo'],
    queryFn: () => request('/play/demo', PairBatchSchema),
    staleTime: Infinity,
  })

  const [picks, setPicks] = useState<Pair['a'][]>([])
  const pairs = data?.pairs ?? []
  const current = pairs[picks.length]

  if (pairs.length === 0) return null

  if (!current) {
    return (
      <div className="space-y-6 text-center">
        <div>
          <p className="font-mono text-xs text-mute">체험 종료</p>
          <h3 className="mt-2 text-xl text-ink">이게 당신이 고른 것들입니다</h3>
        </div>

        <div className="mx-auto grid max-w-lg grid-cols-5 gap-2">
          {picks.map((w) => (
            <WorkCard
              key={w.workId}
              thumbUrl={w.mediumUrl}
              width={w.width}
              height={w.height}
              alt=""
            />
          ))}
        </div>

        <div>
          <p className="text-sm text-ink-2">
            계정을 만들면 <b className="text-ink">레이팅이 쌓입니다</b>
          </p>
          <p className="mt-1 text-xs text-mute">체험 결과는 레이팅에 반영되지 않습니다</p>
        </div>

        <div className="flex justify-center gap-3">
          <Link to={PATH.SIGNUP}>
            <Button>계정 만들기</Button>
          </Link>
          <Button variant="ghost" onClick={() => setPicks([])}>
            다시 해보기
          </Button>
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-center gap-2">
        {pairs.map((_, i) => (
          <span
            key={i}
            className={`h-1 w-8 rounded-full ${i < picks.length ? 'bg-accent' : 'bg-line-2'}`}
          />
        ))}
      </div>

      <VoteArena
        pair={current}
        onPick={(id) => setPicks((p) => [...p, id === current.a.workId ? current.a : current.b])}
        maxHeight={DEMO_HEIGHT}
      />
    </div>
  )
}
