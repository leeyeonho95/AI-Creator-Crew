import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { BackButton } from '@/shared/ui/BackButton'
import { Chip } from '@/shared/ui/Chip'
import { Button } from '@/shared/ui/Button'
import { PATH, to } from '@/shared/config/routes'
import { useStyles, useWorkDetail } from '@/features/gallery/api/queries'
import { useToggleHidden } from '@/features/me/api/queries'
import { WorkEditForm } from '@/features/me/ui/WorkEditForm'
import { PromptBlock } from '@/features/gallery/ui/PromptBlock'
import { TIER_TEXT } from '@/shared/ui/TierBadge'
import { tierOf } from '@/shared/lib/rating'
import { usePurchasePrompt } from '@/features/gallery/model/usePurchasePrompt'
import { Avatar } from '@/features/account/ui/Avatar'
import NotFoundPage from './NotFoundPage'
import { NO_VALUE } from '@/shared/lib/glyph'

/* SC-05 작품 상세.
 *
 * 갤러리에서 뺀 정보가 여기서 나온다. 창작자·레이팅·프롬프트.
 * 성적은 경기 10회 이상부터 표시한다 — 그 전에는 서버가 rating 을 안 내려준다.
 */

export default function WorkDetailPage() {
  const { id } = useParams()
  const work = useWorkDetail(id)
  const styles = useStyles()
  /* 구매는 지갑 서명 두 번과 확정 대기다. PromptBlock 은 표시만 하고
     로직은 여기 둔다 — 화면을 고칠 때 로직이 딸려오지 않게 */
  const buy = usePurchasePrompt()
  /* 숨김은 목록(SC-15)과 같은 뮤테이션을 쓴다. 상세에서 눌러도 목록·갤러리·
     이 화면이 같이 갱신되도록 훅 쪽에서 캐시를 비운다 */
  const hide = useToggleHidden()
  const [editing, setEditing] = useState(false)

  if (work.isPending) return <Skeleton />
  if (work.isError || !work.data) return <NotFoundPage />

  const w = work.data
  const styleName = (sid: string) => styles.data?.find((s) => s.id === sid)?.name ?? sid
  const measuring = w.rating === null
  /* 작품 비율. 열 폭을 여기서 뽑는다 — 아래 주석 참조 */
  const ratio = w.height > 0 ? w.width / w.height : 1

  /* 판매 중일 때만 살 수 있다. 여기서 한 번 좁혀둬야 price 를 꺼낼 수 있다 —
     JSX 안에서 좁히면 클로저를 건너면서 타입이 풀린다.

     **내 작품이면 살 일이 없다.** 핸들러부터 안 만들어서 버튼이 열릴 길을
     막는다 — PromptBlock 이 `owned` 로 한 번 더 막지만 로직 쪽에서도 닫는다.

     `prompt.price` 는 **문자열**이다. 서버가 BigDecimal 을 문자열로 내려서
     정밀도를 안 잃게 한다(BE 합의, 2026-09-18). 화면부터 트랜잭션 조립까지
     문자열 그대로 들고 간다 — 중간에 `Number` 로 거치면 그 자리에서 잘린다 */
  const forSale = !w.isMine && w.prompt.visibility === 'for_sale' ? w.prompt : null
  const onPurchase = forSale ? () => void buy.purchase(w.workId, forSale.price) : undefined

  return (
    /* **폭을 묶지 않는다.** max-w-6xl(1152) 에 가둬 두면 작품 열이 734px 에서
       막혀서, 1440 화면에서도 작품이 화면의 28% 밖에 안 됐다. 읽는 화면이면
       긴 줄을 막으려고 폭을 묶는 게 맞지만 여기 주인공은 그림이다 */
    <div>
      <BackButton />

      {/* **열 폭을 작품 비율에서 뽑는다.**
          고정 비율(1.9fr)로 두었더니 세로 작품에서 이미지만 좁아지고 열은
          그대로 넓어서, 그림 오른쪽에 죽은 자리가 500px 씩 남았다.
          높이는 화면이 정하므로 폭은 「높이 × 비율」이다 — 그 값으로 열을 잡으면
          빈칸이 안 생긴다. 남는 자리는 양옆으로 나눠 가진다(justify-center).

          잘리지는 않는다. 크롭 금지 SC-04 */}
      <div
        className="grid gap-8 lg:grid-cols-[minmax(0,var(--work-col))_minmax(20rem,27rem)] lg:justify-center"
        style={
          { '--work-col': `calc((100dvh - 11.5rem) * ${ratio.toFixed(4)})` } as React.CSSProperties
        }
      >
        <img
          src={w.mediumUrl}
          alt=""
          width={w.width}
          height={w.height}
          style={{ aspectRatio: `${w.width} / ${w.height}` }}
          className="max-h-[calc(100dvh-11.5rem)] w-full self-start rounded-sm bg-surface object-contain"
        />

        {/* **한 화면에 들어오게 만든다.**
            작품 열은 이미 100dvh-11.5rem 으로 화면에 맞춰져 있는데 오른쪽
            글이 넘쳐서 페이지가 통째로 스크롤됐다 — 스크롤하면 작품이 위로
            빠져나간다. 보러 온 것이 화면에서 사라지는 셈이다.

            둘을 했다. 칸 사이를 7에서 5로 좁히고(여섯 틈에서 48px),
            그래도 모자라면 **이 열만 스스로 스크롤한다.** 1440×900 에서는
            남아서 안 돌고, 720 처럼 낮은 화면에서만 돈다.

            좁은 화면(세로로 쌓일 때)에는 안 건다 — 거기서는 작품과 글이
            위아래라 페이지가 스크롤되는 게 맞다 */}
        <div className="space-y-5 lg:max-h-[calc(100dvh-11.5rem)] lg:overflow-y-auto lg:pr-1">
          {/* **작품 이름이 맨 위다.** 여기에 아무 이름도 없어서 작품 상세가
              창작자 줄로 시작했다 — 올리기 화면에서 받아 서버에 저장까지
              해놓고 어디에도 안 보여주고 있었다.

              벽 라벨처럼 읽히게 둔다. 15자 안쪽이라 두 줄을 넘지 않는다 */}
          <h1 className="font-display text-2xl leading-snug text-ink">{w.title}</h1>

          {/* **숨긴 작품은 창작자에게만 이 화면이 열린다.** 그런데 겉보기가 공개된
              작품과 똑같으면 지금 상태를 모른다 — 「다시 보이기」 버튼만으로는
              그 버튼을 볼 때까지 모른다. 내 작품 목록(SC-15)과 같은 배지를 단다 */}
          {w.isHidden && (
            <p className="flex items-center gap-2 text-xs text-mute">
              <span className="rounded-sm bg-sunken px-1.5 py-0.5">숨김</span>
              갤러리와 투표에서 빠져 있습니다. 이 화면은 나만 볼 수 있습니다
            </p>
          )}

          <div className="flex items-center gap-3">
            {/* **아이디와 티어를 안 보여준다.** 서버 계약이 창작자에 `userId`·
                `nickname`·`profileImage`·`isMentor` 넷을 준다 — `handle` 과 `tier` 는
                명시적으로 빠져 있다. 목에만 있던 값으로 화면을 채우고 있었다.

                ⚠ **사진은 늘 빈 동그라미였다.** 여기에 `<span>` 만 두고 `profileImage` 를
                  안 읽었다. 서버도 그 칸에 null 을 박고 있어서 양쪽이 같이 비어 있었고,
                  프로필에서 사진을 바꿔도 작품 상세만 안 바뀌는 것으로 보였다 */}
            <Link to={to.publicProfile(w.creator.userId)} className="flex items-center gap-3">
              <Avatar src={w.creator.profileImage} name={w.creator.nickname} size="sm" />
              <span className="text-ink">{w.creator.nickname}</span>
            </Link>
            {/* **버튼 둘이 눌러도 아무 일이 없었다.** `onClick` 이 없는 마크업만
                있었다 — 목록(SC-15)에는 숨김 배선이 돼 있는데 상세에만 빠져
                있었고, 수정은 서버에 경로조차 없었다. 둘을 같이 붙였다.
                계약은 `02_Backend/docs/features/artwork/work-actions.md` */}
            {w.isMine && (
              <span className="ml-auto flex gap-2">
                <Button
                  variant="ghost"
                  size="sm"
                  aria-expanded={editing}
                  onClick={() => setEditing((v) => !v)}
                  title="해시태그·설명·프롬프트 공개 범위를 고칩니다"
                >
                  {editing ? '수정 닫기' : '수정'}
                </Button>
                <Button
                  variant={w.isHidden ? 'ghost' : 'danger'}
                  size="sm"
                  disabled={hide.isPending}
                  onClick={() => hide.mutate({ workId: w.workId, isHidden: !w.isHidden })}
                  title={
                    w.isHidden
                      ? '다시 공개하고 투표에 내보냅니다'
                      : '남에게 안 보이고 투표에도 안 나옵니다. 기록과 레이팅은 남습니다'
                  }
                >
                  {w.isHidden ? '다시 보이기' : '숨김'}
                </Button>
              </span>
            )}
          </div>

          {/* **창을 넘기지 않고 이 자리에서 편다.** 별도 화면으로 빼면 고친 것이
              작품에 어떻게 붙는지 못 보면서 고치게 된다 */}
          {w.isMine && editing && <WorkEditForm work={w} onDone={() => setEditing(false)} />}

          {/* **스타일 딱지를 누르면 그 화풍 랭킹으로 간다** (2026-09-23 피드백).
              순위는 화풍 안에서만 존재하므로, 「이 그림은 애니메이션풍에서 몇 등인가」가
              바로 다음에 궁금해지는 것이다. 전에는 딱지가 글자였을 뿐이라 갈 데가 없었다 */}
          <Section label="스타일">
            <div className="flex flex-wrap gap-2">
              <Link
                to={`${PATH.RANK}?style=${w.styleId}`}
                aria-label={`${styleName(w.styleId)} 랭킹 보기`}
              >
                <Chip selected>{styleName(w.styleId)}</Chip>
              </Link>
              {w.subStyleIds.map((s) => (
                <Link
                  key={s}
                  to={`${PATH.RANK}?style=${s}`}
                  aria-label={`${styleName(s)} 랭킹 보기`}
                >
                  <Chip>{styleName(s)}</Chip>
                </Link>
              ))}
            </div>
          </Section>

          {w.hashtags.length > 0 && (
            <Section label="해시태그">
              <div className="flex flex-wrap gap-2">
                {w.hashtags.map((t) => (
                  // 태그를 누르면 갤러리로 돌아가 그 태그로 검색된다
                  <Link key={t} to={`${PATH.GALLERY}?tags=${encodeURIComponent(t)}`}>
                    <Chip>#{t}</Chip>
                  </Link>
                ))}
              </div>
            </Section>
          )}

          {w.description && (
            <Section label="설명">
              <p className="whitespace-pre-wrap text-sm leading-relaxed text-ink-2">
                {w.description}
              </p>
            </Section>
          )}

          {/* **「성적」이라는 제목을 안 단다.** 숫자 넷이 이미 성적이라고
              말하고 있어서 그 위의 한 줄은 자리만 먹었다 */}
          <div>
            {measuring ? (
              <div className="rounded-sm border border-line bg-sunken px-4 py-3">
                <p className="text-sm text-ink">측정 중</p>
                <p className="mt-1 text-xs text-mute">{w.matchCount}경기</p>
              </div>
            ) : (
              /* **넷이 한 판으로 읽히게 묶는다.** 전에는 여백만으로 떨어뜨려
                 놔서 네 덩어리가 각자 떠 있었고, 라벨이 12px 회색이라 무엇을
                 보고 있는지가 값보다 늦게 읽혔다.

                 헤어라인으로 칸을 가른다 — 지면의 다른 곳과 같은 문법이고
                 테두리를 더 그리지 않아도 표가 된다 */
              <dl className="grid grid-cols-2 gap-px border border-line bg-line">
                {/* **색은 판정에만 준다.** 레이팅은 티어라는 판정이 붙고,
                    승률은 반을 넘겼는지가 판정이며, 순위는 시상대에 드는지가
                    판정이다. 경기 수만 세는 값이라 색이 없다 */}
                <Stat
                  icon="rating"
                  label="레이팅"
                  value={w.rating!.toLocaleString()}
                  strong
                  className={TIER_TEXT[tierOf(w.rating!)]}
                />
                <Stat icon="match" label="경기" value={`${w.matchCount}`} />
                <Stat
                  icon="winrate"
                  label="승률"
                  value={w.winRate === null ? NO_VALUE : `${Math.round(w.winRate * 100)}%`}
                  tone={w.winRate === null ? undefined : w.winRate >= 0.5 ? 'ok' : 'alert'}
                />
                <Stat
                  icon="rank"
                  label="스타일 순위"
                  value={w.styleRank === null ? NO_VALUE : `${w.styleRank}위`}
                  className={w.styleRank !== null && w.styleRank <= 3 ? 'text-oak' : undefined}
                />
              </dl>
            )}
          </div>

          {/* **내 작품에는 사는 칸을 안 띄운다.** 판매로 걸어둔 프롬프트라도
              주인에게는 파는 물건이 아니라 자기가 쓴 글이다.
              「열람하기」가 보이면 자기 것을 자기가 사는 화면이 된다 */}
          <PromptBlock
            prompt={w.prompt}
            owned={w.isMine}
            onPurchase={onPurchase}
            busy={buy.phase !== 'idle' && buy.phase !== 'failed' && buy.phase !== 'done'}
            error={buy.error}
          />

          {w.creator.isMentor && (
            <Link to={to.mentorAsk(w.creator.userId)} className="block">
              <Button variant="ghost" block>
                이 창작자에게 멘토링 요청
              </Button>
            </Link>
          )}
        </div>
      </div>
    </div>
  )
}

