import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { UploadFlow } from '@/features/studio/ui/UploadFlow'
import { useStyles, useWorkDetail } from '@/features/gallery/api/queries'
import { useClassification, useSubmitWork } from '@/features/studio/api/mutations'

/* SC-14 스타일 분류 확인. 올리기 두 번째 걸음.
 *
 * **파일과 스튜디오가 여기서 합류한다.** 두 경로 모두 `?work=` 를 달고 온다.
 *
 * **유해 요소 검사를 여기서 끝낸다.** 리그에 들어간 뒤에 걸리면 그 작품과
 * 붙은 경기들의 레이팅을 전부 되돌려야 한다. 업로드 단계에서 끝내야 하는 이유다.
 */

const TAG_MAX = 10
const DESC_MAX = 500

export default function StudioReviewPage() {
  const [params] = useSearchParams()
  const workId = params.get('work')
  const navigate = useNavigate()

  const styles = useStyles()
  const work = useWorkDetail(workId ?? undefined)
  const cls = useClassification(workId)
  const submit = useSubmitWork()

  const [pickedStyle, setPickedStyle] = useState<string | null>(null)
  const [tags, setTags] = useState<string[] | null>(null)
  const [draft, setDraft] = useState('')
  const [desc, setDesc] = useState('')

  if (!workId) {
    return (
      <EmptyState
        title="확인할 작품이 없습니다"
        hint="올릴 그림을 먼저 고른 뒤에 여기로 옵니다"
        action={
          <Link to={PATH.UPLOAD}>
            <Button size="sm">올리기로</Button>
          </Link>
        }
      />
    )
  }

  if (cls.isPending || work.isPending) return <Skeleton />
  if (cls.isError || !cls.data) return <EmptyState title="분류 결과를 가져오지 못했습니다" />

  const c = cls.data
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id
  const list = tags ?? c.tags
  const blocked = c.safety.verdict === 'block'

  /* 스타일을 고르는 경우는 셋뿐이다.
   *
   *   확신     AI 판정을 그대로 쓴다. **고를 수 없다**
   *   불확신   상위 후보 중에서 고른다
   *   판단 실패 여덟 개 중에서 직접 고른다. 변경 횟수를 소모하지 않는다
   *
   * **확신했는데도 아무 스타일이나 고르게 두면 분류가 장식이 된다.**
   * 다들 자기에게 유리한 스타일을 고르고, 그게 명세가 걱정한 레이팅 세탁이다.
   * 「1회 변경」은 나중에 잘못된 걸 알았을 때 쓰는 것이지 여기서 쓰는 게 아니다. */
  const mode: 'fixed' | 'candidates' | 'manual' =
    c.primary === null ? 'manual' : c.candidates.length > 0 ? 'candidates' : 'fixed'

  const options =
    mode === 'candidates'
      ? c.candidates.map((x) => x.styleId)
      : mode === 'manual'
        ? (styles.data ?? []).map((x) => x.id)
        : []

  const styleId = pickedStyle ?? c.primary?.styleId ?? options[0] ?? null

  function addTag() {
    const t = draft.trim().replace(/^#/, '')
    if (!t || list.includes(t) || list.length >= TAG_MAX) return
    setTags([...list, t])
    setDraft('')
  }

  return (
    <UploadFlow>
      <div className="space-y-6">
        {/* 유해 검사 결과는 폭을 다 쓴다. 맨 위에서 먼저 읽혀야 한다 */}
        <Safety verdict={c.safety.verdict} reason={c.safety.reason} />

        <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.15fr)]">
          {/* **그림이 왼쪽에 붙어 있는다.** 스타일이 맞는지 태그가 맞는지
            판단하려면 내려쓰는 동안에도 그림이 보여야 한다 */}
          {work.data && (
            <div className="lg:sticky lg:top-6 lg:self-start">
              <img
                src={work.data.mediumUrl}
                alt="확인할 작품"
                width={work.data.width}
                height={work.data.height}
                style={{ aspectRatio: `${work.data.width} / ${work.data.height}` }}
                className="max-h-[70vh] w-full rounded-sm bg-sunken object-contain"
              />
            </div>
          )}

          <div className="space-y-7">
            <Field label="대표 스타일">
              {mode === 'fixed' ? (
                <>
                  <Chip selected>{nameOf(styleId!)}</Chip>
                  <p className="mt-2 text-xs text-mute">
                    AI 판정 · 확신도 {Math.round((c.primary?.confidence ?? 0) * 100)}%
                  </p>
                </>
              ) : (
                <>
                  <p className="mb-2 text-sm text-ink-2">
                    {mode === 'candidates'
                      ? '어느 쪽인지 확실하지 않습니다. 맞는 것을 골라주세요'
                      : 'AI 가 판단하지 못했습니다. 직접 골라주세요'}
                  </p>

                  <div className="flex flex-wrap gap-2">
                    {options.map((id) => (
                      <Chip key={id} selected={styleId === id} onClick={() => setPickedStyle(id)}>
                        {nameOf(id)}
                      </Chip>
                    ))}
                  </div>
                </>
              )}

              {/* 여기서 바꾸는 게 아니라, 나중에 틀린 걸 알았을 때 한 번 고칠 수 있다는 뜻이다 */}
              <p className="mt-3 text-xs text-mute">
                {mode === 'manual'
                  ? '직접 고른 것은 변경 횟수에 포함되지 않습니다'
                  : c.styleChangeLeft > 0
                    ? `레이팅이 쌓이는 곳입니다. 잘못 분류됐다면 내 작품에서 ${c.styleChangeLeft}번 고칠 수 있습니다`
                    : '대표 스타일 변경 횟수를 다 썼습니다'}
              </p>
            </Field>

            {c.secondary.length > 0 && (
              <Field label="보조 스타일">
                <div className="flex flex-wrap gap-2">
                  {c.secondary.map((id) => (
                    <Chip key={id}>{nameOf(id)}</Chip>
                  ))}
                </div>
              </Field>
            )}

            <Field label="해시태그">
              <div className="flex flex-wrap gap-2">
                {list.map((t) => (
                  <Chip key={t} onRemove={() => setTags(list.filter((x) => x !== t))}>
                    #{t}
                  </Chip>
                ))}
              </div>

              {list.length < TAG_MAX && (
                <input
                  value={draft}
                  onChange={(e) => setDraft(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') {
                      e.preventDefault()
                      addTag()
                    }
                  }}
                  placeholder="태그를 쓰고 Enter"
                  className="mt-2 w-full rounded-sm border border-line-2 bg-surface px-3 py-2 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
                />
              )}

              {/* 도배해도 이득이 없다는 걸 말해둔다. 안 그러면 태그를 채워 넣는다 */}
              <p className="mt-2 text-xs text-mute">
                {list.length} / {TAG_MAX} · 검색에만 쓰입니다. 쌍 뽑기에는 영향이 없습니다
              </p>
            </Field>

            <Field label="설명" hint="선택">
              <textarea
                value={desc}
                onChange={(e) => setDesc(e.target.value.slice(0, DESC_MAX))}
                rows={3}
                placeholder="무엇을 해보고 싶었는지"
                className="w-full resize-y rounded-sm border border-line-2 bg-surface px-3 py-2.5 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
              />
              <p className="mt-1 text-right font-mono text-xs tabular-nums text-mute">
                {desc.length} / {DESC_MAX}
              </p>
            </Field>

            <div className="border-t border-line pt-5">
              <Button
                block
                disabled={blocked || submit.isPending}
                onClick={() => {
                  void submit.mutateAsync(workId).then(() => navigate(to.work(workId)))
                }}
              >
                {submit.isPending ? '올리는 중' : '리그에 올리기'}
              </Button>
            </div>
          </div>
        </div>
      </div>
    </UploadFlow>
  )
}

