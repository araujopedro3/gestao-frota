import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// Em desenvolvimento, o Vite (5173) repassa /api ao Spring Boot (8080).
// Em produção não há proxy: o Spring Boot serve o build deste projeto e a API na mesma origem.
const backend = process.env.BACKEND_URL ?? 'http://127.0.0.1:8080'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: { port: 5173, strictPort: true, proxy: { '/api': backend } },
  preview: { port: 4173, strictPort: true, proxy: { '/api': backend } },
  test: { include: ['src/**/*.test.{ts,tsx}'] },
})
