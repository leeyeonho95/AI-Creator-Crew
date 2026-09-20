import { create } from 'zustand'

/* 올리려고 고른 파일. 두 화면이 나눠 갖는다.
 *
 * ── 왜 스토어가 필요한가 ─────────────────────────────────
 *
 * 전에는 첫 화면에서 파일을 **바로 서버로 올리고** 돌려받은 `workId` 를
 * 주소에 달아 넘겼다. 실제 서버는 그렇게 안 받는다 — `POST /api/works` 가
 * 제목·프롬프트·모델·스타일까지 **한 번에** 받고 나서야 Presigned URL 을
 * 내준다. 그 값들은 두 번째 화면에서 입력된다.
 *
 * 그래서 파일은 두 번째 화면까지 **브라우저 안에서** 들고 간다.
 * 서버로 나가는 것은 「출품하기」를 누른 뒤 한 번뿐이다.
 *
 * ⚠ `File` 은 직렬화되지 않는다. 새로고침하면 사라지는 게 맞고, 두 번째
 *   화면은 그때 「올릴 그림이 없습니다」로 떨어져야 한다. 저장해 두려고
 *   sessionStorage 에 base64 로 넣으면 10MB 짜리가 문자열로 붙는다.
 */

export interface UploadDraft {
  file: File
  /** `URL.createObjectURL`. 버릴 때 반드시 revoke 한다 */
  previewUrl: string
  width: number
  height: number
}

interface DraftState {
  draft: UploadDraft | null
  set: (draft: UploadDraft) => void
  clear: () => void
}

export const useUploadDraft = create<DraftState>((set, get) => ({
  draft: null,
  set: (draft) => {
    // 새 것을 담기 전에 앞의 미리보기를 놓아준다. 안 하면 파일을 바꿀 때마다 샌다
    const old = get().draft
    if (old && old.previewUrl !== draft.previewUrl) URL.revokeObjectURL(old.previewUrl)
    set({ draft })
  },
  clear: () => {
    const old = get().draft
    if (old) URL.revokeObjectURL(old.previewUrl)
    set({ draft: null })
  },
}))
