/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { fileURLToPath, URL } from 'node:url'
import { rm } from 'node:fs/promises'
import { resolve } from 'node:path'

// BASE_PATH 는 Docker 빌드 인자로 들어온다.
//   dev  → /dev/   (https://j15a302.p.ssafy.io/dev/ 서브경로)
//   prod → /
// 이걸 반영하지 않으면 dev 배포가 흰 화면으로 뜬다. 06_Infra/README.md 참조.
//
// 여기서 잡은 base 는 Vite 가 import.meta.env.BASE_URL 로도 노출한다.
// 라우터의 basename 이 그 값을 쓴다. 둘 중 하나만 맞추면 라우팅이 깨진다.
const base = process.env.BASE_PATH ?? '/'

// 로컬 개발에서 실제 백엔드에 붙일 때만 쓴다.
// 평소에는 MSW 가 fetch 를 가로채므로 이 프록시까지 가지 않는다.
const apiTarget = process.env.DEV_API_TARGET ?? 'http://localhost:8080'

/**
 * 프로덕션 빌드에서 MSW 서비스 워커를 뺀다.
 *
 * **왜 필요한가.** 목을 켜는 코드(`startMocks`)는 `import.meta.env.DEV` 로 막혀 있어
 * 번들에서 사라지지만, `mockServiceWorker.js` 는 `public/` 에 있어 **그대로 복사된다.**
 * 실제로 배포본에 9,666바이트짜리가 올라가 있었다.
 *
 * 지금 당장 목이 돌지는 않는다 — 아무도 등록하지 않으니까. 문제는 **예전에 개발 서버에
 * 접속해 워커를 등록해 둔 브라우저**다. 서비스 워커는 탭을 닫아도 살아 있어서, 그 브라우저는
 * 배포본에서도 목 응답을 받는다. 파일이 404 가 되면 낡은 워커가 스스로 해제된다.
 *
 * `public/` 에서 지우지 않는 이유는 개발에 필요하기 때문이다. 개발 서버는 `public/` 을
 * 그대로 내주므로 이 플러그인의 영향을 받지 않는다.
 */
function dropMockServiceWorker() {
  return {
    name: 'drop-mock-service-worker',
    apply: 'build' as const,
    async closeBundle() {
      if (process.env.NODE_ENV === 'development') return
      // ESM 이라 __dirname 이 없다. 설정 파일 위치를 URL 로 푼다.
      const here = fileURLToPath(new URL('.', import.meta.url))
      await rm(resolve(here, 'dist/mockServiceWorker.js'), { force: true })
    },
  }
}

export default defineConfig({
  base,
  plugins: [react(), tailwindcss(), dropMockServiceWorker()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': { target: apiTarget, changeOrigin: true },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    css: false,
  },
})