function Section({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <section>
      <h3 className="mb-2 text-xs uppercase text-ink-2">{label}</h3>
      {children}
    </section>
  )
}

/* 성적 한 칸.
 *
 * **아이콘은 라벨 앞에 붙는다.** 값 옆에 두면 숫자와 겨루고, 혼자 크게 두면
 * 장식이 된다. 12px 회색 라벨이 눈에 안 걸리던 것을 아이콘이 잡아준다.
 *
 * 색은 판정이 있는 값에만 쓴다. 넷 다 칠하면 어느 것이 중요한지가 사라진다 —
 * 미술관에서 색을 갖는 것은 작품뿐이라는 규칙의 최소 예외다. */
function Stat({
  icon,
  label,
  value,
  strong,
  tone,
  className,
}: {
  icon: StatIconName
  label: string
  value: string
  /** 레이팅. 이 칸의 머릿값이라 한 단 크다 */
  strong?: boolean
  tone?: 'ok' | 'alert'
  /** 값에 직접 주는 색. 티어처럼 갈래가 많은 것에 쓴다 */
  className?: string
}) {
  return (
    <div className="bg-bg px-3.5 py-3">
      <dt className="flex items-center gap-1.5 text-xs text-mute">
        <StatIcon name={icon} />
        {label}
      </dt>
      <dd
        className={[
          'mt-1 font-mono tabular-nums',
          strong ? 'text-2xl' : 'text-lg',
          className ?? (tone === 'ok' ? 'text-ok' : tone === 'alert' ? 'text-alert' : 'text-ink'),
        ].join(' ')}
      >
        {value}
      </dd>
    </div>
  )
}

