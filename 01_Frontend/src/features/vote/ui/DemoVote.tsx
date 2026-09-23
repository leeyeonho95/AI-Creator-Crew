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
import { useSession } from '@/features/account/model/session'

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
  // 체험이 끝난 뒤 무엇을 권할지가 갈린다. 아래 주석 참조
  const { isLoggedIn } = useSession()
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
       안쪽 작품만 면적을 맞춘 채 제 비율을 지킨다. 자르지 않는다. SC-04

       위 갤러리 전시띠와 같은 기본 참나무 액자를 쓴다. 결과에 분홍·세이지
       테두리를 번갈아 넣으면 작품보다 액자색이 먼저 눈에 들어온다. */
    const area = picks.reduce((min, w) => Math.min(min, commonArea(w, w, SIGHT)), Infinity)

    return (
      <div className="space-y-6 text-center">
        <div>
          {/* <p className="font-mono text-xs text-mute">투표 종료</p> */}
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

        {/* **로그인한 사람에게 로그인을 권하지 않는다.**
            전에는 세션을 안 보고 늘 「로그인」을 띄웠다. 이미 들어와 있는
            사람에게는 할 말이 다르다 — 여기 체험은 레이팅에 안 들어가므로
            진짜 투표로 보낸다.

            **글자와 가는 곳이 어긋나 있었다.** 「로그인」이라고 적어놓고
            회원가입으로 보냈다(PATH.SIGNUP). 누른 사람이 계정이 없는 줄 안다 */}
        <div>
          <p className="text-sm text-ink-2">
            {isLoggedIn ? (
              <>
                여기 결과는 <b className="text-ink">레이팅에 들어가지 않습니다</b>
              </>
            ) : (
              <>
                로그인 후 투표하여 <b className="text-ink">토큰을</b> 받아보세요
              </>
            )}
          </p>
        </div>

        <div className="flex justify-center gap-3">
          <Link to={isLoggedIn ? PATH.PLAY : PATH.LOGIN}>
            <Button>{isLoggedIn ? '투표하러 가기' : '로그인'}</Button>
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
