/// <reference types="vitest/config" />
import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'

// 工会 H5 部署在 https://card.xxx.com/gh/，所以 base 为 /gh/（入口链接 /gh/{inviteCode}）
export default defineConfig({
  base: '/gh/',
  plugins: [vue()],
  server: {
    port: 5175,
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
