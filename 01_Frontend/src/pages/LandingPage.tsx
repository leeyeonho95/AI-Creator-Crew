import { useCallback, useState } from 'react'
import { Link } from 'react-router'
import { useWorkPreview } from '@/features/gallery/api/queries'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { useSession } from '@/features/account/model/session'
import { DemoVote } from '@/features/vote/ui/DemoVote'
import { ScrollCue } from '@/features/landing/ui/ScrollCue'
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
 *   제호    무엇을 하는 곳인지 말하고, 옆에 문을 세운다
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

/* 세 걸음. **원판 자체가 길이다.**
 *
 * 전에는 원판 아래에 「올리러 가기」 버튼이 따로 있었다. 원판은 읽는
 * 것이고 버튼은 누르는 것이라, **누를 수 있는 것이 한 칸에 둘**이었다 —
 * 원판에 손을 올려도 아무 일이 안 일어나서 누르는 것으로 안 읽혔다.
 * 지금은 원판이 링크다. 버튼을 없앤 자리에 설명이 들어온다.
 *
 * `mark` 는 **AI Creator Crew 의 머리글자**다. 셋이라 A·C·C 가 딱 맞는다.
 * 원판 뒤에 아주 옅게 깔아서 제목을 방해하지 않는다 — 읽는 글자가 아니라
 * 종이에 찍힌 무늬다. 그래서 `aria-hidden` 이다.
 *
 * ⚠ 걸음이 넷이 되면 이 장치가 깨진다. 「ARKK」의 네 글자로 갈지
 *   무늬를 걷을지 그때 정할 것. 억지로 한 글자 더 붙이지는 말 것.
 */
const STEPS = [
  {
    n: '01',
    mark: 'A',
    title: 'AI 이미지 업로드',
    desc: '스튜디오 혹은 개별 생성형 AI로 만든 이미지를 갤러리에 올리면 스타일이 자동으로 분류됩니다',
    cta: '올리러 가기',
    to: PATH.UPLOAD,
  },
  {
    n: '02',
    mark: 'C',
    title: '이미지 대결',
    desc: '자동 분류된 스타일 내에서 오로지 사진만으로 경쟁합니다',
    cta: '투표하러 가기',
    to: PATH.PLAY,
  },
  {
    n: '03',
    mark: 'C',
    title: '멘토 피드백',
    desc: '업로드한 사진을 원하는 멘토 혹은 AI에게 피드백 받습니다',
    cta: '멘토 만나러 가기',
    to: PATH.MENTOR,
  },
] as const

