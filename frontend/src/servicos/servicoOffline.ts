/**
 * Registro do Service Worker (só no build de produção) e aviso de versão nova. Quando um build novo é publicado,
 * o navegador baixa e instala o sw.js novo, mas ele fica ESPERANDO: a troca só acontece quando a pessoa toca em
 * "Atualizar" (sem skipWaiting automático, D-021).
 */
type Ouvinte = (haVersaoNova: boolean) => void

let esperando: ServiceWorker | null = null
const ouvintes = new Set<Ouvinte>()

function avisar(sw: ServiceWorker | null) {
  esperando = sw
  ouvintes.forEach((o) => o(sw !== null))
}

export function registrarServicoOffline(): void {
  if (!('serviceWorker' in navigator)) return
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js').then((registro) => {
      // Só é "versão nova" se já havia uma controlando a página; na primeira instalação não há o que avisar.
      if (registro.waiting && navigator.serviceWorker.controller) avisar(registro.waiting)
      registro.addEventListener('updatefound', () => {
        const novo = registro.installing
        novo?.addEventListener('statechange', () => {
          if (novo.state === 'installed' && navigator.serviceWorker.controller) avisar(novo)
        })
      })
      // Confere de hora em hora se saiu versão nova (para quem deixa o aplicativo aberto o dia todo).
      setInterval(() => void registro.update().catch(() => undefined), 60 * 60_000)
    }).catch(() => undefined)

    let recarregando = false
    navigator.serviceWorker.addEventListener('controllerchange', () => {
      if (recarregando) return
      recarregando = true
      window.location.reload()
    })
  })
}

export function aoMudarVersao(ouvinte: Ouvinte): () => void {
  ouvintes.add(ouvinte)
  ouvinte(esperando !== null)
  return () => { ouvintes.delete(ouvinte) }
}

export function atualizarAgora(): void {
  esperando?.postMessage('ATUALIZAR')
}
