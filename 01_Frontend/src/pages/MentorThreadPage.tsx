import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { BackButton } from '@/shared/ui/BackButton'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH, to } from '@/shared/config/routes'
import { contactLabel, findContacts } from '@/shared/lib/contactGuard'
import { useStyles } from '@/features/gallery/api/queries'
import {
  useAnswerThread,
  useArchiveThread,
  useMentoringThread,
  useRateThread,
} from '@/features/mentor/api/queries'
import type { MentoringThread } from '@/shared/api/schema'

/* SC-22 멘토링 대화.
 *
 * **한 화면이 두 사람에게 다르게 보인다.** 멘토에게는 답을 쓰는 화면이고
 * 요청자에게는 답을 읽고 평가하는 화면이다. 섞어 두면 둘 다 헷갈린다.
 *
 *   왼쪽   물은 것 — 작품과 질문. 대화 내내 고정이다
 *   오른쪽 답한 것 — 답변 · 파생 이미지 · 평가 · 공개 여부
 *
 * **파생 이미지가 이 화면의 값이다.** 「대비를 올리세요」보다 고친 그림
 * 한 장이 빠르다. 말로만 주고받을 거면 여기 올 이유가 없다.
 *
 * **공개 아카이브는 요청자만 켤 수 있다.** 돈을 낸 쪽의 질문이고, 그 사람이
 * 곤란해질 수 있는 내용이 들어 있을 수 있다.
 */

const STATUS_LABEL: Record<MentoringThread['status'], string> = {
  PENDING: '멘토 응답 대기',
  ACCEPTED: '수락됨 · 답변 작성 중',
  ANSWERED: '답변 완료',
  DECLINED: '거절됨 · 토큰 반환',
  EXPIRED: '시간 초과 · 토큰 반환',
}

export default function MentorThreadPage() {
  const { id } = useParams()
  const thread = useMentoringThread(id)
  const styles = useStyles()

  if (thread.isPending) {
    return (
      <Shell>
        <div className="h-96 animate-pulse rounded-sm bg-sunken" />
      </Shell>
    )
  }

  if (thread.isError || !thread.data) {
    return (
      <Shell>
        <BackButton />
        <EmptyState
          title="없는 대화입니다"
          action={
            <Link to={PATH.MENTOR}>
              <Button size="sm">멘토 찾기</Button>
            </Link>
          }
        />
      </Shell>
    )
  }

  const t = thread.data
  const styleName = styles.data?.find((s) => s.id === t.styleId)?.name ?? t.styleId

  return (
    <Shell>
      <div className="flex flex-wrap items-center gap-3">
        <BackButton inline />
        <h1 className="text-lg text-ink">
          {t.myRole === 'mentor' ? `${t.asker.nickname} 님의 질문` : `${t.mentor.nickname} 님에게`}
        </h1>
        <span className="font-mono text-xs text-mute">{styleName}</span>
        <StatusChip status={t.status} minutesLeft={t.minutesLeft} />
        <span className="ml-auto font-mono text-sm tabular-nums text-ink-2">{t.price} T</span>
      </div>

      <div className="grid gap-x-8 gap-y-6 lg:grid-cols-2">
        <section className="space-y-3">
          <h2 className="font-mono text-[11px] tracking-widest text-mute">질문</h2>

          {t.work && (
            <Link to={to.work(t.work.workId)}>
              <img
                src={t.work.thumbUrl}
                alt={`작품 ${t.work.workId}`}
                className="max-h-80 w-full rounded-sm bg-sunken object-contain transition hover:opacity-90"
              />
            </Link>
          )}

          <p className="whitespace-pre-wrap rounded-sm border border-line-2 bg-surface px-4 py-3 text-sm leading-relaxed text-ink">
            {t.question}
          </p>

          {t.myRole === 'asker' && t.status === 'PENDING' && (
            <p className="text-xs text-ink-2">
              {t.price} T 가 예치되어 있습니다. 거절되거나 72시간이 지나면 돌아옵니다
            </p>
          )}
        </section>

        <section className="space-y-3">
          <h2 className="font-mono text-[11px] tracking-widest text-mute">답변</h2>

          {t.answer ? (
            <Answer thread={t} />
          ) : t.myRole === 'mentor' && (t.status === 'ACCEPTED' || t.status === 'PENDING') ? (
            <AnswerForm threadId={t.threadId} price={t.price} />
          ) : t.status === 'DECLINED' || t.status === 'EXPIRED' ? (
            <p className="rounded-sm border border-line-2 px-4 py-3 text-sm text-ink-2">
              답변 없이 끝났습니다. 예치한 {t.price} T 는 돌아갔습니다
            </p>
          ) : (
            <p className="rounded-sm border border-dashed border-line-2 px-4 py-8 text-center text-sm text-mute">
              아직 답변이 없습니다
            </p>
          )}
        </section>
      </div>
    </Shell>
  )
}

