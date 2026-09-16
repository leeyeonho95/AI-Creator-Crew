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
 *
 * ── 섹션마다 배치를 바꾼다 ────────────────────────────────
 *
 * 전에는 여섯 칸이 전부 같은 모양이었다 — 작은 머리말, 큰 제목, 내용이
 * 왼쪽에만 쌓이고 py-16 이 여섯 번 반복됐다. 스크롤 내내 오른쪽이 비었고,
 * 어디가 중요한 칸인지도 구분이 안 됐다.
 *
 *   제호    2단, 왼쪽이 무겁다
 *   전시    전체 폭          ← 기준선
 *   체험    가로 한 줄 + 전체 폭
 *   단계    세 줄로 눕힌다
 *   스타일  2단, 오른쪽이 무겁다
 *   가입    양끝
 *
 * 같은 모양이 연달아 안 나온다. 2단이 나오면 무게중심을 반대로 두고,
 * 그 사이에 전체 폭이 들어간다.
 *
 * 여백도 나눈다. 보여주는 칸(전시·체험)은 넓게, 읽는 칸은 좁게.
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

        {/* 체험 — **제목이 지면을 가로지른다.**
            672px 에 묶어뒀더니 오른쪽 절반이 통째로 비었다.
            주인공은 아래 두 장이라 옆에 뭘 붙이지 않는다. 붙이면 그게 작아진다 */}
        <section className="border-t border-line py-16">
          <div className="flex flex-col gap-3 pb-10 lg:flex-row lg:items-end lg:justify-between lg:gap-10">
            <div>
              <p className="text-xs uppercase text-ink-2">직접 해보기</p>
              <h2 className="mt-3 font-display text-2xl leading-snug text-ink sm:text-3xl">
                좋아요는 작품의 함수가 아니라 팔로워 수의 함수입니다
              </h2>
            </div>
            <p className="shrink-0 text-sm text-ink-2">어느 쪽이 더 마음에 드나요</p>
          </div>

          <DemoVote />
        </section>

        {/* 단계 — **세 줄로 눕힌다.**
            3단으로 나란히 두면 칸마다 글이 짧아 위아래가 비고, 셋이 동시에
            읽혀서 순서가 안 읽힌다. 눕히면 줄마다 지면을 쓰고 번호가 차례로 온다.
            번호를 크게 세워 왼쪽 기둥을 만든다 */}
        <section className="divide-y divide-line border-t border-line">
          {STEPS.map((s) => (
            <div
              key={s.n}
              className="flex flex-col gap-2 py-8 sm:flex-row sm:items-baseline sm:gap-10"
            >
              <span className="shrink-0 font-mono text-2xl tabular-nums text-line-2 sm:w-20">
                {s.n}
              </span>
              <h2 className="shrink-0 font-display text-xl text-ink sm:w-40">{s.title}</h2>
              <p className="max-w-xl text-sm leading-relaxed text-ink-2">{s.desc}</p>
            </div>
          ))}
        </section>

        {/* 스타일 — **2단. 무게가 오른쪽이다.**
            앞 칸들이 왼쪽에 쏠려 있어서 여기서 반대로 둔다.
            칩 여덟이 한 줄에 흩어지면 허전한데, 뭉쳐 놓으면 덩어리가 생긴다.

            제목이 h2 인데 text-xs 였다 — 제일 작은 글씨라 위계가 뒤집혀 있었다 */}
        <section className="grid gap-8 border-t border-line py-12 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.4fr)] lg:gap-16">
          <div>
            <h2 className="font-display text-xl leading-snug text-ink sm:text-2xl">
              스타일마다 따로 순위가 쌓입니다
            </h2>
            <p className="mt-3 text-sm leading-relaxed text-ink-2">
              수채화와 3D 렌더를 같은 줄에 세우면 비교가 안 됩니다. 그래서 스타일 안에서만 겨룹니다
            </p>
          </div>

          <div className="flex flex-wrap content-start gap-2">
            {styles.data?.map((s) => (
              <Chip key={s.id} count={s.workCount}>
                {s.name}
              </Chip>
            ))}
          </div>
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
