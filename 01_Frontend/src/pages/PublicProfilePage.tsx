import { Link, useParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { usePublicProfile } from '@/features/account/api/queries'
import { StandingList } from '@/features/account/ui/StandingList'
import { CopyLink } from '@/features/account/ui/CopyLink'
import { Avatar } from '@/features/account/ui/Avatar'
import type { PublicProfile } from '@/shared/api/schema'

/* SC-25 공개 프로필.
 *
 * **밖에 보내는 포트폴리오다.** 로그인 없이 열린다 — 발주자나 채용 담당이
 * 링크만 받고 들어온다.
 *
 * **숫자가 아니라 문장으로 보여준다.** 「레이팅 1840」 은 처음 보는 사람에게
 * 아무 의미가 없다. 무엇을 근거로 한 숫자인지가 같이 가야 한다.
 * 문장은 서버가 만든다 — 상위 몇 %인지는 전체 분포를 알아야 나온다.
 *
 * **변화량은 안 보여준다.** 남의 주간 등락은 포트폴리오에 쓸모가 없고,
 * 초보 배려(§7.4)는 본인에게 적용하는 규칙이다.
 */

export default function PublicProfilePage() {
  const { handle } = useParams()
  const profile = usePublicProfile(handle)
  const styles = useStyles()

  if (profile.isPending) return <Skeleton />

  if (profile.isError || !profile.data) {
    return (
      <Shell>
        <EmptyState
          title="없는 사용자입니다"
          hint="주소를 다시 확인해주세요"
          action={
            <Link to={PATH.HOME}>
              <Button size="sm">갤러리로</Button>
            </Link>
          }
        />
      </Shell>
    )
  }

  const p = profile.data
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id

  return (
    <Shell>
      <div className="flex flex-wrap items-center gap-3">
        <BackButton inline />
        <Avatar src={p.profileImage} name={p.nickname} />
        <div className="min-w-0">
          <p className="text-lg text-ink">{p.nickname}</p>
          <p className="font-mono text-xs text-mute">@{p.handle}</p>
        </div>

        {p.mentor && (
          <Link to={to.mentorAsk(p.handle)} className="ml-auto shrink-0">
            <Button size="sm">멘토링 신청 · {p.mentor.price}T</Button>
          </Link>
        )}
      </div>

      {/* 이 화면에서 가장 중요한 한 줄이다 */}
      <p className="rounded-sm border border-line-2 bg-surface px-4 py-3 text-ink">{p.headline}</p>

      <div className="grid gap-x-8 gap-y-4 lg:grid-cols-2">
        <div className="space-y-4">
          <Section title="대표작">
            {p.bestWorks.length === 0 ? (
              <p className="text-sm text-ink-2">아직 올린 작품이 없습니다</p>
            ) : (
              <ul className="grid grid-cols-3 gap-2">
                {p.bestWorks.map((w) => (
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
            )}
          </Section>

          <Section title="스타일별 티어">
            <StandingList rows={p.standings} showDelta={false} />
          </Section>
        </div>

        <div className="space-y-4">
          <Section title="활동">
            <Facts activity={p.activity} />
          </Section>

          {/* **이 숫자가 조작이 아님을 확인할 수 있어야 한다.**
              포트폴리오로 쓰려면 받는 쪽이 검증할 길이 있어야 믿는다 */}
          {p.verify && (
            <Section title="이 숫자를 믿어도 되나">
              <div className="space-y-2 rounded-sm border border-line bg-surface px-3 py-2.5">
                <p className="text-sm text-ink-2">
                  순위는 블라인드 투표로 쌓였고, 시즌이 끝나면 결과가 체인에 봉인됩니다. 누구나 직접
                  다시 계산해 대조할 수 있습니다.
                </p>
                <Link
                  to={to.verifySeason(p.verify.styleSlug, p.verify.seasonNo)}
                  className="block text-sm text-ink underline-offset-2 hover:underline"
                >
                  직접 검증하기
                </Link>
              </div>
            </Section>
          )}

          <Section title="공유">
            <div className="rounded-sm border border-line bg-surface px-3 py-2.5">
              <CopyLink url={`${window.location.origin}${to.publicProfile(p.handle)}`} />
            </div>
          </Section>
        </div>
      </div>
    </Shell>
  )
}

function Facts({ activity }: { activity: PublicProfile['activity'] }) {
  const rows = [
    { label: '총 경기', value: `${activity.matches.toLocaleString()}경기` },
    { label: '출품한 작품', value: `${activity.works}작` },
    { label: '시작', value: new Date(activity.joinedAt).toLocaleDateString('ko-KR') },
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
  return <div className="mx-auto max-w-4xl space-y-4">{children}</div>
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
    <div className="mx-auto max-w-4xl space-y-4">
      <div className="h-14 animate-pulse rounded-sm bg-sunken" />
      <div className="h-12 animate-pulse rounded-sm bg-sunken" />
      <div className="grid gap-8 lg:grid-cols-2">
        <div className="h-72 animate-pulse rounded-sm bg-sunken" />
        <div className="h-72 animate-pulse rounded-sm bg-sunken" />
      </div>
    </div>
  )
}