function StatusChip({
  status,
  minutesLeft,
}: {
  status: MentoringThread['status']
  minutesLeft: number | null
}) {
  const urgent = status === 'PENDING' && minutesLeft !== null && minutesLeft < 60 * 6
  const left =
    minutesLeft === null
      ? null
      : minutesLeft >= 60
        ? `${Math.floor(minutesLeft / 60)}시간 남음`
        : `${minutesLeft}분 남음`

  return (
    <span
      className={`rounded-full border px-2 py-0.5 font-mono text-[11px] ${
        urgent ? 'border-accent text-accent' : 'border-line-2 text-mute'
      }`}
    >
      {STATUS_LABEL[status]}
      {left && ` · ${left}`}
    </span>
  )
}

function Answer({ thread: t }: { thread: MentoringThread }) {
  const rate = useRateThread(t.threadId)
  const archive = useArchiveThread(t.threadId)

  return (
    <div className="space-y-4">
      <p className="whitespace-pre-wrap rounded-sm border border-line-2 bg-surface px-4 py-3 text-sm leading-relaxed text-ink">
        {t.answer!.text}
      </p>

      {/* 고친 그림. 말보다 이게 빠를 때가 있다 */}
      {t.answer!.images.length > 0 && (
        <ul className="grid grid-cols-2 gap-2">
          {t.answer!.images.map((img) => (
            <li key={img.url} className="space-y-1">
              <img
                src={img.url}
                alt={img.caption}
                className="w-full rounded-sm bg-sunken object-cover"
              />
              <p className="text-xs text-ink-2">{img.caption}</p>
            </li>
          ))}
        </ul>
      )}

      {t.myRole === 'asker' && (
        <div className="space-y-3 border-t border-line-2 pt-3">
          <div className="flex flex-wrap items-center gap-3">
            <p className="text-sm text-ink-2">도움이 됐습니까</p>
            {t.helpful === null ? (
              <>
                <Button size="sm" onClick={() => rate.mutate(true)} disabled={rate.isPending}>
                  네
                </Button>
                <Button
                  size="sm"
                  variant="ghost"
                  onClick={() => rate.mutate(false)}
                  disabled={rate.isPending}
                >
                  아니오
                </Button>
              </>
            ) : (
              <p className={`text-sm ${t.helpful ? 'text-ok' : 'text-ink-2'}`}>
                {t.helpful ? '도움이 됐다고 남겼습니다' : '도움이 안 됐다고 남겼습니다'}
              </p>
            )}
          </div>

          <ArchiveToggle thread={t} onToggle={(v) => archive.mutate(v)} busy={archive.isPending} />
        </div>
      )}

      {t.myRole === 'mentor' && (
        <p className="border-t border-line-2 pt-3 text-xs text-mute">
          {t.helpful === null
            ? '요청자의 평가를 기다리는 중입니다'
            : t.helpful
              ? '요청자가 도움이 됐다고 남겼습니다'
              : '요청자가 도움이 안 됐다고 남겼습니다'}
          {t.archived && ' · 공개 아카이브에 올라가 있습니다'}
        </p>
      )}
    </div>
  )
}

