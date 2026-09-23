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

// 투표 화면과 갤러리 격자가 컨테이너를 잴 때 쓴다. jsdom 에는 구현이 없다.
class NoopResizeObserver {
  observe() {}
  unobserve() {}
  disconnect() {}
}

Object.defineProperty(globalThis, 'ResizeObserver', {
  writable: true,
  configurable: true,
  value: NoopResizeObserver,
})

/* jsdom 은 이미지를 디코드하지 않아 naturalWidth 가 늘 0 이고 onload 도 안 온다.
   업로드 규격 검사가 크기를 읽어야 해서, 파일명 `1280x1024.png` 에서 크기를 얻는
   스텁을 둔다. blob URL 에는 이름이 안 남으므로 만들 때 짝을 기억해뒀다 되읽는다. */
const objectUrls = new Map<string, string>()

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

class SizedImage {
  naturalWidth = 0
  naturalHeight = 0
  onload: (() => void) | null = null
  onerror: (() => void) | null = null

  set src(url: string) {
    const m = /(\d+)x(\d+)/.exec(objectUrls.get(url) ?? '')
    queueMicrotask(() => {
      if (!m) {
        this.onerror?.()
        return
      }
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
