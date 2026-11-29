import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  // Même alias que tsconfig.json : « @/ » = racine du front (ex. @/lib/utils)
  resolve: { alias: { '@': fileURLToPath(new URL('./', import.meta.url)) } },
  server: {
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    proxy: { '/api': { target: 'http://localhost:8082', changeOrigin: true } },
  },
})