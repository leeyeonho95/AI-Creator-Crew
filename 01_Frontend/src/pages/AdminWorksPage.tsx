import { useCallback, useEffect, useState } from 'react'
import { useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { EmptyState } from '@/shared/ui/EmptyState'
import { useStyles } from '@/features/gallery/api/queries'
import { useDecideReview, useReviewQueue } from '@/features/admin/api/queries'
import {
  RejectReasonSchema,
  ReviewTabSchema,
  type RejectReason,
  type ReviewItem,
  type ReviewTab,
} from '@/shared/api/schema'

/* SC-30 작품 검수.
 *
 * **여기 오는 건 경계 구간뿐이다.** 명백한 것은 자동으로 처리된다 —
 * 전부 사람이 보면 감당이 안 되고 전부 자동이면 오판이 안 걸러진다.
 *
 * **반려 사유를 반드시 고르게 한다.** 창작자에게 이유가 전달되어야 하고,
 * 이의신청 때 판단 근거가 남는다. 사유 없이는 버튼이 안 눌린다.
 *
 * **좌우 방향키로 넘긴다.** 하루에 수백 건을 보는 화면이라 클릭이 곧 비용이다.
 *
 *   왼쪽   작품 크게 — 판단의 대상
 *   오른쪽 판단 재료와 처리 — 자동 점수 · 창작자 이력 · 승인/반려
 */

const TAB_LABEL: Record<ReviewTab, string> = {
  pending: '검수 대기',
  appeal: '이의신청',
  done: '처리함',
}

const REASON_LABEL: Record<RejectReason, string> = {
  SEXUAL: '선정성',
  VIOLENCE: '폭력성',
  HATE: '혐오 표현',
  COPYRIGHT: '저작권',
  NOT_AI: 'AI 생성물 아님',
  DUPLICATE: '중복 출품',
  OTHER: '기타',
}

/** 이 위는 경계로 본다. 아래는 애초에 사람에게 안 온다 */
const BORDER = 0.4

export default function AdminWorksPage() {
  const [params, setParams] = useSearchParams()
  const parsed = ReviewTabSchema.safeParse(params.get('tab'))
  const tab: ReviewTab = parsed.success ? parsed.data : 'pending'

  const queue = useReviewQueue(tab)
  const styles = useStyles({ includeInactive: true })
  const [at, setAt] = useState(0)

  const items = queue.data?.items ?? []
  const current = items[Math.min(at, Math.max(0, items.length - 1))]

  const move = useCallback(
    (step: number) => setAt((i) => Math.max(0, Math.min(items.length - 1, i + step))),
    [items.length],
  )

  /* 좌우 방향키. 입력칸에 있을 때는 커서 이동이므로 가로챌 수 없다 */
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const el = e.target as HTMLElement | null
      if (el && /^(INPUT|TEXTAREA|SELECT)$/.test(el.tagName)) return
      if (e.key === 'ArrowLeft') move(-1)
      if (e.key === 'ArrowRight') move(1)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [move])

  const setTab = (t: ReviewTab) => {
    const next = new URLSearchParams(params)
    next.set('tab', t)
    setParams(next, { replace: true })
    setAt(0)
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-4">
        <h1 className="text-lg text-ink">작품 검수</h1>
        <nav className="flex gap-1">
          {ReviewTabSchema.options.map((t) => (
            <button
              key={t}
              type="button"
              onClick={() => setTab(t)}
              className={`flex items-center gap-1.5 rounded-sm px-3 py-1.5 text-sm transition ${
                tab === t ? 'bg-surface text-ink' : 'text-mute hover:text-ink-2'
              }`}
            >
              {TAB_LABEL[t]}
              {queue.data && (
                <span className="font-mono text-[11px] tabular-nums text-mute">
                  {queue.data.counts[t]}
                </span>
              )}
            </button>
          ))}
        </nav>

        {items.length > 0 && (
          <p className="ml-auto font-mono text-sm tabular-nums text-mute">
            {Math.min(at + 1, items.length)} / {items.length}
            <span className="ml-2 text-xs">← → 로 이동</span>
          </p>
        )}
      </div>

      {queue.isPending && <div className="h-96 animate-pulse rounded-sm bg-surface" />}

      {queue.data && items.length === 0 && (
        <EmptyState
          title={tab === 'done' ? '처리한 것이 없습니다' : '대기열이 비었습니다'}
          hint={
            tab === 'pending'
              ? '명백한 것은 자동으로 처리됩니다. 여기에는 경계 구간만 올라옵니다'
              : undefined
          }
        />
      )}

      {current && (
        <Review
          key={current.workId}
          item={current}
          styleName={styles.data?.find((s) => s.id === current.styleId)?.name ?? current.styleId}
          onDone={() => setAt((i) => Math.max(0, Math.min(items.length - 2, i)))}
        />
      )}
    </div>
  )
}

