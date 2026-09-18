import { Link, useParams } from 'react-router'
import { BackButton } from '@/shared/ui/BackButton'
import { Chip } from '@/shared/ui/Chip'
import { Button } from '@/shared/ui/Button'
import { PATH, to } from '@/shared/config/routes'
import { MEASURING_THRESHOLD } from '@/shared/lib/rating'
import { useStyles, useWorkDetail } from '@/features/gallery/api/queries'
import { PromptBlock } from '@/features/gallery/ui/PromptBlock'
import { usePurchasePrompt } from '@/features/gallery/model/usePurchasePrompt'
import NotFoundPage from './NotFoundPage'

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

  if (work.isPending) return <Skeleton />
  if (work.isError || !work.data) return <NotFoundPage />

  const w = work.data
  const styleName = (sid: string) => styles.data?.find((s) => s.id === sid)?.name ?? sid
  const measuring = w.rating === null
  /* 작품 비율. 열 폭을 여기서 뽑는다 — 아래 주석 참조 */
  const ratio = w.height > 0 ? w.width / w.height : 1

  /* 판매 중일 때만 살 수 있다. 여기서 한 번 좁혀둬야 price 를 꺼낼 수 있다 —
     JSX 안에서 좁히면 클로저를 건너면서 타입이 풀린다 */
  const forSale = w.prompt.visibility === 'for_sale' ? w.prompt : null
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
        className="grid gap-8 lg:grid-cols-[minmax(0,var(--work-col))_minmax(18rem,22rem)] lg:justify-center"
        style={
          { '--work-col': `calc((100dvh - 11rem) * ${ratio.toFixed(4)})` } as React.CSSProperties
        }
      >
        <img
          src={w.mediumUrl}
          alt=""
          width={w.width}
          height={w.height}
          style={{ aspectRatio: `${w.width} / ${w.height}` }}
          className="max-h-[calc(100dvh-11rem)] w-full self-start rounded-sm bg-surface object-contain"
        />

        <div className="space-y-7">
          <div className="flex items-center gap-3">
            {/* **아이디와 티어를 안 보여준다.** 서버 계약이 창작자에 `userId`·
                `nickname`·`isMentor` 셋만 준다 — `handle` 과 `tier` 는 명시적으로
                빠져 있다. 목에만 있던 값으로 화면을 채우고 있었다 */}
            <Link to={to.publicProfile(w.creator.userId)} className="flex items-center gap-3">
              <span className="size-9 shrink-0 rounded-full bg-sunken" />
              <span className="text-ink">{w.creator.nickname}</span>
            </Link>
            {w.isMine && (
              <span className="ml-auto flex gap-2">
                <Button variant="ghost" size="sm">
                  수정
                </Button>
                <Button variant="danger" size="sm">
                  숨김
                </Button>
              </span>
            )}
          </div>

          <Section label="스타일">
            <div className="flex flex-wrap gap-2">
              <Chip selected>{styleName(w.styleId)}</Chip>
              {w.subStyleIds.map((s) => (
                <Chip key={s}>{styleName(s)}</Chip>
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

          <Section label="성적">
            {measuring ? (
              <div className="rounded-sm border border-line bg-sunken px-4 py-3">
                <p className="text-sm text-ink">측정 중</p>
                <p className="mt-1 text-xs text-mute">
                  {MEASURING_THRESHOLD}경기부터 레이팅이 나옵니다 · 현재 {w.matchCount}경기
                </p>
              </div>
            ) : (
              <dl className="grid grid-cols-2 gap-x-4 gap-y-3">
                <Stat label="레이팅" value={w.rating!.toLocaleString()} />
                <Stat label="경기" value={`${w.matchCount}`} />
                <Stat
                  label="승률"
                  value={w.winRate === null ? '—' : `${Math.round(w.winRate * 100)}%`}
                />
                <Stat
                  label="스타일 내 순위"
                  value={w.styleRank === null ? '—' : `${w.styleRank}위`}
                />
              </dl>
            )}
          </Section>

          <PromptBlock
            prompt={w.prompt}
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

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <dt className="text-xs text-mute">{label}</dt>
      <dd className="font-mono text-lg text-ink">{value}</dd>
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
