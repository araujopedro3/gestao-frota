/**
 * Notificações deste aparelho (etapa 10.7, D-056): Web Push gratuito, com as chaves VAPID do servidor.
 *
 * - iPhone: só funciona com o aplicativo instalado na tela de início (iOS 16.4 ou mais novo). Aberto no Safari,
 *   o navegador nem oferece o recurso.
 * - A permissão é pedida no toque do botão (o iPhone recusa se for pedida sozinha).
 * - Ao sair da conta, este aparelho deixa de receber: num celular dividido, a próxima pessoa não recebe os avisos
 *   da anterior.
 */
import { api } from './api.ts'
import { plataformaDe } from './aparelho.ts'
import { estaInstalado } from './instalacao.ts'

export type EstadoNotificacoes =
  | 'SEM_SUPORTE' | 'INSTALAR_PRIMEIRO' | 'DESLIGADAS_NO_SERVIDOR' | 'BLOQUEADAS' | 'INATIVAS' | 'ATIVAS'

/** Regra pura (testada): o que dizer a esta pessoa, antes de consultar o servidor. */
export function estadoDoNavegador(e: { suporta: boolean; userAgent: string; instalado: boolean; permissao: string }):
  EstadoNotificacoes | null {
  if (plataformaDe(e.userAgent) === 'IOS' && !e.instalado) return 'INSTALAR_PRIMEIRO'
  if (!e.suporta) return 'SEM_SUPORTE'
  if (e.permissao === 'denied') return 'BLOQUEADAS'
  return null
}

function suporta(): boolean {
  return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
}

async function inscricaoAtual(): Promise<PushSubscription | null> {
  if (!suporta()) return null
  const registro = await navigator.serviceWorker.getRegistration()
  return (await registro?.pushManager.getSubscription()) ?? null
}

export async function estadoNotificacoes(): Promise<EstadoNotificacoes> {
  const doNavegador = estadoDoNavegador({ suporta: suporta(), userAgent: navigator.userAgent,
    instalado: estaInstalado(), permissao: 'Notification' in window ? Notification.permission : 'default' })
  if (doNavegador) return doNavegador
  const { chavePublica } = await api<{ chavePublica: string | null }>('GET', '/notificacoes/chave')
  if (!chavePublica) return 'DESLIGADAS_NO_SERVIDOR'
  const inscricao = await inscricaoAtual()
  if (!inscricao) return 'INATIVAS'
  const { ativo } = await api<{ ativo: boolean }>('GET',
    `/notificacoes/inscricao?endpoint=${encodeURIComponent(inscricao.endpoint)}`)
  return ativo ? 'ATIVAS' : 'INATIVAS'
}

/** Chamar DIRETO no toque do botão: o pedido de permissão vem primeiro, antes de qualquer espera. */
export async function ativarNotificacoes(): Promise<void> {
  const permissao = await Notification.requestPermission()
  if (permissao !== 'granted') {
    throw new Error('As notificações foram recusadas. Para ativar depois, libere nas configurações do aparelho.')
  }
  const { chavePublica } = await api<{ chavePublica: string | null }>('GET', '/notificacoes/chave')
  if (!chavePublica) throw new Error('As notificações ainda não foram configuradas no servidor.')
  const registro = await navigator.serviceWorker.ready
  let inscricao = await registro.pushManager.getSubscription()
  const chave = deBase64Url(chavePublica)
  if (inscricao && !mesmaChave(inscricao.options.applicationServerKey, chave)) {
    // O servidor trocou as chaves: a inscrição antiga não serve mais.
    await inscricao.unsubscribe()
    inscricao = null
  }
  inscricao ??= await registro.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: chave })
  await api('POST', '/notificacoes/inscricao', inscricao.toJSON())
}

export async function desativarNotificacoes(): Promise<void> {
  const inscricao = await inscricaoAtual()
  if (!inscricao) return
  await api('POST', '/notificacoes/inscricao/cancelar', { endpoint: inscricao.endpoint })
  await inscricao.unsubscribe()
}

/** Ao sair da conta: tenta avisar o servidor e desfaz a inscrição. Sem internet, ao menos o aparelho para. */
export async function esquecerNotificacoesAoSair(): Promise<void> {
  const inscricao = await inscricaoAtual().catch(() => null)
  if (!inscricao) return
  await api('POST', '/notificacoes/inscricao/cancelar', { endpoint: inscricao.endpoint }, 8_000).catch(() => undefined)
  await inscricao.unsubscribe().catch(() => false)
}

export function deBase64Url(texto: string): Uint8Array<ArrayBuffer> {
  const b64 = texto.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (texto.length % 4)) % 4)
  const bin = atob(b64)
  const bytes = new Uint8Array(bin.length)
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i)
  return bytes
}

function mesmaChave(atual: ArrayBuffer | null, nova: Uint8Array): boolean {
  if (!atual) return false
  const a = new Uint8Array(atual)
  return a.length === nova.length && a.every((b, i) => b === nova[i])
}
