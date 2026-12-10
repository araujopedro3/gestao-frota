// @vitest-environment jsdom
import 'fake-indexeddb/auto'
import { afterEach, describe, expect, it } from 'vitest'
import { ApiErro } from '../servicos/api.ts'
import Dexie from 'dexie'
import { BancoDoUsuario, EVENTO_BANCO_APAGADO, apagarDadosSeNadaPendente, bancoDo, fecharTodos } from './banco.ts'
import { enfileirar, type Operacao, type Pedido, type ResultadoOperacao } from './operacoes.ts'
import { sincronizar, type Chamada } from './sincronizacao.ts'

/** Servidor de mentira: decide o resultado de cada operação e entrega páginas de pull pré-montadas. */
function servidor(opcoes: {
  decidir?: (op: Operacao) => Partial<ResultadoOperacao>
  paginas?: { cursor: string; temMais: boolean; alteracoes: unknown[]; usuarioId?: string }[]
  pullFalha?: ApiErro
}) {
  const enviados: Operacao[][] = []
  const cursores: (string | null)[] = []
  let pagina = 0
  let falhou = false
  const chamar: Chamada = async <T,>(metodo: string, caminho: string, corpo?: unknown): Promise<T> => {
    if (metodo === 'POST' && caminho === '/sync/push') {
      const ops = (corpo as { operacoes: Operacao[] }).operacoes
      enviados.push(ops)
      return { resultados: ops.map((op) => ({ id: op.id, situacao: 'ACEITA', ...opcoes.decidir?.(op) })) } as T
    }
    const m = /cursor=([^&]+)/.exec(caminho)
    cursores.push(m ? decodeURIComponent(m[1]) : null)
    if (opcoes.pullFalha && !falhou) {
      falhou = true
      throw opcoes.pullFalha
    }
    const p = opcoes.paginas?.[pagina++]
    return (p ?? { cursor: 'fim', temMais: false, alteracoes: [] }) as T
  }
  return { chamar, enviados, cursores }
}

const autor = (b: BancoDoUsuario) => ({ usuarioId: b.usuarioId, dispositivoId: 'aparelho-1' })
const iniciar = (viagemId = 'v1'): Pedido => ({ tipo: 'INICIAR_VIAGEM', viagemId, km: 81000, data: '2026-12-08' })
const despesa = (valor: string): Pedido => ({ tipo: 'REGISTRAR_DESPESA', viagemId: 'v1', categoria: 'PEDAGIO', valor,
  litros: null, data: '2026-12-08', descricao: null })

let n = 0
const novoBanco = () => bancoDo(`teste-${Date.now()}-${++n}`)

