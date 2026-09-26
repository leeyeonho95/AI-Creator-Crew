import { useState } from 'react'
import { createPortal } from 'react-dom'
import { useNavigate } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Confirm } from '@/shared/ui/Confirm'
import { Hint } from '@/shared/ui/Hint'
import { Frame } from '@/shared/ui/Frame'
import { Carousel } from '@/shared/ui/Carousel'
import { to } from '@/shared/config/routes'
import { ApiError } from '@/shared/api/client'
import { contactLabel, findContacts } from '@/shared/lib/contactGuard'
import { isUserRejectedError } from '@/shared/lib/wallet'
import { useStyles } from '@/features/gallery/api/queries'
import { useMyWorks } from '@/features/me/api/queries'
import { useMyTokens } from '@/features/wallet/api/balance'
import { useAskMentor } from '@/features/mentor/api/queries'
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

/** 왜 못 보냈는지.
 *
 *  **서버와 체인이 말해준 것을 버리지 않는다.** 전에는 `INSUFFICIENT_TOKEN` 말고
 *  전부 「보내지 못했습니다. 잠시 후 다시 시도해주세요」로 뭉갰다. 서버는
 *  「예치가 아직 확인되지 않았습니다」라고, 체인은 「멘토 설정이 없다」고 정확히
 *  말해줬는데 화면만 아무것도 모르는 척했다 (2026-09-23). */
function askFailure(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.code === 'INSUFFICIENT_TOKEN') return '토큰이 모자랍니다.'
    // 서버 문구가 사람 말이다. 그대로 쓴다
    if (error.message) return error.message
  }
  if (isUserRejectedError(error)) return '지갑에서 취소했습니다.'
  if (error instanceof Error && error.message) return error.message
  return '보내지 못했습니다. 잠시 후 다시 시도해주세요.'
}

