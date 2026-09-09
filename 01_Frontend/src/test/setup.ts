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

// 투표 화면이 컨테이너를 잴 때 쓴다. jsdom 에는 구현이 없다.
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