describe('ciclo de sincronização', () => {
  afterEach(() => fecharTodos())

  it('envia a fila na ordem, guarda as aceitas e manda as recusadas para Pendências', async () => {
    const b = novoBanco()
    const a = await enfileirar(b, iniciar(), autor(b))
    const d1 = await enfileirar(b, despesa('10.00'), autor(b))
    const d2 = await enfileirar(b, despesa('20.00'), autor(b))
    const s = servidor({ decidir: (op) => (op.id === d2.id
      ? { situacao: 'REJEITADA', codigo: 'VIAGEM_CANCELADA', mensagem: 'A viagem foi cancelada pelo gestor.' }
      : op.id === a.id ? { avisos: ['KM_DIVERGENTE'] } : {}) })

    const r = await sincronizar(b, s.chamar)

    expect(s.enviados[0].map((o) => o.id)).toEqual([a.id, d1.id, d2.id])
    // Só os campos do formato vão para o servidor (nada de ordem, tentativas, viagemId local).
    expect(Object.keys(s.enviados[0][0]).sort()).toEqual(['criadoEmDispositivo', 'dados', 'dependeDe', 'dispositivoId',
      'entidade', 'entidadeId', 'id', 'tipo', 'usuarioId', 'versaoFormato'])
    expect(r).toMatchObject({ enviadas: 2, recusadas: 1, avisos: { [a.id]: ['KM_DIVERGENTE'] } })
    expect(await b.fila.count()).toBe(0)
    expect((await b.confirmadas.toArray()).map((c) => c.id).sort()).toEqual([a.id, d1.id].sort())
    expect((await b.pendencias.get(d2.id))?.resultado.mensagem).toBe('A viagem foi cancelada pelo gestor.')
  })

  it('conflito não é recusa: sai da fila como confirmada, com o aviso de que o gestor vai decidir', async () => {
    const b = novoBanco()
    const a = await enfileirar(b, iniciar(), autor(b))
    const s = servidor({ decidir: () => ({ situacao: 'CONFLITO', conflitos: ['c1'], aplicados: [] }) })

    const r = await sincronizar(b, s.chamar)

    expect(r).toMatchObject({ enviadas: 1, recusadas: 0, avisos: { [a.id]: ['CONFLITO'] } })
    expect(await b.fila.count()).toBe(0)
    expect(await b.pendencias.count()).toBe(0)
    expect((await b.confirmadas.get(a.id))?.resultado.conflitos).toEqual(['c1'])
  })

  it('adiada continua na fila, e a rodada não fica em laço reenviando', async () => {
    const b = novoBanco()
    const d = await enfileirar(b, despesa('10.00'), autor(b))
    const s = servidor({ decidir: () => ({ situacao: 'ADIADA', codigo: 'DEPENDENCIA_PENDENTE' }) })
    const r = await sincronizar(b, s.chamar)
    expect(r.adiadas).toBe(1)
    expect(s.enviados).toHaveLength(1)
    expect((await b.fila.toArray()).map((o) => [o.id, o.tentativas])).toEqual([[d.id, 1]])
  })

  it('sem conexão, nada sai da fila (o erro sobe para a espera crescente)', async () => {
    const b = novoBanco()
    await enfileirar(b, iniciar(), autor(b))
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    await expect(sincronizar(b, chamar)).rejects.toThrow('Sem conexão')
    expect(await b.fila.count()).toBe(1)
  })

  it('pull aplica página por página, guarda o cursor e tira da visão o que foi removido', async () => {
    const b = novoBanco()
    await b.viagens.put({ id: 'velha', versao: 0, status: 'PLANEJADA', caminhao: { placa: 'X', modelo: 'Y' }, cliente: null,
      origem: 'A', destino: 'B', carga: null, pesoKg: null, kmInicial: null, kmFinal: null, dataSaida: null,
      dataChegada: null, observacoes: null })
    await b.despesas.put({ id: 'dv', versao: 0, viagemId: 'velha', categoria: 'PEDAGIO', valor: '1.00', litros: null,
      data: '2026-12-01', descricao: null, cancelada: false, motivoCancelamento: null })
    const viagem = { id: 'v1', versao: 2, status: 'EM_ANDAMENTO', caminhao: { placa: 'ABC1D23', modelo: 'Scania' } }
    const s = servidor({ paginas: [
      { cursor: 'c1', temMais: true, alteracoes: [{ entidade: 'VIAGEM', id: 'v1', tipo: 'ATUALIZADA', dados: viagem }] },
      { cursor: 'c2', temMais: false, alteracoes: [{ entidade: 'VIAGEM', id: 'velha', tipo: 'REMOVIDA' },
        { entidade: 'USUARIO', id: b.usuarioId, tipo: 'ATUALIZADA', dados: { id: b.usuarioId, nome: 'Zé da Silva' } }] },
    ] })

    const r = await sincronizar(b, s.chamar)

    expect(s.cursores).toEqual([null, 'c1'])
    expect((await b.meta.get('cursor'))?.valor).toBe('c2')
    expect((await b.viagens.toArray()).map((v) => v.id)).toEqual(['v1'])
    expect(await b.despesas.count()).toBe(0)
    expect(r.perfil?.nome).toBe('Zé da Silva')
    expect(await b.meta.get('ultimaSincronizacao')).toBeTruthy()
  })

  it('época alterada (banco do servidor restaurado): reenvia as confirmadas e baixa tudo de novo', async () => {
    const b = novoBanco()
    const a = await enfileirar(b, iniciar(), autor(b))
    await sincronizar(b, servidor({}).chamar)
    await b.meta.put({ chave: 'cursor', valor: 'antigo' })
    await b.viagens.put({ id: 'sobra', versao: 0, status: 'PLANEJADA', caminhao: { placa: 'X', modelo: 'Y' }, cliente: null,
      origem: 'A', destino: 'B', carga: null, pesoKg: null, kmInicial: null, kmFinal: null, dataSaida: null,
      dataChegada: null, observacoes: null })

    const s = servidor({ pullFalha: new ApiErro(410, 'EPOCA_ALTERADA', 'Restaurado') })
    await sincronizar(b, s.chamar)

    expect(s.enviados.flat().map((o) => o.id)).toEqual([a.id])
    expect(s.cursores).toEqual(['antigo', null])
    expect(await b.viagens.count()).toBe(0)
  })

  it('página do pull de OUTRA pessoa não é gravada (abas que dividem o cookie, correção da 10.5)', async () => {
    const banco = novoBanco()
    const { chamar } = servidor({ paginas: [{ cursor: 'c1', temMais: false, usuarioId: 'outra-pessoa',
      alteracoes: [{ entidade: 'VIAGEM', id: 'v1', tipo: 'ATUALIZADA', dados: { id: 'v1', status: 'PLANEJADA' } }] }] })
    await expect(sincronizar(banco, chamar, 'GESTOR')).rejects.toThrow(/outra conta/)
    expect(await banco.viagens.count()).toBe(0)
    expect(await banco.meta.get('cursor')).toBeUndefined()
  })

  it('página do próprio dono é gravada', async () => {
    const banco = novoBanco()
    const { chamar } = servidor({ paginas: [{ cursor: 'c1', temMais: false, usuarioId: banco.usuarioId,
      alteracoes: [{ entidade: 'VIAGEM', id: 'v1', tipo: 'ATUALIZADA', dados: { id: 'v1', status: 'PLANEJADA' } }] }] })
    await sincronizar(banco, chamar, 'GESTOR')
    expect(await banco.viagens.count()).toBe(1)
  })

  it('aparelho afetado: na primeira rodada da versão nova, baixa tudo de novo e mantém a fila', async () => {
    const banco = novoBanco()
    // Estado deixado pelo defeito: viagem no formato errado, nenhum caminhão e cursor já avançado.
    await banco.viagens.put({ id: 'velha', status: 'CONCLUIDA' } as never)
    await banco.meta.put({ chave: 'cursor', valor: 'cursor-do-motorista' })
    await banco.meta.put({ chave: 'papel', valor: 'GESTOR' })
    await enfileirar(banco, iniciar(), autor(banco))
    const { chamar, cursores } = servidor({ decidir: () => ({ situacao: 'ADIADA' }), paginas: [{ cursor: 'c1', temMais: false,
      alteracoes: [{ entidade: 'CAMINHAO', id: 'k1', tipo: 'ATUALIZADA', dados: { id: 'k1', placa: 'ABC1234' } }] }] })
    await sincronizar(banco, chamar, 'GESTOR')
    expect(cursores[0]).toBeNull()                         // recomeçou do zero
    expect(await banco.viagens.get('velha')).toBeUndefined()
    expect(await banco.caminhoes.count()).toBe(1)
    expect(await banco.fila.count()).toBe(1)               // a fila não se perde
    // Só uma vez: a rodada seguinte continua do cursor.
    await sincronizar(banco, chamar, 'GESTOR')
    expect(cursores[1]).toBe('c1')
  })

  it('aparelho que já fez a recarga 10.5.1 baixa tudo de novo uma vez, para receber o encerradaEm (09/12/2026)', async () => {
    const banco = novoBanco()
    // Motorista não apaga o aparelho ao sair (D-043): as viagens antigas ficariam para sempre sem o campo novo.
    await banco.viagens.put({ id: 'antiga', status: 'CONCLUIDA' } as never)
    await banco.meta.put({ chave: 'cursor', valor: 'cursor-antigo' })
    await banco.meta.put({ chave: 'papel', valor: 'MOTORISTA' })
    await banco.meta.put({ chave: 'recarga', valor: '10.5.1' })
    const { chamar, cursores } = servidor({ paginas: [{ cursor: 'c1', temMais: false, alteracoes: [{ entidade: 'VIAGEM',
      id: 'antiga', tipo: 'ATUALIZADA', dados: { id: 'antiga', status: 'CONCLUIDA', encerradaEm: '2026-12-10T01:20:00Z' } }] }] })
    await sincronizar(banco, chamar, 'MOTORISTA')
    expect(cursores[0]).toBeNull()
    expect((await banco.viagens.get('antiga'))?.encerradaEm).toBe('2026-12-10T01:20:00Z')
    await sincronizar(banco, chamar, 'MOTORISTA')
    expect(cursores[1]).toBe('c1')
  })

  it('aparelho com a recarga do encerradaEm baixa tudo de novo: some a viagem de teste apagada no servidor (09/12/2026)', async () => {
    const banco = novoBanco()
    // A exclusão não passa pelo cursor: só a recarga tira do aparelho o que o servidor não tem mais.
    await banco.viagens.put({ id: 'teste', status: 'CONCLUIDA' } as never)
    await banco.meta.put({ chave: 'cursor', valor: 'cursor-antigo' })
    await banco.meta.put({ chave: 'papel', valor: 'MOTORISTA' })
    await banco.meta.put({ chave: 'recarga', valor: '2026-12-09-encerradaEm' })
    const { chamar, cursores } = servidor({ paginas: [{ cursor: 'c1', temMais: false, alteracoes: [] }] })
    await sincronizar(banco, chamar, 'MOTORISTA')
    expect(await banco.viagens.get('teste')).toBeUndefined()
    expect(cursores[0]).toBeNull()
  })

  it('aparelho afetado SEM internet: a recarga espera, nada é apagado', async () => {
    const banco = novoBanco()
    await banco.viagens.put({ id: 'minha', status: 'EM_ANDAMENTO' } as never)
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    await expect(sincronizar(banco, chamar, 'MOTORISTA')).rejects.toMatchObject({ codigo: 'SEM_CONEXAO' })
    expect(await banco.viagens.get('minha')).toBeDefined()
    expect(await banco.meta.get('recarga')).toBeUndefined()
  })

  it('banco apagado ao sair NÃO é recriado por outra aba que ainda o tinha aberto', async () => {
    const id = `teste-aba-${Date.now()}`
    const avisos: string[] = []
    window.addEventListener(EVENTO_BANCO_APAGADO, (e) => avisos.push((e as CustomEvent<string>).detail))
    const outraAba = new BancoDoUsuario(id)          // a conexão da outra aba
    await outraAba.meta.put({ chave: 'papel', valor: 'GESTOR' })
    await bancoDo(id).meta.count()                    // esta aba também abriu
    expect(await apagarDadosSeNadaPendente(id)).toBe(true)
    await expect(outraAba.viagens.put({ id: 'x', status: 'PLANEJADA' } as never)).rejects.toThrow()
    expect(await Dexie.exists(`frota-u-${id}`)).toBe(false)
    expect(avisos).toEqual([id])
  })

  it('cada usuário tem o próprio banco: a fila de um não aparece para o outro', async () => {
    const ze = novoBanco()
    const ana = novoBanco()
    await enfileirar(ze, iniciar(), autor(ze))
    expect(await ze.fila.count()).toBe(1)
    expect(await ana.fila.count()).toBe(0)
    expect(ze.name).not.toBe(ana.name)
  })

  it('a fila sobrevive a fechar e abrir o aplicativo de novo', async () => {
    const b = novoBanco()
    const op = await enfileirar(b, iniciar(), autor(b))
    const nome = b.usuarioId
    fecharTodos()
    const reaberto = bancoDo(nome)
    expect((await reaberto.fila.toArray()).map((o) => o.id)).toEqual([op.id])
  })
})

describe('tamanho do lote (Fase 9)', () => {
  it('corta em 100 operações ou 200 KB, sem mudar a ordem', async () => {
    const { loteQueCabe } = await import('./sincronizacao.ts')
    const pequenas = Array.from({ length: 150 }, (_, i) => ({ n: i }))
    expect(loteQueCabe(pequenas, (x) => x).map((x) => x.n)).toEqual(Array.from({ length: 100 }, (_, i) => i))

    const grandes = Array.from({ length: 10 }, (_, i) => ({ n: i, texto: 'x'.repeat(60 * 1024) }))
    expect(loteQueCabe(grandes, (x) => x).map((x) => x.n)).toEqual([0, 1, 2])
  })

  it('sempre envia pelo menos uma operação', async () => {
    const { loteQueCabe } = await import('./sincronizacao.ts')
    expect(loteQueCabe([{ texto: 'x'.repeat(300 * 1024) }], (x) => x)).toHaveLength(1)
    expect(loteQueCabe([], (x) => x)).toEqual([])
  })
})
