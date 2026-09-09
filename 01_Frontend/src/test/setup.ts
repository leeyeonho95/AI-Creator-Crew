import '@testing-library/jest-dom/vitest'

/* jsdom 에 없는 브라우저 API 를 채운다. */

// 무한 스크롤 센티널이 쓴다. jsdom 에는 구현이 없다.
class NoopIntersectionObserver {
  readonly root = null
  readonly rootMargin = ''
  readonly scrollMargin = ''
  readonly thresholds: ReadonlyArray<number> = []
  observe() {}
  unobserve() {}
  disconnect() {}
  takeRecords(): IntersectionObserverEntry[] {
    return []
  }
}

Object.defineProperty(globalThis, 'IntersectionObserver', {
  writable: true,
  configurable: true,
  value: NoopIntersectionObserver,
})

/* jsdom 은 이미지를 디코드하지 않아 naturalWidth 가 늘 0 이고 onload 도 안 온다.
   업로드 규격 검사가 크기를 읽어야 해서, 파일명 `1280x1024.png` 에서 크기를 얻는
   스텁을 둔다. blob URL 은 `URL.createObjectURL` 이 만든 것이라 이름이 안 남으므로
   테스트에서 만든 File 이름을 URL 에 심어두고 여기서 되읽는다. */
const objectUrls = new Map<string, string>()
const realCreate = URL.createObjectURL
Object.defineProperty(URL, 'createObjectURL', {
  writable: true,
  configurable: true,
  value: (obj: Blob) => {
    const url = `blob:mock/${objectUrls.size}`
    objectUrls.set(url, obj instanceof File ? obj.name : '')
    return url
  },
})
Object.defineProperty(URL, 'revokeObjectURL', {
  writable: true,
  configurable: true,
  value: () => {},
})
void realCreate

class SizedImage {
  naturalWidth = 0
  naturalHeight = 0
  onload: (() => void) | null = null
  onerror: (() => void) | null = null
  set src(url: string) {
    const m = /(\d+)x(\d+)/.exec(objectUrls.get(url) ?? '')
    queueMicrotask(() => {
      if (!m) return this.onerror?.()
      this.naturalWidth = Number(m[1])
      this.naturalHeight = Number(m[2])
      this.onload?.()
    })
  }
}

Object.defineProperty(globalThis, 'Image', {
  writable: true,
  configurable: true,
  value: SizedImage,
})
