import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { RankPageSchema } from '@/shared/api/schema'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useSession } from '@/features/account/model/session'
import { DemoVote } from '@/features/vote/ui/DemoVote'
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
 *   걸음    여기서 무슨 일이 벌어지는지 셋으로 말한다
 *   체험    알고 나서 직접 골라보게 한다. 해보면 남는다
 *
 * **걸음이 체험보다 앞이다.** 전에는 반대였는데, 무슨 서비스인지 모르는
 * 채로 두 장부터 들이밀면 그냥 그림 고르기 놀이가 된다. 올리고 겨루고
 * 실력을 안다는 걸 먼저 알면, 그다음 한 판이 「내가 판정을 보태는 것」이
 * 된다. 같은 두 장인데 뜻이 달라진다.
 *
 * ── 섹션마다 배치를 바꾼다 ────────────────────────────────
 *
 * 전에는 여섯 칸이 전부 같은 모양이었다 — 작은 머리말, 큰 제목, 내용이
 * 왼쪽에만 쌓이고 py-16 이 여섯 번 반복됐다. 스크롤 내내 오른쪽이 비었고,
 * 어디가 중요한 칸인지도 구분이 안 됐다.
 *
 *   제호    2단, 왼쪽이 무겁다
 *   전시    전체 폭          ← 기준선
 *   걸음    3단, 가운데로 모인다
 *   체험    전체 폭
 *   가입    양끝
 *
 * 같은 모양이 연달아 안 나온다. 2단이 나오면 무게중심을 반대로 두고,
 * 그 사이에 전체 폭이 들어간다.
 *
 * 여백도 나눈다. 보여주는 칸(전시·체험)은 넓게, 읽는 칸은 좁게.
 */

/* 세 걸음. **읽고 끝나지 않게 각 줄에서 바로 갈 수 있다.**
 *
 * 전에는 설명만 세 줄 있었다. 「올린다」를 읽고 나서 올리려면 위로 올라가
 * 네브바를 찾아야 했다 — 마음이 생긴 자리에서 길이 끊겼다.
 *
 * 태그는 **자동 분류가 뭘 하는지 보여주는 예시**다. 「스타일이 자동으로
 * 분류됩니다」만 읽으면 무슨 스타일이 있는지 모른다. 서버에서 부르지 않고
 * 적어둔다 — 여기는 맞는 개수를 세는 자리가 아니라 감을 주는 자리다. */
const STEPS = [
  {
    n: '1',
    title: '올린다',
    desc: 'AI로 만든 이미지를 올리면 스타일이 자동으로 분류됩니다',
    tags: ['사실적', '애니', '수채화', '픽셀아트'],
    cta: '올리러 가기',
    to: PATH.UPLOAD,
  },
  {
    n: '2',
    title: '겨룬다',
    desc: '이름도 팔로워도 안 보이는 상태로 1대1로 붙습니다',
    cta: '투표하러 가기',
    to: PATH.PLAY,
  },
  {
    n: '3',
    title: '실력을 안다',
    desc: '레이팅이 쌓이고, 왜 졌는지를 데이터로 돌려받습니다',
    cta: '순위 보기',
    to: PATH.RANK,
  },
] as const

