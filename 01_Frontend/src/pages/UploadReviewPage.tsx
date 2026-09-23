import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { Chip } from '@/shared/ui/Chip'
import { EmptyState } from '@/shared/ui/EmptyState'
import { PATH } from '@/shared/config/routes'
import { ApiError } from '@/shared/api/client'
import { Hint } from '@/shared/ui/Hint'
import { UploadFlow } from '@/features/studio/ui/UploadFlow'
import { useStyles, useWorkDetail } from '@/features/gallery/api/queries'
import {
  useClassification,
  useCreations,
  useDraftClassification,
  useSubmitNewWork,
  useSubmitWork,
} from '@/features/studio/api/mutations'
import { useUploadDraft } from '@/features/studio/model/uploadDraft'

/* SC-14 올리기 두 번째 걸음 — 무엇으로 올릴지.
 *
 * ── 들어오는 길이 둘이고 서버가 다르다 ───────────────────
 *
 *   파일     앞 화면이 고른 파일이 브라우저 안에 있다.
 *            여기서 적은 것과 함께 `POST /api/works` → PUT → upload-complete.
 *            **이쪽이 실제로 구현된 길이다.**
 *   스튜디오 `?work=` 로 서버에 이미 있는 작품이 넘어온다.
 *            AI 분류(`/api/studio/...`)는 아직 서버에 없어서 목 위에서 돈다.
 *
 * 두 길이 묻는 것은 거의 같아서 화면 하나에 두고 갈라지는 자리만 나눈다.
 *
 * ── 서버가 필수로 받는 것 ────────────────────────────────
 *
 * `PrepareWorkUploadRequest` 가 `title`·`prompt`·`model` 을 `@NotBlank` 로
 * 받는다. **선택이 아니다.** 비우고 보내면 400 이라, 여기서 먼저 막는다.
 * 프롬프트가 필수인 것은 좀 세지만 서버 계약이 그렇다 — 자진 신고라도 받는다.
 *
 * 프롬프트는 **공개 범위를 같이 고른다.** 칸만 두고 범위를 안 물으면 적는
 * 순간 공개가 되는데, 프롬프트는 팔 수도 있는 물건이다(§4).
 *
 * ⚠ 요청의 `promptVisibility` 는 **대문자**(`PUBLIC`)이고, 응답으로 돌아오는
 *   `prompt.visibility` 는 소문자(`public`)다. 서버 DTO 가 그렇게 갈라져 있다.
 */

const TAG_MAX = 10
const DESC_MAX = 500
/* 서버는 `@Size(max = 150)` 까지 받지만 **여기서 15자로 끊는다.**
 *
 * 제목은 갤러리 카드와 작품 상세에 벽 라벨처럼 걸리는 값이다. 150자를
 * 허용하면 라벨이 아니라 설명문이 들어오고, 카드 밑에서 넉 줄로 접힌다.
 * 길게 쓸 자리는 설명 칸(500자)이 따로 있다.
 *
 * ⚠ 서버 한도를 **낮추라는 말이 아니다.** 옛 데이터가 이미 길 수 있으므로
 *   읽는 쪽은 긴 제목도 견뎌야 한다(상세는 두 줄까지, 목록은 `truncate`) */
const TITLE_MAX = 15
/** 스튜디오 만들기 칸과 같은 한도. 두 경로가 같은 값을 받아야 한다. SC-12 */
const PROMPT_MAX = 800
/** 서버 `@Size(max = 150)` */
const MODEL_MAX = 150
/** 프롬프트를 누구에게 열지. 화면은 소문자로 들고 있다가 보낼 때 대문자로 올린다 */
const VISIBILITY = [
  { key: 'public', label: '공개', wire: 'PUBLIC' },
  { key: 'for_sale', label: '판매', wire: 'FOR_SALE' },
  { key: 'private', label: '비공개', wire: 'PRIVATE' },
] as const
type Visibility = (typeof VISIBILITY)[number]['key']

