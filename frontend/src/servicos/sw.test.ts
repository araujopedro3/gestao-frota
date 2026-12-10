import { describe, expect, it, vi } from 'vitest'
import fonteDoSw from '../../sw/sw.js?raw'

/**
 * O service worker de verdade (sw/sw.js), carregado com um "self" falso: confere a chegada do push e o toque na
 * notificação (10.7, D-056), que não dá para exercitar num navegador sem tela.
 */
const ORIGEM = 'https://frota.exemplo'
type Ouvinte = (e: unknown) => void

function carregar(janelas: { focus: () => Promise<unknown>; navigate?: (u: string) => Promise<unknown> }[] = []) {
  const ouvintes = new Map<string, Ouvinte>()
  const self = {
    location: { origin: ORIGEM },
    addEventListener: (tipo: string, f: Ouvinte) => ouvintes.set(tipo, f),
    skipWaiting: vi.fn(),
    clients: { matchAll: vi.fn(async () => janelas), openWindow: vi.fn(async () => null), claim: vi.fn() },
    registration: { showNotification: vi.fn(async () => undefined) },
  }
  const codigo = fonteDoSw.replace('__VERSAO__', 'teste').replace('__ARQUIVOS__', '[]')
  // Sem rede e sem nada guardado: a navegação não sai deste teste.
  new Function('self', 'caches', 'fetch', codigo)(self, { match: async () => undefined },
    async () => { throw new Error('sem rede no teste') })
  const disparar = async (tipo: string, dados: Record<string, unknown>) => {
    const esperas: Promise<unknown>[] = []
    ouvintes.get(tipo)?.({ ...dados, waitUntil: (p: Promise<unknown>) => esperas.push(p) })
    await Promise.all(esperas)
  }
  return { self, disparar }
}

const push = (corpo: string | null) => ({ data: corpo === null ? null : { json: () => JSON.parse(corpo) } })
const notificacao = (url?: string) => ({ notification: { close: vi.fn(), data: url === undefined ? undefined : { url } } })

describe('service worker: notificações (10.7)', () => {
  it('o push vira notificação com título, texto, etiqueta e o caminho da viagem', async () => {
    const { self, disparar } = carregar()
    await disparar('push', push(JSON.stringify({ titulo: 'Nova viagem para você', corpo: 'Cascavel/PR → Curitiba/PR',
      url: '/minhas-viagens/v1', tag: 'viagem-v1' })))
    expect(self.registration.showNotification).toHaveBeenCalledWith('Nova viagem para você', {
      body: 'Cascavel/PR → Curitiba/PR', tag: 'viagem-v1', icon: '/icone-192.png', data: { url: '/minhas-viagens/v1' },
    })
  })

  it('push vazio ou estragado ainda mostra uma notificação (o iPhone exige) que abre o início', async () => {
    const { self, disparar } = carregar()
    await disparar('push', push(null))
    await disparar('push', { data: { json: () => { throw new Error('não é JSON') } } })
    expect(self.registration.showNotification).toHaveBeenCalledTimes(2)
    expect(self.registration.showNotification).toHaveBeenLastCalledWith('Gestão de Frota',
      expect.objectContaining({ body: '', data: { url: '/' } }))
  })

  it('toque com o aplicativo aberto: traz a janela para frente e vai para a viagem', async () => {
    const janela = { focus: vi.fn(async () => undefined), navigate: vi.fn(async () => undefined) }
    const { self, disparar } = carregar([janela])
    const n = notificacao('/viagens/v9')
    await disparar('notificationclick', n)
    expect(n.notification.close).toHaveBeenCalled()
    expect(janela.focus).toHaveBeenCalled()
    expect(janela.navigate).toHaveBeenCalledWith(`${ORIGEM}/viagens/v9`)
    expect(self.clients.openWindow).not.toHaveBeenCalled()
  })

  it('toque com o aplicativo fechado: abre uma janela na viagem', async () => {
    const { self, disparar } = carregar([])
    await disparar('notificationclick', notificacao('/minhas-viagens/v1'))
    expect(self.clients.openWindow).toHaveBeenCalledWith(`${ORIGEM}/minhas-viagens/v1`)
  })

  it('sem caminho, abre o início; endereço de outro site é ignorado', async () => {
    const { self, disparar } = carregar([])
    await disparar('notificationclick', notificacao())
    expect(self.clients.openWindow).toHaveBeenLastCalledWith(`${ORIGEM}/`)
    await disparar('notificationclick', notificacao('https://golpe.exemplo/entrar'))
    expect(self.clients.openWindow).toHaveBeenCalledTimes(1)
  })
})

describe('service worker: navegação', () => {
  it('a política de privacidade vem sempre da rede, nunca vira a tela do aplicativo', async () => {
    const { disparar } = carregar()
    const respondeu = vi.fn()
    await disparar('fetch', { request: { method: 'GET', mode: 'navigate', url: `${ORIGEM}/privacidade.html` }, respondWith: respondeu })
    expect(respondeu).not.toHaveBeenCalled()
    await disparar('fetch', { request: { method: 'GET', mode: 'navigate', url: `${ORIGEM}/viagens/v1` }, respondWith: respondeu })
    expect(respondeu).toHaveBeenCalledTimes(1)
  })
})
