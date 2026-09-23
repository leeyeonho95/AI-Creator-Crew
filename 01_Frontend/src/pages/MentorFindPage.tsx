import { Link, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { ErrorState } from '@/shared/ui/ErrorState'
import { Chip } from '@/shared/ui/Chip'
import { ExhibitBar, ExhibitHead } from '@/shared/ui/Exhibit'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMentorList, useMyMentorings } from '@/features/mentor/api/queries'
import type { Tier } from '@/shared/lib/rating'
import { MentorSortSchema, type MentorCard, type MentorSort } from '@/shared/api/schema'

/* SC-18 멘토 찾기.
 *
 * **여기서는 찾기만 한다.** 받은 요청 탭과 내가 보낸 요청은 「내 멘토링」으로
 * 옮겼다 — 사람을 고르는 일과 내 거래를 보는 일은 다른 화면이다.
 *
 * **추천을 목록과 섞지 않는다.** 섞으면 왜 위에 있는지가 안 보이고 그냥
 * 광고로 읽힌다. 「최근 투표에서 4번 고른 창작자」라는 이유를 같이 보여줄
 * 때만 추천이 값을 갖는다.
 *
 * ── 사람 얼굴로 고른다 ───────────────────────────────────
 *
 * 테두리 친 카드에 이름·스타일·응답률·가격을 글로 채워 넣고 있었다.
 * 서른 명이 회색 상자 서른 개로 보였다 — 누구에게 물을지 고르는 화면인데
 * **사람이 안 보였다.**
 *
 * 받은 레퍼런스대로 바꾼다. 카드 상자를 걷어내고 **큰 동그란 사진**을
 * 세우고 그 밑에 다섯 줄만 둔다. 지면 자체가 사진의 격자가 된다.
 *
 *   사진         누구인가. 제일 크다
 *   {이름} 멘토
 *   대표 스타일   무엇을 가르치나 — 레퍼런스의 회사 자리
 *   티어         그 스타일에서 어디쯤인가 — 레퍼런스의 소속팀 자리
 *   한 줄        추천 이유, 없으면 나머지 스타일
 *   [질문 가능]  지금 물어볼 수 있나 + 값
 *
 * ⚠ **응답률과 답변 수를 뺐다.** 레퍼런스에 그 자리가 없고, 여섯 줄이 되면
 *   다시 글자로 채운 상자가 된다. 둘 다 프로필에 그대로 있다.
 *
 * ⚠ 이 지면에서 **동그란 것은 얼굴뿐이다.** 작품은 어디서도 동그랗게 자르지
 *   않는다 — 자르면 작품이 상한다(SC-04). 얼굴만 예외다.
 *
 * **조건은 위에 한 줄.** 칩 아홉 개가 한 줄을 통째로 먹고 있었는데, 사진이
 * 주인공인 지면에서 그것이 먼저 보이면 안 된다. 접어서 고르는 것으로 바꾼다.
 */

/** 레퍼런스의 「소속팀」 자리에 티어가 들어간다. 여기서는 배지 상자가 아니라
 *  글자다 — 사진 밑 다섯 줄이 같은 결이어야 격자가 조용하다 */
const TIER_LABEL: Record<Tier, string> = {
  BRONZE: '브론즈',
  SILVER: '실버',
  GOLD: '골드',
  PLATINUM: '플래티넘',
  DIAMOND: '다이아',
}

const TIER_TEXT: Record<Tier, string> = {
  BRONZE: 'text-tier-bronze',
  SILVER: 'text-tier-silver',
  GOLD: 'text-tier-gold',
  PLATINUM: 'text-tier-platinum',
  DIAMOND: 'text-tier-diamond',
}

const SORT_LABEL: Record<MentorSort, string> = {
  rating: '인기순',
  response: '응답률순',
}

