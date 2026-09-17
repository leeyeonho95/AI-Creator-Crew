import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { to } from '@/shared/config/routes'
import { ApiError } from '@/shared/api/client'
import { contactLabel, findContacts } from '@/shared/lib/contactGuard'
import { useStyles } from '@/features/gallery/api/queries'
import { useMyWorks } from '@/features/me/api/queries'
import { useAskMentor } from '@/features/mentor/api/queries'
import { useSession } from '@/features/account/model/session'
import type { MentorProfile } from '@/shared/api/schema'

/* 멘토링 요청 폼. SC-20
 *
 * **연락은 플랫폼 안에서만 한다.** 질문에 연락처가 섞이면 보내지 못하게
 * 막는다. 밖에서 거래하면 수수료도 못 받고, 돈만 받고 잠수해도 못 막고,
 * 응답률 지표도 안 쌓인다.
 *
 * **막는 이유를 같이 쓴다.** 「입력할 수 없습니다」만 뜨면 사용자는
 * 괴롭힘당한다고 느끼고, 어디를 고쳐야 할지도 모른다.
 *
 * ── 왜 페이지가 아니라 컴포넌트인가 ────────────────────────
 *
 * 요청은 **두 자리에서 시작된다.** 멘토 프로필에서 바로 쓰는 경우와,
 * 작품 상세·성적 리포트의 「천적」·공개 프로필에서 사람을 찍어 들어오는
 * 경우다. 뒤쪽은 「나를 계속 이긴 사람에게 지금 묻는다」가 값이라
 * 즉시성이 있어야 해서 `/mentor/ask` 주소를 남겨 둔다.
 *
 * 화면은 둘인데 규칙은 하나여야 한다. 연락처 판정도 예치 안내도 여기 있다 —
 * 복사해 두면 한쪽만 고쳐지고, 그때 어긋나는 건 돈이 오가는 규칙이다.
 */

const MAX = 1000

export function AskForm({ mentor }: { mentor: MentorProfile }) {
  const navigate = useNavigate()
  const styles = useStyles()
  const { me } = useSession()
  const ask = useAskMentor()

  // 질문에 붙일 내 작품. 출품한 것만 — 보관함은 남이 못 본다
  const myWorks = useMyWorks({ tab: 'submitted', page: 1, filter: 'all', styleId: null })

  const [workId, setWorkId] = useState<string | null>(null)
  const [styleId, setStyleId] = useState<string | null>(null)
  const [question, setQuestion] = useState('')

  const contacts = findContacts(question)
  const tooLong = question.length > MAX
  const askStyle = styleId ?? mentor.credentials[0]?.styleId ?? null
  const short = question.trim().length < 10

  const blocked = contacts.length > 0 || tooLong || short || askStyle === null
  const poor = (me?.tokenBalance ?? 0) < mentor.price

  const submit = () => {
    if (blocked || askStyle === null) return
    ask.mutate(
      { mentorId: mentor.userId, workId, question: question.trim(), styleId: askStyle },
      { onSuccess: (r) => void navigate(to.mentorThread(r.threadId)) },
    )
  }

  return (
    <div className="space-y-5">
      <section className="space-y-1.5">
        <h2 className="text-xs uppercase text-ink-2">어떤 스타일에 대한 질문인가요</h2>
        <div className="flex flex-wrap gap-1.5">
          {mentor.credentials.map((c) => (
            <button
              key={c.styleId}
              type="button"
              onClick={() => setStyleId(c.styleId)}
              className={`border px-3 py-1 text-sm transition ${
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
        <h2 className="text-xs uppercase text-ink-2">작품 (선택)</h2>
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
                className={`flex size-16 items-center justify-center overflow-hidden rounded-sm border bg-sunken transition ${
                  workId === w.workId ? 'border-accent' : 'border-transparent hover:opacity-90'
                }`}
              >
                {/* 고르는 칸이라 자리는 정사각이지만 **그림은 안 자른다.**
                    비율이 다르면 둘레에 여백이 남을 뿐이다 */}
                <img src={w.thumbUrl} alt="" className="max-h-full max-w-full object-contain" />
              </button>
            </li>
          ))}
        </ul>
      </section>

      <section className="space-y-1.5">
        <div className="flex items-baseline justify-between">
          <h2 className="text-xs uppercase text-ink-2">질문</h2>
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
            contacts.length > 0 || tooLong ? 'border-accent' : 'border-line-2 focus:border-ink-2'
          }`}
        />

        {contacts.length > 0 && <ContactWarning hits={contacts} />}
      </section>

      {/* 돈이 언제 어디로 가는지를 **보내기 직전에** 못 박아 둔다.
          위쪽 어딘가에 두면 폼을 다 채우고 누를 때는 이미 스크롤 밖이다 */}
      <div className="space-y-1.5 rounded-sm border border-line-2 px-4 py-3 text-xs text-ink-2">
        <p className="text-xs uppercase text-ink-2">예치</p>
        <p>보내는 순간 토큰이 예치됩니다. 멘토에게 바로 가지 않습니다</p>
        <p>답변이 올라오면 멘토에게 넘어갑니다</p>
        <p>거절되거나 72시간이 지나면 그대로 돌아옵니다</p>
      </div>

      <div className="flex flex-wrap items-center gap-3">
        <Button onClick={submit} disabled={blocked || poor || ask.isPending}>
          {ask.isPending ? '보내는 중' : `${mentor.price} T 예치하고 보내기`}
        </Button>

        {poor && (
          <p className="text-sm text-accent">
            토큰이 {mentor.price - (me?.tokenBalance ?? 0)} T 모자랍니다
          </p>
        )}

        {short && question.length > 0 && <p className="text-xs text-mute">질문이 너무 짧습니다</p>}

        {ask.isError && (
          <p className="text-sm text-accent">
            {ask.error instanceof ApiError && ask.error.code === 'INSUFFICIENT_TOKEN'
              ? '토큰이 모자랍니다'
              : '보내지 못했습니다. 잠시 후 다시 시도해주세요'}
          </p>
        )}
      </div>
    </div>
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
