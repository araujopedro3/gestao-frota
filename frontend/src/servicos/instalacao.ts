/**
 * Instalação do aplicativo na tela inicial (Fase 9).
 *
 * - Android/computador (Chrome, Edge, Samsung): o navegador oferece o evento "beforeinstallprompt". Ele chega cedo,
 *   antes de qualquer tela montar; por isso é capturado em main.tsx e guardado aqui até a pessoa tocar no botão.
 * - iPhone: o Safari não tem esse evento. A única forma é Compartilhar → "Adicionar à Tela de Início"; o aplicativo
 *   mostra esses passos. Instalado, o iOS deixa de apagar os dados locais por falta de uso (LIMITACOES.md).
 */
import { plataformaDe } from './aparelho.ts'

interface PedidoDeInstalacao extends Event {
  prompt(): Promise<void>
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>
}

export type Situacao = 'INSTALADO' | 'PODE_INSTALAR' | 'IPHONE_SEM_INSTALAR' | 'NADA_A_FAZER'

const CHAVE_DISPENSA = 'frota.instalacao.dispensadaAte'
const DIAS_DISPENSA = 30

let pedido: PedidoDeInstalacao | null = null
const ouvintes = new Set<() => void>()
const avisar = () => ouvintes.forEach((o) => o())

/** Chamado uma vez em main.tsx. */
export function capturarConviteDeInstalacao(): void {
  window.addEventListener('beforeinstallprompt', (e) => {
    e.preventDefault() // o aplicativo mostra o próprio botão, na hora certa
    pedido = e as PedidoDeInstalacao
    avisar()
  })
  window.addEventListener('appinstalled', () => {
    pedido = null
    avisar()
  })
}

export function aoMudarInstalacao(o: () => void): () => void {
  ouvintes.add(o)
  return () => ouvintes.delete(o)
}

/** Abre a janela de instalação do navegador. Devolve true se a pessoa aceitou. */
export async function instalar(): Promise<boolean> {
  if (!pedido) return false
  const p = pedido
  pedido = null
  await p.prompt()
  const { outcome } = await p.userChoice
  avisar()
  return outcome === 'accepted'
}

export function estaInstalado(): boolean {
  const iosInstalado = (navigator as Navigator & { standalone?: boolean }).standalone === true
  return iosInstalado || window.matchMedia?.('(display-mode: standalone)').matches === true
}

/** Regra pura (testada): o que oferecer a esta pessoa agora. */
export function situacaoDeInstalacao(e: { instalado: boolean; temPedido: boolean; userAgent: string }): Situacao {
  if (e.instalado) return 'INSTALADO'
  if (e.temPedido) return 'PODE_INSTALAR'
  if (plataformaDe(e.userAgent) === 'IOS') return 'IPHONE_SEM_INSTALAR'
  return 'NADA_A_FAZER'
}

export function situacaoAtual(): Situacao {
  return situacaoDeInstalacao({ instalado: estaInstalado(), temPedido: pedido !== null, userAgent: navigator.userAgent })
}

/** "Agora não" esconde o convite da casca por 30 dias. Em "Minha conta" ele continua disponível. */
export function conviteDispensado(agora = Date.now(), armazenamento: Storage = localStorage): boolean {
  const ate = Number(armazenamento.getItem(CHAVE_DISPENSA) ?? 0)
  return agora < ate
}

export function dispensarConvite(agora = Date.now(), armazenamento: Storage = localStorage): void {
  armazenamento.setItem(CHAVE_DISPENSA, String(agora + DIAS_DISPENSA * 24 * 60 * 60_000))
}

/** Espaço deste aparelho: se o navegador prometeu não apagar os dados e quanto está em uso. */
export interface Armazenamento { persistente: boolean | null; usadoBytes: number | null; cotaBytes: number | null }

export async function armazenamentoLocal(): Promise<Armazenamento> {
  const s = navigator.storage
  const persistente = s?.persisted ? await s.persisted().catch(() => null) : null
  const estimativa = s?.estimate ? await s.estimate().catch(() => null) : null
  return { persistente, usadoBytes: estimativa?.usage ?? null, cotaBytes: estimativa?.quota ?? null }
}

/** Pede de novo ao navegador para não apagar os dados (o login já pede; aqui é o botão "Proteger"). */
export async function pedirPersistencia(): Promise<boolean> {
  return (await navigator.storage?.persist?.().catch(() => false)) ?? false
}

export function formatarBytes(bytes: number): string {
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1).replace('.', ',')} MB`
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(1).replace('.', ',')} GB`
}