export default function MentorFindPage() {
  const [params, setParams] = useSearchParams()

  const styleId = params.get('style')
  const parsed = MentorSortSchema.safeParse(params.get('sort'))
  const sort: MentorSort = parsed.success ? parsed.data : 'rating'

  const styles = useStyles()
  const list = useMentorList(styleId, sort)

  /* 아직 답을 기다리는 것만 센다. 거절·만료는 토큰이 이미 돌아왔으니
     여기서 부를 이유가 없다 */
  const mine = useMyMentorings()
  const waiting = (mine.data?.items ?? []).filter(
    (m) => m.status === 'PENDING' || m.status === 'ACCEPTED',
  ).length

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
      <ExhibitHead
        title="멘토 찾기"
        /* **보낸 요청으로 돌아올 길이 여기밖에 없었다.** 예치한 토큰이
           거기 묶여 있으므로 보낸 사람이 찾아갈 문을 이 자리에 낸다.
           받은 요청함(`/mentor/inbox`)이 아니라 보낸 요청 화면으로 간다 */
        aside={
          <Link
            to={PATH.MENTOR_SENT}
            className="text-sm text-ink-2 underline-offset-4 transition hover:text-ink hover:underline"
          >
            내가 보낸 요청
            {waiting > 0 && (
              <span className="ml-1.5 font-mono tabular-nums text-accent">{waiting}</span>
            )}
          </Link>
        }
      />

      {/* **갤러리·순위표와 같은 막대다.** 여기만 알약 드롭다운 두 개를
          쓰고 있었다. 화면마다 고르는 방식이 다르면 같은 일(스타일 고르기)을
          매번 다시 배워야 한다 — 칩은 후보가 다 보이고 드롭다운은 열어야
          보인다는 차이도 있다.

          분류가 왼쪽 칩, 정렬이 오른쪽. 갤러리와 같은 자리다 */}
      <ExhibitBar
        aside={
          <div className="flex items-center gap-1">
            {MentorSortSchema.options.map((o, i) => (
              <span key={o} className="flex items-center gap-1">
                {i > 0 && <span className="text-line-2">·</span>}
                <SortButton active={sort === o} onClick={() => set('sort', o)}>
                  {SORT_LABEL[o]}
                </SortButton>
              </span>
            ))}
          </div>
        }
      >
        <Chip selected={styleId === null} onClick={() => set('style', null)}>
          전체
        </Chip>
        {styles.data?.map((s) => (
          <Chip
            key={s.id}
            selected={styleId === s.id}
            onClick={() => set('style', styleId === s.id ? null : s.id)}
          >
            {s.name}
          </Chip>
        ))}
      </ExhibitBar>

      <div className="space-y-10 pt-8">
        {list.isPending && <Skeleton />}

        {list.isError && (
          <ErrorState
            title="멘토 목록을 불러오지 못했습니다"
            hint="잠시 뒤에 다시 시도해주세요"
            onRetry={() => void list.refetch()}
          />
        )}

        {list.data && list.data.recommended.length > 0 && (
          <section className="space-y-5">
            <h2 className="text-xs uppercase text-ink-2">추천</h2>
            <Grid>
              {list.data.recommended.map((m) => (
                <li key={m.userId}>
                  <MentorTile mentor={m} styles={styles.data} pickedIn={styleId} />
                </li>
              ))}
            </Grid>
          </section>
        )}

        {list.data && (
          <section className="space-y-5">
            <h2 className="text-xs uppercase text-ink-2">전체</h2>
            {list.data.items.length === 0 ? (
              /* **거를 것이 없을 때 「전체 보기」를 주면 안 된다.** 이미 전체인데 누르면
                 아무 일도 안 일어난다 — 고장으로 읽힌다 */
              styleId === null ? (
                <EmptyState
                  title="아직 멘토가 없습니다"
                  hint="한 화풍에서 20경기를 채운 작품이 3장 있으면 멘토 자격이 열립니다"
                />
              ) : (
                <EmptyState
                  title="이 스타일에는 아직 멘토가 없습니다"
                  action={
                    <Button size="sm" variant="ghost" onClick={() => set('style', null)}>
                      전체 보기
                    </Button>
                  }
                />
              )
            ) : (
              <Grid>
                {list.data.items.map((m) => (
                  <li key={m.userId}>
                    <MentorTile mentor={m} styles={styles.data} pickedIn={styleId} />
                  </li>
                ))}
              </Grid>
            )}
          </section>
        )}
      </div>
    </div>
  )
}

