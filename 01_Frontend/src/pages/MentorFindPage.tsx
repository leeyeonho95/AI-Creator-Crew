import { Link, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { TierBadge } from '@/shared/ui/TierBadge'
import { ExhibitBar, ExhibitHead } from '@/shared/ui/Exhibit'
import { to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMentorList } from '@/features/mentor/api/queries'
import { MentorSortSchema, type MentorCard, type MentorSort } from '@/shared/api/schema'

/* SC-18 멘토 찾기.
 *
 * **여기서는 찾기만 한다.** 전에는 받은 요청 탭과 내가 보낸 요청이 같이
 * 붙어 있었는데, 사람을 고르는 일과 내 거래를 보는 일은 다른 화면이다.
 * 둘 다 「내 멘토링」(받은 요청함)으로 옮겼고 계정 메뉴에서 들어간다.
 *
 * **추천을 목록과 섞지 않는다.** 섞으면 왜 위에 있는지가 안 보이고, 그냥
 * 광고로 읽힌다. 「최근 투표에서 4번 고른 창작자」라는 이유를 같이 보여줄
 * 때만 추천이 값을 갖는다 — 이미 그 감각을 좋아한다는 게 데이터로 증명된
 * 상태라 가장 전환율이 높을 경로다.
 *
 * **조건은 위에 한 줄로 둔다.** 왼쪽 세로 레일로 두었을 때는 목록이
 * 1024px 안에 갇혀 두 칸이 한계였다. 위로 올리면 폭을 다 써서 세 칸이 되고,
 * 막대가 따라오므로 스크롤해도 조건이 손에 남는다.
 */

const SORT_LABEL: Record<MentorSort, string> = {
  rating: '레이팅순',
  response: '응답률순',
  price: '가격순',
}

export default function MentorFindPage() {
  const [params, setParams] = useSearchParams()

  const styleId = params.get('style')
  const parsed = MentorSortSchema.safeParse(params.get('sort'))
  const sort: MentorSort = parsed.success ? parsed.data : 'rating'

  const styles = useStyles()
  const list = useMentorList(styleId, sort)

  const set = (key: string, value: string | null) => {
    const next = new URLSearchParams(params)
    if (value === null) next.delete(key)
    else next.set(key, value)
    setParams(next, { replace: true })
  }

  return (
    <div className="mx-auto max-w-7xl">
      {/* 인원 수를 안 적는다. 몇 명인지가 고르는 데 도움이 안 되고,
          적어두면 적을 때 그 숫자가 먼저 눈에 걸린다 */}
      <ExhibitHead title="멘토 찾기" />

      <ExhibitBar
        aside={
          <div className="flex items-center gap-1">
            {MentorSortSchema.options.map((o, i) => (
              <span key={o} className="flex items-center gap-1">
                {i > 0 && <span className="text-line-2">·</span>}
                <button
                  type="button"
                  onClick={() => set('sort', o)}
                  aria-pressed={sort === o}
                  className={`whitespace-nowrap px-1 text-sm ${
                    sort === o ? 'text-ink' : 'text-mute hover:text-ink-2'
                  }`}
                >
                  {SORT_LABEL[o]}
                </button>
              </span>
            ))}
          </div>
        }
      >
        <Chip selected={styleId === null} onClick={() => set('style', null)}>
          전체
        </Chip>
        {styles.data?.map((s) => (
          <Chip key={s.id} selected={styleId === s.id} onClick={() => set('style', s.id)}>
            {s.name}
          </Chip>
        ))}
      </ExhibitBar>

      <div className="space-y-6 pt-6">
        {list.isPending && <Skeleton />}

        {list.data && list.data.recommended.length > 0 && (
          <section className="space-y-2">
            <h2 className="text-xs uppercase text-ink-2">추천</h2>
            <ul className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
              {list.data.recommended.map((m) => (
                <li key={m.userId}>
                  <MentorTile mentor={m} styles={styles.data} />
                </li>
              ))}
            </ul>
          </section>
        )}

        {list.data && (
          <section className="space-y-2">
            <h2 className="text-xs uppercase text-ink-2">전체</h2>
            {list.data.items.length === 0 ? (
              <EmptyState
                title="이 스타일에는 아직 멘토가 없습니다"
                action={
                  <Button size="sm" variant="ghost" onClick={() => set('style', null)}>
                    전체 보기
                  </Button>
                }
              />
            ) : (
              <ul className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
                {list.data.items.map((m) => (
                  <li key={m.userId}>
                    <MentorTile mentor={m} styles={styles.data} />
                  </li>
                ))}
              </ul>
            )}
          </section>
        )}
      </div>
    </div>
  )
}

/* 카드 한 장.
 *
 * **대표작을 싣지 않는다.** 전에는 오른쪽에 56px 썸네일 세 장을 붙였는데
 * `object-cover` 라 정사각으로 **잘라서** 보여주고 있었다. 잘린 조각으로
 * 작품을 판단하게 만드느니 없는 게 낫고, 어차피 그 크기로는 판단이 안 된다.
 * 서른 명이면 이미지 아흔 장이라 목록이 무겁기도 했다. 작품은 눌러서 크게 본다.
 *
 * 그럼 **누르기 전에 무엇을 보고 고르나.** 그 자리를 이것들이 대신한다.
 *
 *   추천 이유   「최근 투표에서 3번 고른 창작자」 — 이미 취향이 증명됐다
 *   스타일      내가 배우려는 것을 가르치나
 *   응답        답을 주긴 하나. 응답률과 평균 시간
 *   가격
 *
 * **레이팅 숫자는 목록에 없다.** 응답(MentorCard)에 그 필드가 없고,
 * 스타일별 점수는 프로필의 credentials 에만 있다. 티어가 그 요약이라
 * 여기서는 티어로 말한다 — 없는 값을 지어내면 붙이는 날 어긋난다.
 *
 * 아래쪽 띠는 바탕을 눌러 갈라 둔다. 위는 「누구인가」, 아래는 「믿을 만한가」다.
 */
function MentorTile({
  mentor,
  styles,
}: {
  mentor: MentorCard
  styles: Array<{ id: string; name: string }> | undefined
}) {
  const names = mentor.styleIds
    .map((id) => styles?.find((s) => s.id === id)?.name ?? id)
    .slice(0, 3)

  return (
    <Link
      to={to.mentorProfile(mentor.userId)}
      className="flex h-full flex-col border border-line-2 bg-surface transition hover:border-ink"
    >
      <div className="flex flex-1 flex-col gap-2 px-4 pb-4 pt-3.5">
        {/* 추천 이유가 있으면 맨 위다. 이게 가장 강한 고를 이유다 */}
        {mentor.pickedByMe !== null && (
          /* 한 문장으로 둔다. 숫자만 모노로 감싸면 문장이 조각나고,
             문장 속 한 자리 숫자는 자리를 세는 값도 아니다 */
          <p className="text-xs text-ink">최근 투표에서 {mentor.pickedByMe}번 고른 창작자</p>
        )}

        <div className="flex flex-wrap items-center gap-2">
          <span className="text-lg text-ink">{mentor.nickname}</span>
          <TierBadge tier={mentor.topTier} />
        </div>

        <p className="text-sm text-ink-2">
          {names.join(' · ')}
          {mentor.styleIds.length > names.length && ` 외 ${mentor.styleIds.length - names.length}`}
        </p>
      </div>

      {/* 믿을 만한가. 바탕을 눌러 위와 가른다 */}
      <div className="flex items-baseline justify-between gap-3 border-t border-line bg-sunken px-4 py-2.5">
        {/* **지표를 둘만 싣는다.** 셋을 넣었더니 칸이 좁아 줄이 접혔고,
            카드마다 높이가 달라져 격자가 들쭉날쭉했다.
            평균 응답 시간은 프로필에서 본다 — 여기서는 답을 주는지(응답률)와
            해본 적이 있는지(답변 수)가 먼저다 */}
        <p className="font-mono text-xs tabular-nums text-ink-2">
          응답 {Math.round(mentor.responseRate * 100)}% · 답변 {mentor.answered}건
        </p>
        <p className="shrink-0 font-mono text-sm tabular-nums text-ink">{mentor.price} T</p>
      </div>
    </Link>
  )
}

function Skeleton() {
  return (
    <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
      {[0, 1, 2, 3, 4, 5].map((i) => (
        <div key={i} className="h-36 animate-pulse bg-sunken" />
      ))}
    </div>
  )
}
