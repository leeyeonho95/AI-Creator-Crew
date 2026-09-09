import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { TierBadge } from '@/shared/ui/TierBadge'
import { Rating } from '@/shared/ui/Rating'
import { EmptyState } from '@/shared/ui/EmptyState'
import { BackButton } from '@/shared/ui/BackButton'
import { WorkCard } from '@/shared/ui/WorkCard'
import { VoteArena } from '@/features/vote/ui/VoteArena'
import type { Pair } from '@/shared/api/schema'
import { TIERS } from '@/shared/lib/rating'

/* 공통 컴포넌트 미리보기.
 *
 * **개발 빌드에만 등록된다.** router.tsx 의 import.meta.env.DEV 분기 참조.
 * 명세 §5 라우팅 맵에 없는 화면이라 프로덕션에 나가면 안 된다. */

// 실제 이미지 없이 비율만 보기 위한 자리표시.
// 색은 # 그대로 쓴다. %23 을 쓰면 encodeURIComponent 가 % 를 다시 인코딩해 깨진다.
const ph = (w: number, h: number) =>
  `data:image/svg+xml;utf8,${encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}"><rect width="100%" height="100%" fill="#D8C4AC"/><text x="50%" y="50%" font-family="monospace" font-size="${Math.round(Math.max(w, h) / 12)}" fill="#4D0E13" text-anchor="middle" dy=".35em">${w}×${h}</text></svg>`,
  )}`

const STYLES = [
  '사실적',
  '일러스트',
  '애니메이션풍',
  '3D 렌더',
  '수채·회화',
  '미니멀·그래픽',
  '사이버·SF',
  '빈티지·레트로',
]

const SIZES: Array<[number, number]> = [
  [1024, 1024],
  [800, 1200],
  [1600, 900],
  [900, 1600],
  [1200, 800],
  [512, 512],
]

const pairOf = (
  label: string,
  a: [number, number],
  b: [number, number],
): { label: string; pair: Pair } => ({
  label,
  pair: {
    pairId: label,
    a: { workId: `${label}-a`, mediumUrl: ph(a[0], a[1]), width: a[0], height: a[1] },
    b: { workId: `${label}-b`, mediumUrl: ph(b[0], b[1]), width: b[0], height: b[1] },
  },
})

const VOTE_CASES = [
  pairOf('세로 9:16  vs  가로 16:9', [900, 1600], [1600, 900]),
  pairOf('정사각  vs  세로 4:5', [1024, 1024], [1024, 1280]),
  pairOf('정사각  vs  6:1 파노라마 — 클램프 동작', [1024, 1024], [3000, 500]),
]

export default function UiKitPage() {
  return (
    <div className="space-y-12">
      <BackButton />

      <Section title="색 토큰">
        <div className="flex flex-wrap gap-3">
          {[
            ['creme', 'bg-creme'],
            ['sand', 'bg-sand'],
            ['rose', 'bg-rose'],
            ['wine', 'bg-wine'],
            ['surface', 'bg-surface'],
            ['sunken', 'bg-sunken'],
            ['ok', 'bg-ok'],
          ].map(([name, cls]) => (
            <div key={name} className="text-center">
              <div className={`size-16 rounded-sm border border-line ${cls}`} />
              <span className="mt-1 block font-mono text-[10px] text-mute">{name}</span>
            </div>
          ))}
        </div>
        <div className="mt-4 space-y-1">
          <p className="text-ink">ink · 본문 13.2:1</p>
          <p className="text-ink-2">ink-2 · 보조 5.2:1</p>
          <p className="text-mute">mute · 캡션 3.2:1 (AA 미달, 본문 금지)</p>
          <p className="text-ok">ok · 좋은 소식 5.0:1</p>
        </div>
      </Section>

      <Section title="버튼">
        <div className="flex flex-wrap items-center gap-3">
          <Button>주요 동작</Button>
          <Button variant="ghost">보조</Button>
          <Button variant="danger">삭제</Button>
          <Button disabled>비활성</Button>
          <Button size="sm">작게</Button>
        </div>
      </Section>

      <Section title="스타일 칩 — 색으로 구분하지 않는다">
        <div className="flex flex-wrap gap-2">
          <Chip selected count={248}>
            전체
          </Chip>
          {STYLES.map((s, i) => (
            <Chip key={s} count={[41, 33, 28, 22, 19, 17, 14, 9][i]}>
              {s}
            </Chip>
          ))}
        </div>
        <div className="mt-3 flex flex-wrap gap-2">
          <Chip selected onRemove={() => {}}>
            #야경
          </Chip>
          <Chip selected onRemove={() => {}}>
            #네온
          </Chip>
          <Chip disabled count={3}>
            작품 부족
          </Chip>
        </div>
      </Section>

      <Section title="티어 · 레이팅">
        <div className="flex flex-wrap items-center gap-3">
          {TIERS.map((t) => (
            <TierBadge key={t} tier={t} />
          ))}
        </div>
        <div className="mt-4 flex flex-col gap-1">
          <Rating value={1842} matchCount={144} />
          <Rating value={1042} matchCount={20} />
          <Rating value={1180} matchCount={3} />
        </div>
      </Section>

      <Section title="작품 카드 — 원본 비율 유지, 정보는 prop 으로">
        <p className="mb-3 text-sm text-ink-2">갤러리 — 사진만. 창작자도 레이팅도 없다</p>
        <div className="columns-2 gap-3 sm:columns-3 lg:columns-4">
          {SIZES.map(([w, h]) => (
            <WorkCard key={`${w}x${h}`} thumbUrl={ph(w, h)} width={w} height={h} />
          ))}
        </div>

        <p className="mb-3 mt-8 text-sm text-ink-2">랭킹 — 티어와 레이팅을 넘긴 경우</p>
        <div className="columns-2 gap-3 sm:columns-3">
          <WorkCard
            thumbUrl={ph(1024, 1024)}
            width={1024}
            height={1024}
            rating={1842}
            matchCount={144}
            tier="DIAMOND"
          />
          <WorkCard
            thumbUrl={ph(900, 1200)}
            width={900}
            height={1200}
            rating={1204}
            matchCount={31}
            tier="GOLD"
          />
          <WorkCard
            thumbUrl={ph(1200, 800)}
            width={1200}
            height={800}
            rating={1180}
            matchCount={4}
            tier="SILVER"
          />
        </div>
      </Section>

      <Section title="투표 화면 — 면적 정규화와 버튼 정렬">
        <p className="mb-4 max-w-xl text-sm text-ink-2">
          비율이 달라도 <b className="text-ink">렌더 면적이 같다.</b> 면적이 다르면 그 차이가 승패에
          섞이고 Elo 가 그걸 실력으로 기록한다.
          <br />
          <b className="text-ink">버튼은 항상 같은 높이에 선다.</b> 이미지 밑에 붙이면 세로·가로에
          따라 y 가 움직여서 매 쌍마다 마우스를 다시 조준해야 한다.
        </p>

        {VOTE_CASES.map((c) => (
          <div key={c.label} className="mb-10">
            <p className="mb-3 font-mono text-[11px] tracking-widest text-mute">{c.label}</p>
            <div className="rounded-sm bg-sunken p-6">
              <VoteArena pair={c.pair} onPick={() => {}} />
            </div>
          </div>
        ))}

        <p className="max-w-xl text-sm text-ink-2">
          마지막 경우가 <b className="text-ink">비율 클램프</b>다. 6:1 파노라마는 2:1 상자 안에
          여백을 두고 들어간다. 클램프가 없으면 정사각이 235px 까지 쪼그라들어{' '}
          <b className="text-ink">파노라마를 올린 사람이 아니라 상대가 손해를 본다.</b>
        </p>
      </Section>

      <Section title="빈 상태">
        <EmptyState
          title="아직 올린 작품이 없습니다"
          hint="스튜디오에서 만들거나 가지고 있는 이미지를 올려보세요"
          action={<Button size="sm">스튜디오로</Button>}
        />
      </Section>
    </div>
  )
}

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section>
      <h2 className="mb-4 border-b border-line pb-2 font-mono text-xs tracking-widest text-mute">
        {title}
      </h2>
      {children}
    </section>
  )
}
