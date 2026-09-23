import { useState } from 'react'
import { Button } from '@/shared/ui/Button'
import {
  PromptChainListing,
  PROMPT_DEFAULT_PRICE,
  PROMPT_MAX_PRICE,
  PROMPT_MIN_PRICE,
} from '@/features/me/ui/PromptChainListing'
import { Chip } from '@/shared/ui/Chip'
import { Field } from '@/shared/ui/Field'
import { ApiError } from '@/shared/api/client'
import { useUpdateWork, type WorkPatchInput } from '@/features/me/api/queries'
import type { WorkDetail } from '@/shared/api/schema'

/* 출품한 작품 고치기. SC-05 의 「수정」
 *
 * 고칠 수 있는 것은 셋이다 — 해시태그(WRK-08) · 설명(WRK-09) · 프롬프트 공개
 * 범위(WRK-13). 제목과 프롬프트 본문은 여기서 안 건넨다: 제목은 출품 시점의
 * 선언이고, 프롬프트는 서버가 소유자에게도 본문을 안 내려주므로 화면에 채울
 * 값이 없다.
 *
 * **대표 스타일도 없다.** 변경이 1회로 제한되고 첫 경기 후에는 막히므로(D19)
 * 남은 횟수와 실패 사유를 따로 말해야 한다. 부분 수정과 섞으면 「태그만
 * 고쳤는데 스타일 때문에 409」가 된다.
 *
 * **바뀐 것만 보낸다.** 서버가 부분 수정이라 전부 보내면, 그 사이 다른 창에서
 * 고친 값을 덮어쓴다.
 */

const TAG_MAX = 10
const DESC_MAX = 500

const VISIBILITY = [
  { key: 'public', label: '공개', wire: 'PUBLIC' },
  { key: 'for_sale', label: '판매', wire: 'FOR_SALE' },
  { key: 'private', label: '비공개', wire: 'PRIVATE' },
] as const
type Visibility = (typeof VISIBILITY)[number]['key']

