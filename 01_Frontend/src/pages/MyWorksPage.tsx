import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { Pagination } from '@/shared/ui/Pagination'
import { PATH, to } from '@/shared/config/routes'
import { MEASURING_THRESHOLD } from '@/shared/lib/rating'
import { useStyles } from '@/features/gallery/api/queries'
import {
  MY_WORKS_SIZE,
  useMyWorks,
  useToggleHidden,
  useWorkReport,
} from '@/features/me/api/queries'
import { RatingTrend } from '@/features/me/ui/RatingTrend'
import { useMyWorksFilter } from '@/features/me/model/useMyWorksFilter'
import type { MyWorkFilter, MyWorkRow, WorkStatus } from '@/shared/api/schema'
import { ExhibitBar, ExhibitHead } from '@/shared/ui/Exhibit'

/* SC-15 내 작품.
 *
 * **탭 두 개** — 출품한 작품과 스튜디오 보관함.
 * 만든 걸 전부 리그에 올리게 강제하지 않기로 했으므로, 안 올린 것도 볼 곳이
 * 있어야 한다. 없으면 보관이 곧 버리는 것이 된다. §8.5 SC-13
 *
 * **경기가 모자라면 레이팅 대신 「측정 중」이다.** 첫인상이 「3전 3패」면
 * 그날로 떠난다. 명세 §7.4
 *
 * 목록이 길어지므로 상태·스타일로 거르고 번호 쪽으로 넘긴다.
 */

const TABS: Array<{ key: 'submitted' | 'archive'; label: string }> = [
  { key: 'submitted', label: '출품한 작품' },
  { key: 'archive', label: '보관함' },
]

const FILTERS: Array<{ key: MyWorkFilter; label: string }> = [
  { key: 'all', label: '전체' },
  { key: 'ranked', label: '랭킹 등재' },
  { key: 'measuring', label: '측정 중' },
  { key: 'review', label: '검수 중' },
  { key: 'hidden', label: '숨김' },
]

const STATUS: Record<WorkStatus, { label: string; tone: string } | null> = {
  // 통과한 것에는 배지를 안 단다. 대부분이 통과라 전부 배지면 아무것도 안 보인다
  approved: null,
  analyzing: { label: '분류 중', tone: 'bg-sunken text-ink-2' },
  review: { label: '검수 중', tone: 'bg-sunken text-ink-2' },
  blocked: { label: '차단됨', tone: 'bg-accent-soft text-accent' },
}

