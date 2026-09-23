import { NO_VALUE } from '@/shared/lib/glyph'
import { Link } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { TierBadge } from '@/shared/ui/TierBadge'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { useMyTokens } from '@/features/wallet/api/balance'
import { useMyProfile } from '@/features/account/api/queries'
import { useSession } from '@/features/account/model/session'
import { Avatar } from '@/features/account/ui/Avatar'
import { StandingList } from '@/features/account/ui/StandingList'
import { WorkSlider } from '@/features/account/ui/WorkSlider'
import { CopyLink } from '@/features/account/ui/CopyLink'
import type { MyProfile } from '@/shared/api/schema'

/* SC-24 내 프로필.
 *
 * **절대 순위보다 변화량을 앞에 둔다.** §7.4 초보 배려 규칙을 여기서 가장
 * 강하게 적용한다 — 「전체 84등」이 먼저 보이면 그날로 떠난다.
 *
 * ── 작품이 먼저다 ─────────────────────────────────────────
 *
 * 두 칸으로 나눠 왼쪽에 성적, 오른쪽에 활동을 놓고 작품은 성적 밑에 96px
 * 격자로 깔아뒀었다. 들어오면 **내 그림은 안 보이고 표부터 보였다** —
 * 그림 만드는 사람의 프로필인데.
 *
 * 남에게 보이는 화면(SC-25)과 같은 순서로 돌린다. 작품 → 성적 → 곁다리.
 * 다만 저쪽은 격자고 여기는 **한 점씩 넘긴다** — 남의 포트폴리오는 훑는
 * 자리라 여러 장이 한눈에 보여야 하고, 내 프로필은 내가 뭘 걸어놨는지
 * 들여다보는 자리다.
 *
 * ⚠ 슬라이드에 거는 것은 `recentWorks`(최근 올린 것)다. **성적순 대표작이
 *   아니다** — 내 프로필 계약에는 그 칸이 없다(공개 프로필에만 `bestWorks`
 *   가 있다). 대표작으로 바꾸려면 BE 에 칸을 하나 받아야 한다.
 */

/** `origin` 뒤에 붙일 base. dev 배포는 `/dev/` 밑에 선다 */
const BASE = import.meta.env.BASE_URL.replace(/\/$/, '')

export default function MyProfilePage() {
  const profile = useMyProfile()
  /* **잔액은 프로필 응답에서 안 읽는다.** `/api/users/me/profile` 도 같은 체인
     `balanceOf` 를 주지만 캐시가 따로 놀아서, 네브바와 여기가 서로 다른 시점의
     숫자를 보여줬다. 토큰은 사이트 전체가 이 훅 하나를 본다 */
  const tokens = useMyTokens()
  const styles = useStyles()
  /* 공개 프로필 주소의 열쇠는 `userId` 다 — 내 프로필 계약에는 그 칸이 없어서
     로그인 정보에서 가져온다. `handle` 로 걸면 랭킹·작품 상세가 거는 주소와
     달라진다 (`routes.ts` PUBLIC_PROFILE 주석 참조) */
  const { me } = useSession()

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
            {tokens.balance === null ? NO_VALUE : tokens.balance.toLocaleString()} T
          </span>
          <span className="block text-xs text-mute">토큰 내역</span>
        </Link>

        <Link to={PATH.ME_SETTINGS} className="shrink-0">
          <Button variant="ghost" size="sm">
            설정
          </Button>
        </Link>
      </div>

      <Section title="최근 작품">
        {p.recentWorks.length === 0 ? (
          <p className="text-sm text-ink-2">아직 올린 작품이 없습니다</p>
        ) : (
          <>
            <WorkSlider works={p.recentWorks} styleName={nameOf} label="최근 작품" />
            <Link
              to={PATH.ME_WORKS}
              className="mt-3 inline-block text-sm text-ink-2 underline-offset-2 hover:text-ink hover:underline"
            >
              내 작품 전체 보기
            </Link>
          </>
        )}
      </Section>

      <Section title="스타일별 성적">
        <StandingList rows={p.standings} />
      </Section>

      {/* 곁다리는 아래로. 프로필을 열 때마다 읽을 것이 아니다 */}
      <div className="grid gap-x-8 gap-y-4 lg:grid-cols-2">
        <Section title="활동">
          <Activity activity={p.activity} />
        </Section>

        {me && (
          <Section title="공개 프로필">
            <div className="space-y-2 rounded-sm border border-line bg-surface px-3 py-2.5">
              {/* 밖에 보내는 포트폴리오라 주소를 바로 집을 수 있어야 한다.
                  **이 단추는 여기에만 있다** — 공개 프로필 화면에도 달아뒀다가
                  남의 프로필에서 남의 주소를 집어 가는 꼴이 돼서 뺐다.

                  ⚠ **`origin` 뒤에 base 를 넣는다.** dev 배포는 `/dev/` 밑에
                  서는데 `to.publicProfile` 은 앱 안 경로라 그게 안 붙는다.
                  그대로 집어 가면 `도메인/u/5` 라 남한테 보내면 안 열린다 */}
              <CopyLink url={`${window.location.origin}${BASE}${to.publicProfile(me.id)}`} />
              <Link
                to={to.publicProfile(me.id)}
                className="block text-sm text-ink-2 underline-offset-2 hover:text-ink hover:underline"
              >
                남에게 보이는 화면 보기
              </Link>
            </div>
          </Section>
        )}
      </div>
    </Shell>
  )
}

function Activity({ activity }: { activity: MyProfile['activity'] }) {
  const rows = [
    { label: '비교한 쌍', value: `${activity.comparedPairs.toLocaleString()}쌍` },
    { label: '출품한 작품', value: `${activity.works}작` },
    /* 토큰 내역이 「멘토링 요청 / 멘토링 답변」으로 갈라 적으므로 여기도 같은 말을 쓴다 */
    { label: '멘토링 요청', value: `${activity.mentoringsAsked}건` },
    { label: '멘토링 답변', value: `${activity.mentoringsAnswered}건` },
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
      <h2 className="text-xs uppercase text-ink-2">{title}</h2>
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
