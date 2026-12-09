import 'fake-indexeddb/auto'
import Dexie from 'dexie'
import { afterEach, describe, expect, it } from 'vitest'
import { ApiErro } from '../servicos/api.ts'
import { apagarDadosSeNadaPendente, bancoDo, fecharTodos } from './banco.ts'
import {
  descartarAnexo, enviarAnexosDaFila, falhaPassageira, guardarAnexo, LIMITE_DA_FILA, type AnexoNaFila,
} from './anexosNaFila.ts'

afterEach(async () => {
  fecharTodos()
  for (const n of await Dexie.getDatabaseNames()) await Dexie.delete(n)
})

const pdf = (nome = 'nota.pdf', conteudo = '%PDF-1.4 teste') => new File([conteudo], nome, { type: 'application/pdf' })
let relogio = 0
const agora = () => new Date(Date.UTC(2026, 11, 9, 12, 0, relogio++))

async function guardar(banco: ReturnType<typeof bancoDo>, alvoId = 'd1', jaNoServidor = 0, nome = 'nota.pdf') {
  return guardarAnexo(banco, { alvo: 'DESPESA', alvoId, viagemId: 'v1', arquivo: pdf(nome), jaNoServidor }, agora)
}

describe('fila de anexos do aparelho (10.8b)', () => {
  it('sem rede, a foto fica no aparelho; volta a rede, sobe com o MESMO ID e sai da fila', async () => {
    const banco = bancoDo('u1')
    const guardado = await guardar(banco)
    expect(guardado.situacao).toBe('ESPERANDO')
    expect(new TextDecoder().decode(guardado.bytes)).toBe('%PDF-1.4 teste')

    const ids: string[] = []
    const semRede = async (a: AnexoNaFila) => {
      ids.push(a.id)
      throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão')
    }
    expect(await enviarAnexosDaFila(banco, semRede)).toEqual({ enviados: 0, recusados: 0 })
    expect((await banco.anexosNaFila.get(guardado.id))?.tentativas).toBe(1)

    const conteudos: string[] = []
    const ok = async (a: AnexoNaFila) => {
      ids.push(a.id)
      conteudos.push(new TextDecoder().decode(await new Blob([a.bytes]).arrayBuffer()))
    }
    expect(await enviarAnexosDaFila(banco, ok)).toEqual({ enviados: 1, recusados: 0 })
    expect(ids).toEqual([guardado.id, guardado.id])
    expect(conteudos).toEqual(['%PDF-1.4 teste'])
    expect(await banco.anexosNaFila.count()).toBe(0)
  })

  it('a foto de uma despesa lançada sem sinal espera a despesa chegar ao servidor', async () => {
    const banco = bancoDo('u2')
    await banco.fila.add({ id: 'op1', entidade: 'DESPESA', entidadeId: 'd-nova', viagemId: 'v1', tentativas: 0 } as never)
    await guardar(banco, 'd-nova')
    const enviados: string[] = []
    const ok = async (a: AnexoNaFila) => { enviados.push(a.alvoId) }

    expect(await enviarAnexosDaFila(banco, ok)).toEqual({ enviados: 0, recusados: 0 })
    expect(enviados).toEqual([])

    await banco.fila.clear() // a sincronização enviou a despesa
    expect(await enviarAnexosDaFila(banco, ok)).toEqual({ enviados: 1, recusados: 0 })
    expect(enviados).toEqual(['d-nova'])
  })

  it('despesa recusada (pendência) também segura o anexo', async () => {
    const banco = bancoDo('u3')
    await banco.pendencias.add({ id: 'op1', operacao: { entidadeId: 'd-recusada' }, resultado: {}, recebidaEm: 'x' } as never)
    await guardar(banco, 'd-recusada')
    expect(await enviarAnexosDaFila(banco, async () => undefined)).toEqual({ enviados: 0, recusados: 0 })
    expect(await banco.anexosNaFila.count()).toBe(1)
  })

  it('recusa definitiva fica marcada no aparelho com o motivo; falha passageira só espera e não trava os outros', async () => {
    const banco = bancoDo('u4')
    const recusado = await guardar(banco, 'd1', 0, 'a.pdf')
    const driveFora = await guardar(banco, 'd2', 0, 'b.pdf')
    const bom = await guardar(banco, 'd3', 0, 'c.pdf')
    const enviar = async (a: AnexoNaFila) => {
      if (a.id === recusado.id) throw new ApiErro(422, 'ANEXO_NAO_PERMITIDO', 'Este lançamento não aceita anexos.')
      if (a.id === driveFora.id) throw new ApiErro(503, 'ARMAZENAMENTO_INDISPONIVEL', 'Tente de novo.')
    }
    expect(await enviarAnexosDaFila(banco, enviar)).toEqual({ enviados: 1, recusados: 1 })

    const r = await banco.anexosNaFila.get(recusado.id)
    expect(r?.situacao).toBe('RECUSADO')
    expect(r?.erro).toBe('Este lançamento não aceita anexos.')
    expect((await banco.anexosNaFila.get(driveFora.id))?.situacao).toBe('ESPERANDO')
    expect(await banco.anexosNaFila.get(bom.id)).toBeUndefined()

    // A recusa não é tentada de novo; só sai quando a pessoa descarta.
    const tentados: string[] = []
    await enviarAnexosDaFila(banco, async (a) => { tentados.push(a.id) })
    expect(tentados).toEqual([driveFora.id])
    expect(await banco.anexosNaFila.get(recusado.id)).toBeTruthy()
    await descartarAnexo(banco, recusado.id)
    expect(await banco.anexosNaFila.count()).toBe(0)
  })

  it('o que é passageiro e o que é definitivo', () => {
    expect(falhaPassageira(new ApiErro(0, 'SEM_CONEXAO', ''))).toBe(true)
    expect(falhaPassageira(new ApiErro(503, 'ARMAZENAMENTO_INDISPONIVEL', ''))).toBe(true)
    expect(falhaPassageira(new ApiErro(422, 'ANEXOS_DESLIGADOS', ''))).toBe(true)
    expect(falhaPassageira(new Error('qualquer'))).toBe(true)
    expect(falhaPassageira(new ApiErro(422, 'LIMITE_DE_ANEXOS', ''))).toBe(false)
    expect(falhaPassageira(new ApiErro(400, 'TIPO_NAO_ACEITO', ''))).toBe(false)
    expect(falhaPassageira(new ApiErro(404, 'NAO_ENCONTRADO', ''))).toBe(false)
    expect(falhaPassageira(new ApiErro(409, 'CONFLITO', ''))).toBe(false)
  })

  it('limites: 10 por lançamento (contando os do servidor) e 20 na fila do aparelho', async () => {
    const banco = bancoDo('u5')
    await guardar(banco, 'd1', 8)
    await expect(guardar(banco, 'd1', 9)).rejects.toThrow(/já tem 10 anexos/)
    for (let i = 1; i < LIMITE_DA_FILA; i++) await guardar(banco, `x${i}`)
    expect(await banco.anexosNaFila.count()).toBe(LIMITE_DA_FILA)
    await expect(guardar(banco, 'y')).rejects.toThrow(/20 arquivos esperando envio/)
  })

  it('arquivo acima de 5 MB não entra na fila', async () => {
    const banco = bancoDo('u6')
    const grande = new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'grande.pdf', { type: 'application/pdf' })
    await expect(guardarAnexo(banco, { alvo: 'DESPESA', alvoId: 'd1', viagemId: 'v1', arquivo: grande, jaNoServidor: 0 }))
      .rejects.toThrow(/passa de 5 MB/)
    expect(await banco.anexosNaFila.count()).toBe(0)
  })

  it('gestor saindo (D-043) não apaga o aparelho com anexo esperando envio', async () => {
    const banco = bancoDo('g1')
    await guardar(banco)
    expect(await apagarDadosSeNadaPendente('g1')).toBe(false)
    expect(await bancoDo('g1').anexosNaFila.count()).toBe(1)
  })
})
