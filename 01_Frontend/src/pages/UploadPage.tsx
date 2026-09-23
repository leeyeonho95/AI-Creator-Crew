import { useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { ErrorState } from '@/shared/ui/ErrorState'
import { PATH } from '@/shared/config/routes'
import { UploadFlow } from '@/features/studio/ui/UploadFlow'
import { useQueryClient } from '@tanstack/react-query'
import {
  draftClassificationKey,
  fetchDraftClassification,
  useCreations,
} from '@/features/studio/api/mutations'
import { useUploadDraft } from '@/features/studio/model/uploadDraft'
import {
  ACCEPT_ATTR,
  checkImage,
  MAX_BYTES,
  MIN_SIDE,
  type Checked,
} from '@/features/studio/model/imageCheck'

/* SC-11 업로드 · 무엇을 올릴지.
 *
 * **작품이 리그에 들어오는 창구다.** 들어오는 길은 둘이고 여기서 합류한다.
 *
 *   파일       다른 도구로 만든 그림을 끌어다 놓는다
 *   스튜디오   거기서 만들고 「올리기」를 누르면 `?work=` 를 달고 넘어온다
 *
 * 둘 다 다음 걸음은 분류 확인이다.
 *
 * ── 스튜디오에서 온 경우 ──────────────────────────────────
 *
 * **파일을 다시 고르게 하지 않는다.** 그 그림은 이미 서버에 있다 —
 * 만들 때 서버가 만들어서 보관함에 넣어뒀다. 여기서는 그걸 꺼내 보여주고
 * 「올리기」만 받는다. 드롭존을 띄우면 방금 만든 그림을 내려받아 다시
 * 올리라는 말이 된다.
 *
 * **한 번에 한 장만 받는다.** 여러 장을 받으면 다음 화면에서 스타일 확인과
 * 해시태그 입력을 장마다 반복하게 된다. 그 흐름이 지루해서 대충 넘기고,
 * 분류가 대충 되면 레이팅이 엉뚱한 스타일에 쌓인다. 스튜디오도 호출당
 * 한 장이라 두 경로가 같은 리듬이 된다. §8.5
 *
 * ── 여기서는 아무것도 안 올린다 ───────────────────────────
 *
 * 전에는 고른 즉시 서버로 보내고(`POST /studio/upload`) 돌려받은 `workId` 를
 * 다음 화면에 넘겼다. **실제 서버는 그렇게 안 받는다** — `POST /api/works` 가
 * 제목·프롬프트·모델·스타일까지 한 번에 받고 나서야 Presigned URL 을 준다.
 * 그 값들은 다음 화면에서 입력되므로 파일은 브라우저 안에서 들고 간다.
 * 서버로 나가는 것은 「출품하기」를 누른 뒤 한 번뿐이다.
 */

export default function UploadPage() {
  const [params] = useSearchParams()
  const handedOver = params.get('work')

  return (
    <UploadFlow>
      <div className="mx-auto max-w-2xl space-y-6">
        {handedOver ? <FromStudio workId={handedOver} /> : <FromFile />}

        {/* 생성 정보의 신뢰도가 다르다는 걸 여기서 말해둔다.
            스튜디오에서 만든 것은 서버가 알고, 올린 것은 자진 신고다 */}
        <p className="text-center text-xs text-mute">
          올린 작품의 모델·프롬프트는 본인이 적는 값입니다.{' '}
          <Link to={PATH.STUDIO} className="underline underline-offset-4">
            스튜디오에서 만들면
          </Link>{' '}
          서버가 자동으로 기록합니다
        </p>
      </div>
    </UploadFlow>
  )
}

/** 스튜디오에서 넘어온 그림.
 *
 *  **올릴 것이 이미 정해져 있다.** 고르는 화면이 아니라 확인하는 화면이다. */
function FromStudio({ workId }: { workId: string }) {
  const navigate = useNavigate()
  const creations = useCreations()

  if (creations.isPending) {
    return <div className="h-64 animate-pulse rounded-sm bg-sunken" />
  }

  if (creations.isError) {
    return (
      <ErrorState
        title="보관함을 불러오지 못했습니다"
        hint="잠시 뒤에 다시 시도하거나 파일로 올려주세요"
        onRetry={() => void creations.refetch()}
      />
    )
  }

  const item = creations.data?.find((c) => c.workId === workId)

  /* 보관함에서 사라졌거나 주소를 직접 친 경우. 막다른 길로 두지 않고
     파일 고르기로 떨어뜨린다 */
  if (!item) {
    return (
      <div className="space-y-4">
        <p className="rounded-sm border border-line-2 bg-sunken px-4 py-3 text-sm text-ink-2">
          스튜디오에서 넘어온 그림을 찾지 못했습니다. 파일로 올리거나 스튜디오에서 다시 골라주세요
        </p>
        <FromFile />
      </div>
    )
  }

  return (
    <div className="space-y-4">
      <div className="flex gap-5 rounded-sm border border-line bg-surface p-4">
        <img
          src={item.mediumUrl}
          alt="올릴 그림"
          width={item.width}
          height={item.height}
          className="size-32 shrink-0 rounded-sm bg-sunken object-contain"
        />

        <div className="min-w-0 flex-1">
          <p className="text-xs uppercase text-ink-2">스튜디오에서 만든 그림</p>
          {/* 프롬프트가 곧 이 그림의 이름이다. 파일 경로 같은 건 없다 */}
          <p className="mt-1.5 line-clamp-3 text-sm leading-relaxed text-ink">{item.prompt}</p>
          <dl className="mt-2 space-y-1 font-mono text-xs text-mute">
            <div>{item.modelName}</div>
            <div>
              {item.width} × {item.height}
            </div>
          </dl>
        </div>
      </div>

      <div className="flex gap-2">
        <Button block onClick={() => navigate(`${PATH.UPLOAD_REVIEW}?work=${item.workId}`)}>
          올리기
        </Button>
        <Link to={PATH.STUDIO}>
          <Button variant="ghost">스튜디오로</Button>
        </Link>
      </div>
    </div>
  )
}

/** 파일을 끌어다 놓거나 골라서 올린다 */
function FromFile() {
  const navigate = useNavigate()
  const keep = useUploadDraft((s) => s.set)
  const queryClient = useQueryClient()
  const inputRef = useRef<HTMLInputElement>(null)

  const [file, setFile] = useState<File | null>(null)
  const [checked, setChecked] = useState<Checked | null>(null)
  const [over, setOver] = useState(false)

  async function take(f: File | undefined) {
    if (!f) return
    setFile(f)
    setChecked(null)
    setChecked(await checkImage(f))
  }

  function clear() {
    if (checked?.previewUrl) URL.revokeObjectURL(checked.previewUrl)
    setFile(null)
    setChecked(null)
    if (inputRef.current) inputRef.current.value = ''
  }

  function next() {
    if (!file || !checked?.ok || !checked.previewUrl) return

    /* **여기서 분류를 시작한다.** 기다리지는 않는다.
     *
     * 모델이 1~3초 걸리므로 붙들고 있으면 버튼이 먹통처럼 보인다. 미리 걸어두고
     * 바로 넘어가면, 다음 화면이 도착할 즈음에는 대개 끝나 있다. 아직이면 그
     * 화면이 「분류하는 중」을 띄운다.
     *
     * 확인 화면의 `useDraftClassification` 이 **같은 키**를 읽는다. 이미 도는
     * 요청이 있으면 react-query 가 그걸 공유하므로 두 번 부르지 않는다.
     *
     * 등록은 **여기서 하지 않는다.** 작품 행은 다음 화면이 나머지를 채운 뒤
     * presigned 3단계로 한 번에 만든다. */
    void queryClient.prefetchQuery({
      queryKey: draftClassificationKey(file),
      queryFn: () => fetchDraftClassification(file),
      staleTime: Infinity,
      retry: false,
    })

    keep({
      file,
      previewUrl: checked.previewUrl,
      width: checked.width ?? 0,
      height: checked.height ?? 0,
    })
    navigate(PATH.UPLOAD_REVIEW)
  }

  return (
    <>
      <input
        ref={inputRef}
        type="file"
        accept={ACCEPT_ATTR}
        hidden
        onChange={(e) => void take(e.target.files?.[0])}
      />

      {!checked ? (
        /* 드롭존은 **좁아야 읽힌다.** 흐름 폭은 바깥이 정하고 여기서만 다시
           묶는다 — 1280px 짜리 드롭존은 과녁이 아니다 */
        <div
          onDragOver={(e) => {
            e.preventDefault()
            setOver(true)
          }}
          onDragLeave={() => setOver(false)}
          onDrop={(e) => {
            e.preventDefault()
            setOver(false)
            void take(e.dataTransfer.files[0])
          }}
          className={[
            'flex min-h-[26rem] flex-col items-center justify-center gap-3 rounded-sm border-2 border-dashed px-6 py-20 text-center transition',
            over ? 'border-accent bg-accent-soft/20' : 'border-line-2 bg-surface',
          ].join(' ')}
        >
          <p className="text-ink">{file ? '읽는 중' : '여기에 그림을 끌어다 놓으세요'}</p>
          <Button variant="ghost" size="sm" onClick={() => inputRef.current?.click()}>
            파일 고르기
          </Button>
          <p className="mt-1 text-xs text-mute">
            PNG · JPG · WEBP · 짧은 변 {MIN_SIDE}px 이상 · {MAX_BYTES / 1024 / 1024}MB 이하
          </p>
        </div>
      ) : (
        <div className="space-y-4">
          <div className="flex gap-5 rounded-sm border border-line bg-surface p-4">
            {checked.previewUrl && (
              <img
                src={checked.previewUrl}
                alt="올릴 그림 미리보기"
                className="size-32 shrink-0 rounded-sm bg-sunken object-contain"
              />
            )}

            <div className="min-w-0 flex-1">
              <p className="truncate text-sm text-ink">{file?.name}</p>
              <dl className="mt-2 space-y-1 font-mono text-xs text-mute">
                <div>
                  {checked.width} × {checked.height}
                </div>
                <div>{((file?.size ?? 0) / 1024 / 1024).toFixed(1)} MB</div>
              </dl>

              {checked.ok ? (
                <p className="mt-3 text-xs text-ok">규격을 만족합니다</p>
              ) : (
                <p className="mt-3 text-sm text-accent">{checked.reason}</p>
              )}
            </div>
          </div>

          <div className="flex gap-2">
            <Button block onClick={next} disabled={!checked.ok}>
              올리기
            </Button>
            <Button variant="ghost" onClick={clear}>
              다시 고르기
            </Button>
          </div>
        </div>
      )}
    </>
  )
}