/** 공개 동의. **요청자만 켤 수 있다** — 그 사람의 질문이기 때문이다 */
function ArchiveToggle({
  thread: t,
  onToggle,
  busy,
}: {
  thread: MentoringThread
  onToggle: (v: boolean) => void
  busy: boolean
}) {
  return (
    <div className="space-y-1.5 rounded-sm border border-line-2 px-4 py-3">
      <div className="flex items-center gap-3">
        <button
          type="button"
          role="switch"
          aria-checked={t.archived}
          aria-label="공개 아카이브로 전환"
          onClick={() => onToggle(!t.archived)}
          disabled={busy}
          className={`h-5 w-9 shrink-0 rounded-full transition ${
            t.archived ? 'bg-accent' : 'bg-sunken'
          }`}
        >
          <span
            className={`block size-4 rounded-full bg-surface transition ${
              t.archived ? 'translate-x-4' : 'translate-x-0.5'
            }`}
          />
        </button>
        <p className="text-sm text-ink">공개 아카이브로 전환</p>
      </div>

      <p className="text-xs text-ink-2">
        다른 사람이 토큰을 내고 이 대화를 열람할 수 있습니다. 수익은 멘토 {t.archiveShare.mentor}% ·
        나 {t.archiveShare.asker}% 로 나눕니다
      </p>
      <p className="text-xs text-mute">
        질문과 답변 전문이 그대로 공개됩니다. 작품과 닉네임도 같이 보입니다
      </p>
    </div>
  )
}

/** 멘토가 답을 쓰는 자리. 여기도 연락처를 막는다 — 밖으로 빠질 수 있는 길은
 *  질문 쪽만이 아니다 */
function AnswerForm({ threadId, price }: { threadId: string; price: number }) {
  const [text, setText] = useState('')
  const answer = useAnswerThread(threadId)

  const contacts = findContacts(text)
  const short = text.trim().length < 20
  const blocked = contacts.length > 0 || short

  return (
    <div className="space-y-2">
      <textarea
        value={text}
        onChange={(e) => setText(e.target.value)}
        rows={12}
        aria-label="답변"
        placeholder="무엇을 어떻게 고치면 되는지 구체적으로 적어주세요"
        className={`w-full resize-none rounded-sm border bg-surface px-3 py-2.5 text-sm leading-relaxed text-ink outline-none transition placeholder:text-mute ${
          contacts.length > 0 ? 'border-accent' : 'border-line-2 focus:border-ink-2'
        }`}
      />

      {contacts.length > 0 && (
        <p className="rounded-sm border border-accent bg-accent-soft px-3 py-2 text-sm text-ink">
          연락처가 들어 있어 보낼 수 없습니다 —{' '}
          {contacts.map((h, i) => (
            <span key={`${h.kind}-${h.text}`}>
              {i > 0 && ', '}
              <code className="rounded-sm bg-surface px-1 font-mono text-xs">{h.text}</code>
              <span className="text-ink-2"> ({contactLabel(h.kind)})</span>
            </span>
          ))}
        </p>
      )}

      <div className="flex flex-wrap items-center gap-3">
        <Button onClick={() => answer.mutate(text.trim())} disabled={blocked || answer.isPending}>
          {answer.isPending ? '올리는 중' : `답변 올리고 ${price} T 받기`}
        </Button>
        {short && text.length > 0 && <p className="text-xs text-mute">답변이 너무 짧습니다</p>}
        {answer.isError && <p className="text-sm text-accent">올리지 못했습니다</p>}
      </div>

      {/* 🟡 파생 이미지 첨부는 스튜디오 업로드와 같은 경로를 써야 한다.
          목에는 올리는 길이 없어서 읽기만 된다 */}
      <p className="text-xs text-mute">
        고친 그림을 붙이면 말보다 빠릅니다. 이미지 첨부는 스튜디오 연동 후에 열립니다
      </p>
    </div>
  )
}

function Shell({ children }: { children: React.ReactNode }) {
  return <div className="mx-auto max-w-5xl space-y-4">{children}</div>
}
