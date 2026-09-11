import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { EmptyState } from '@/shared/ui/EmptyState'
import { TierBadge } from '@/shared/ui/TierBadge'
import { PATH, to } from '@/shared/config/routes'
import { ApiError } from '@/shared/api/client'
import { contactLabel, findContacts } from '@/shared/lib/contactGuard'
import { useStyles } from '@/features/gallery/api/queries'
import { useMyWorks } from '@/features/me/api/queries'
import { useAskMentor, useMentorProfile } from '@/features/mentor/api/queries'
import { useSession } from '@/features/account/model/session'

/* SC-20 멘토링 요청.
 *
 * **연락은 플랫폼 안에서만 한다.** 질문에 연락처가 섞이면 보내지 못하게
 * 막는다. 밖에서 거래하면 수수료도 못 받고, 돈만 받고 잠수해도 못 막고,
 * 응답률 지표도 안 쌓인다.
 *
 * **막는 이유를 같이 쓴다.** 「입력할 수 없습니다」만 뜨면 사용자는
 * 괴롭힘당한다고 느끼고, 어디를 고쳐야 할지도 모른다.
 *
 *   왼쪽   누구에게 얼마를 — 멘토 · 가격 · 예치 규칙
 *   오른쪽 무엇을 물을지   — 작품 선택 · 질문
 */

const MAX = 1000

