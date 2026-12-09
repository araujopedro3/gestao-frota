import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { aoExpirarSessao, api, ApiErro, definirDono, definirToken } from './api.ts'

/** Resposta falsa de fetch. Aqui o alvo é a lógica do cliente; a API real é testada no back-end com PostgreSQL. */
function resposta(status: number, corpo?: unknown): Response {
  return new Response(corpo === undefined ? null : JSON.stringify(corpo), {
    status, headers: { 'Content-Type': 'application/json' },
  })
}

describe('cliente da API', () => {
  const fetchFalso = vi.fn<typeof fetch>()

  beforeEach(() => {
    vi.stubGlobal('fetch', fetchFalso)
    definirToken('token-velho')
  })
  afterEach(() => {
    fetchFalso.mockReset()
    vi.unstubAllGlobals()
    aoExpirarSessao(null)
    definirDono(null)
  })

  it('envia o token no cabeçalho Authorization', async () => {
    fetchFalso.mockResolvedValueOnce(resposta(200, { ok: true }))
    await api('GET', '/eu')
    const [url, opcoes] = fetchFalso.mock.calls[0]
    expect(url).toBe('/api/eu')
    expect((opcoes!.headers as Record<string, string>).Authorization).toBe('Bearer token-velho')
  })

  it('em 401 renova uma vez e repete a chamada com o token novo', async () => {
    fetchFalso
      .mockResolvedValueOnce(resposta(401, { codigo: 'NAO_AUTENTICADO' }))
      .mockResolvedValueOnce(resposta(200, { tokenAcesso: 'token-novo' }))
      .mockResolvedValueOnce(resposta(200, { nome: 'Ana' }))

    expect(await api<{ nome: string }>('GET', '/eu')).toEqual({ nome: 'Ana' })
    const renovacao = fetchFalso.mock.calls[1]
    expect(renovacao[0]).toBe('/api/auth/renovar')
    expect((renovacao[1]!.headers as Record<string, string>)['X-Frota-Csrf']).toBe('1')
    expect((fetchFalso.mock.calls[2][1]!.headers as Record<string, string>).Authorization).toBe('Bearer token-novo')
  })

  it('várias chamadas com 401 ao mesmo tempo disparam UMA renovação só', async () => {
    fetchFalso.mockImplementation(async (url, opcoes) => {
      if (url === '/api/auth/renovar') return resposta(200, { tokenAcesso: 'token-novo' })
      const auth = (opcoes!.headers as Record<string, string>).Authorization
      return auth === 'Bearer token-novo' ? resposta(200, {}) : resposta(401, {})
    })

    await Promise.all([api('GET', '/a'), api('GET', '/b'), api('GET', '/c')])
    expect(fetchFalso.mock.calls.filter(([u]) => u === '/api/auth/renovar')).toHaveLength(1)
  })

  it('se a renovação é recusada, avisa que a sessão acabou e repassa o erro', async () => {
    const perdeu = vi.fn()
    aoExpirarSessao(perdeu)
    fetchFalso
      .mockResolvedValueOnce(resposta(401, { codigo: 'NAO_AUTENTICADO', detail: 'Sua sessão expirou.' }))
      .mockResolvedValueOnce(resposta(401, { codigo: 'SESSAO_INVALIDA' }))

    await expect(api('GET', '/eu')).rejects.toMatchObject({ status: 401, codigo: 'NAO_AUTENTICADO' })
    expect(perdeu).toHaveBeenCalledOnce()
  })

  it('renovação de OUTRA conta (outra aba entrou com outra pessoa): não usa o token e avisa a troca', async () => {
    const perdeu = vi.fn()
    aoExpirarSessao(perdeu)
    definirDono('gestor-1')
    fetchFalso
      .mockResolvedValueOnce(resposta(401, {}))
      .mockResolvedValueOnce(resposta(200, { tokenAcesso: 'token-do-motorista', usuarioId: 'motorista-9' }))

    await expect(api('GET', '/sync/pull')).rejects.toMatchObject({ status: 401 })
    expect(perdeu).toHaveBeenCalledWith('OUTRA_CONTA')
    // A chamada NÃO foi repetida com o token da outra pessoa.
    expect(fetchFalso).toHaveBeenCalledTimes(2)
  })

  it('renovação da mesma conta segue normalmente', async () => {
    definirDono('gestor-1')
    fetchFalso
      .mockResolvedValueOnce(resposta(401, {}))
      .mockResolvedValueOnce(resposta(200, { tokenAcesso: 'token-novo', usuarioId: 'gestor-1' }))
      .mockResolvedValueOnce(resposta(200, { ok: true }))
    expect(await api('GET', '/eu')).toEqual({ ok: true })
  })

  it('não tenta renovar quando o próprio login falha', async () => {
    fetchFalso.mockResolvedValueOnce(resposta(401, { codigo: 'CREDENCIAIS_INVALIDAS', detail: 'E-mail ou senha inválidos.' }))
    const erro = await api('POST', '/auth/login', {}).catch((e: unknown) => e)
    expect(erro).toBeInstanceOf(ApiErro)
    expect((erro as ApiErro).message).toBe('E-mail ou senha inválidos.')
    expect(fetchFalso).toHaveBeenCalledOnce()
  })

  it('sem rede, devolve um erro claro em vez de travar', async () => {
    fetchFalso.mockRejectedValueOnce(new TypeError('Failed to fetch'))
    await expect(api('GET', '/eu')).rejects.toMatchObject({ codigo: 'SEM_CONEXAO' })
  })
})
