import path from 'node:path'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const backend = process.env.INVENTA_BACKEND ?? 'http://127.0.0.1:4810'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { '@': path.resolve(import.meta.dirname, './src') } },
  server: {
    proxy: {
      '/api': backend,
      '/t/': backend,
      '/ai-img': backend,
      '/.well-known': backend,
      '/auth/oidc': backend,
    },
  },
  build: { outDir: '../server/inventa/static', emptyOutDir: true, chunkSizeWarningLimit: 1000 },
})
