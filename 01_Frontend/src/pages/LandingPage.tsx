import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { request } from '@/shared/api/client'
import { RankPageSchema } from '@/shared/api/schema'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { TierBadge } from '@/shared/ui/TierBadge'
import { PATH, to } from '@/shared/config/routes'
import { useStyles } from '@/features/gallery/api/queries'
import { DemoVote } from '@/features/vote/ui/DemoVote'

/* SC-01 랜딩.
 *
 * 처음 온 사람에게 30초 안에 서비스를 이해시키고 **투표를 체험하게 한다.**
 * 설명을 길게 쓰는 대신 바로 두 장을 붙여놓는다. 해보면 안다.
 */

const STEPS = [
  { n: '01', title: '올린다', desc: 'AI로 만든 이미지를 올리면 스타일이 자동으로 분류됩니다' },
  { n: '02', title: '겨룬다', desc: '이름도 팔로워도 안 보이는 상태로 1대1로 붙습니다' },
  { n: '03', title: '실력을 안다', desc: '레이팅이 쌓이고, 왜 졌는지를 데이터로 돌려받습니다' },
]

export default function LandingPage() {
  const styles = useStyles()
  const top = useQuery({
    queryKey: ['rank', 'preview'],
    queryFn: () => request('/rank/works', RankPageSchema, { query: { limit: 5 } }),
    staleTime: 5 * 60 * 1000,
  })

  return (
    <div className="space-y-24 py-6">
      <section className="text-center">
        <h1 className="mx-auto max-w-2xl text-3xl leading-snug text-ink sm:text-4xl">
          내 AI 이미지가 좋은지
          <br />알 방법이 없었습니다
        </h1>
        <p className="mx-auto mt-5 max-w-lg text-ink-2">
          좋아요는 작품의 함수가 아니라 팔로워 수의 함수입니다. 여기서는 이름을 가리고 붙습니다
        </p>

        <div className="mt-12">
          <p className="mb-6 font-mono text-[11px] tracking-widest text-mute">
            어느 쪽이 더 마음에 드나요
          </p>
          <DemoVote />
        </div>
      </section>

      <section className="grid gap-8 border-y border-line py-14 sm:grid-cols-3">
        {STEPS.map((s) => (
          <div key={s.n}>
            <span className="font-mono text-xs text-accent">{s.n}</span>
            <h2 className="mt-2 text-lg text-ink">{s.title}</h2>
            <p className="mt-1.5 text-sm leading-relaxed text-ink-2">{s.desc}</p>
          </div>
        ))}
      </section>

      <section>
        <h2 className="mb-4 font-mono text-[11px] tracking-widest text-mute">
          스타일마다 따로 순위가 쌓입니다
        </h2>
        <div className="flex flex-wrap gap-2">
          {styles.data?.map((s) => (
            <Chip key={s.id} count={s.workCount}>
              {s.name}
            </Chip>
          ))}
        </div>
        <p className="mt-3 text-sm text-ink-2">
          수채화와 3D 렌더를 같은 줄에 세우면 비교가 안 됩니다. 그래서 스타일 안에서만 겨룹니다
        </p>
      </section>

      <section>
        <h2 className="mb-4 font-mono text-[11px] tracking-widest text-mute">지금 상위 작품</h2>
        <ol className="divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface">
          {top.data?.items.map((r) => (
            <li key={r.workId}>
              <Link to={to.work(r.workId)} className="flex items-center gap-4 px-4 py-3">
                <span className="w-5 shrink-0 font-mono text-sm text-mute">{r.rank}</span>
                <img
                  src={r.thumbUrl}
                  alt=""
                  className="size-11 shrink-0 rounded-sm object-cover"
                  loading="lazy"
                />
                <span className="min-w-0 flex-1 truncate text-sm text-ink">
                  {r.creatorNickname}
                </span>
                <TierBadge tier={r.tier} />
                <span className="w-14 shrink-0 text-right font-mono text-sm text-ink-2">
                  {r.rating.toLocaleString()}
                </span>
              </Link>
            </li>
          ))}
        </ol>
      </section>

      <section className="rounded-sm bg-sunken px-6 py-14 text-center">
        <h2 className="text-2xl text-ink">계정을 만들면 레이팅이 쌓입니다</h2>
        <p className="mx-auto mt-3 max-w-md text-sm text-ink-2">
          가입하면 토큰 100개를 드립니다. 지갑 연결은 나중에, 토큰을 실제로 쓸 때 하면 됩니다
        </p>
        <div className="mt-7 flex justify-center gap-3">
          <Link to={PATH.SIGNUP}>
            <Button>계정 만들기</Button>
          </Link>
          <Link to={PATH.LOGIN}>
            <Button variant="ghost">로그인</Button>
          </Link>
        </div>
      </section>
    </div>
  )
}
