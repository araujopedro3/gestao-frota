import 'fake-indexeddb/auto'
import Dexie from 'dexie'
import { afterEach, describe, expect, it } from 'vitest'
import { apagarDadosSeNadaPendente, bancoDo, fecharTodos, lembrarPerfil, perfilParaAbrirOffline } from './banco.ts'
import { enfileirar } from './operacoes.ts'

const nomes = async () => (await Dexie.getDatabaseNames()).filter((n) => n.startsWith('frota-u-'))

describe('gestor saindo do aparelho (D-043)', () => {
  afterEach(async () => {
    fecharTodos()
    for (const n of await Dexie.getDatabaseNames()) await Dexie.delete(n)
  })

  it('apaga os dados da frota e o perfil quando não há nada pendente', async () => {
    await lembrarPerfil({ id: 'g1', nome: 'Gestora', papel: 'GESTOR' })
    await bancoDo('g1').recebimentos.put({ id: 'r1', viagemId: 'v1', valor: '6000.00' } as never)
    expect(await nomes()).toContain('frota-u-g1')

    expect(await apagarDadosSeNadaPendente('g1')).toBe(true)

    expect(await nomes()).not.toContain('frota-u-g1')
    expect(await perfilParaAbrirOffline()).toBeNull()
  })

  it('não apaga nada se houver registro esperando envio', async () => {
    const banco = bancoDo('g2')
    await enfileirar(banco, { tipo: 'INICIAR_VIAGEM', viagemId: 'v1', km: 81000, data: '2026-12-08' },
      { usuarioId: 'g2', dispositivoId: 'a1' })

    expect(await apagarDadosSeNadaPendente('g2')).toBe(false)

    expect(await bancoDo('g2').fila.count()).toBe(1)
  })
})

describe('migração do banco local (SINCRONIZACAO.md §2.3)', () => {
  afterEach(async () => {
    fecharTodos()
    for (const n of await Dexie.getDatabaseNames()) await Dexie.delete(n)
  })

  it('versão 1 → 2 (Fase 6): a fila do motorista sobrevive e as tabelas do gestor nascem vazias', async () => {
    // Um celular da Fase 5, ainda na versão 1, com um registro sem sinal esperando envio.
    const antigo = new Dexie('frota-u-m0')
    antigo.version(1).stores({
      viagens: 'id, status', despesas: 'id, viagemId', historico: 'id, viagemId',
      fila: '++ordem, &id, entidadeId, viagemId', confirmadas: 'id, confirmadaEm', pendencias: 'id, recebidaEm', meta: 'chave',
    })
    await antigo.open()
    await antigo.table('fila').add({ id: 'op1', entidade: 'VIAGEM', entidadeId: 'v1', viagemId: 'v1', tentativas: 1 })
    await antigo.table('viagens').put({ id: 'v1', status: 'EM_ANDAMENTO' })
    antigo.close()

    const banco = bancoDo('m0')
    await banco.open()
    expect(banco.verno).toBe(3)
    expect((await banco.fila.toArray()).map((o) => o.id)).toEqual(['op1'])
    expect((await banco.viagens.get('v1'))?.status).toBe('EM_ANDAMENTO')
    expect(await banco.recebimentos.count()).toBe(0)
    await banco.caminhoes.put({ id: 'c1' } as never)
    expect(await banco.caminhoes.count()).toBe(1)
  })

  it('versão 2 → 3 (10.8b): a fila, as pendências e os dados sobrevivem, e a fila de anexos nasce vazia', async () => {
    // Um aparelho ainda na versão 2, com uma operação esperando envio e uma recusada.
    const antigo = new Dexie('frota-u-m1')
    antigo.version(1).stores({
      viagens: 'id, status', despesas: 'id, viagemId', historico: 'id, viagemId',
      fila: '++ordem, &id, entidadeId, viagemId', confirmadas: 'id, confirmadaEm', pendencias: 'id, recebidaEm', meta: 'chave',
    })
    antigo.version(2).stores({ recebimentos: 'id, viagemId', caminhoes: 'id', usuarios: 'id' })
    await antigo.open()
    await antigo.table('fila').add({ id: 'op1', entidade: 'DESPESA', entidadeId: 'd1', viagemId: 'v1', tentativas: 2 })
    await antigo.table('pendencias').add({ id: 'op0', operacao: { entidadeId: 'd0' }, resultado: {}, recebidaEm: 'x' })
    await antigo.table('meta').put({ chave: 'cursor', valor: 'c-123' })
    antigo.close()

    const banco = bancoDo('m1')
    await banco.open()
    expect(banco.verno).toBe(3)
    expect((await banco.fila.toArray()).map((o) => [o.id, o.tentativas])).toEqual([['op1', 2]])
    expect(await banco.pendencias.count()).toBe(1)
    expect((await banco.meta.get('cursor'))?.valor).toBe('c-123')
    expect(await banco.anexosNaFila.count()).toBe(0)
    await banco.anexosNaFila.add({ id: 'a1', alvo: 'DESPESA', alvoId: 'd1', viagemId: 'v1', nome: 'f.jpg', tipo: 'image/jpeg',
      tamanho: 3, bytes: new Uint8Array([1, 2, 3]).buffer, criadoEm: 'x', situacao: 'ESPERANDO', erro: null, tentativas: 0 })
    expect(await banco.anexosNaFila.where('situacao').equals('ESPERANDO').count()).toBe(1)
  })
})
