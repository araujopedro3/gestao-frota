/**
 * Cliente HTTP da API (docs/API.md, docs/SEGURANCA.md §1).
 *
 * - O token de acesso fica SÓ em memória (nunca em localStorage): um script injetado não o encontra guardado.
 * - O token de renovação é um cookie HttpOnly que o JavaScript nem consegue ler; o navegador o envia sozinho
 *   para /api/auth/renovar.
 * - Em 401, tenta renovar UMA vez e repete a chamada. Renovações simultâneas são unificadas: duas renovações
 *   paralelas com o mesmo cookie pareceriam, para o servidor, um token copiado (detecção de reuso).
 * - Toda chamada tem tempo limite: o Render free pode levar mais de 30 s para acordar.
 */
export class ApiErro extends Error {
  readonly status: number
  readonly codigo: string
  readonly campos: Record<string, string>

  constructor(status: number, codigo: string, mensagem: string, campos: Record<string, string> = {}) {
    super(mensagem)
    this.status = status
    this.codigo = codigo
    this.campos = campos
  }
}

const LIMITE_PADRAO_MS = 20_000

let tokenAcesso: string | null = null
let renovacaoEmAndamento: Promise<boolean> | null = null
let aoPerderSessao: (() => void) | null = null

export function definirToken(token: string | null): void {
  tokenAcesso = token
}

export function temToken(): boolean {
  return tokenAcesso !== null
}

/** Chamado quando a sessão acaba de vez (renovação recusada): a interface volta para a tela de entrada. */
export function aoExpirarSessao(callback: (() => void) | null): void {
  aoPerderSessao = callback
}

type Metodo = 'GET' | 'POST' | 'PATCH' | 'DELETE'

async function enviar(metodo: Metodo, caminho: string, corpo: unknown, limiteMs: number,
                      extras: Record<string, string> = {}): Promise<Response> {
  const cabecalhos: Record<string, string> = { ...extras }
  if (corpo !== undefined) cabecalhos['Content-Type'] = 'application/json'
  if (tokenAcesso) cabecalhos.Authorization = `Bearer ${tokenAcesso}`
  try {
    return await fetch(`/api${caminho}`, {
      method: metodo,
      headers: cabecalhos,
      body: corpo === undefined ? undefined : JSON.stringify(corpo),
      credentials: 'same-origin',
      cache: 'no-store',
      signal: AbortSignal.timeout(limiteMs),
    })
  } catch {
    throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão com o servidor. Verifique a internet e tente de novo.')
  }
}

async function erroDe(resposta: Response): Promise<ApiErro> {
  try {
    const p = (await resposta.json()) as { codigo?: string; detail?: string; campos?: Record<string, string> }
    return new ApiErro(resposta.status, p.codigo ?? 'ERRO_HTTP', p.detail ?? `Erro ${resposta.status}.`, p.campos)
  } catch {
    return new ApiErro(resposta.status, 'ERRO_HTTP', `O servidor respondeu com erro ${resposta.status}.`)
  }
}

/** Troca o cookie de renovação por um token de acesso novo. Devolve false se a sessão não vale mais. */
export function renovarSessao(): Promise<boolean> {
  if (!renovacaoEmAndamento) {
    const renovar = async () => {
      const r = await enviar('POST', '/auth/renovar', undefined, LIMITE_PADRAO_MS, { 'X-Frota-Csrf': '1' })
      if (!r.ok) {
        tokenAcesso = null
        return false
      }
      tokenAcesso = ((await r.json()) as { tokenAcesso: string }).tokenAcesso
      return true
    }
    renovacaoEmAndamento = (async () => {
      try {
        // Entre abas do mesmo navegador (que compartilham o cookie), uma trava do navegador põe as renovações
        // em fila. Onde não existe navigator.locks, a tolerância de 60 s do servidor cobre a disputa.
        return typeof navigator !== 'undefined' && navigator.locks
          ? await navigator.locks.request('frota-renovacao', renovar)
          : await renovar()
      } finally {
        renovacaoEmAndamento = null
      }
    })()
  }
  return renovacaoEmAndamento
}

async function responder(metodo: Metodo, caminho: string, corpo: unknown, limiteMs: number): Promise<Response> {
  let resposta = await enviar(metodo, caminho, corpo, limiteMs)
  if (resposta.status === 401 && !caminho.startsWith('/auth/')) {
    if (await renovarSessao()) {
      resposta = await enviar(metodo, caminho, corpo, limiteMs)
    } else {
      aoPerderSessao?.()
    }
  }
  if (!resposta.ok) throw await erroDe(resposta)
  return resposta
}

export async function api<T>(metodo: Metodo, caminho: string, corpo?: unknown,
                             limiteMs = LIMITE_PADRAO_MS): Promise<T> {
  const resposta = await responder(metodo, caminho, corpo, limiteMs)
  if (resposta.status === 204) return undefined as T
  return (await resposta.json()) as T
}

/**
 * Baixa um arquivo da API (ex.: planilha do painel) com a mesma sessão das outras chamadas e o salva com o nome
 * que o servidor deu. Um link comum não serviria: o token fica só em memória e não iria junto.
 */
export async function baixarArquivo(caminho: string, limiteMs = 60_000): Promise<void> {
  const resposta = await responder('GET', caminho, undefined, limiteMs)
  const nome = /filename="?([^";]+)"?/.exec(resposta.headers.get('Content-Disposition') ?? '')?.[1] ?? 'arquivo'
  const url = URL.createObjectURL(await resposta.blob())
  const a = document.createElement('a')
  a.href = url
  a.download = nome
  document.body.append(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 10_000)
}

/** Encerra a sessão no servidor (apaga o cookie) e esquece o token. */
export async function sairDaSessao(): Promise<void> {
  try {
    await enviar('POST', '/auth/sair', undefined, 8_000, { 'X-Frota-Csrf': '1' })
  } finally {
    tokenAcesso = null
  }
}

/** Pergunta ao servidor se está de pé (rota pública, não acorda o banco). */
export async function servidorDisponivel(): Promise<boolean> {
  try {
    await api<{ status: string }>('GET', '/saude', undefined, 8_000)
    return true
  } catch {
    return false
  }
}