export default function MyWorksPage() {
  const navigate = useNavigate()
  const f = useMyWorksFilter()
  const works = useMyWorks({ tab: f.tab, page: f.page, filter: f.filter, styleId: f.styleId })
  const styles = useStyles()
  const hide = useToggleHidden()

  const rows = works.data?.items ?? []
  const total = works.data?.total ?? 0
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id
  // 보관함에는 필터가 없다. 거기서 「필터를 푸세요」라고 하면 풀 게 없다
  const filtered = f.tab === 'submitted' && (f.filter !== 'all' || f.styleId !== null)

  return (
    /* 목록 한 줄에 그림·성적·버튼 둘이 들어간다. 768px 로 묶으면 버튼이
       성적을 밀어내서 줄이 두 겹이 됐다 */
    <div className="mx-auto max-w-5xl">
      <ExhibitHead
        title="내 작품"
        count={works.data ? total : undefined}
        unit="작"
        aside={
          <div className="flex gap-5">
            {TABS.map((t) => (
              <button
                key={t.key}
                type="button"
                onClick={() => f.setTab(t.key)}
                aria-pressed={f.tab === t.key}
                className={[
                  'border-b-2 pb-0.5 text-sm transition',
                  f.tab === t.key
                    ? 'border-accent text-ink'
                    : 'border-transparent text-ink-2 hover:text-ink',
                ].join(' ')}
              >
                {t.label}
              </button>
            ))}
          </div>
        }
      />

      {/* 보관함은 아직 출품하지 않은 것이라 상태가 하나뿐이다. 거를 게 없다 —
          막대째 안 그린다. 빈 막대를 두면 무엇을 고를 수 있는 줄 알고 찾는다 */}
      {f.tab === 'submitted' && (
        <ExhibitBar>
          {FILTERS.map((x) => (
            <Chip key={x.key} selected={f.filter === x.key} onClick={() => f.setFilter(x.key)}>
              {x.label}
            </Chip>
          ))}

          {/* 거르는 축이 둘이다. 상태와 스타일은 서로 곱해지므로 섞이면
              무엇이 걸려 있는지 안 읽힌다. 세로줄로 갈라 둔다 */}
          <span aria-hidden="true" className="mx-1 h-5 w-px shrink-0 bg-line-2" />

          <Chip selected={f.styleId === null} onClick={() => f.setStyle(null)}>
            모든 스타일
          </Chip>
          {styles.data?.map((s) => (
            <Chip
              key={s.id}
              selected={f.styleId === s.id}
              onClick={() => f.setStyle(f.styleId === s.id ? null : s.id)}
            >
              {s.name}
            </Chip>
          ))}
        </ExhibitBar>
      )}

      {works.isPending ? (
        <div className="space-y-2">
          {[0, 1, 2, 3].map((i) => (
            <div key={i} className="h-20 animate-pulse rounded-sm bg-sunken" />
          ))}
        </div>
      ) : works.isError ? (
        /* **못 불러온 것과 없는 것을 갈라야 한다.** 여기가 갈리지 않아서,
           서버가 500 을 주는 동안 작품 14개를 가진 사람에게 「아직 출품한
           작품이 없습니다」가 떴다. 화면이 거짓말을 하면 사람은 자기 작품이
           지워진 줄 안다 — 다시 불러올 길도 없었다 */
        <EmptyState
          title="작품을 불러오지 못했습니다"
          hint="잠시 뒤 다시 시도해주세요"
          action={
            <Button size="sm" variant="ghost" onClick={() => void works.refetch()}>
              다시 불러오기
            </Button>
          }
        />
      ) : rows.length === 0 ? (
        <Empty tab={f.tab} filtered={filtered} onReset={() => f.setFilter('all')} />
      ) : (
        <>
          {/* 작품 수는 제호 옆에 있다. 여기 또 적으면 같은 말이 두 번 나온다 */}

          {/* 이전 쪽을 남겨둔 채 새 쪽을 가져오는 중이다. 그대로 두면 쪽 번호는
              바뀌었는데 내용은 그대로라 눌린 게 안 먹은 것처럼 보인다 */}
          <ul
            aria-busy={works.isPlaceholderData}
            className={`mt-6 divide-y divide-line overflow-hidden rounded-sm border border-line bg-surface transition-opacity ${
              works.isPlaceholderData ? 'opacity-50' : ''
            }`}
          >
            {rows.map((w) => (
              <Row
                key={w.workId}
                work={w}
                tab={f.tab}
                styleName={nameOf(w.styleId)}
                busy={hide.isPending}
                onToggleHidden={() => hide.mutate({ workId: w.workId, isHidden: !w.isHidden })}
                /* **바로 출품하지 않는다** (2026-09-23 피드백).
                   전에는 여기서 `submit` 을 바로 불러서, 제목·설명·해시태그를 적을
                   자리 없이 작품이 리그에 올라갔다 — 서버는 제목이 비면 프롬프트
                   원문을 그대로 쓰므로, 내 작품 목록에 영어 프롬프트가 제목으로
                   줄줄이 남았다. 스튜디오의 「올리기」와 같은 자리로 보낸다 */
                onSubmit={() => navigate(`${PATH.UPLOAD_REVIEW}?work=${w.workId}`)}
              />
            ))}
          </ul>

          <Pagination page={f.page} total={total} size={MY_WORKS_SIZE} onChange={f.setPage} />
        </>
      )}
    </div>
  )
}

/** 빈 상태는 세 가지다 — 아직 없는 것과, 걸러서 없는 것은 할 말이 다르다 */
function Empty({
  tab,
  filtered,
  onReset,
}: {
  tab: 'submitted' | 'archive'
  filtered: boolean
  onReset: () => void
}) {
  if (filtered) {
    return (
      <EmptyState
        title="조건에 맞는 작품이 없습니다"
        hint="필터를 풀면 전체 목록이 나옵니다"
        action={
          <Button size="sm" variant="ghost" onClick={onReset}>
            필터 풀기
          </Button>
        }
      />
    )
  }

  return (
    <EmptyState
      title={tab === 'submitted' ? '아직 출품한 작품이 없습니다' : '보관함이 비어 있습니다'}
      hint={
        tab === 'submitted'
          ? '스튜디오에서 만들거나 올린 뒤 출품하면 여기 쌓입니다'
          : '만들고 출품하지 않은 작품이 여기 남습니다'
      }
      action={
        <Link to={PATH.STUDIO}>
          <Button size="sm">스튜디오로</Button>
        </Link>
      }
    />
  )
}

