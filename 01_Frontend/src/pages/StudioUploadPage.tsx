import { useRef, useState } from 'react'
import { useNavigate } from 'react-router'
import { Button } from '@/shared/ui/Button'
import { PATH } from '@/shared/config/routes'
import { StudioFlow } from '@/features/studio/ui/StudioFlow'
import { useUpload } from '@/features/studio/api/mutations'
import {
  ACCEPT_ATTR,
  checkImage,
  MAX_BYTES,
  MIN_SIDE,
  type Checked,
} from '@/features/studio/model/imageCheck'

/* SC-11 스튜디오 · 올리기.
 *
 * 다른 도구로 만든 이미지를 올린다. 스튜디오의 두 번째 탭이다.
 *
 * **한 번에 한 장만 받는다.** 여러 장을 받으면 다음 화면에서 스타일 확인과
 * 해시태그 입력을 장마다 반복하게 된다. 그 흐름이 지루해서 대충 넘기고,
 * 분류가 대충 되면 레이팅이 엉뚱한 스타일에 쌓인다. 만들기 탭도 호출당
 * 한 장이라 두 경로가 같은 리듬이 된다. §8.5
 */

export default function StudioUploadPage() {
  const navigate = useNavigate()
  const upload = useUpload()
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

  async function send() {
    if (!file || !checked?.ok) return
    const r = await upload.mutateAsync(file)
    // 만들기와 올리기가 분류 확인에서 합류한다
    navigate(`${PATH.STUDIO_REVIEW}?work=${r.workId}`)
  }

  return (
    <StudioFlow tabs>
      {/* 드롭존과 안내는 **좁아야 읽힌다.** 흐름 폭은 바깥이 정하고
          여기서만 다시 묶는다 — 1280px 짜리 드롭존은 과녁이 아니다 */}
      <div className="mx-auto max-w-2xl space-y-6">
        <input
          ref={inputRef}
          type="file"
          accept={ACCEPT_ATTR}
          hidden
          onChange={(e) => void take(e.target.files?.[0])}
        />

        {!checked ? (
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
              <Button block onClick={() => void send()} disabled={!checked.ok || upload.isPending}>
                {upload.isPending ? '올리는 중' : '올리기'}
              </Button>
              <Button variant="ghost" onClick={clear}>
                다시 고르기
              </Button>
            </div>

            {upload.isError && (
              <p role="alert" className="text-center text-sm text-accent">
                올리지 못했습니다. 잠시 후 다시 시도해주세요
              </p>
            )}
          </div>
        )}

        {/* 생성 정보의 신뢰도가 다르다는 걸 여기서 말해둔다.
          스튜디오에서 만든 것은 서버가 알고, 올린 것은 자진 신고다 */}
        <p className="text-center text-xs text-mute">
          올린 작품의 모델·프롬프트는 본인이 적는 값입니다.{' '}
          <a href={PATH.STUDIO} className="underline underline-offset-4">
            스튜디오에서 만들면
          </a>{' '}
          서버가 자동으로 기록합니다
        </p>
      </div>
    </StudioFlow>
  )
}
