/// <reference types="vitest/config" />
import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'

// 核销 H5 部署在 https://card.xxx.com/verify/，所以 base 为 /verify/
export default defineConfig({
  base: '/verify/',
  plugins: [vue()],
  server: {
    port: 5174,
    proxy: {
      // 本地开发：后端默认跑在 18080；可用 VITE_PROXY_TARGET 覆盖
      '/api': { target: process.env.VITE_PROXY_TARGET || 'http://localhost:18080', changeOrigin: true },
      '/files': { target: process.env.VITE_PROXY_TARGET || 'http://localhost:18080', changeOrigin: true },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    include: ['src/**/*.{spec,test}.ts'],
  },
})
