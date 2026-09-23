/* 업로드 규격 검사.
 *
 * **클라이언트에서 먼저 본다.** 10MB 를 다 올린 뒤에 「규격이 안 맞습니다」를
 * 보는 것과 고르자마자 아는 것은 체감이 전혀 다르다. 통과분만 올린다. SC-11
 *
 * 🟡 최소 해상도는 문서 두 개가 어긋나 있다.
 *    기능명세서 §8.5 SC-11 은 「짧은 변 1024 미만 거부」
 *    블록체인 스펙 v8 §5 는 「규격 검사를 없앤다」 (그래서 표시 면적 정규화를 넣었다)
 *    BE-협의사항 ★스튜디오 J 에서 **받는 쪽**을 권했다. 답이 오면 MIN_SIDE 만 고친다.
 */

export const MAX_BYTES = 10 * 1024 * 1024
export const MIN_SIDE = 1024
export const ACCEPT = ['image/png', 'image/jpeg', 'image/webp']
export const ACCEPT_ATTR = '.png,.jpg,.jpeg,.webp'

export interface Checked {
  ok: boolean
  reason: string | null
  width: number
  height: number
  previewUrl: string
}

/** 기준을 바꿔서 부를 수 있다. **프로필 사진에 작품 규격을 대면 안 된다** —
 *  짧은 변 1024px 을 요구하면 휴대폰으로 찍은 얼굴 사진이 거의 다 거부된다.
 *  안 넘기면 작품 규격 그대로다 */
export interface CheckLimits {
  maxBytes?: number
  minSide?: number
}

export async function checkImage(file: File, limits: CheckLimits = {}): Promise<Checked> {
  const maxBytes = limits.maxBytes ?? MAX_BYTES
  const minSide = limits.minSide ?? MIN_SIDE

  const fail = (reason: string): Checked => ({
    ok: false,
    reason,
    width: 0,
    height: 0,
    previewUrl: '',
  })

  if (!ACCEPT.includes(file.type)) return fail('PNG · JPG · WEBP 만 올릴 수 있습니다')
  if (file.size > maxBytes) {
    const mb = (maxBytes / 1024 / 1024).toFixed(0)
    return fail(`${(file.size / 1024 / 1024).toFixed(1)}MB 입니다. ${mb}MB 까지 됩니다`)
  }

  const previewUrl = URL.createObjectURL(file)
  const size = await readSize(previewUrl)
  if (!size) {
    URL.revokeObjectURL(previewUrl)
    return fail('이미지를 읽지 못했습니다')
  }

  const short = Math.min(size.width, size.height)
  if (short < minSide) {
    // 무엇이 문제인지 숫자로 말한다. 「규격 미달」만 쓰면 뭘 고쳐야 할지 모른다
    return {
      ok: false,
      reason: `짧은 변이 ${short}px 입니다. ${minSide}px 이상이어야 합니다`,
      ...size,
      previewUrl,
    }
  }

  return { ok: true, reason: null, ...size, previewUrl }
}

/** 깨진 파일이면 `onerror` 가 오지만, 디코드가 멈춰버리면 둘 다 안 온다.
 *  시한을 두지 않으면 「읽는 중」이 영원히 걸린다. */
const READ_TIMEOUT_MS = 5000

function readSize(url: string): Promise<{ width: number; height: number } | null> {
  return new Promise((resolve) => {
    const img = new Image()
    const timer = setTimeout(() => resolve(null), READ_TIMEOUT_MS)
    const done = (v: { width: number; height: number } | null) => {
      clearTimeout(timer)
      resolve(v)
    }
    img.onload = () => done({ width: img.naturalWidth, height: img.naturalHeight })
    img.onerror = () => done(null)
    img.src = url
  })
}
