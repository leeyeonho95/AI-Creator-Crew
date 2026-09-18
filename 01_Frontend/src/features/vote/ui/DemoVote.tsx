import { useState } from 'react'
import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { PairBatchSchema, type Pair } from '@/shared/api/schema'
import { Button } from '@/shared/ui/Button'
import { Frame } from '@/shared/ui/Frame'
import { commonArea, fitToArea } from '@/shared/lib/fitArea'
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

/* 고른 것을 거는 액자 치수는 CSS 로 정한다(--pick-box).
   넓은 화면에서 176×5 + 간격 16×4 = 944 로 한 줄, 좁아지면 접힌다.
   접힐 때 2장씩 들어가려면 휴대폰에서는 150 이어야 한다.

   치수를 숫자로 안 들고 있으므로 **작품 크기는 %로 낸다.** 액자 속
   작품 자리는 정사각이라, 변 길이를 100 으로 놓고 잰 값이 그대로 퍼센트다 —
   액자가 몇 픽셀이든 다섯 작품의 면적 비는 같게 유지된다 */
const SIGHT = { width: 100, height: 100 }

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
    /* **고른 것도 액자에 건다.**
       전에는 96px 격자에 그림을 그대로 흘려 넣었다. 비율이 제각각이라 칸마다
       높이가 달랐고, 줄 높이는 제일 긴 것이 정해서 나머지 아래로 흰 자리가
       남았다 — 그림이 잘린 것처럼 보였다. 면적도 5088 부터 9216 까지 갈렸다.

       전시·투표와 같은 규칙으로 되돌린다. 액자 바깥 치수는 전부 같고,
       안쪽 작품만 면적을 맞춘 채 제 비율을 지킨다. 자르지 않는다. SC-04 */
    const area = picks.reduce((min, w) => Math.min(min, commonArea(w, w, SIGHT)), Infinity)

    return (
      <div className="space-y-6 text-center">
        <div>
          <p className="font-mono text-xs text-mute">체험 종료</p>
          <h3 className="mt-2 text-xl text-ink">내가 고른 것</h3>
        </div>

        <ul className="flex flex-wrap items-start justify-center gap-4 [--pick-box:150px] sm:[--pick-box:176px]">
          {picks.map((w) => {
            const fit = fitToArea(w, area)
            return (
              <li key={w.workId}>
                <Frame
                  size="exhibit"
                  style={{ width: 'var(--pick-box)', height: 'var(--pick-box)' }}
                >
                  <img
                    src={w.mediumUrl}
                    alt=""
                    width={w.width}
                    height={w.height}
                    decoding="async"
                    className="object-contain"
                    style={{ width: `${fit.width}%`, height: `${fit.height}%` }}
                  />
                </Frame>
              </li>
            )
          })}
        </ul>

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
        /* 화살표는 그림을 누르는 것과 같은 일을 하는 두 번째 과녁이다.
           훑어 내려가는 랜딩에서는 그만큼 길어지기만 한다 */
        hidePicker
      />
    </div>
  )
}
