import { describe, expect, it } from 'vitest'
import type { Despesa, ViagemMotorista } from '../servicos/operacao.ts'
import type { OperacaoNaFila } from './banco.ts'
import { montar, type Pedido } from './operacoes.ts'
import { despesasComFila, historicoComFila, ordenarViagens, viagemComFila } from './visao.ts'

const autor = { usuarioId: 'u1', dispositivoId: 'a1' }
let contador = 0
const id = () => `id-${++contador}`

function fila(...pedidos: Pedido[]): OperacaoNaFila[] {
  const r: OperacaoNaFila[] = []
  pedidos.forEach((p) => r.push(montar(p, autor, r, new Date('2026-12-08T10:00:00Z'), id)))
  return r
}

const planejada: ViagemMotorista = {
  id: 'v1', versao: 0, status: 'PLANEJADA', caminhao: { placa: 'ABC1D23', modelo: 'Scania' }, cliente: null,
  origem: 'Rio Verde/GO', destino: 'Santos/SP', carga: null, pesoKg: null, kmInicial: null, kmFinal: null,
  dataSaida: null, dataChegada: null, observacoes: null,
}

describe('visão combinada (servidor + fila)', () => {
  it('aplica início e fim pendentes por cima do estado do servidor', () => {
    const f = fila({ tipo: 'INICIAR_VIAGEM', viagemId: 'v1', km: 81000, data: '2026-12-08' },
      { tipo: 'FINALIZAR_VIAGEM', viagemId: 'v1', km: 81950, data: '2026-12-09' })
    const v = viagemComFila(planejada, f)
    expect(v).toMatchObject({ status: 'CONCLUIDA', kmInicial: 81000, kmFinal: 81950, dataChegada: '2026-12-09', pendente: true })
    // Sem fila, é exatamente o que o servidor mandou.
    expect(viagemComFila(planejada, [])).toEqual({ ...planejada, pendente: false })
  })

  it('não aplica início se o servidor já mostra a viagem em outro estado', () => {
    const f = fila({ tipo: 'INICIAR_VIAGEM', viagemId: 'v1', km: 81000, data: '2026-12-08' })
    const cancelada = { ...planejada, status: 'CANCELADA' as const }
    expect(viagemComFila(cancelada, f).status).toBe('CANCELADA')
  })

  it('despesas: lançada, corrigida e cancelada offline aparecem com o selo de pendente', () => {
    const doServidor: Despesa[] = [{ id: 'd0', versao: 1, viagemId: 'v1', categoria: 'PEDAGIO', valor: '40.00',
      litros: null, data: '2026-12-07', descricao: null, cancelada: false, motivoCancelamento: null }]
    const f = fila(
      { tipo: 'REGISTRAR_DESPESA', viagemId: 'v1', despesaId: 'd1', categoria: 'COMBUSTIVEL', valor: '1250.40',
        litros: '310.500', data: '2026-12-08', descricao: null },
      { tipo: 'CORRIGIR_DESPESA', viagemId: 'v1', despesaId: 'd1', campos: { valor: { base: '1250.40', novo: '1260.00' } } },
      { tipo: 'CANCELAR_DESPESA', viagemId: 'v1', despesaId: 'd0', motivo: 'Lancei duas vezes' },
      { tipo: 'REGISTRAR_DESPESA', viagemId: 'outra', categoria: 'PEDAGIO', valor: '10.00', litros: null,
        data: '2026-12-08', descricao: null },
    )
    const r = despesasComFila('v1', doServidor, f)
    expect(r.map((d) => d.id)).toEqual(['d1', 'd0'])
    expect(r[0]).toMatchObject({ valor: '1260.00', litros: '310.500', pendente: true })
    expect(r[1]).toMatchObject({ cancelada: true, motivoCancelamento: 'Lancei duas vezes', pendente: true })
  })

  it('multa: o responsável vai na fila (lançamento e correção com justificativa) e aparece na hora (10.2)', () => {
    const f = fila(
      { tipo: 'REGISTRAR_DESPESA', viagemId: 'v1', despesaId: 'm1', categoria: 'MULTA', valor: '195.23', litros: null,
        data: '2026-12-08', descricao: null, responsavelId: 'u-ze' },
      { tipo: 'REGISTRAR_DESPESA', viagemId: 'v1', despesaId: 'm2', categoria: 'MULTA', valor: '88.38', litros: null,
        data: '2026-12-08', descricao: null },
      { tipo: 'CORRIGIR_DESPESA', viagemId: 'v1', despesaId: 'm2', justificativa: 'Auto chegou depois',
        campos: { responsavelId: { base: null, novo: 'u-ana' } } },
    )
    expect(f[0].dados).toMatchObject({ categoria: 'MULTA', responsavelId: 'u-ze' })
    expect(f[1].dados).not.toHaveProperty('responsavelId')
    expect(f[2].dados).toEqual({ campos: { responsavelId: { base: null, novo: 'u-ana' } }, justificativa: 'Auto chegou depois' })
    const r = despesasComFila('v1', [], f)
    expect(Object.fromEntries(r.map((d) => [d.id, d.responsavelId]))).toEqual({ m1: 'u-ze', m2: 'u-ana' })
  })

  it('histórico ganha os eventos ainda não enviados', () => {
    const f = fila({ tipo: 'INICIAR_VIAGEM', viagemId: 'v1', km: 81000, data: '2026-12-08' })
    const h = historicoComFila('v1', [{ id: 'h1', viagemId: 'v1', evento: 'CRIADA', ocorridoEm: '2026-12-01T10:00:00Z' }], f)
    expect(h.map((x) => [x.evento, x.pendente])).toEqual([['CRIADA', false], ['INICIADA', true]])
  })
})