export function WorkEditForm({ work, onDone }: { work: WorkDetail; onDone: () => void }) {
  const update = useUpdateWork()

  const wasPrice = work.prompt.visibility === 'for_sale' ? work.prompt.price : ''
  const wasDesc = work.description ?? ''

  const [tags, setTags] = useState<string[]>(work.hashtags)
  const [tagDraft, setTagDraft] = useState('')
  const [desc, setDesc] = useState(wasDesc)
  const [visibility, setVisibility] = useState<Visibility>(work.prompt.visibility)
  const [price, setPrice] = useState(wasPrice)

  function addTag() {
    const t = tagDraft.trim().replace(/^#/, '')
    if (!t || tags.includes(t) || tags.length >= TAG_MAX) return
    setTags([...tags, t])
    setTagDraft('')
  }

  /* 무엇이 바뀌었나. 순서까지 봐야 한다 — 태그 순서가 화면에 그대로 나온다 */
  const tagsChanged =
    tags.length !== work.hashtags.length || tags.some((t, i) => t !== work.hashtags[i])
  const descChanged = desc.trim() !== wasDesc.trim()
  const visibilityChanged = visibility !== work.prompt.visibility
  const priceChanged = visibility === 'for_sale' && price.trim() !== wasPrice
  const changed = tagsChanged || descChanged || visibilityChanged || priceChanged

  /* 판매로 올리면서 가격이 없으면 서버가 400 을 준다. 보내기 전에 여기서 막고
     무엇이 모자란지 말해준다 */
  /* **범위도 여기서 막는다.** 컨트랙트는 `price != 0` 만 보므로 1000 T 짜리
     프롬프트도 통과한다 — 멘토링 답변(기본 30 T)보다 비싸면 이상하다 */
  const priceNumber = Number(price.trim())
  const needsPrice =
    visibility === 'for_sale' &&
    (!/^[0-9]+$/.test(price.trim()) ||
      priceNumber < PROMPT_MIN_PRICE ||
      priceNumber > PROMPT_MAX_PRICE)

  function save() {
    const patch: WorkPatchInput = { workId: work.workId }
    if (descChanged) patch.description = desc.trim()
    if (tagsChanged) patch.hashtags = tags
    if (visibilityChanged) {
      patch.promptVisibility = VISIBILITY.find((v) => v.key === visibility)!.wire
    }
    if (visibility === 'for_sale' && (priceChanged || visibilityChanged)) {
      patch.promptPriceRaw = price.trim()
    }
    update.mutate(patch, { onSuccess: onDone })
  }

  return (
    <div className="arc-rise space-y-5 rounded-sm border border-line bg-sunken px-4 py-4">
      <Field label="해시태그" hint="검색에만 쓰인다">
        <div className="flex flex-wrap gap-2">
          {tags.map((t) => (
            <Chip key={t} onRemove={() => setTags(tags.filter((x) => x !== t))}>
              #{t}
            </Chip>
          ))}
        </div>

        {tags.length < TAG_MAX && (
          <input
            value={tagDraft}
            onChange={(e) => setTagDraft(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                e.preventDefault()
                addTag()
              }
            }}
            placeholder="태그를 쓰고 Enter"
            aria-label="해시태그 추가"
            className="mt-2 w-full rounded-sm border border-line-2 bg-surface px-3 py-2 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
          />
        )}

        <p className="mt-2 font-mono text-xs tabular-nums text-mute">
          {tags.length} / {TAG_MAX}
        </p>
      </Field>

      <Field label="설명" hint="선택">
        <textarea
          value={desc}
          onChange={(e) => setDesc(e.target.value.slice(0, DESC_MAX))}
          rows={3}
          placeholder="무엇을 해보고 싶었는지"
          aria-label="설명"
          className="w-full resize-y rounded-sm border border-line-2 bg-surface px-3 py-2.5 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
        />
        <p className="mt-1 text-right font-mono text-xs tabular-nums text-mute">
          {desc.length} / {DESC_MAX}
        </p>
      </Field>

      <Field label="프롬프트 공개 범위">
        <div className="flex flex-wrap gap-2">
          {VISIBILITY.map((v) => (
            <Chip
              key={v.key}
              selected={visibility === v.key}
              /* **판매를 고르면 기본값을 채운다.** 빈 칸으로 두면 서버가 400 을 주고,
                 0 은 컨트랙트가 `InvalidPrice` 로 되돌린다. 둘 다 사용자가 아무것도
                 잘못하지 않았는데 막히는 자리다 (2026-09-23) */
              onClick={() => {
                setVisibility(v.key)
                if (v.key === 'for_sale' && price.trim() === '') {
                  setPrice(String(PROMPT_DEFAULT_PRICE))
                }
              }}
            >
              {v.label}
            </Chip>
          ))}
        </div>

        {visibility === 'for_sale' && (
          <label className="mt-2 flex items-center gap-2">
            <input
              value={price}
              onChange={(e) => setPrice(e.target.value.replace(/\D/g, '').slice(0, 7))}
              inputMode="numeric"
              placeholder="0"
              aria-label="프롬프트 판매 가격"
              className="w-28 rounded-sm border border-line-2 bg-surface px-3 py-2 text-right font-mono text-sm tabular-nums text-ink outline-none transition focus:border-ink-2"
            />
            <span className="font-mono text-sm text-ink-2">T</span>
          </label>
        )}

        {/* **DB 에 적는 것만으로는 아무도 못 산다.** `PaidUnlock` 이 따로 들고 있고
            기본값이 비어 있어서, 올리지 않으면 `purchase` 가 `NotListed` 로 되돌린다.
            멘토 설정과 같은 구조다 (2026-09-23) */}
        {visibility === 'for_sale' && !needsPrice && (
          <div className="mt-2">
            <PromptChainListing workId={work.workId} price={price.trim()} />
          </div>
        )}

        {/* **이미 산 사람은 잃지 않는다.** PaidUnlock 은 온체인이라 서버가 구매를
            되돌릴 수 없다. 그래서 내려도 기존 구매자의 열람권은 그대로다 —
            판매가 멈추는 것뿐이다 */}
        {visibilityChanged && work.prompt.visibility === 'for_sale' && (
          <p className="mt-2 text-xs text-ink-2">
            판매를 내립니다. 이미 열람권을 산 사람은 계속 볼 수 있습니다
          </p>
        )}
      </Field>

      {update.isError && (
        <p className="text-xs text-accent">
          {update.error instanceof ApiError
            ? update.error.message
            : '고치지 못했습니다. 잠시 후 다시 시도해주세요'}
        </p>
      )}

      <div className="flex justify-end gap-2 border-t border-line pt-4">
        <Button variant="ghost" size="sm" onClick={onDone} disabled={update.isPending}>
          취소
        </Button>
        <Button size="sm" onClick={save} disabled={!changed || needsPrice || update.isPending}>
          {update.isPending ? '저장 중' : '저장'}
        </Button>
      </div>

      {needsPrice && <p className="text-right text-xs text-mute">판매 가격을 적어주세요</p>}
    </div>
  )
}