export default function UploadReviewPage() {
  const [params] = useSearchParams()
  const workId = params.get('work')
  const navigate = useNavigate()

  const draft = useUploadDraft((s) => s.draft)
  const clearDraft = useUploadDraft((s) => s.clear)

  const styles = useStyles()
  const work = useWorkDetail(workId ?? undefined)
  const cls = useClassification(workId)
  /* **작품 상세만 믿으면 안 된다.** `GET /api/works/{id}` 는 분석이 끝나야 열린다 —
     생성 직후의 작품은 `ANALYSIS_PENDING` 이라 404 고, 그 사이가 수십 초다.
     그동안 그림도 프롬프트도 못 그렸다.

     보관함 줄(`StudioCreation`)에 같은 값이 다 있고 **앞 화면이 이미 받아 둔 것**이라
     추가 요청도 없다. 분석이 끝나면 상세가 열리고 그쪽 값이 이긴다 — 정본은 상세다 */
  const made = useCreations(workId !== null)
  // 파일로 올리는 길도 분류를 받아야 한다 — 대표 스타일을 화면에 적으려면
  const draftCls = useDraftClassification(workId === null ? (draft?.file ?? null) : null)
  const submitStudio = useSubmitWork()
  const submitNew = useSubmitNewWork()

  const [title, setTitle] = useState('')
  const [tags, setTags] = useState<string[] | null>(null)
  const [tagDraft, setTagDraft] = useState('')
  const [desc, setDesc] = useState('')
  /* **서버 값으로 한 번 채운다.** 스튜디오에서 만든 그림은 프롬프트와 모델이 이미
     서버에 있는데(`artwork_generation_metadata`), 전에는 두 칸이 빈 채로 떠서
     사용자가 자기가 쓴 것을 확인할 수도 고칠 수도 없었다. 그대로 등록하면
     「모델·프롬프트가 반영이 안 된다」로 보였다.

     `null` 이 「아직 안 건드렸다」다. 빈 문자열로 두면 <b>지우는 것과 구분이 안 돼</b>
     비울 때마다 서버 값이 되살아난다 */
  const [model, setModel] = useState<string | null>(null)
  const [prompt, setPrompt] = useState<string | null>(null)
  const [visibility, setVisibility] = useState<Visibility>('public')
  const [price, setPrice] = useState('')

  const fromStudio = workId !== null

  /* 주인은 공개 범위와 무관하게 자기 프롬프트를 받는다(`PromptResponse.forOwner`).
     판매 중이어도 온다 — 자기가 얼마에 걸어 뒀는지와 함께 본다 */
  const mine = work.data?.prompt
  /** 보관함에 있는 같은 작품. 상세가 아직 안 열렸을 때 이걸로 그린다 */
  const item = made.data?.find((c) => c.workId === workId)
  const modelValue = model ?? (fromStudio ? (mine?.model ?? item?.modelName ?? '') : '')
  const promptValue = prompt ?? (fromStudio ? (mine?.text ?? item?.prompt ?? '') : '')

  if (!fromStudio && !draft) {
    return (
      <EmptyState
        title="올릴 그림이 없습니다"
        hint="올릴 그림을 먼저 고른 뒤에 여기로 옵니다"
        action={
          <Link to={PATH.UPLOAD}>
            <Button size="sm">올리기로</Button>
          </Link>
        }
      />
    )
  }

  /* 보관함도 기다린다. 안 기다리면 상세가 404 인 동안 그림 자리가 한 번 비었다가
     채워져서, 사용자가 「그림이 안 올라갔다」로 읽는다 */
  if (fromStudio && (cls.isPending || work.isPending || made.isPending)) return <Skeleton />
  if (fromStudio && (cls.isError || !cls.data)) {
    return <EmptyState title="분류 결과를 가져오지 못했습니다" />
  }

  const c = fromStudio ? cls.data : draftCls.data
  const all = (styles.data ?? []).map((x) => x.id)
  const nameOf = (id: string) => styles.data?.find((s) => s.id === id)?.name ?? id
  const list = tags ?? c?.tags ?? []
  const blocked = c?.safety.verdict === 'block'

  /* 대표 스타일은 **AI 가 정하고 올리는 사람은 못 건드린다.**
   *
   * 전에는 세 갈래였다 — 확신하면 고정, 애매하면 후보 중에서 고르게,
   * 판단 못 하면 목록을 통째로 열어줬다. 뒤 두 갈래가 구멍이었다.
   * 대표 스타일은 **어느 리그에서 겨룰지**를 정하는 값이라, 고를 수 있으면
   * 다들 자기가 이길 만한 리그를 고른다. 명세가 걱정한 레이팅 세탁이다.
   * 틀렸을 때 고치는 길은 따로 있다 — 내 작품에서 정해진 횟수만큼
   * (`styleChangeLeft`).
   *
   * **정해진 화풍 이름을 반드시 적는다.** 한동안 「AI 가 분류합니다」라고만
   * 띄웠는데, 확인 화면에 와서 무엇으로 분류됐는지를 모르면 확인할 것이 없다.
   * 분류가 아직 안 왔을 때만 「분류하는 중」이다.
   *
   * ⚠ 파일로 올리는 길의 분류(`useDraftClassification`)는 **아직 목에서만
   *   돈다.** 서버에 붙으면 그대로 실서버 값으로 바뀐다. BE 요청 건. */
  const auto = c?.primary?.styleId ?? c?.candidates[0]?.styleId ?? null
  const classifying = fromStudio ? cls.isPending : draftCls.isPending

  const styleId = auto ?? all[0] ?? null

  function addTag() {
    const t = tagDraft.trim().replace(/^#/, '')
    if (!t || list.includes(t) || list.length >= TAG_MAX) return
    setTags([...list, t])
    setTagDraft('')
  }

  /* 보내기 전에 비어 있는 칸을 센다.
   *
   * 파일 경로는 서버가 `@NotBlank` 로 막는 것들이고, 스튜디오 경로는 **제목만** 센다 —
   * 모델·프롬프트는 서버에 이미 있어서 비워 보내도 생성 때 값이 남지만, 제목을 비우면
   * 프롬프트가 그대로 갤러리 라벨이 된다. 서버는 여전히 관대하다(빈 제목이면 안 덮는다).
   * 여기서 한 번 더 묻는 것은 **그 결과가 사용자 눈에 띄는 자리에 걸리기 때문**이다. */
  const missing = fromStudio
    ? [title.trim() ? null : '제목'].filter((x): x is string => x !== null)
    : [
        title.trim() ? null : '제목',
        promptValue.trim() ? null : '프롬프트',
        modelValue.trim() ? null : '모델',
        styleId ? null : '대표 스타일',
      ].filter((x): x is string => x !== null)

  const busy = submitStudio.isPending || submitNew.isPending
  const failed = submitStudio.error ?? submitNew.error

  function send() {
    if (busy) return

    /* `mutate` 다. **`mutateAsync` 를 쓰면 안 된다** — 실패를 화면에는
       `failed` 로 이미 보여주는데, 그쪽은 거절된 프라미스를 하나 더 만들어서
       아무도 안 받는다(Unhandled Rejection). 올라간 뒤 할 일은 옵션으로 준다 */
    if (fromStudio && workId) {
      if (missing.length > 0) return
      submitStudio.mutate(
        {
          workId,
          title: title.trim() || null,
          ...(styleId ? { styleId } : {}),
          tags: list,
          description: desc.trim() || null,
          /* **화면에 보이는 값을 그대로 보낸다.** 사용자가 안 고쳤으면 서버가 준
             값이 그대로 돌아가고, 고쳤으면 고친 값이 간다. `model` 을 쓰면
             안 고친 경우 null 이 가서 「반영이 안 된다」로 보인다 */
          model: modelValue.trim() || null,
          prompt: promptValue.trim() || null,
          promptVisibility: visibility,
          promptPrice: visibility === 'for_sale' ? price || '0' : null,
        },
        { onSuccess: () => void navigate(PATH.ME_WORKS) },
      )
      return
    }

    if (!draft || missing.length > 0 || !styleId) return
    submitNew.mutate(
      {
        file: draft.file,
        title,
        description: desc.trim() || null,
        prompt: promptValue,
        model: modelValue,
        promptVisibility: VISIBILITY.find((v) => v.key === visibility)!.wire,
        promptPriceRaw: visibility === 'for_sale' ? price || '0' : null,
        primaryStyleId: styleId,
        // 보조 스타일 칸을 뺐다. 서버는 빈 배열을 받는다(`@Size(max = 2)`)
        subStyleIds: [],
        hashtags: list,
      },
      {
        onSuccess: () => {
          // 올라갔으면 브라우저가 들고 있던 파일을 놓아준다
          clearDraft()
          void navigate(PATH.ME_WORKS)
        },
      },
    )
  }

  return (
    <UploadFlow>
      <div className="space-y-6">
        {/* 유해 검사 결과는 폭을 다 쓴다. 맨 위에서 먼저 읽혀야 한다.
            파일 경로에는 분류가 없어서 이 줄도 없다 */}
        {c && <Safety verdict={c.safety.verdict} reason={c.safety.reason} />}

        {/* **한 화면에 다 들어와야 한다.** 칸을 한 줄로 쌓아 두니 오른쪽
            열이 1100px 을 넘겨서, 분류가 맞는지 보러 온 사람이 출품 버튼을
            찾으러 스크롤을 두 번 했다. 넓은 화면에서는 적는 칸을 두 줄로
            나눈다 — 짧은 것(스타일·태그·설명)이 앞, 긴 것(모델·프롬프트)과
            보내는 자리가 뒤다 */}
        <div className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.15fr)] xl:grid-cols-[minmax(0,0.9fr)_minmax(0,1fr)_minmax(0,1fr)]">
          {/* **그림이 왼쪽에 붙어 있는다.** 스타일이 맞는지 태그가 맞는지
              판단하려면 내려쓰는 동안에도 그림이 보여야 한다 */}
          <div className="lg:sticky lg:top-6 lg:self-start">
            <Preview
              src={fromStudio ? (work.data?.mediumUrl ?? item?.mediumUrl) : draft?.previewUrl}
              width={fromStudio ? (work.data?.width ?? item?.width) : draft?.width}
              height={fromStudio ? (work.data?.height ?? item?.height) : draft?.height}
            />
          </div>

          <div className="space-y-5">
            {/* **두 경로 모두 제목을 받는다.**

                전에는 `!fromStudio` 로 스튜디오 경로에서 이 칸을 통째로 숨겼다. 그래서
                생성한 작품의 제목이 **생성 프롬프트 그대로**였다 — 갤러리 카드에
                "A photograph of a duck on a lake." 가 벽 라벨처럼 걸렸다.

                제목은 어느 길로 들어왔든 같은 자리에 걸리는 값이다. 두 경로가 같은 것을
                물어야 한다 */}
            <Field label="제목">
              <input
                value={title}
                onChange={(e) => setTitle(e.target.value.slice(0, TITLE_MAX))}
                maxLength={TITLE_MAX}
                placeholder="이 작품을 뭐라고 부를까요"
                aria-label="제목"
                className="w-full rounded-sm border border-line-2 bg-surface px-3 py-2 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
              />
              {/* 설명·프롬프트 칸과 같은 자리에 같은 모양으로 센다 */}
              <p className="mt-1 text-right font-mono text-xs tabular-nums text-mute">
                {title.length} / {TITLE_MAX}
              </p>
            </Field>

            {/* **고르는 자리가 아니다.** 규칙은 물음표 안에 접어 둔다 */}
            <Field
              label="대표 스타일"
              help={
                <>
                  대표 스타일은 어느 리그에서 겨룰지를 정합니다. 고를 수 있으면 이길 만한 리그를
                  고르게 되므로 AI 판정으로 고정합니다.
                  {(c?.styleChangeLeft ?? 0) > 0
                    ? ` 잘못 분류됐다면 내 작품에서 ${c?.styleChangeLeft}번 고칠 수 있습니다.`
                    : ' 변경 횟수를 다 썼습니다.'}
                </>
              }
            >
              {auto !== null ? (
                <div className="flex items-center gap-2">
                  <Chip selected>{nameOf(auto)}</Chip>
                  {/* 확신도가 낮으면 그것도 같이 말한다. 그래도 고를 수는
                      없다 — 틀렸으면 내 작품에서 고친다 */}
                  {(c?.primary?.confidence ?? 1) < 0.6 && (
                    <span className="text-xs text-mute">확신이 낮습니다</span>
                  )}
                </div>
              ) : classifying ? (
                <p className="text-sm text-ink-2">분류하는 중</p>
              ) : (
                /* 분류가 실패했다. **이름을 지어내지 않는다** — 엉뚱한 화풍이
                   찍혀 있으면 AI 가 그렇게 봤다고 믿게 된다 */
                <p className="text-sm text-ink-2">분류하지 못했습니다</p>
              )}
            </Field>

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
                  value={tagDraft}
                  onChange={(e) => setTagDraft(e.target.value)}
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
                {list.length} / {TAG_MAX}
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
          </div>

          <div className="space-y-5">
            <Field label="모델" hint={fromStudio ? '선택' : undefined}>
              <input
                value={modelValue}
                onChange={(e) => setModel(e.target.value.slice(0, MODEL_MAX))}
                placeholder="FLUX.1 dev"
                aria-label="모델"
                className="w-full rounded-sm border border-line-2 bg-surface px-3 py-2 text-sm text-ink outline-none transition placeholder:text-mute focus:border-ink-2"
              />
            </Field>

            <Field label="프롬프트" hint={fromStudio ? '선택' : undefined}>
              <textarea
                value={promptValue}
                onChange={(e) => setPrompt(e.target.value.slice(0, PROMPT_MAX))}
                rows={4}
                placeholder="이 그림을 만든 프롬프트"
                aria-label="프롬프트"
                className="w-full resize-y rounded-sm border border-line-2 bg-surface px-3 py-2.5 font-mono text-xs leading-relaxed text-ink outline-none transition placeholder:font-sans placeholder:text-sm placeholder:text-mute focus:border-ink-2"
              />
              <p className="mt-1 text-right font-mono text-xs tabular-nums text-mute">
                {promptValue.length} / {PROMPT_MAX}
              </p>

              {/* 적어 넣은 내용을 누가 보는지 */}
              <div className="mt-2 flex flex-wrap gap-2">
                {VISIBILITY.map((v) => (
                  <Chip
                    key={v.key}
                    selected={visibility === v.key}
                    onClick={() => setVisibility(v.key)}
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
            </Field>

            <div className="space-y-2 border-t border-line pt-5">
              <Button block disabled={blocked || busy || missing.length > 0} onClick={send}>
                {busy ? '올리는 중' : '출품하기'}
              </Button>

              {/* 무엇이 비었는지 말한다. 회색 버튼만 두면 왜 안 눌리는지 모른다 */}
              {missing.length > 0 && (
                <p className="text-center text-xs text-mute">
                  {missing.join(' · ')}을(를) 채우면 올릴 수 있습니다
                </p>
              )}

              {failed && <Failure error={failed} />}
            </div>
          </div>
        </div>
      </div>
    </UploadFlow>
  )
}

/** 올릴 그림. 두 경로가 같은 자리에 같은 크기로 건다 */
function Preview({
  src,
  width,
  height,
}: {
  src: string | undefined
  width: number | undefined
  height: number | undefined
}) {
  if (!src) return <div className="aspect-[4/5] animate-pulse rounded-sm bg-sunken" />
  return (
    <img
      src={src}
      alt="올릴 작품"
      width={width}
      height={height}
      style={width && height ? { aspectRatio: `${width} / ${height}` } : undefined}
      className="max-h-[70vh] w-full rounded-sm bg-sunken object-contain"
    />
  )
}

/* 왜 못 올렸는지. **서버가 이유를 코드로 준다** — 「잠시 후 다시」로 뭉개면
   10MB 를 넘긴 사람이 같은 파일을 계속 다시 올린다.
   `02_Backend/docs/api-specification.md` 1.3 작품 도메인 오류 */
const UPLOAD_FAILURE: Record<string, string> = {
  FILE_TOO_LARGE: '10MB 를 넘는 그림입니다',
  IMAGE_TOO_SMALL: '짧은 변이 1024px 보다 작습니다',
  UNSUPPORTED_IMAGE_TYPE: 'PNG · JPG · WEBP 만 올릴 수 있습니다',
  INVALID_IMAGE: '이미지를 읽지 못했습니다',
  DUPLICATE_CONTENT: '이미 올린 그림입니다',
  UPLOAD_EXPIRED: '올릴 수 있는 시간이 지났습니다. 다시 올려주세요',
  UPLOAD_OBJECT_NOT_FOUND: '그림이 저장소에 닿지 않았습니다. 다시 올려주세요',
  UPLOAD_DECLARATION_MISMATCH: '고른 파일과 올라간 파일이 다릅니다. 다시 올려주세요',
  // 재발급 경로에서만 나온다. 다시 눌렀는데 그 사이 상태가 바뀐 경우다
  UPLOAD_NOT_REFRESHABLE: '지금은 다시 올릴 수 없는 상태입니다. 내 작품에서 확인해주세요',
}

function Failure({ error }: { error: Error }) {
  const known = error instanceof ApiError ? UPLOAD_FAILURE[error.serverCode] : undefined
  return (
    <p role="alert" className="text-center text-sm text-accent">
      {known ?? '올리지 못했습니다. 잠시 후 다시 시도해주세요'}
    </p>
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
  help,
  children,
}: {
  label: string
  hint?: string
  /** 라벨 옆 물음표에 접어 둘 규칙. 칸 밑에 회색 줄로 깔지 않는다 */
  help?: React.ReactNode
  children: React.ReactNode
}) {
  return (
    <section>
      <h2 className="mb-2.5 flex items-center gap-2">
        <span className="text-xs uppercase text-ink-2">{label}</span>
        {hint && <span className="text-xs text-mute">{hint}</span>}
        {help && <Hint label={`${label} 설명`}>{help}</Hint>}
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
