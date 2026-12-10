/* Service Worker do Gestão de Frota (docs/DECISOES.md D-021). Escrito à mão; o build troca as duas marcas abaixo
 * pela versão e pela lista de arquivos daquele build (plugin em vite.config.ts).
 *
 * - Abrir sem internet: a "casca" do aplicativo (HTML, JS, CSS, ícone) fica guardada por versão.
 * - /api NUNCA passa pelo cache: dados vêm do servidor ou do banco local (IndexedDB), não daqui.
 * - Versão nova não assume sozinha (sem skipWaiting automático): uma troca no meio de um lançamento poderia
 *   misturar código velho e novo. O aplicativo mostra "Nova versão disponível" e a pessoa escolhe a hora.
 */
const VERSAO = '__VERSAO__'
const ARQUIVOS = __ARQUIVOS__
const CACHE = `frota-${VERSAO}`
const ESPERA_DA_REDE_MS = 3000

self.addEventListener('install', (evento) => {
  evento.waitUntil(caches.open(CACHE).then((c) => c.addAll(ARQUIVOS)))
})

self.addEventListener('activate', (evento) => {
  evento.waitUntil((async () => {
    const nomes = await caches.keys()
    await Promise.all(nomes.filter((n) => n.startsWith('frota-') && n !== CACHE).map((n) => caches.delete(n)))
    await self.clients.claim()
  })())
})

self.addEventListener('message', (evento) => {
  if (evento.data === 'ATUALIZAR') self.skipWaiting()
})

self.addEventListener('fetch', (evento) => {
  const pedido = evento.request
  const url = new URL(pedido.url)
  if (pedido.method !== 'GET' || url.origin !== self.location.origin || url.pathname.startsWith('/api/')) return

  // Páginas estáticas públicas (ex.: política de privacidade, exigida pelo Google): sempre da rede. Se o servidor
  // demorasse, a regra abaixo abriria o aplicativo no lugar da página.
  if (url.pathname === '/privacidade.html' || url.pathname === '/privacidade.css') return

  if (pedido.mode === 'navigate') {
    // Rede primeiro, mas por pouco tempo: o servidor gratuito pode estar dormindo, e o motorista não pode ficar
    // olhando para uma tela branca. Sem resposta em 3 s (ou sem internet), abre a cópia guardada.
    evento.respondWith((async () => {
      const guardado = await caches.match('/index.html', { cacheName: CACHE })
      const rede = fetch(pedido).catch(() => null) // sem rede: null, e fica o guardado
      const resposta = guardado
        ? await Promise.race([rede, new Promise((ok) => setTimeout(() => ok(null), ESPERA_DA_REDE_MS))])
        : await rede
      if (resposta && resposta.ok) return resposta
      return guardado ?? resposta ?? Response.error()
    })())
    return
  }

  // Arquivos do build têm o conteúdo no nome (index-4qvTk76S.js): o guardado nunca fica velho.
  evento.respondWith((async () => {
    const guardado = await caches.match(pedido, { cacheName: CACHE })
    return guardado ?? fetch(pedido)
  })())
})

// ------------------------------------------------------------------ notificações (etapa 10.7, D-056)
// A mensagem chega cifrada; o navegador decifra e entrega {titulo, corpo, url, tag}. O iPhone exige mostrar uma
// notificação para cada push. A etiqueta (tag) faz um reenvio substituir a anterior em vez de duplicar.
self.addEventListener('push', (evento) => {
  let dados = {}
  try {
    dados = evento.data ? evento.data.json() : {}
  } catch {
    dados = {}
  }
  evento.waitUntil(self.registration.showNotification(dados.titulo || 'Gestão de Frota', {
    body: dados.corpo || '',
    tag: dados.tag,
    icon: '/icone-192.png',
    data: { url: dados.url || '/' },
  }))
})

// Toque na notificação: abre (ou traz para frente) o aplicativo na viagem. Só caminhos do próprio aplicativo.
self.addEventListener('notificationclick', (evento) => {
  evento.notification.close()
  const destino = new URL(evento.notification.data?.url || '/', self.location.origin)
  if (destino.origin !== self.location.origin) return
  evento.waitUntil((async () => {
    const janelas = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    for (const janela of janelas) {
      if ('focus' in janela) {
        await janela.focus()
        if ('navigate' in janela) await janela.navigate(destino.href).catch(() => undefined)
        return
      }
    }
    await self.clients.openWindow(destino.href)
  })())
})
