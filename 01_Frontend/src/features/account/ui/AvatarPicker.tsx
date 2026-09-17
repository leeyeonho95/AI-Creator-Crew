import { useRef, useState } from 'react'
import { Button } from '@/shared/ui/Button'
import { Avatar } from './Avatar'
import { ACCEPT_ATTR, checkImage } from '@/features/studio/model/imageCheck'
import { useRemoveProfileImage, useUploadProfileImage } from '../api/queries'

/* 프로필 사진 등록. SC-27
 *
 * **작품 규격을 대지 않는다.** 스튜디오 업로드는 짧은 변 1024px · 10MB 인데
 * 그건 겨루는 그림의 규격이다. 얼굴 사진에 그대로 대면 휴대폰으로 찍은 것이
 * 거의 다 거부된다. 여기서만 2MB · 짧은 변 128px 로 본다.
 *
 * **고르는 즉시 올린다.** 저장 버튼을 따로 두면 이 화면의 다른 항목(스위치·
 * 닉네임)과 규칙이 갈린다 — 저쪽은 누른 순간이 곧 의사표시다.
 *
 * 올라가는 동안 고른 사진을 먼저 보여준다. 서버 응답을 기다리며 옛 사진이
 * 그대로 있으면 안 먹힌 줄 안다.
 */

const MAX_BYTES = 2 * 1024 * 1024
const MIN_SIDE = 128

export function AvatarPicker({ src, name }: { src: string | null; name: string }) {
  const inputRef = useRef<HTMLInputElement>(null)
  const upload = useUploadProfileImage()
  const remove = useRemoveProfileImage()

  const [preview, setPreview] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const busy = upload.isPending || remove.isPending

  async function take(f: File | undefined) {
    // 같은 파일을 다시 고를 수 있어야 한다. 값을 안 비우면 onChange 가 안 온다
    if (inputRef.current) inputRef.current.value = ''
    if (!f) return

    setError(null)
    const checked = await checkImage(f, { maxBytes: MAX_BYTES, minSide: MIN_SIDE })
    if (!checked.ok) {
      if (checked.previewUrl) URL.revokeObjectURL(checked.previewUrl)
      setError(checked.reason)
      return
    }

    setPreview(checked.previewUrl)
    try {
      await upload.mutateAsync(f)
    } catch {
      setError('올리지 못했습니다. 다시 시도해주세요')
    } finally {
      // 서버 주소가 내려왔으므로 임시 주소는 버린다
      URL.revokeObjectURL(checked.previewUrl)
      setPreview(null)
    }
  }

  return (
    <div className="px-3 py-3">
      <div className="flex items-center gap-3">
        <Avatar src={preview ?? src} name={name} />

        <div className="min-w-0 flex-1">
          <p className="text-sm text-ink">사진</p>
          <p className="text-xs text-mute">PNG · JPG · WEBP · 2MB 까지</p>
        </div>

        <input
          ref={inputRef}
          type="file"
          accept={ACCEPT_ATTR}
          hidden
          aria-label="프로필 사진 고르기"
          onChange={(e) => void take(e.target.files?.[0])}
        />

        <div className="flex shrink-0 gap-2">
          <Button
            variant="ghost"
            size="sm"
            disabled={busy}
            onClick={() => inputRef.current?.click()}
          >
            {upload.isPending ? '올리는 중' : src ? '바꾸기' : '등록'}
          </Button>

          {/* 지우기는 사진이 있을 때만. 없는데 버튼이 서 있으면 뭘 지우는지 모른다 */}
          {src && (
            <Button
              variant="ghost"
              size="sm"
              disabled={busy}
              onClick={() => {
                setError(null)
                remove.mutate()
              }}
            >
              지우기
            </Button>
          )}
        </div>
      </div>

      {error && (
        <p role="alert" className="pt-2 text-xs text-accent">
          {error}
        </p>
      )}
    </div>
  )
}