function Skeleton() {
  return (
    <div>
      <BackButton />
      <div className="grid gap-8 lg:grid-cols-[minmax(0,1.9fr)_minmax(0,1fr)]">
        <div className="aspect-[4/3] w-full animate-pulse rounded-sm bg-sunken" />
        <div className="space-y-4">
          {[40, 90, 70, 120].map((h, i) => (
            <div key={i} className="animate-pulse rounded-sm bg-sunken" style={{ height: h }} />
          ))}
        </div>
      </div>
    </div>
  )
}

/* 성적 칸의 작은 표시 넷.
 *
 * 스프라이트(public/icons.svg)에는 소셜 아이콘뿐이라 여기서 그린다.
 * 넷 다 12px · 선 굵기 1.5 · currentColor 다 — 라벨 색을 그대로 따라간다.
 *
 * 뜻을 담아 고른다. 장식이면 없는 게 낫다.
 *   rating   마름모. 값 하나로 서열이 정해지는 것
 *   match    맞부딪히는 두 꺾쇠. 1대1로 붙은 횟수
 *   winrate  반이 찬 원. 비율
 *   rank     올라가는 세 막대. 줄 세운 것 중 어디쯤
 */
type StatIconName = 'rating' | 'match' | 'winrate' | 'rank'

function StatIcon({ name }: { name: StatIconName }) {
  const common = {
    width: 12,
    height: 12,
    viewBox: '0 0 12 12',
    fill: 'none',
    stroke: 'currentColor',
    strokeWidth: 1.5,
    strokeLinecap: 'round' as const,
    strokeLinejoin: 'round' as const,
    'aria-hidden': true,
    className: 'shrink-0',
  }

  if (name === 'rating') {
    return (
      <svg {...common}>
        <path d="M6 1.2 10.8 6 6 10.8 1.2 6Z" />
      </svg>
    )
  }
  if (name === 'match') {
    return (
      <svg {...common}>
        <path d="M4.2 2.4 1.4 6l2.8 3.6M7.8 2.4 10.6 6l-2.8 3.6" />
      </svg>
    )
  }
  if (name === 'winrate') {
    return (
      <svg {...common}>
        <circle cx="6" cy="6" r="4.6" />
        <path d="M6 1.4A4.6 4.6 0 0 1 6 10.6Z" fill="currentColor" stroke="none" />
      </svg>
    )
  }
  return (
    <svg {...common}>
      <path d="M2 9.6V7.4M6 9.6V4.6M10 9.6V2.4" />
    </svg>
  )
}