/** 유해 요소 검사 결과. **맨 위에 둔다.**
 *
 *  전부 사람이 보면 감당이 안 되고 전부 자동이면 오판이 안 걸러진다.
 *  경계 구간만 사람에게 넘긴다. §8.5 */
function Safety({
  verdict,
  reason,
}: {
  verdict: 'pass' | 'review' | 'block'
  reason: string | null
}) {
  if (verdict === 'pass') {
    return (
      <div className="flex items-center gap-2 rounded-sm bg-ok/10 px-4 py-2.5">
        <span className="size-1.5 rounded-full bg-ok" aria-hidden="true" />
        <p className="text-sm text-ok">검사를 통과했습니다</p>
      </div>
    )
  }

  if (verdict === 'review') {
    return (
      <div className="rounded-sm border border-line-2 bg-sunken px-4 py-3">
        <p className="text-sm text-ink">사람이 한 번 더 봅니다</p>
        <p className="mt-1 text-xs text-ink-2">
          보통 하루 안에 처리됩니다. 그동안 작품은 내 작품에서 볼 수 있습니다
        </p>
      </div>
    )
  }

  return (
    <div className="rounded-sm bg-accent-soft px-4 py-3">
      <p className="text-sm text-accent">올릴 수 없는 작품입니다</p>
      <p className="mt-1 text-xs text-ink-2">{reason ?? '검사에서 걸렸습니다'}</p>
      <a
        href={PATH.ME_SETTINGS}
        className="mt-2 inline-block text-xs text-accent underline underline-offset-4"
      >
        이의신청
      </a>
    </div>
  )
}

function Field({
  label,
  hint,
  children,
}: {
  label: string
  hint?: string
  children: React.ReactNode
}) {
  return (
    <section>
      <h2 className="mb-2.5 flex items-baseline gap-2">
        <span className="text-xs uppercase text-ink-2">{label}</span>
        {hint && <span className="text-xs text-mute">{hint}</span>}
      </h2>
      {children}
    </section>
  )
}

function Skeleton() {
  return (
    /* 걸음 표시까지 같이 그린다. 로딩 중에만 머리가 없으면
       화면이 한 번 덜컥인다 */
    <UploadFlow>
      <div className="space-y-6">
        <div className="h-11 animate-pulse rounded-sm bg-sunken" />
        <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.15fr)]">
          <div className="aspect-[4/5] animate-pulse rounded-sm bg-sunken" />
          <div className="space-y-5">
            {[90, 70, 110, 120].map((h, i) => (
              <div key={i} className="animate-pulse rounded-sm bg-sunken" style={{ height: h }} />
            ))}
          </div>
        </div>
      </div>
    </UploadFlow>
  )
}
