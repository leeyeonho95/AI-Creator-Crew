/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { fileURLToPath, URL } from 'node:url'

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

export default defineConfig({
  base,
  plugins: [react(), tailwindcss()],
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