describe('dependências entre operações', () => {
  it('despesa espera o início pendente; fim espera tudo da viagem; correção espera o lançamento', () => {
    const f = fila(
      { tipo: 'INICIAR_VIAGEM', viagemId: 'v1', km: 81000, data: '2026-12-08' },
      { tipo: 'REGISTRAR_DESPESA', viagemId: 'v1', despesaId: 'd1', categoria: 'PEDAGIO', valor: '10.00', litros: null,
        data: '2026-12-08', descricao: null },
      { tipo: 'CANCELAR_DESPESA', viagemId: 'v1', despesaId: 'd1', motivo: 'Errado' },
      { tipo: 'FINALIZAR_VIAGEM', viagemId: 'v1', km: 81500, data: '2026-12-08' },
    )
    const [inicio, despesa, cancelamento, fim] = f
    expect(inicio.dependeDe).toEqual([])
    expect(despesa.dependeDe).toEqual([inicio.id])
    expect(cancelamento.dependeDe).toEqual([despesa.id])
    expect(fim.dependeDe).toEqual([inicio.id, despesa.id, cancelamento.id])
    // A identidade vai em toda operação; o servidor confere com o token.
    expect(fim).toMatchObject({ usuarioId: 'u1', dispositivoId: 'a1', versaoFormato: 1, entidade: 'VIAGEM' })
  })

  it('sem nada pendente (início já confirmado), a despesa não depende de nada', () => {
    const [despesa] = fila({ tipo: 'REGISTRAR_DESPESA', viagemId: 'v1', categoria: 'PEDAGIO', valor: '10.00',
      litros: null, data: '2026-12-08', descricao: null })
    expect(despesa.dependeDe).toEqual([])
  })
})

describe('ordem das viagens anteriores', () => {
  const encerrada = (id: string, dataChegada: string | null, encerradaEm?: string | null): ViagemMotorista =>
    ({ ...planejada, id, status: 'CONCLUIDA', dataSaida: '2026-12-09', dataChegada, encerradaEm })

  it('mesmo dia: a que terminou por último vem primeiro, pelo momento do servidor', () => {
    const lista = [
      encerrada('manha', '2026-12-09', '2026-12-09T12:00:00Z'),
      encerrada('noite', '2026-12-09', '2026-12-10T01:20:00Z'),
      encerrada('tarde', '2026-12-09', '2026-12-09T18:30:00Z'),
      encerrada('ontem', '2026-12-08', '2026-12-08T20:00:00Z'),
    ]
    expect(ordenarViagens(lista).map((v) => v.id)).toEqual(['noite', 'tarde', 'manha', 'ontem'])
  })

  it('finalizada no aparelho (sem o momento do servidor) fica no topo do seu dia; dado antigo usa a data', () => {
    const lista = [
      encerrada('servidor', '2026-12-09', '2026-12-09T22:00:00Z'),
      encerrada('aparelho', '2026-12-09'),
      encerrada('antiga', '2026-12-01', null),
    ]
    expect(ordenarViagens(lista).map((v) => v.id)).toEqual(['aparelho', 'servidor', 'antiga'])
  })

  it('abertas vêm antes das encerradas, pela data de saída; a lista original não muda', () => {
    const a: ViagemMotorista = { ...planejada, id: 'a', status: 'EM_ANDAMENTO', dataSaida: '2026-12-01' }
    const b: ViagemMotorista = { ...planejada, id: 'b', status: 'EM_ANDAMENTO', dataSaida: '2026-12-05' }
    const semData: ViagemMotorista = { ...planejada, id: 'sem-data' }
    const fim = encerrada('fim', '2026-12-09', '2026-12-10T01:00:00Z')
    const original = [fim, a, b, semData]
    expect(ordenarViagens(original).map((v) => v.id)).toEqual(['sem-data', 'b', 'a', 'fim'])
    expect(original.map((v) => v.id)).toEqual(['fim', 'a', 'b', 'sem-data'])
  })
})
