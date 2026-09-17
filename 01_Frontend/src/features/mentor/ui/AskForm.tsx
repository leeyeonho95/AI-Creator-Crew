import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Frame } from '@/shared/ui/Frame'
import { Carousel } from '@/shared/ui/Carousel'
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
 *
 * ── 붙일 작품은 크게 보고 고른다 ─────────────────────────
 *
 * 64px 정사각을 줄줄이 늘어놓고 있었다. **그 크기로는 어느 게 어느 건지
 * 구분이 안 된다** — 비슷한 그림이 열 장이면 찍어서 고르게 된다. 엉뚱한
 * 작품을 붙여 보내면 답도 엉뚱해지고, 그 값은 토큰으로 이미 냈다.
 * 한 점씩 크게 걸고 넘겨 보면서 고른다.
 *
 * ── 왼쪽이 작품, 오른쪽이 질문 ───────────────────────────
 *
 * 세 덩어리를 세로로 쌓아 놨더니 **그림을 고르고 나면 그림이 화면 밖으로
 * 나갔다.** 질문을 쓰는 동안 무엇에 대해 쓰는지가 안 보이면 「이 부분」
 * 같은 말을 못 쓴다. 작품 상세가 그림을 왼쪽에 붙여두는 것과 같은 이유다.
 *
 * 왼쪽 열은 붙어 있고(`sticky`) 오른쪽만 흐른다.
 */

const MAX = 1000

export function AskForm({ mentor }: { mentor: MentorProfile }) {
  const navigate = useNavigate()
  const styles = useStyles()
  const { me } = useSession()
  const ask = useAskMentor()

  /* 질문에 붙일 내 작품. **보관함도 같이 올린다.**
   *
   * 출품한 것만 보여줬었다. 그런데 멘토링의 값이 제일 큰 순간은 **올리기
   * 전**이다 — 「이거 내보내도 될까요」를 물으려고 왔는데 물어볼 그림이
   * 목록에 없었다.
   *
   * ⚠ 보관함 작품은 `/works/{id}` 가 남에게 안 열린다. 멘토가 스레드에서
   *   그림을 보려면 **서버가 「이 스레드에 붙은 작품은 그 멘토에게만
   *   연다」를 허용해야 한다.** BE 에 요청해 둔 건이다. */
  const submitted = useMyWorks({ tab: 'submitted', page: 1, filter: 'all', styleId: null })
  const archived = useMyWorks({ tab: 'archive', page: 1, filter: 'all', styleId: null })

  const works = [...(submitted.data?.items ?? []), ...(archived.data?.items ?? [])]
  const archivedIds = new Set((archived.data?.items ?? []).map((w) => w.workId))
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
    /* 왼쪽 작품, 오른쪽 질문. 좁으면 작품이 먼저 쌓인다 */
    /* ⚠ `minmax(0, …)` 없이 `1.05fr` 만 쓰면 안 된다. 격자 칸의 기본
       최소 폭이 `auto` 라, 왼쪽에 든 가로 스크롤 레일이 제 내용 폭만큼
       칸을 밀어내서 **질문 칸이 180px 로 찌그러졌다** */
    <div className="grid gap-x-8 gap-y-6 lg:grid-cols-[minmax(0,1.05fr)_minmax(0,1fr)]">
      <section className="space-y-2 lg:sticky lg:top-6 lg:self-start">
        <div className="flex items-baseline justify-between gap-3">
          <h2 className="text-xs uppercase text-ink-2">작품 (선택)</h2>
          {workId !== null && (
            <button
              type="button"
              onClick={() => setWorkId(null)}
              className="text-xs text-ink-2 underline-offset-2 hover:text-ink hover:underline"
            >
              작품 없이 묻기
            </button>
          )}
        </div>

        {works.length === 0 ? (
          <p className="text-sm text-ink-2">
            아직 그린 작품이 없습니다. 작품 없이 물어볼 수 있습니다
          </p>
        ) : (
          <Carousel label="붙일 작품">
            {works.map((w) => {
              const picked = workId === w.workId
              return (
                <button
                  key={w.workId}
                  type="button"
                  onClick={() => setWorkId(picked ? null : w.workId)}
                  aria-pressed={picked}
                  aria-label={`작품 ${w.workId} 붙이기`}
                  className="block w-full text-left"
                >
                  {/* 고른 것에 불이 들어온다. 액자가 이미 그 장치를 갖고 있다.
                      **불만으로는 안 됐다** — 조명은 은은해서 옆 칸이 안 보일
                      때 켜졌는지 꺼졌는지를 못 가린다. 체크를 액자 모서리에
                      같이 건다. 순위 메달이 앉는 그 자리다 */}
                  {/* ⚠ `aspect` 와 `max-h` 를 같이 걸면 높이만 잘리고 폭은 안 줄어
                      액자가 가로로 길쭉해진다. 비율은 칸 폭이 정하게 둔다 */}
                  <Frame
                    size="wall"
                    className="aspect-[3/2] w-full"
                    lit={picked}
                    corner={<Check on={picked} />}
                  >
                    <img src={w.thumbUrl} alt="" className="size-full object-contain p-2" />
                  </Frame>
                  <p className="mt-2 flex items-baseline gap-2 text-sm">
                    <span className={picked ? 'text-ink' : 'text-ink-2'}>작품 {w.workId}</span>
                    {/* 아직 안 올린 그림이라는 것을 표시한다. 출품작과 섞여
                        있으면 「이거 올린 거였나」가 된다 */}
                    {archivedIds.has(w.workId) && (
                      <span className="border border-line-2 px-1.5 py-0.5 text-xs text-mute">
                        보관함
                      </span>
                    )}
                    <span className="ml-auto text-xs text-mute">
                      {picked ? '붙임' : '눌러서 붙이기'}
                    </span>
                  </p>
                </button>
              )
            })}
          </Carousel>
        )}

        <p className="text-xs text-mute">보관함에 있는 그림도 붙일 수 있습니다</p>
      </section>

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
  )
}

/** 고른 작품에 붙는 동그란 체크. 액자 모서리에 걸린다 —
 *  매트 안으로 넣으면 그림을 가리고, 밖으로 빼면 어느 액자 것인지 흐려진다 */
function Check({ on }: { on: boolean }) {
  return (
    <span
      aria-hidden="true"
      className={`absolute -right-2 -top-2 flex size-7 items-center justify-center rounded-full border transition ${
        on ? 'border-accent bg-accent text-accent-fg' : 'border-line-2 bg-surface text-transparent'
      }`}
    >
      <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
        <path
          d="M3.5 8.5 6.5 11.5 12.5 5"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
    </span>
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