/** 사진 격자. 넷씩 선다 — 더 잘게 썰면 얼굴이 아바타만 해진다.
 *
 *  카드가 제 테를 가지면서 세로 간격을 줄였다. 전에는 `gap-y-10` 으로
 *  줄 사이를 벌려 사람을 갈랐는데, 테가 그 일을 하므로 여백까지 넓으면
 *  한 화면에 들어오는 사람이 확 줄어든다 */
function Grid({ children }: { children: React.ReactNode }) {
  return <ul className="grid grid-cols-2 gap-4 sm:grid-cols-3 xl:grid-cols-4">{children}</ul>
}

/** 정렬 한 칸. 갤러리의 「최신순 · 인기순」과 같은 모양이다 */
function SortButton({
  active,
  onClick,
  children,
}: {
  active: boolean
  onClick: () => void
  children: React.ReactNode
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={active}
      className={`whitespace-nowrap px-1 text-sm ${active ? 'text-ink' : 'text-mute hover:text-ink-2'}`}
    >
      {children}
    </button>
  )
}

/* 한 사람.
 *
 * **상자를 두른다.** 한동안 테 없이 사진과 글자만 세워 뒀다 — 상자 서른 개가
 * 먼저 보이고 사람이 내용물이 되는 게 싫어서였다. 그런데 한 사람이 이름·화풍·
 * 티어·한 줄 설명·값까지 다섯 줄이라, 테가 없으니 **아래 줄 글자가 누구
 * 것인지가 안 갈렸다.** 특히 설명이 두 줄로 늘어난 카드 옆에서는 티어와
 * 값의 높이가 어긋나 서로 다른 사람 것이 한 줄로 읽혔다.
 *
 * 테는 가늘게, 여백은 넓게 둔다. 눌러서 들어가는 자리라 올리면 테가 진해진다.
 *
 * **대표작을 싣지 않는다.** 전에 56px 정사각으로 잘라 세 장씩 붙였다가 뺐다 —
 * 잘린 조각으로 작품을 판단하게 만드느니 없는 게 낫고, 서른 명이면 그림이
 * 아흔 장이라 목록이 무겁다. 작품은 프로필에서 크게 넘겨 본다.
 *
 * **레이팅 숫자는 없다.** 응답(MentorCard)에 그 필드가 없다. 스타일별 점수는
 * 프로필의 credentials 에만 있고 티어가 그 요약이다 —
 * 없는 값을 지어내면 붙이는 날 어긋난다.
 */
