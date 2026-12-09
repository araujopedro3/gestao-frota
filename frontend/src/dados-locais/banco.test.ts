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