export function AskForm({
  mentor,
  actionSlot,
}: {
  mentor: MentorProfile
  /** 보내기 단추를 꽂을 자리. 페이지가 제목 줄에 내준다 */
  actionSlot?: HTMLElement | null
}) {
  const navigate = useNavigate()
  const styles = useStyles()
  const ask = useAskMentor()
  /* **잔액은 전용 경로에서 읽는다.** `me.tokenBalance` 를 읽고 있었는데 서버가
     `/api/users/me` 에 그 필드를 주지 않는다 — 늘 undefined 라 `?? 0` 이 0 이 되고,
     잔액이 얼마든 「토큰이 모자랍니다」가 떠서 **멘토링 요청이 통째로 막혀 있었다.**
     네브바와 계정 메뉴는 진작 이 경로로 옮겼는데 여기만 남아 있었다.

     홀드를 뺀 `available` 을 본다. 생성 중에 잡아 둔 토큰은 쓸 수 없다 */
  const tokens = useMyTokens()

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
  /* 확인 창. **누르는 순간 나가지 않는다** — 토큰이 걸린 일이라 값과 규칙을
     한 번 더 보여주고 동의를 받는다 */
  const [asking, setAsking] = useState(false)
  const [agreed, setAgreed] = useState(false)

  const contacts = findContacts(question)
  const tooLong = question.length > MAX
  const askStyle = styleId ?? mentor.credentials[0]?.styleId ?? null
  const short = question.trim().length < 10

  const blocked = contacts.length > 0 || tooLong || short || askStyle === null
  /* 쓸 수 있는 돈. **모르면(null) 막지 않는다** — 지갑을 안 붙였거나 조회에 실패한
     것이고, 그때 「부족하다」고 단정하면 멀쩡한 사람이 못 보낸다. 실제로 모자라면
     서버가 INSUFFICIENT_TOKEN 으로 돌려주고 아래에서 그 말을 그대로 보여준다 */
  const spendable = tokens.available
  const poor = spendable !== null && spendable < mentor.price

  const openConfirm = () => {
    if (blocked || poor) return
    // 창을 열 때마다 동의를 끈다. 남아 있으면 동의를 받은 게 아니라 흘려보낸 것이다
    setAgreed(false)
    setAsking(true)
  }

  const submit = () => {
    if (blocked || askStyle === null) return
    ask.mutate(
      {
        mentorId: mentor.userId,
        // 예치를 걸 상대. 지갑을 안 연결한 멘토에게는 보낼 수 없다
        mentorWalletAddress: mentor.walletAddress,
        workId,
        question: question.trim(),
        styleId: askStyle,
        price: mentor.price,
      },
      {
        onSuccess: (r) => {
          setAsking(false)
          void navigate(to.mentorThread(r.threadId))
        },
      },
    )
  }

  return (
    /* 왼쪽 작품, 오른쪽 질문. 좁으면 작품이 먼저 쌓인다 */
    /* ⚠ `minmax(0, …)` 없이 `1.05fr` 만 쓰면 안 된다. 격자 칸의 기본
       최소 폭이 `auto` 라, 왼쪽에 든 가로 스크롤 레일이 제 내용 폭만큼
       칸을 밀어내서 **질문 칸이 180px 로 찌그러졌다** */
    /* **남는 높이를 질문 칸이 먹는다.** 폼이 화면 위쪽 600px 만 쓰고 아래가
       통째로 비어 있었다. 여기서 제일 길어질 수 있는 것이 질문이므로 그쪽을
       늘린다 — 길게 쓰라고 만든 칸이 작으면 짧게 쓰게 된다 */
    <div className="grid gap-x-8 gap-y-6 lg:min-h-[calc(100dvh-12rem)] lg:grid-cols-[minmax(0,1.05fr)_minmax(0,1fr)]">
      <section className="space-y-2 lg:sticky lg:top-6 lg:self-start">
        {/* 보내기가 제목 줄로 올라가면서 양쪽 다 작은 라벨만 남았다.
            높이를 억지로 맞출 일이 없어졌다 */}
        <div className="flex items-baseline justify-between gap-3">
          <h2 className="text-xs uppercase text-ink-2">작품 (선택)</h2>
          {/* **안 고른 것도 상태다.** 전에는 고른 뒤에만 「작품 없이 묻기」가
              떴고, 안 고른 동안에는 화면에 아무 말이 없었다 — 붙이는 중인지
              아닌지를 본인도 모른 채 보냈다 (2026-09-21 피드백) */}
          {workId !== null ? (
            <button
              type="button"
              onClick={() => setWorkId(null)}
              className="text-xs text-ink-2 underline-offset-2 hover:text-ink hover:underline"
            >
              작품 없이 묻기
            </button>
          ) : (
            <span className="text-xs text-mute">작품 없이 묻는 중</span>
          )}
        </div>

        {works.length === 0 ? (
          <p className="text-sm text-ink-2">
            아직 그린 작품이 없습니다. 작품 없이 물어볼 수 있습니다
          </p>
        ) : (
          /* 아무것도 안 붙은 동안에는 줄 전체를 흐린다. 「지금 붙는 게
             없다」가 글자보다 빨리 읽힌다. 눌러서 고르면 바로 돌아온다 */
          <div className={workId === null ? 'opacity-60 transition-opacity' : 'transition-opacity'}>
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
                    {/* 고른 표시는 **모서리 체크 하나뿐이다.**
                        액자 조명(`lit`)은 노란빛이 지면에서 튀어서 뺐고,
                        대신 넣어봤던 바깥 테두리도 「너무 별로」라 뺐다
                        (2026-09-21 피드백). 체크만으로 충분하다 */}
                    {/* **높이를 화면이 정한다.** 비율(`aspect-[3/2]`)로 두면
                      높이가 열 폭에 묶여서, 질문 칸이 화면 끝까지 늘어난
                      뒤에도 왼쪽만 400px 에서 멈추고 밑이 비었다.
                      남는 높이를 액자가 먹는다 — 이 화면에서 제일 크게
                      보여야 하는 것이 그림이다.

                      17rem 은 그리드 최소 높이(`100dvh-12rem`)에서 이 열의
                      군더더기 — 라벨 줄·작품 번호 줄·점 표시 — 를 뺀 값이다.
                      위를 안 막는다. 막으면 화면이 커질수록 밑이 다시 빈다.
                      맞은편 질문 칸도 `flex-1` 이라 안 막혀 있다.

                      ⚠ 한 줄로 쌓이는 폭에서는 비율로 돌아간다. 거기서는
                        맞출 옆 칸이 없어서, 화면 높이를 먹으면 액자 하나가
                        폰 화면을 다 차지한다.

                      ⚠ 폭은 안 건드린다. 폭까지 주면 `object-contain` 이
                        아니라 액자 자체가 찌그러진다 — 세로 작품은 좌우
                        매트가 넓어질 뿐이다 */}
                    <Frame
                      size="wall"
                      className="aspect-[3/2] w-full lg:aspect-auto lg:h-[max(16rem,calc(100dvh-17rem))]"
                      corner={<Check on={picked} />}
                    >
                      <img src={w.thumbUrl} alt="" className="size-full object-contain p-2" />
                    </Frame>
                    {/* **「눌러서 붙이기」를 안 적는다.** 누를 수 있게 생긴 것을
                      눌러 보라고 또 적으면 벽 라벨이 안내문이 된다.
                      고른 것은 액자 모서리의 체크가 말한다 */}
                    <p className="mt-2 flex items-baseline gap-2 text-sm">
                      <span className={picked ? 'text-ink' : 'text-ink-2'}>작품 {w.workId}</span>
                      {/* 아직 안 올린 그림이라는 것만 표시한다. 출품작과 섞여
                        있으면 「이거 올린 거였나」가 된다 */}
                      {archivedIds.has(w.workId) && (
                        <span className="border border-line-2 px-1.5 py-0.5 text-xs text-mute">
                          보관함
                        </span>
                      )}
                    </p>
                  </button>
                )
              })}
            </Carousel>
          </div>
        )}
      </section>

      <div className="flex flex-col gap-5">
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

        <section className="flex min-h-0 flex-1 flex-col gap-1.5">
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
            className={`w-full flex-1 resize-none rounded-sm border bg-surface px-3 py-2.5 text-sm text-ink outline-none transition placeholder:text-mute ${
              contacts.length > 0 || tooLong ? 'border-accent' : 'border-line-2 focus:border-ink-2'
            }`}
          />

          {contacts.length > 0 && <ContactWarning hits={contacts} />}
        </section>

        {/* 왜 못 누르는지는 여기서 말한다. 버튼이 위에 있어서 옆에 붙이면
            머리 줄이 경고문으로 덮인다 */}
        <div className="space-y-1 text-sm">
          {/* 못 보내는 이유는 **빨간 글씨에 별표**로 통일한다. 전에는 흐린
              회색과 강조색이 섞여 있어서, 어떤 줄이 막는 줄이고 어떤 줄이
              그냥 안내인지 구별이 안 됐다 (2026-09-21 피드백) */}
          {poor && (
            /* **잔액이 있는데 홀드 때문에 막히는 경우를 갈라 말한다.** 네브바에
               131 T 가 떠 있는데 「30 T 모자랍니다」만 뜨면 화면이 거짓말하는 것으로
               보인다 — 실제로 그렇게 보였다 (2026-09-23) */
            <p className="text-alert">
              {tokens.held > 0
                ? `* 생성 중 ${tokens.held} T 가 잡혀 있어 ${mentor.price - (spendable ?? 0)} T 모자랍니다.`
                : `* 토큰이 ${mentor.price - (spendable ?? 0)} T 모자랍니다.`}
            </p>
          )}
          {short && question.length > 0 && <p className="text-alert">* 10자 이상 입력해주세요.</p>}
          {ask.isError && <p className="text-alert">* {askFailure(ask.error)}</p>}
        </div>
      </div>

      {/* 보내기는 제목 줄에 선다. 눌릴지 말지는 여기 상태가 정하므로
          단추만 저쪽으로 보낸다. 예치 규칙은 물음표에 접어 둔다 —
          세 줄짜리 상자로 깔아두면 매번 자리만 먹는다 */}
      {actionSlot &&
        createPortal(
          <>
            <Hint label="예치 설명" below>
              보내는 순간 토큰이 예치됩니다. 멘토에게 바로 가지 않습니다. 답변이 올라오면 멘토에게
              넘어가고, 거절되거나 72시간이 지나면 그대로 돌아옵니다.
            </Hint>

            {/* **제목 줄 키에 맞춘다.** `md` 는 52px 이라 38px 짜리 제목보다
                커서, 줄 전체가 그만큼 두꺼워지고 밑에 여백이 더 생겼다 */}
            <Button size="sm" onClick={openConfirm} disabled={blocked || poor || ask.isPending}>
              요청 보내기
            </Button>
          </>,
          actionSlot,
        )}

      {/* 마지막 확인. **값이 여기 한 번 더 나온다** — 얼마가 나가는지 안
          보이는 확인 창은 확인이 아니다 */}
      <Confirm
        open={asking}
        title="이대로 보낼까요"
        confirmLabel="보내기"
        confirmDisabled={!agreed}
        busy={ask.isPending}
        onConfirm={submit}
        onCancel={() => setAsking(false)}
      >
        <dl className="space-y-1.5">
          <div className="flex justify-between gap-3">
            <dt>받는 사람</dt>
            <dd className="text-ink">{mentor.nickname} 멘토</dd>
          </div>
          <div className="flex justify-between gap-3">
            <dt>예치할 토큰</dt>
            <dd className="font-mono tabular-nums text-ink">{mentor.price} T</dd>
          </div>
          <div className="flex justify-between gap-3">
            <dt>붙이는 작품</dt>
            <dd className="text-ink">{workId === null ? '없음' : `작품 ${workId}`}</dd>
          </div>
        </dl>

        <ul className="space-y-1 border-t border-line pt-3 text-xs">
          <li>보내는 순간 토큰이 예치됩니다. 멘토에게 바로 가지 않습니다.</li>
          <li>답변이 올라오면 멘토에게 넘어갑니다.</li>
          <li>거절되거나 72시간이 지나면 그대로 돌아옵니다.</li>
          <li>대화는 이 안에서만 오갑니다. 밖에서 주고받으면 돌려드릴 수 없습니다.</li>
        </ul>

        <label className="flex cursor-pointer items-start gap-2 border-t border-line pt-3 text-sm text-ink">
          <input
            type="checkbox"
            checked={agreed}
            onChange={(e) => setAgreed(e.target.checked)}
            className="mt-0.5 size-4 shrink-0 accent-[var(--color-ink)]"
          />
          <span>위 내용을 확인했고 {mentor.price} T 예치에 동의합니다</span>
        </label>
      </Confirm>
    </div>
  )
}

/** 고른 작품에 붙는 동그란 체크. 액자 모서리에 걸린다 —
 *  매트 안으로 넣으면 그림을 가리고, 밖으로 빼면 어느 액자 것인지 흐려진다 */
function Check({ on }: { on: boolean }) {
  return (
    <span
      aria-hidden="true"
      /* ⚠ **액자 밖으로 빼면 잘린다.** `-right-2 -top-2` 로 모서리에 걸쳐
         놨더니 위쪽이 싹둑 잘려 나왔다 — 줄이 `overflow-x: auto` 인데,
         한 축이 visible 이 아니면 **다른 축의 visible 도 auto 로 계산된다.**
         세로로 넘친 부분이 같이 잘리는 것이다.
         안쪽 모서리에 놓는다. 매트 위라 그림도 안 가린다 */
      className={`absolute right-2 top-2 flex size-7 items-center justify-center rounded-full border shadow-[0_1px_6px_rgba(46,37,33,0.25)] transition ${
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
        연락처가 들어 있어 보낼 수 없습니다.{' '}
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