export default function LandingPage() {
  const { isLoggedIn } = useSession()
  const [mascotArrived, setMascotArrived] = useState(false)
  const finishMascotEntrance = useCallback(() => setMascotArrived(true), [])
  /* 걸어둘 작품.
   *
   * ⛔ **`/rankings/works` 를 쓰면 안 된다.** 그쪽은 `style` 이 **필수**다
   *   (`RankingController` 의 `@RequestParam long style`). 화풍을 안 주면
   *   배포에서 400 이 나고 작품이 한 장도 안 온다 — 2026-09-21 에 실제로
   *   랜딩 전시 줄과 게임 시작 화면이 그래서 비어 있었다.
   *
   *   빠뜨린 게 아니라 **순위가 화풍 안에서만 존재해서** 그렇다. 레이팅은
   *   같은 화풍끼리 붙인 경기로만 계산되므로, 화풍을 가로지르는 순위는
   *   뜻이 없다. 서버가 요구하는 게 맞다.
   *
   * 이 자리는 「1등부터 8등」이 아니라 **「괜찮은 그림 여덟 장」**이면 된다.
   * 갤러리 목록이 그 일을 한다 — `style` 은 선택이고 `sort` 는
   * `recent`(기본)·`rating` 둘이다. **랜딩과 같은 열쇠라 한 번만 받는다.**
   *
   * 투표 전에는 `rating` 이 0건이라 최신으로 떨어뜨린다 — `useWorkPreview` 주석 참조 */
  const top = useWorkPreview()

  return (
    /* 문은 `main.tsx` 가 연다 — 랜딩만이 아니라 **어디로 들어와도** 한 번
       지나야 하기 때문이다. 지나고 나면 제호의 아치가 그 문이다 */
    <div>
      {/* **마스코트가 나간 자리에 화살표를 세운다.** 제호가 한 화면을 꽉 채워서,
          마스코트가 사라지고 나면 아래에 무엇이 더 있는지 알 방법이 없었다
          (2026-09-23 피드백). 자리를 잡아야 하므로 제호를 `relative` 로 감싼다 */}
      <div className="relative">
        <Masthead onMascotExit={finishMascotEntrance} />
        <ScrollCue show={mascotArrived} />
      </div>

      <WorkStrip
        works={top.data?.items ?? []}
        mascotArrived={mascotArrived}
        failed={top.isError}
        onRetry={() => void top.refetch()}
      />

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
          {/* 원판을 잇는 가로선. 원판 가운데 높이(size-48 의 절반 = 6rem)를
              지나고, 원판이 불투명해서 그 뒤로는 안 보인다.
              ⚠ 원판 크기를 바꾸면 이 값도 같이 바꾼다 — 안 바꾸면 선이 제목을
                가로지른다. 좁은 화면에서는 세로로 쌓이므로 안 그린다 */}
          <span
            aria-hidden="true"
            className="absolute left-[16.667%] right-[16.667%] top-[6rem] hidden h-px bg-line sm:block"
          />

          {STEPS.map((s) => (
            <li key={s.n} className="relative">
              {/* 원판째 링크다. 설명까지 링크 안에 넣어서, 설명을 읽으려고
                  손을 올린 자리에서 그대로 눌리게 한다 */}
              <Link to={s.to} className="group flex flex-col items-center text-center">
                {/* **원판은 칠해둔다.** 흰 바탕에 흰 원판이면 남는 것이 1px
                    테두리뿐이라 그림처럼 보였다 — 누를 수 있는 물건으로
                    안 읽혔다. 옅게 칠하면 벽에 붙은 판이 된다.

                    손이 올라가면 **판이 하얗게 밝아지고 테가 진해진다** —
                    회벽에 붙어 있던 판이 앞으로 떠오르는 모양이다.

                    전에는 빛(--color-light) 을 칠했다. 토큰이 「선택·강조
                    배경」으로 정해둔 색이라 근거는 맞았는데, 192px 원판 셋이
                    노랗게 물드니 지면에서 **작품보다 걸음이 더 튀었다.**
                    색이 있는 것은 작품뿐이어야 한다(지면 첫 주석).

                    ⚠ 하얗게만 바꾸면 흰 벽에 묻힌다. 테가 line-2 에서
                      참나무로 같이 진해져야 앞으로 나온 것으로 읽힌다.
                      그림자는 안 쓴다 — 이 지면은 그림자를 안 쓴다 */}
                <span className="relative flex size-48 items-center justify-center rounded-full border border-line-2 bg-sunken transition-colors duration-200 group-hover:border-oak group-hover:bg-surface group-focus-visible:border-oak group-focus-visible:bg-surface">
                  {/* AI Creator Crew 의 머리글자. 무늬라서 읽어주지 않는다.
                      손을 올리면 조금 진해진다 — 원판이 살아 있다는 표시다 */}
                  <span
                    aria-hidden="true"
                    className="pointer-events-none absolute font-display text-[6.5rem] leading-none text-oak/[0.07] transition-colors duration-200 group-hover:text-oak/[0.14]"
                  >
                    {s.mark}
                  </span>

                  <span className="relative flex flex-col items-center gap-2 px-7">
                    <span className="font-mono text-xs text-mute">{s.n}</span>
                    <span className="font-display text-lg leading-snug text-ink">{s.title}</span>
                  </span>
                </span>

                {/* 설명은 **늘 보인다.**
                    전에는 손을 올렸을 때만 나오게 했었다. 원판 셋이 깔끔하긴
                    했는데, 스크롤로 지나가는 사람은 제목 세 개만 보고 지나갔다 —
                    무슨 서비스인지 말하는 자리가 손을 올려야 열리는 서랍이었다.
                    휴대폰에서는 hover 가 없어서 어차피 늘 보여주고 있었다 */}
                <p className="mt-5 max-w-[19rem] text-sm leading-relaxed text-ink-2">{s.desc}</p>

                {/* **눌러서 가는 것이라고 글로 말한다.**
                    원판을 칠해도 「이게 눌린다」는 관습이지 명시는 아니다.
                    어디로 가는지까지 적어야 누를 이유가 생긴다.

                    버튼으로 안 만든다 — 원판 전체가 이미 링크라, 안에 버튼을
                    또 넣으면 누를 것이 한 칸에 둘이 된다. 링크 꼬리말이다.

                    ⚠ 밑줄을 `underline` 이 아니라 `border-b` 로 그린다.
                      글자와 화살표 사이에 `gap` 이 있고, `underline` 은 그
                      빈칸을 안 그려서 **밑줄이 중간에 끊겼다.** 화살표를
                      글자 안에 넣으면 이어지지만 그러면 `transform` 이 안
                      먹어서(인라인 요소다) 화살표가 안 움직인다.
                      칸 바닥에 선을 한 줄 긋는 `border-b` 가 둘 다 된다.
                      `pb-1` 은 `underline-offset-4` 자리를 대신하는 값이다.

                    글자는 쉬고 있을 때 한 단계 옅고(ink-2) 손이 올라가면
                    진해진다(ink). **mute 를 쓰지 않는다** — 3.4:1 이라
                    토큰이 「캡션·플레이스홀더 전용」으로 못 박은 색이고,
                    여기는 눌러서 화면을 옮기는 글자다.
                    **감추지는 않는다** — 감추면 누를 수 있다는 것을 알리려고
                    넣은 것이 손을 올린 사람에게만 보인다. 앞뒤가 바뀐다.

                    화살표는 `→` 글자다. 손이 올라가면 오른쪽으로 한 칸 간다 —
                    가로로 놓인 걸음의 진행 방향과 같은 쪽이다 */}
                <span className="mt-3 inline-flex items-center gap-1.5 border-b border-line-2 pb-1 text-sm text-ink-2 transition-colors duration-200 group-hover:border-oak group-hover:text-ink group-focus-visible:border-oak group-focus-visible:text-ink">
                  {s.cta}
                  <span
                    aria-hidden="true"
                    className="transition-transform duration-200 group-hover:translate-x-1"
                  >
                    →
                  </span>
                </span>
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
            <p className="text-xs uppercase text-ink-2">체험해보기</p>
            {/* **질문으로 연다.** 주장(「좋아요는 …의 함수입니다」)은 읽고 끝나고,
                권유(「다섯 쌍만 골라보세요」)는 시키는 말로 들린다. 물으면
                읽는 사람이 이미 고르기 시작한다 — 바로 아래 두 장이 답이다.
                말투는 투표 화면과 맞춘다(「마음에 드는 쪽」) */}
            <h2 className="mt-3 font-display text-2xl leading-snug text-ink sm:text-3xl">
              마음에 드는 작품에 투표하세요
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
            많은 투표를 받을수록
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