function Review({
  item,
  styleName,
  onDone,
}: {
  item: ReviewItem
  styleName: string
  onDone: () => void
}) {
  const decide = useDecideReview()
  const [reason, setReason] = useState<RejectReason | null>(null)
  const [note, setNote] = useState('')

  const settled = item.decision !== null

  const send = (approved: boolean) => {
    if (!approved && reason === null) return
    decide.mutate(
      { workId: item.workId, approved, reason: approved ? null : reason, note },
      { onSuccess: onDone },
    )
  }

  return (
    <div className="grid gap-x-6 gap-y-4 lg:grid-cols-[1fr_22rem]">
      <div className="flex items-start justify-center rounded-sm bg-surface p-4">
        <img
          src={item.mediumUrl}
          alt={`작품 ${item.workId}`}
          className="max-h-[60vh] w-auto object-contain"
        />
      </div>

      <div className="space-y-4">
        <Section title="자동 판정" hint="경계 구간만 사람에게 옵니다">
          <div className="space-y-1.5">
            <Score label="선정성" value={item.scores.sexual} />
            <Score label="폭력성" value={item.scores.violence} />
            <Score label="혐오 표현" value={item.scores.hate} />
          </div>
        </Section>

        <Section title="작품">
          <dl className="space-y-1 text-sm">
            <Row k="창작자" v={item.creator.nickname} />
            <Row k="스타일" v={styleName} />
            <Row k="경로" v={item.source === 'STUDIO' ? '스튜디오 생성' : '외부 업로드'} />
            <Row
              k="이전 반려"
              v={item.priorRejections === 0 ? '없음' : `${item.priorRejections}회`}
              warn={item.priorRejections > 0}
            />
            <Row k="접수" v={new Date(item.submittedAt).toLocaleString('ko-KR')} />
          </dl>
        </Section>

        {/* 이의신청은 반론과 **지난 반려 사유**를 같이 봐야 판단이 된다 */}
        {item.appeal && (
          <Section title="이의신청" hint={`반려 사유 · ${REASON_LABEL[item.appeal.rejectedFor]}`}>
            <p className="rounded-sm border border-line-2 bg-surface px-3 py-2 text-sm leading-relaxed text-ink">
              {item.appeal.text}
            </p>
          </Section>
        )}

        {settled ? (
          <Section title="처리 결과">
            <div className="space-y-1 rounded-sm border border-line-2 bg-surface px-3 py-2">
              <p className={`text-sm ${item.decision!.approved ? 'text-ok' : 'text-accent'}`}>
                {item.decision!.approved
                  ? '승인'
                  : `반려 · ${REASON_LABEL[item.decision!.reason!]}`}
              </p>
              {item.decision!.note && <p className="text-xs text-ink-2">{item.decision!.note}</p>}
              <p className="font-mono text-[11px] text-mute">
                {new Date(item.decision!.at).toLocaleString('ko-KR')}
              </p>
            </div>
          </Section>
        ) : (
          <Section title="처리">
            <div className="space-y-2">
              {/* 사유를 먼저 고르게 둔다. 버튼이 위에 있으면 안 고르고 누른다 */}
              <div className="flex flex-wrap gap-1.5">
                {RejectReasonSchema.options.map((r) => (
                  <button
                    key={r}
                    type="button"
                    onClick={() => setReason(reason === r ? null : r)}
                    className={`rounded-full border px-2.5 py-1 text-xs transition ${
                      reason === r
                        ? 'border-accent bg-accent text-accent-fg'
                        : 'border-line-2 bg-surface text-ink-2 hover:border-ink-2'
                    }`}
                  >
                    {REASON_LABEL[r]}
                  </button>
                ))}
              </div>

              <textarea
                value={note}
                onChange={(e) => setNote(e.target.value)}
                rows={2}
                aria-label="처리 메모"
                placeholder="판단 근거 (이의신청 때 남습니다)"
                className="w-full resize-none rounded-sm border border-line-2 bg-surface px-3 py-2 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
              />

              <div className="flex flex-wrap items-center gap-2">
                <Button onClick={() => send(true)} disabled={decide.isPending}>
                  승인
                </Button>
                <Button
                  variant="ghost"
                  onClick={() => send(false)}
                  disabled={reason === null || decide.isPending}
                >
                  반려
                </Button>
                {reason === null && <p className="text-xs text-mute">반려하려면 사유를 고르세요</p>}
              </div>

              {decide.isError && <p className="text-sm text-accent">처리하지 못했습니다</p>}
            </div>
          </Section>
        )}
      </div>
    </div>
  )
}

/** 어느 항목이 경계인지가 보여야 한다. 숫자 셋을 나열하면 안 읽힌다 */
function Score({ label, value }: { label: string; value: number }) {
  const border = value >= BORDER

  return (
    <div className="flex items-center gap-2">
      <span className="w-16 shrink-0 text-xs text-ink-2">{label}</span>
      <span className="h-1.5 flex-1 rounded-full bg-sunken">
        <span
          className={`block h-full rounded-full ${border ? 'bg-accent' : 'bg-line-2'}`}
          style={{ width: `${Math.round(value * 100)}%` }}
        />
      </span>
      <span
        className={`w-8 shrink-0 text-right font-mono text-xs tabular-nums ${
          border ? 'text-accent' : 'text-mute'
        }`}
      >
        {value.toFixed(2)}
      </span>
    </div>
  )
}

function Row({ k, v, warn }: { k: string; v: string; warn?: boolean }) {
  return (
    <div className="flex justify-between gap-3">
      <dt className="text-mute">{k}</dt>
      <dd className={warn ? 'text-accent' : 'text-ink-2'}>{v}</dd>
    </div>
  )
}

function Section({
  title,
  hint,
  children,
}: {
  title: string
  hint?: string
  children: React.ReactNode
}) {
  return (
    <section className="space-y-1.5">
      <h2 className="font-mono text-[11px] tracking-widest text-mute">{title}</h2>
      {hint && <p className="text-xs text-ink-2">{hint}</p>}
      {children}
    </section>
  )
}
