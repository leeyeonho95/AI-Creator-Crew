import { Button } from '@/shared/ui/Button'
import type { Prompt } from '@/shared/api/schema'

/* 프롬프트. 창작자가 공개·판매·비공개 중 고른다. SC-05
 *
 * 판매 중이면 **본문이 응답에 아예 없다.** 가려서 보여주는 게 아니라
 * 서버가 안 내려준다. 가리기만 하면 개발자 도구로 다 보인다.
 *
 * ⚠ **주인에게는 사는 칸을 안 띄운다.** 자기가 판매로 걸어둔 프롬프트인데
 *   「열람하기」가 뜨면 자기 것을 자기가 사는 화면이 된다. 서버가 본문을
 *   안 내려주는 건 마찬가지라 내용 대신 「판매 중」이라고만 적는다.
 *
 * **표시만 한다.** 구매(지갑 서명 두 번 + 확정 대기)는 페이지가 들고 있고
 * 여기는 결과만 받는다 — 화면을 고칠 때 로직을 건드리지 않게 하려고 나눴다.
 */

export interface PromptBlockProps {
  prompt: Prompt
  /** 내 작품인가. 주인에게는 사는 칸 자체를 안 그린다 */
  owned?: boolean
  /** 「열람하기」를 눌렀을 때. 없으면 버튼이 비활성이다 */
  onPurchase?: () => void
  /** 서명·확정을 기다리는 중. 버튼을 잠근다 */
  busy?: boolean
  /** 사용자에게 보여줄 실패 사유 */
  error?: string | null
}

export function PromptBlock({ prompt, owned = false, onPurchase, busy, error }: PromptBlockProps) {
  if (prompt.visibility === 'private') {
    return (
      <Row label="프롬프트">
        <span className="text-sm text-mute">
          {owned ? '비공개로 두었습니다' : '창작자가 공개하지 않았습니다'}
        </span>
      </Row>
    )
  }

  if (prompt.visibility === 'for_sale' && owned) {
    return (
      <Row label="프롬프트">
        <p className="text-sm text-ink-2">
          판매 중입니다 ·{' '}
          <b className="font-mono text-ink">{Number(prompt.price).toLocaleString()} T</b>
        </p>
      </Row>
    )
  }

  if (prompt.visibility === 'for_sale') {
    return (
      <Row label="프롬프트">
        <div className="rounded-sm border border-line-2 bg-sunken p-4">
          {/* 잠긴 상태를 글자 모양으로 보여준다. 실제 내용은 응답에 없다 */}
          <div className="mb-3 space-y-1.5" aria-hidden="true">
            <div className="h-2.5 w-full rounded-full bg-line-2" />
            <div className="h-2.5 w-4/5 rounded-full bg-line-2" />
            <div className="h-2.5 w-2/3 rounded-full bg-line-2" />
          </div>
          <div className="flex items-center justify-between gap-3">
            <span className="text-sm text-ink-2">
              창작자가 판매 중입니다 ·{' '}
              <b className="font-mono text-ink">{Number(prompt.price).toLocaleString()} T</b>
            </span>
            <Button size="sm" onClick={onPurchase} disabled={busy || !onPurchase}>
              {busy ? '처리 중…' : '열람하기'}
            </Button>
          </div>
          {error && (
            <p role="alert" className="mt-3 text-sm text-accent">
              {error}
            </p>
          )}
        </div>
      </Row>
    )
  }

  return (
    <Row label="프롬프트">
      <p className="whitespace-pre-wrap break-words rounded-sm border border-line bg-sunken p-4 font-mono text-xs leading-relaxed text-ink-2">
        {prompt.text}
      </p>
      {prompt.model && <p className="mt-2 font-mono text-xs text-mute">모델 · {prompt.model}</p>}
    </Row>
  )
}

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <section>
      <h3 className="mb-2 text-xs uppercase text-ink-2">{label}</h3>
      {children}
    </section>
  )
}
