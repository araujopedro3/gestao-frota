import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import type { Plugin } from 'vite'
import { defineConfig } from 'vitest/config'

/**
 * Gera o dist/sw.js a partir de sw/sw.js com a lista EXATA de arquivos deste build e uma versão derivada deles.
 * Build com o mesmo conteúdo gera a mesma versão (o celular não baixa tudo de novo à toa); qualquer mudança gera
 * outra versão, e o aplicativo mostra "Nova versão disponível".
 */
function servicoOffline(): Plugin {
  return {
    name: 'frota-service-worker',
    apply: 'build',
    generateBundle(_opcoes, pacote) {
      const doBuild = Object.keys(pacote).filter((f) => !f.endsWith('.map') && f !== 'index.html')
      const publicos = ['/icone.svg', '/icone-192.png', '/icone-512.png', '/icone-maskable-512.png', '/apple-touch-icon.png',
        '/manifest.webmanifest',
        // Fontes da identidade visual (10.5): no cache para o aplicativo manter a cara mesmo offline.
        ...['Inter-Regular', 'Inter-Medium', 'Inter-SemiBold', 'Inter-Bold', 'Sora-SemiBold'].map((f) => `/fontes/${f}.woff2`)]
      const arquivos = ['/', '/index.html', ...publicos, ...doBuild.map((f) => `/${f}`)]
      const versao = createHash('sha256').update(arquivos.join('\n'))
        .update(String((pacote['index.html'] as { source?: string } | undefined)?.source ?? '')).digest('hex').slice(0, 12)
      const modelo = readFileSync(new URL('./sw/sw.js', import.meta.url), 'utf8')
      this.emitFile({ type: 'asset', fileName: 'sw.js',
        source: modelo.replace('__VERSAO__', versao).replace('__ARQUIVOS__', JSON.stringify(arquivos)) })
    },
  }
}

// Em desenvolvimento, o Vite (5173) repassa /api ao Spring Boot (8080).
// Em produção não há proxy: o Spring Boot serve o build deste projeto e a API na mesma origem.
const backend = process.env.BACKEND_URL ?? 'http://127.0.0.1:8080'

export default defineConfig({
  plugins: [react(), tailwindcss(), servicoOffline()],
  server: { port: 5173, strictPort: true, proxy: { '/api': backend } },
  preview: { port: 4173, strictPort: true, proxy: { '/api': backend } },
  test: { include: ['src/**/*.test.{ts,tsx}'] },
})