function Row({
  work,
  tab,
  styleName,
  busy,
  onToggleHidden,
  onSubmit,
}: {
  work: MyWorkRow
  tab: 'submitted' | 'archive'
  styleName: string
  busy: boolean
  onToggleHidden: () => void
  onSubmit: () => void
}) {
  const badge = STATUS[work.status]
  // 보관함 작품은 리그에 올라간 적이 없다. 「측정 중」이 아니라 아직 안 낸 것이다
  const kept = tab === 'archive'
  const measuring = !kept && work.rating === null

  const [openReport, setOpenReport] = useState(false)

  return (
    <li>
      {/* **칸 아무 데나 눌러도 상세로 간다** (2026-09-23 피드백). 전에는 사진만
          눌렸다 — 순위표는 4위 아래 줄이 진작 이렇게 돼 있었다(`RankGrid`).

          다만 순위표처럼 줄 전체를 `<Link>` 로 감쌀 수는 없다. 이 줄에는
          「레이팅 추이」·「숨기기」 버튼이 있고, `<a>` 안에 `<button>` 을 넣는 것은
          HTML 이 금지한다. 그래서 **투명한 링크를 맨 앞에 깔고**, 눌려야 하는
          것들은 `relative` 만 준다.

          ⚠ **`z-10` 을 주면 안 된다.** 쌓임 맥락이 생겨서, 그 안에 있는 확대
            미리보기(`z-peek` 40)가 맥락 밖으로 못 나간다 — 지면을 덮어야 할
            것이 버튼 밑에 깔려서 **그림이 비쳐 보였다**(2026-09-23). 위치만
            잡아두면 형제들끼리는 DOM 순서대로 쌓이므로 그걸로 충분하다 */}
      <div className="relative flex items-center gap-3 px-4 py-3">
        <Link
          to={to.work(work.workId)}
          aria-label={`${work.title} 자세히 보기`}
          className="absolute inset-0"
        />
        {/* 올리면 **화면 가운데에 크게** 뜬다.
          목록을 훑다가 눈에 걸린 한 점을 그 자리에서 본다 — 상세로 들어갔다
          뒤로 나오는 왕복이 없다.

          제자리에서 1.8배로 키워봤는데 80px 짜리가 144px 이 될 뿐이라
          **여전히 무슨 그림인지 안 보였다.** 줄 안에서 키우는 한 아랫줄을
          덮는 만큼이 한계다. 목록에서 빠져나와 화면 가운데에 건다.

          ⚠ `fixed` 는 `transform` 이 걸린 조상이 있으면 그 조상 기준이
            된다. 이 줄에는 transform 이 없어야 한다 */}
        <Link
          to={to.work(work.workId)}
          className="group relative shrink-0"
          aria-label={`작품 ${work.workId}`}
        >
          <img
            src={work.thumbUrl}
            alt={`작품 ${work.workId}`}
            className={`size-20 rounded-sm bg-sunken object-contain transition-shadow duration-200 group-hover:shadow-[0_10px_30px_rgba(46,37,33,0.3)] ${work.isHidden ? 'opacity-40' : ''}`}
            loading="lazy"
          />

          {/* 미리보기. 지면을 눌러 어둡게 하고 그 위에 한 점만 남긴다.
            마우스를 막으면 안 된다 — 덮인 채로 클릭이 안 먹으면 상세로
            못 들어간다(`pointer-events-none`)

            ── 왜 바로 안 켜는가 (2026-09-23 피드백) ──────────────────

            `hidden → flex` 로 두면 **지나가기만 해도 켜진다.** 목록을 죽 훑을 때
            줄마다 지면 전체가 어두워졌다 밝아졌다 해서 화면이 점멸한다.
            순위표(`RankGrid`)를 같은 이유로 먼저 고쳤고, 여기도 같은 값으로 맞춘다.

            **켜는 데만 뜸을 들인다.** 180ms 머물러야 열리니 스쳐 지나가는 동안은
            아무것도 안 열린다. 끄는 건 120ms 로 짧게 — 떠날 때까지 굼뜨면 답답하다.

            `hidden` 대신 `opacity` 를 쓴다. `display` 는 사이값이 없어서 아무리
            delay 를 줘도 결국 탁 켜진다. */}
          <span className="pointer-events-none fixed inset-0 z-[var(--z-peek)] flex items-center justify-center bg-bg/85 p-8 opacity-0 transition-opacity delay-0 duration-120 group-hover:opacity-100 group-hover:delay-[180ms] group-hover:duration-200 group-focus-visible:opacity-100 group-focus-visible:delay-0">
            <img
              src={work.thumbUrl}
              alt=""
              className="max-h-[82vh] max-w-[82vw] object-contain shadow-[0_20px_60px_rgba(46,37,33,0.35)]"
            />
          </span>
        </Link>

        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            {/* **제목이 먼저다.** 화풍만 적어 두었더니 「사실적」이 열 줄 이어져서
                어느 그림인지 목록에서 알 수가 없었다. 칸이 좁으면 `truncate` 가 끊는다 */}
            <span title={work.title} className="max-w-[18rem] truncate text-sm text-ink">
              {work.title}
            </span>
            <span className="text-xs text-mute">{styleName}</span>
            {badge && (
              <span className={`rounded-sm px-1.5 py-0.5 text-xs ${badge.tone}`}>
                {badge.label}
              </span>
            )}
            {work.isHidden && (
              <span className="rounded-sm bg-sunken px-1.5 py-0.5 text-xs text-mute">숨김</span>
            )}
          </div>

          {/* 경기가 모자라면 숫자 대신 얼마나 남았는지를 말한다 */}
          {kept ? (
            <p className="mt-0.5 text-xs text-mute">아직 출품하지 않았습니다</p>
          ) : measuring ? (
            <p className="mt-0.5 font-mono text-xs text-mute">
              측정 중 · {MEASURING_THRESHOLD}경기 중 {work.matchCount}경기
            </p>
          ) : (
            <p className="mt-0.5 flex flex-wrap gap-x-3 font-mono text-xs text-ink-2">
              <span className="text-ink">{work.rating!.toLocaleString()}</span>
              <span className="text-mute">{work.matchCount}경기</span>
              {work.styleRank !== null && <span className="text-mute">{work.styleRank}위</span>}
            </p>
          )}
        </div>

        <div className="relative flex shrink-0 items-center gap-1">
          {/* 보관함에서 할 수 있는 일은 출품뿐이다. 이미 비공개라 숨길 것도,
            경기가 없으니 볼 성적도 없다 */}
          {kept ? (
            <Button size="sm" onClick={onSubmit} disabled={busy}>
              출품하기
            </Button>
          ) : (
            <>
              {/* **창을 넘기지 않고 아래로 편다.** 리포트를 보려고 목록을
                떠나면, 다음 작품을 보려고 또 뒤로 나와야 했다. 여러 점을
                견주는 자리라 목록에 남아 있는 편이 맞다 */}
              {!measuring && (
                <Button
                  variant="ghost"
                  size="sm"
                  aria-expanded={openReport}
                  onClick={() => setOpenReport((v) => !v)}
                >
                  레이팅 추이
                </Button>
              )}
              <Button
                variant="ghost"
                size="sm"
                onClick={onToggleHidden}
                disabled={busy}
                title={
                  work.isHidden
                    ? '다시 공개하고 투표에 내보냅니다'
                    : '남에게 안 보이고 투표에도 안 나옵니다. 기록과 레이팅은 남습니다'
                }
              >
                {work.isHidden ? '다시 보이기' : '숨기기'}
              </Button>
            </>
          )}
        </div>
      </div>

      {openReport && <TrendPanel workId={work.workId} />}
    </li>
  )
}

/* 줄 아래로 펴지는 레이팅 추이.
 *
 * **그래프 하나만 둔다.** 리포트 화면에는 천적·접전 패배·태그별 강약·
 * 상대 레이팅 구간까지 있었는데, 목록에서 한 점을 훑어보는 자리에 그걸
 * 다 펴면 다음 작품이 화면 밖으로 밀린다. 궁금한 것은 「올랐나 내렸나」다.
 *
 * 필요할 때만 부른다(`enabled`). 스무 줄짜리 목록에서 열지도 않은 리포트를
 * 스무 번 받아오면 안 된다. */
function TrendPanel({ workId }: { workId: string }) {
  const report = useWorkReport(workId)

  return (
    <div className="arc-rise border-t border-line bg-sunken px-4 py-4">
      {report.isPending ? (
        <div className="h-32 animate-pulse rounded-sm bg-line/40" />
      ) : report.isError || !report.data ? (
        <p className="text-sm text-ink-2">성적을 가져오지 못했습니다</p>
      ) : (
        <RatingTrend points={report.data.trend} />
      )}
    </div>
  )
}