export default function MentorAskPage() {
  const [params] = useSearchParams()
  const navigate = useNavigate()

  const mentorId = params.get('to')
  const mentor = useMentorProfile(mentorId ?? undefined)
  const styles = useStyles()
  const { me } = useSession()

  // 질문에 붙일 내 작품. 출품한 것만 — 보관함은 남이 못 본다
  const myWorks = useMyWorks({ tab: 'submitted', page: 1, filter: 'all', styleId: null })

  const [workId, setWorkId] = useState<string | null>(null)
  const [styleId, setStyleId] = useState<string | null>(null)
  const [question, setQuestion] = useState('')

  const ask = useAskMentor()

  const contacts = findContacts(question)
  const tooLong = question.length > MAX
  const askStyle = styleId ?? mentor.data?.credentials[0]?.styleId ?? null
  const short = question.trim().length < 10

  const blocked = contacts.length > 0 || tooLong || short || askStyle === null
  const poor = mentor.data !== undefined && (me?.tokenBalance ?? 0) < mentor.data.price

  if (!mentorId) {
    return (
      <Shell>
        <BackButton />
        <EmptyState
          title="누구에게 물어볼지 고르지 않았습니다"
          hint="멘토 목록에서 사람을 고른 다음 요청할 수 있습니다"
          action={
            <Link to={PATH.MENTOR}>
              <Button size="sm">멘토 찾기</Button>
            </Link>
          }
        />
      </Shell>
    )
  }

  if (mentor.isError) {
    return (
      <Shell>
        <BackButton />
        <EmptyState title="멘토가 아닙니다" hint="자격이 닫혔거나 없는 사람입니다" />
      </Shell>
    )
  }

  const m = mentor.data

  const submit = () => {
    if (!m || blocked || askStyle === null) return
    ask.mutate(
      { mentorId: m.userId, workId, question: question.trim(), styleId: askStyle },
      { onSuccess: (r) => void navigate(to.mentorThread(r.threadId)) },
    )
  }

  return (
    <Shell>
      <div className="flex flex-wrap items-center gap-3">
        <BackButton inline />
        <h1 className="text-lg text-ink">멘토링 요청</h1>
      </div>

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-[20rem_1fr]">
        <aside className="space-y-4">
          {m && (
            <div className="space-y-2 rounded-sm border border-line-2 bg-surface px-4 py-3">
              <div className="flex items-center gap-2">
                <Link
                  to={to.mentorProfile(m.userId)}
                  className="text-ink underline-offset-2 hover:underline"
                >
                  {m.nickname}
                </Link>
                {m.credentials[0] && <TierBadge tier={m.credentials[0].tier} />}
              </div>
              <p className="font-mono text-xs tabular-nums text-mute">
                응답률 {Math.round(m.responseRate * 100)}%
                {m.responseHours !== null && ` · 평균 ${m.responseHours}시간`}
              </p>
              <p className="font-mono text-lg tabular-nums text-ink">{m.price} T</p>
            </div>
          )}

          {/* 돈이 언제 어디로 가는지를 보내기 전에 못 박아 둔다 */}
          <div className="space-y-1.5 rounded-sm border border-line-2 px-4 py-3 text-xs text-ink-2">
            <p className="font-mono text-[11px] tracking-widest text-mute">예치</p>
            <p>보내는 순간 토큰이 예치됩니다. 멘토에게 바로 가지 않습니다</p>
            <p>답변이 올라오면 멘토에게 넘어갑니다</p>
            <p>거절되거나 72시간이 지나면 그대로 돌아옵니다</p>
          </div>

          {poor && m && (
            <p className="text-sm text-accent">
              토큰이 {m.price - (me?.tokenBalance ?? 0)} T 모자랍니다
            </p>
          )}
        </aside>

        <div className="space-y-5">
          <section className="space-y-1.5">
            <h2 className="font-mono text-[11px] tracking-widest text-mute">
              어떤 스타일에 대한 질문인가요
            </h2>
            <div className="flex flex-wrap gap-1.5">
              {m?.credentials.map((c) => (
                <button
                  key={c.styleId}
                  type="button"
                  onClick={() => setStyleId(c.styleId)}
                  className={`rounded-full border px-3 py-1 text-sm transition ${
                    askStyle === c.styleId
                      ? 'border-accent bg-accent text-accent-fg'
                      : 'border-line-2 bg-surface text-ink-2 hover:border-ink-2'
                  }`}
                >
                  {styles.data?.find((s) => s.id === c.styleId)?.name ?? c.styleId}
                </button>
              ))}
            </div>
          </section>

          <section className="space-y-1.5">
            <h2 className="font-mono text-[11px] tracking-widest text-mute">작품 (선택)</h2>
            <p className="text-xs text-ink-2">
              붙이면 멘토가 그림을 보고 답합니다. 안 붙여도 됩니다
            </p>
            <ul className="flex flex-wrap gap-1.5">
              <li>
                <button
                  type="button"
                  onClick={() => setWorkId(null)}
                  className={`flex size-16 items-center justify-center rounded-sm border text-xs transition ${
                    workId === null
                      ? 'border-accent text-ink'
                      : 'border-line-2 text-mute hover:border-ink-2'
                  }`}
                >
                  없이
                </button>
              </li>
              {myWorks.data?.items.map((w) => (
                <li key={w.workId}>
                  <button
                    type="button"
                    onClick={() => setWorkId(w.workId)}
                    aria-label={`작품 ${w.workId} 붙이기`}
                    className={`block overflow-hidden rounded-sm border transition ${
                      workId === w.workId ? 'border-accent' : 'border-transparent hover:opacity-90'
                    }`}
                  >
                    <img src={w.thumbUrl} alt="" className="size-16 bg-sunken object-cover" />
                  </button>
                </li>
              ))}
            </ul>
          </section>

          <section className="space-y-1.5">
            <div className="flex items-baseline justify-between">
              <h2 className="font-mono text-[11px] tracking-widest text-mute">질문</h2>
              <span
                className={`font-mono text-xs tabular-nums ${tooLong ? 'text-accent' : 'text-mute'}`}
              >
                {question.length} / {MAX}
              </span>
            </div>

            <textarea
              value={question}
              onChange={(e) => setQuestion(e.target.value)}
              rows={8}
              aria-label="질문"
              placeholder="무엇이 막히는지 구체적으로 적을수록 답이 정확해집니다"
              className={`w-full resize-none rounded-sm border bg-surface px-3 py-2.5 text-sm text-ink outline-none transition placeholder:text-mute ${
                contacts.length > 0 || tooLong
                  ? 'border-accent'
                  : 'border-line-2 focus:border-ink-2'
              }`}
            />

            {contacts.length > 0 && <ContactWarning hits={contacts} />}
          </section>

          <div className="flex flex-wrap items-center gap-3">
            <Button onClick={submit} disabled={blocked || poor || ask.isPending || !m}>
              {ask.isPending ? '보내는 중' : m ? `${m.price} T 예치하고 보내기` : '보내기'}
            </Button>

            {short && question.length > 0 && (
              <p className="text-xs text-mute">질문이 너무 짧습니다</p>
            )}

            {ask.isError && (
              <p className="text-sm text-accent">
                {ask.error instanceof ApiError && ask.error.code === 'INSUFFICIENT_TOKEN'
                  ? '토큰이 모자랍니다'
                  : '보내지 못했습니다. 잠시 후 다시 시도해주세요'}
              </p>
            )}
          </div>
        </div>
      </div>
    </Shell>
  )
}

/** 무엇이 걸렸는지 그대로 보여준다. 규칙과 이유를 같이 쓴다 */
function ContactWarning({ hits }: { hits: ReturnType<typeof findContacts> }) {
  return (
    <div className="space-y-1.5 rounded-sm border border-accent bg-accent-soft px-3 py-2.5">
      <p className="text-sm text-ink">
        연락처가 들어 있어 보낼 수 없습니다 —{' '}
        {hits.map((h, i) => (
          <span key={`${h.kind}-${h.text}`}>
            {i > 0 && ', '}
            <code className="rounded-sm bg-surface px-1 font-mono text-xs">{h.text}</code>
            <span className="text-ink-2"> ({contactLabel(h.kind)})</span>
          </span>
        ))}
      </p>
      <p className="text-xs text-ink-2">
        대화는 이 안에서만 오갑니다. 밖에서 주고받으면 답을 못 받아도 토큰을 돌려드릴 수 없습니다
      </p>
    </div>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return <div className="mx-auto max-w-5xl space-y-4">{children}</div>
}
