import { afterEach, describe, expect, it, vi } from 'vitest'
import { saveImage } from '@/features/coach/lib/saveImage'

/* 그림 내려받기.
 *
 * **`<a download>` 하나로는 안 된다.** 그림은 오브젝트 스토리지에서 오므로
 * 오리진이 다르고, 다른 오리진에는 브라우저가 `download` 를 무시하고 새 탭으로
 * 열어버린다. 그래서 blob 으로 받아 같은 오리진으로 만든 뒤에 내려받는다.
 *
 * 여기서 지키는 것은 **두 갈래가 다 살아 있는가**다 — 받아지면 파일로,
 * 못 받으면 새 탭으로. 조용히 아무 일도 안 일어나는 경우가 없어야 한다.
 */

const REAL_FETCH = globalThis.fetch

afterEach(() => {
  globalThis.fetch = REAL_FETCH
  vi.restoreAllMocks()
})

describe('그림 저장', () => {
  it('받아지면 파일로 내려받는다', async () => {
    globalThis.fetch = vi.fn().mockResolvedValue({
      ok: true,
      blob: async () => new Blob(['x'], { type: 'image/webp' }),
    }) as unknown as typeof fetch

    /* jsdom 에는 둘 다 없다. 없는 채로 두면 실제 구현이 catch 로 떨어져
       「새 탭」 갈래만 검사하게 된다 */
    const created = vi.fn().mockReturnValue('blob:x')
    Object.assign(URL, { createObjectURL: created, revokeObjectURL: vi.fn() })

    let downloaded = ''
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
      this: HTMLAnchorElement,
    ) {
      downloaded = this.download
    })

    await expect(saveImage('https://cdn.example/x', 'aicc-1127')).resolves.toBe(true)

    /* 확장자는 **내용에서** 정한다. URL 끝을 믿으면 presigned 쿼리가 붙었을 때 틀린다 */
    expect(downloaded).toBe('aicc-1127.webp')
    expect(created).toHaveBeenCalled()
  })

  it('못 받으면 새 탭으로 연다 — 조용히 넘어가지 않는다', async () => {
    globalThis.fetch = vi.fn().mockRejectedValue(new Error('CORS')) as unknown as typeof fetch
    const open = vi.spyOn(window, 'open').mockReturnValue(null)

    await expect(saveImage('https://cdn.example/x', 'aicc-1127')).resolves.toBe(false)

    expect(open).toHaveBeenCalledWith('https://cdn.example/x', '_blank', 'noopener')
  })
})
