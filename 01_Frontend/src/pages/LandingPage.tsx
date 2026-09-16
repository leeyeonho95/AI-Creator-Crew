import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { RankPageSchema } from '@/shared/api/schema'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { PATH } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useSession } from '@/features/account/model/session'
import { DemoVote } from '@/features/vote/ui/DemoVote'
import { Entrance } from '@/features/landing/ui/Entrance'
import { Masthead } from '@/features/landing/ui/Masthead'
import { WorkStrip } from '@/features/landing/ui/WorkStrip'

/* SC-01 랜딩.
 *
 * 처음 온 사람에게 30초 안에 서비스를 이해시키고 **투표를 체험하게 한다.**
 * 설명을 길게 쓰는 대신 바로 두 장을 붙여놓는다. 해보면 안다.
 *
 * **지면은 가로줄로 나눈다.** 카드도 그림자도 둥근 모서리도 쓰지 않는다.
 * 헤어라인 하나로 띠를 가르는 것이 브랜드 사이트의 기본 문법이고,
 * 그래야 색이 있는 것은 작품뿐이 된다 — 미술관 벽이 흰 이유와 같다.
 *
 * 순서에 이유가 있다.
 *
 *   제호    이름을 각인시킨다. 로고가 곧 미술관 입구다
 *   전시    무엇이 좋은 그림인지 먼저 보여준다. 설명보다 빠르다
 *   체험    그다음 직접 골라보게 한다. 해보면 안다
 *   구조    왜 이렇게 겨루는지는 해본 다음에 읽힌다
 */

const STEPS = [
  { n: '01', title: '올린다', desc: 'AI로 만든 이미지를 올리면 스타일이 자동으로 분류됩니다' },
  { n: '02', title: '겨룬다', desc: '이름도 팔로워도 안 보이는 상태로 1대1로 붙습니다' },
  { n: '03', title: '실력을 안다', desc: '레이팅이 쌓이고, 왜 졌는지를 데이터로 돌려받습니다' },
]

export default function LandingPage() {
  const styles = useStyles()
  const { isLoggedIn } = useSession()
  const top = useQuery({
    queryKey: ['rank', 'preview'],
    queryFn: () => request('/rank/works', RankPageSchema, { query: { limit: 8 } }),
    staleTime: 5 * 60 * 1000,
  })

  return (
    /* 문을 한 번 지나고 들어온다. 지나고 나면 제호의 아치가 그 문이다 */
    <Entrance>
      <div>
        <Masthead />

        <WorkStrip works={top.data?.items ?? []} />

        <section className="border-t border-line py-16">
          <p className="text-xs uppercase text-ink-2">직접 해보기</p>
          <h2 className="mt-3 max-w-2xl font-display text-2xl leading-snug text-ink sm:text-3xl">
            좋아요는 작품의 함수가 아니라 팔로워 수의 함수입니다
          </h2>
          <p className="mt-3 text-sm text-ink-2">어느 쪽이 더 마음에 드나요</p>

          <div className="mt-10">
            <DemoVote />
          </div>
        </section>

        <section className="grid gap-10 border-t border-line py-16 sm:grid-cols-3">
          {STEPS.map((s) => (
            <div key={s.n}>
              <span className="font-mono text-xs text-ink-2">{s.n}</span>
              <h2 className="mt-3 font-display text-lg text-ink">{s.title}</h2>
              <p className="mt-2 text-sm leading-relaxed text-ink-2">{s.desc}</p>
            </div>
          ))}
        </section>

        <section className="border-t border-line py-16">
          <h2 className="text-xs uppercase text-ink-2">스타일마다 따로 순위가 쌓입니다</h2>
          <div className="mt-5 flex flex-wrap gap-2">
            {styles.data?.map((s) => (
              <Chip key={s.id} count={s.workCount}>
                {s.name}
              </Chip>
            ))}
          </div>
          <p className="mt-4 max-w-lg text-sm text-ink-2">
            수채화와 3D 렌더를 같은 줄에 세우면 비교가 안 됩니다. 그래서 스타일 안에서만 겨룹니다
          </p>
        </section>

        {/* **이미 들어온 사람에게 가입을 권하지 않는다.**
            랜딩이 로그인 여부와 무관하게 같은 주소가 되면서, 로그인한 채로
            여기 오는 일이 생겼다. 그때 「계정 만들기」가 서 있으면
            자기가 로그인한 게 맞나 의심하게 된다 */}
        <section className="flex flex-col gap-6 border-y border-line py-16 sm:flex-row sm:items-end sm:justify-between">
          {isLoggedIn ? (
            <>
              <h2 className="max-w-md font-display text-2xl leading-snug text-ink sm:text-3xl">
                지금 걸려 있는 것을
                <br />
                보러 가세요
              </h2>
              <div className="flex gap-3">
                <Link to={PATH.GALLERY}>
                  <Button>갤러리</Button>
                </Link>
                <Link to={PATH.PLAY}>
                  <Button variant="ghost">투표하러 가기</Button>
                </Link>
              </div>
            </>
          ) : (
            <>
              <h2 className="max-w-md font-display text-2xl leading-snug text-ink sm:text-3xl">
                계정을 만들면
                <br />
                레이팅이 쌓입니다
              </h2>
              <div className="flex flex-col items-start gap-4 sm:items-end">
                <p className="max-w-xs text-sm text-ink-2 sm:text-right">
                  가입하면 토큰 40개를 드립니다. 계정을 만들려면 MetaMask 지갑이 필요합니다
                </p>
                <div className="flex gap-3">
                  <Link to={PATH.SIGNUP}>
                    <Button>계정 만들기</Button>
                  </Link>
                  <Link to={PATH.LOGIN}>
                    <Button variant="ghost">로그인</Button>
                  </Link>
                </div>
              </div>
            </>
          )}
        </section>
      </div>
    </Entrance>
  )
}