export default function LandingPage() {
  const { isLoggedIn } = useSession()
  const top = useQuery({
    queryKey: ['rank', 'preview'],
    queryFn: () => request('/rankings/works', RankPageSchema, { query: { limit: 8 } }),
    staleTime: 5 * 60 * 1000,
  })

  return (
    /* 문은 `main.tsx` 가 연다 — 랜딩만이 아니라 **어디로 들어와도** 한 번
       지나야 하기 때문이다. 지나고 나면 제호의 아치가 그 문이다 */
    <div>
      <Masthead />

      <WorkStrip works={top.data?.items ?? []} />

      {/* 단계 — **가로로 놓인 원판 셋.**

            미술관은 관람 순서를 벽에 붙인 번호 원판으로 알려준다. 여기서는
            번호 대신 **할 일을 원판 안에 적는다** — 「1」보다 「올린다」가
            무엇을 하는 곳인지 바로 말한다. 셋을 가로로 놓고 선으로 이으면
            나란한 목록이 아니라 **왼쪽에서 오른쪽으로 가는 길**이 된다.

            전에는 세로로 눕히고 큰 숫자를 왼쪽에 세웠다. 줄마다 지면을 다
            써서 셋이 한 흐름으로 안 읽혔다.

            ⚠ 둥근 것은 지면에 둘뿐이다 — 이 원판과 제호의 아치문.
              **근거가 서로 다르다.** 원판은 미술관 순번 표시에서, 아치는
              로고에서 왔다. 셋째가 생기면 그때는 그냥 둥근 디자인이 된다 */}
      <section className="border-t border-line py-16">
        <ol className="relative grid gap-12 sm:grid-cols-3 sm:gap-8">
          {/* 원판을 잇는 가로선. 원판 가운데 높이를 지나고, 원판이 불투명해서
              그 뒤로는 안 보인다. 좁은 화면에서는 세로로 쌓이므로 안 그린다 */}
          <span
            aria-hidden="true"
            className="absolute left-[16.667%] right-[16.667%] top-[4.5rem] hidden h-px bg-line sm:block"
          />

          {STEPS.map((s) => (
            <li key={s.n} className="relative flex flex-col items-center text-center">
              <span className="flex size-36 items-center justify-center rounded-full border border-line-2 bg-bg px-4 font-display text-lg leading-snug text-ink">
                {s.title}
              </span>

              <p className="mt-6 max-w-[20rem] text-sm leading-relaxed text-ink-2">{s.desc}</p>

              {'tags' in s && (
                <p className="mt-2.5 flex flex-wrap justify-center gap-x-3 gap-y-1 text-sm text-mute">
                  {s.tags.map((t) => (
                    <span key={t}>#{t}</span>
                  ))}
                </p>
              )}

              {/* 읽은 자리에서 바로 간다. 세 버튼이 한 줄로 서게
                  위쪽을 mt-auto 로 밀어 바닥을 맞춘다 */}
              <Link to={s.to} className="mt-auto pt-6">
                <Button variant="ghost" size="sm">
                  {s.cta}
                </Button>
              </Link>
            </li>
          ))}
        </ol>
      </section>

      {/* 체험 — **제목이 지면을 가로지른다.**
            672px 에 묶어뒀더니 오른쪽 절반이 통째로 비었다.
            주인공은 아래 두 장이라 옆에 뭘 붙이지 않는다. 붙이면 그게 작아진다 */}
      <section className="border-t border-line py-16">
        <div className="pb-10">
          <div>
            <p className="text-xs uppercase text-ink-2">직접 해보기</p>
            {/* **질문으로 연다.** 주장(「좋아요는 …의 함수입니다」)은 읽고 끝나고,
                권유(「다섯 쌍만 골라보세요」)는 시키는 말로 들린다. 물으면
                읽는 사람이 이미 고르기 시작한다 — 바로 아래 두 장이 답이다.
                말투는 투표 화면과 맞춘다(「마음에 드는 쪽」) */}
            <h2 className="mt-3 font-display text-2xl leading-snug text-ink sm:text-3xl">
              어느 쪽이 더 마음에 듭니까
            </h2>
          </div>
        </div>

        <DemoVote />
      </section>

      {/* 맺음 — **가입 권유 하나만 남긴다.**

            전에는 로그인한 사람에게 「지금 걸려 있는 것을 보러 가세요」와
            갤러리·투표 버튼을 보여줬다. 지금은 셋 다 위에 있다 — 갤러리는
            「이번 주 전시」 머리에, 투표는 걸음 2에. 같은 버튼을 한 화면에
            두 번 두면 아래 것이 위 것을 약하게 만든다.

            **로그인한 사람에게는 지면이 그냥 끝난다.** 맺음말을 억지로 붙이는
            것보다 낫다 — 갈 곳은 네브바에 늘 있다.

            안 들어온 사람에게는 이게 이 지면의 마지막 할 일이라 남긴다 */}
      {!isLoggedIn && (
        <section className="flex flex-col gap-6 border-y border-line py-16 sm:flex-row sm:items-end sm:justify-between">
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
        </section>
      )}
    </div>
  )
}
