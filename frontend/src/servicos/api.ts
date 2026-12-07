/**
 * Cliente HTTP mínimo. Toda chamada tem tempo limite: a interface nunca fica presa esperando o servidor
 * (o Render free pode levar mais de 1 minuto para acordar — ver docs/fase1-viabilidade.md).
 * A autenticação e a fila offline serão acrescentadas nas Fases 3 e 5.
 */
export class ApiErro extends Error {
  readonly status: number
  readonly codigo: string

  constructor(status: number, codigo: string, mensagem: string) {
    super(mensagem)
    this.status = status
    this.codigo = codigo
  }
}

const LIMITE_PADRAO_MS = 15_000

export async function apiGet<T>(caminho: string, limiteMs = LIMITE_PADRAO_MS): Promise<T> {
  let resposta: Response
  try {
    resposta = await fetch(`/api${caminho}`, { signal: AbortSignal.timeout(limiteMs), cache: 'no-store' })
  } catch {
    throw new ApiErro(0, 'SEM_CONEXAO', 'Servidor indisponível no momento.')
  }
  if (!resposta.ok) throw new ApiErro(resposta.status, 'ERRO_HTTP', `Erro ${resposta.status}`)
  return (await resposta.json()) as T
}

/** Pergunta ao servidor se está de pé (rota pública, não acorda o banco). */
export async function servidorDisponivel(): Promise<boolean> {
  try {
    await apiGet<{ status: string }>('/saude', 8_000)
    return true
  } catch {
    return false
  }
}