function MentorTile({
  mentor,
  styles,
  pickedIn,
}: {
  mentor: MentorCard
  styles: Array<{ id: string; name: string }> | undefined
  /** 지금 고른 화풍. 추천 근거가 **그 화풍 안에서** 센 수라서 한 줄에 같이 적는다 */
  pickedIn: string | null
}) {
  const nameOf = (id: string) => styles?.find((s) => s.id === id)?.name ?? id
  const [main, ...rest] = mentor.styleIds
  // 안 오면 열린 것으로 본다. 닫힌 것을 열렸다고 말하는 쪽이 헛걸음이 적다
  const open = mentor.acceptingToday !== false
  /* **0 T 는 공짜가 아니라 「아직 안 정했다」다.** 자격이 계산으로 열리므로 단가를
     한 번도 안 적은 멘토가 목록에 선다 — 그대로 「0 T」로 그리면 공짜로 읽히고,
     눌러 들어가면 요청이 안 돼서 헛걸음이 된다 */
  const priced = mentor.price >= 1

  return (
    <Link
      to={to.mentorProfile(mentor.userId)}
      className="group flex h-full flex-col items-center gap-1 rounded-sm border border-line-2 bg-surface px-4 py-5 text-center transition duration-200 hover:border-ink-2 hover:shadow-[0_6px_20px_rgba(46,37,33,0.12)]"
    >
      {/* 사진이 제일 크다. 이 화면에서 고르는 것은 사람이다 */}
      <span className="mb-3 block w-full max-w-[11rem]">
        <span className="block aspect-square overflow-hidden rounded-full bg-sunken transition duration-200 group-hover:shadow-[0_10px_30px_rgba(46,37,33,0.22)]">
          {mentor.profileImage ? (
            <img
              src={mentor.profileImage}
              alt=""
              loading="lazy"
              className="size-full object-cover transition duration-300 group-hover:scale-105"
            />
          ) : (
            /* 사진이 없으면 닉네임 첫 글자. 빈 원을 두면 안 뜬 것처럼 보인다 */
            <span
              aria-hidden="true"
              className="flex size-full items-center justify-center font-display text-4xl text-ink-2"
            >
              {mentor.nickname.slice(0, 1)}
            </span>
          )}
        </span>
      </span>

      <span className="font-display text-lg text-ink group-hover:underline">
        {mentor.nickname} 멘토
      </span>

      {main && <span className="text-base text-ink">{nameOf(main)}</span>}
      <span className={`text-sm ${TIER_TEXT[mentor.topTier]}`}>{TIER_LABEL[mentor.topTier]}</span>

      {/* 한 줄. 고를 이유가 있으면 그게 먼저다.
          **스타일은 둘까지만 적는다** — 이름 자체에 가운뎃점이 들어 있어서
          (「픽셀아트」) 넷을 이어 붙이면 어디까지가 한 스타일인지 안 보인다 */}
      <span className="mt-1 line-clamp-2 text-sm text-ink-2">
        {mentor.pickedByMe !== null
          ? pickedIn
            ? `${nameOf(pickedIn)} 투표에서 ${mentor.pickedByMe}번 고른 창작자`
            : `최근 투표에서 ${mentor.pickedByMe}번 고른 창작자`
          : rest.length === 0
            ? `${nameOf(main ?? '')} 하나만 가르칩니다`
            : `${rest.slice(0, 2).map(nameOf).join(', ')}${
                rest.length > 2 ? ` 외 ${rest.length - 2}개` : ''
              }도 가르칩니다`}
      </span>

      {/* 지금 물어볼 수 있나. 값을 같이 붙인다 — 우리 쪽은 돈이 든다.
          `mt-auto` 로 카드 바닥에 붙인다. 설명이 한 줄인 카드와 두 줄인
          카드가 섞여도 값이 같은 높이에 선다 */}
      <span
        className={`mt-auto pt-3 inline-flex items-center gap-1.5 rounded-full px-3 py-1 font-mono text-xs tabular-nums ${
          priced && open ? 'bg-accent-soft text-accent' : 'bg-sunken text-mute'
        }`}
      >
        {!priced ? '단가 미정' : open ? '질문 가능' : '오늘 마감'}
        {priced && (
          <>
            <span aria-hidden="true" className="opacity-50">
              ·
            </span>
            {mentor.price} T
          </>
        )}
      </span>
    </Link>
  )
}

function Skeleton() {
  return (
    <Grid>
      {[0, 1, 2, 3, 4, 5, 6, 7].map((i) => (
        <li
          key={i}
          className="flex flex-col items-center gap-2 rounded-sm border border-line-2 px-4 py-5"
        >
          <div className="aspect-square w-full max-w-[11rem] animate-pulse rounded-full bg-sunken" />
          <div className="h-5 w-28 animate-pulse rounded-sm bg-sunken" />
          <div className="h-4 w-20 animate-pulse rounded-sm bg-sunken" />
        </li>
      ))}
    </Grid>
  )
}
