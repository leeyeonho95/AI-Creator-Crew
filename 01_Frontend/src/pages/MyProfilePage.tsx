import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { TierBadge } from '@/shared/ui/TierBadge'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMyProfile } from '@/features/account/api/queries'
import { Avatar } from '@/features/account/ui/Avatar'
import { StandingList } from '@/features/account/ui/StandingList'
import { CopyLink } from '@/features/account/ui/CopyLink'
import type { MyProfile } from '@/shared/api/schema'

/* SC-24 내 프로필.
 *
 * **절대 순위보다 변화량을 앞에 둔다.** §7.4 초보 배려 규칙을 여기서 가장
 * 강하게 적용한다 — 「전체 84등」이 먼저 보이면 그날로 떠난다.
 *
 * 두 칸으로 나눠 한 화면에 담는다. 왼쪽이 성적, 오른쪽이 활동과 작품이다.
 */

export default function MyProfilePage() {
  const profile = useMyProfile()
  const styles = useStyles()

  if (profile.isPending) return <Skeleton />
  if (profile.isError || !profile.data) {
    return (
      <Shell>
        <p className="text-ink-2">프로필을 불러오지 못했습니다</p>
        <Button variant="ghost" size="sm" onClick={() => void profile.refetch()}>
          다시 불러오기
        </Button>
      </Shell>
    )
  }

  const p = profile.data
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  return (
    <Shell>
      <div className="flex flex-wrap items-center gap-4">
        <Avatar src={p.profileImage} name={p.nickname} />
        <div className="min-w-0">
          <p className="flex items-center gap-2">
            <span className="text-lg text-ink">{p.nickname}</span>
            {p.topTier && <TierBadge tier={p.topTier} />}
          </p>
          <p className="font-mono text-xs text-mute">@{p.handle}</p>
        </div>

        <Link to={PATH.ME_WALLET} className="ml-auto shrink-0 text-right">
          <span className="block font-mono text-lg tabular-nums text-ink">
            {p.tokenBalance.toLocaleString()} T
          </span>
          <span className="block text-[11px] text-mute">토큰 내역</span>
        </Link>

        <Link to={PATH.ME_SETTINGS} className="shrink-0">
          <Button variant="ghost" size="sm">
            내 정보
          </Button>
        </Link>
      </div>

      <div className="grid gap-x-8 gap-y-4 lg:grid-cols-2">
        <div className="space-y-4">
          <Section title="스타일별 성적">
            <StandingList rows={p.standings} />
          </Section>

          {/* 작품 격자가 가장 크다. 왼쪽에 둬야 두 칸 높이가 맞는다 */}
          <Section title="최근 작품">
            {p.recentWorks.length === 0 ? (
              <p className="text-sm text-ink-2">아직 올린 작품이 없습니다</p>
            ) : (
              <>
                <ul className="grid grid-cols-3 gap-2">
                  {p.recentWorks.map((w) => (
                    <li key={w.workId}>
                      <Link to={to.work(w.workId)} title={nameOf(w.styleId)}>
                        <img
                          src={w.thumbUrl}
                          alt=""
                          className="aspect-square w-full rounded-sm bg-sunken object-cover transition hover:opacity-90"
                          loading="lazy"
                        />
                      </Link>
                    </li>
                  ))}
                </ul>
                <Link
                  to={PATH.ME_WORKS}
                  className="mt-2 block text-sm text-ink-2 underline-offset-2 hover:text-ink hover:underline"
                >
                  내 작품 전체 보기
                </Link>
              </>
            )}
          </Section>
        </div>

        <div className="space-y-4">
          <Section title="활동">
            <Activity activity={p.activity} />
          </Section>

          <Section title="공개 프로필">
            <div className="space-y-2 rounded-sm border border-line bg-surface px-3 py-2.5">
              {/* 밖에 보내는 포트폴리오라 주소를 바로 집을 수 있어야 한다 */}
              <CopyLink url={`${window.location.origin}${to.publicProfile(p.handle)}`} />
              <Link
                to={to.publicProfile(p.handle)}
                className="block text-sm text-ink-2 underline-offset-2 hover:text-ink hover:underline"
              >
                남에게 보이는 화면 보기
              </Link>
            </div>
          </Section>
        </div>
      </div>
    </Shell>
  )
}

function Activity({ activity }: { activity: MyProfile['activity'] }) {
  const rows = [
    { label: '비교한 쌍', value: `${activity.comparedPairs.toLocaleString()}쌍` },
    { label: '출품한 작품', value: `${activity.works}작` },
    { label: '멘토링', value: `${activity.mentorings}건` },
    { label: '함께한 날', value: new Date(activity.joinedAt).toLocaleDateString('ko-KR') },
  ]

  return (
    <ul className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
      {rows.map((r) => (
        <li key={r.label} className="flex items-center justify-between px-3 py-2">
          <span className="text-sm text-ink-2">{r.label}</span>
          <span className="font-mono text-sm tabular-nums text-ink">{r.value}</span>
        </li>
      ))}
    </ul>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return <div className="mx-auto max-w-4xl space-y-5">{children}</div>
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="space-y-1.5">
      <h2 className="font-mono text-[11px] tracking-widest text-mute">{title}</h2>
      {children}
    </section>
  )
}

function Skeleton() {
  return (
    <div className="mx-auto max-w-4xl space-y-5">
      <div className="h-16 animate-pulse rounded-sm bg-sunken" />
      <div className="grid gap-8 lg:grid-cols-2">
        <div className="h-72 animate-pulse rounded-sm bg-sunken" />
        <div className="h-72 animate-pulse rounded-sm bg-sunken" />
      </div>
    </div>
  )
}
