import { describe, expect, it } from 'vitest'
import type { UsuarioResumo } from '../paginas/Usuarios.tsx'
import type { Caminhao, Despesa, Recebimento, ViagemGestor } from '../servicos/operacao.ts'
import type { OperacaoNaFila } from './banco.ts'
import { montar, type Pedido } from './operacoes.ts'
import {
  caminhoesComFila, camposAlterados, camposDaViagem, recebimentosComFila, viagensDoGestor, type Frota,
} from './visaoGestor.ts'

const autor = { usuarioId: 'g1', dispositivoId: 'a1' }
let contador = 0
const id = () => `op-${++contador}`

function fila(...pedidos: Pedido[]): OperacaoNaFila[] {
  const r: OperacaoNaFila[] = []
  pedidos.forEach((p) => r.push(montar(p, autor, r, new Date('2026-12-08T10:00:00Z'), id)))
  return r
}

const caminhao: Caminhao = { id: 'c1', versao: 1, placa: 'ABC1D23', modelo: 'Scania R450', ano: 2021,
  capacidadeKg: '25000.00', ativo: true, ultimaKmConhecida: 100_000 }
const ze: UsuarioResumo = { id: 'm1', nome: 'Zé', email: 'ze@exemplo.com', telefone: null, papel: 'MOTORISTA',
  situacao: 'ATIVO', criadoEm: '2026-12-01T10:00:00Z' }
const joao: UsuarioResumo = { ...ze, id: 'm2', nome: 'João' }
const viagem: ViagemGestor = {
  id: 'v1', versao: 3, status: 'EM_ANDAMENTO', motorista: { id: 'm1', nome: 'Zé' },
  caminhao: { id: 'c1', placa: 'ABC1D23', modelo: 'Scania R450', ultimaKm: 100_000 }, cliente: 'Cooperativa',
  origem: 'Rio Verde/GO', destino: 'Santos/SP', carga: 'Soja', pesoKg: '24000.00', kmInicial: 100_000, kmFinal: null,
  dataSaida: '2026-12-07', dataChegada: null, valorFrete: '9000.00',
  // Totais "velhos" de propósito: a tela não pode confiar neles (a viagem não chega de novo quando a despesa muda).
  totalDespesas: '1.00', totalRecebido: '1.00', observacoes: null, motivoCancelamento: null,
  alertas: [{ id: 'k1', kmInformado: 100_900, kmEsperado: 100_000, diferenca: 900 }],
}
const despesa = (id: string, valor: string, cancelada = false): Despesa => ({ id, versao: 0, viagemId: 'v1',
  categoria: 'PEDAGIO', valor, litros: null, data: '2026-12-07', descricao: null, cancelada, motivoCancelamento: null })
const recebimento = (id: string, valor: string, estornado = false): Recebimento => ({ id, viagemId: 'v1', valor,
  data: '2026-12-07', forma: 'PIX', descricao: null, estornado, motivoEstorno: null })

const frota = (f: Partial<Frota>): Frota => ({ viagens: [viagem], despesas: [], recebimentos: [], caminhoes: [caminhao],
  usuarios: [ze, joao], fila: [], ...f })

describe('viagens do gestor no aparelho', () => {
  it('totais somados das despesas e recebimentos guardados, com a fila, sem os cancelados', () => {
    const f = fila(
      { tipo: 'REGISTRAR_DESPESA', viagemId: 'v1', despesaId: 'd3', categoria: 'PEDAGIO', valor: '10.10', litros: null,
        data: '2026-12-08', descricao: null },
      { tipo: 'CANCELAR_DESPESA', viagemId: 'v1', despesaId: 'd1', motivo: 'Lançado duas vezes' },
      { tipo: 'REGISTRAR_RECEBIMENTO', viagemId: 'v1', recebimentoId: 'r2', valor: '2000.00', data: '2026-12-08',
        forma: 'PIX', descricao: null },
    )
    const [v] = viagensDoGestor(frota({
      despesas: [despesa('d1', '100.00'), despesa('d2', '42.35'), despesa('d0', '5.00', true)],
      recebimentos: [recebimento('r1', '3000.00'), recebimento('r0', '99.00', true)], fila: f,
    }))
    expect(v.totalDespesas).toBe('52.45')
    expect(v.totalRecebido).toBe('5000.00')
  })

  it('viagem criada offline aparece no topo, com nome do motorista e placa do caminhão criado offline', () => {
    const f = fila(
      { tipo: 'CRIAR_CAMINHAO', caminhaoId: 'c9', placa: 'xyz-9a87', modelo: 'Volvo FH', ano: '2022',
        capacidadeKg: '30000.00', kmAtual: 5000 },
      { tipo: 'CRIAR_VIAGEM', viagemId: 'v9', dados: { motoristaId: 'm2', caminhaoId: 'c9', cliente: 'Usina',
        origem: 'Jataí/GO', destino: 'Paranaguá/PR', carga: null, pesoKg: null, observacoes: null, valorFrete: '12000.00' } },
    )
    const lista = viagensDoGestor(frota({ fila: f }))
    expect(lista[0]).toMatchObject({ id: 'v9', status: 'PLANEJADA', pendente: true, motorista: { nome: 'João' },
      caminhao: { placa: 'XYZ9A87', ultimaKm: 5000 }, valorFrete: '12000.00', totalDespesas: '0.00' })
    // A viagem espera o caminhão chegar ao servidor.
    expect(f[1].dependeDe).toEqual([f[0].id])
  })

  it('detalhes da viagem (10.3): aparecem na criação offline e mudam campo a campo', () => {
    const f = fila(
      { tipo: 'CRIAR_VIAGEM', viagemId: 'v8', dados: { motoristaId: 'm2', caminhaoId: 'c1', cliente: 'Usina',
        origem: 'Jataí/GO', destino: 'Paranaguá/PR', carga: null, pesoKg: null, observacoes: null, valorFrete: '12000.00',
        entregaLocal: 'Terminal XYZ', dataPrevistaEntrega: '2026-12-20', valorCarga: '350000.00' } },
      { tipo: 'ALTERAR_VIAGEM', viagemId: 'v8', justificativa: null,
        campos: { dataPrevistaEntrega: { base: '2026-12-20', novo: '2026-12-22' } } },
    )
    const v = viagensDoGestor(frota({ fila: f })).find((x) => x.id === 'v8')!
    expect(v).toMatchObject({ entregaLocal: 'Terminal XYZ', coletaLocal: null, dataPrevistaEntrega: '2026-12-22',
      valorCarga: '350000.00', outrosValores: null })
    expect(camposDaViagem(v)).toMatchObject({ entregaLocal: 'Terminal XYZ', valorCarga: '350000.00', coletaInfo: null })
  })

  it('alteração por campo: troca de motorista, frete e KM (que fecha os alertas)', () => {
    const f = fila({ tipo: 'ALTERAR_VIAGEM', viagemId: 'v1', justificativa: 'Motorista passou mal',
      campos: { motoristaId: { base: 'm1', novo: 'm2' }, valorFrete: { base: '9000.00', novo: '9500.00' },
        kmInicial: { base: '100000', novo: '100900' } } })
    const [v] = viagensDoGestor(frota({ fila: f }))
    expect(v).toMatchObject({ motorista: { id: 'm2', nome: 'João' }, valorFrete: '9500.00', kmInicial: 100_900,
      alertas: [], pendente: true })
  })

  it('aceitar divergência tira o alerta; cancelar muda a situação', () => {
    const f = fila(
      { tipo: 'ACEITAR_DIVERGENCIA_KM', viagemId: 'v1', registroId: 'k1', justificativa: 'Painel trocado' },
      { tipo: 'CANCELAR_VIAGEM', viagemId: 'v1', motivo: 'Cliente desistiu' },
    )
    const [v] = viagensDoGestor(frota({ fila: f }))
    expect(v).toMatchObject({ alertas: [], status: 'CANCELADA', motivoCancelamento: 'Cliente desistiu' })
    // Cancelar espera tudo o que foi feito antes nesta viagem.
    expect(f[1].dependeDe).toEqual([f[0].id])
  })
  it('ordem da lista: em andamento primeiro; depois a que terminou por último, mesmo no mesmo dia', () => {
    const fim = (id: string, encerradaEm: string): ViagemGestor =>
      ({ ...viagem, id, status: 'CONCLUIDA', dataSaida: '2026-12-09', dataChegada: '2026-12-09', encerradaEm, alertas: [] })
    const lista = viagensDoGestor(frota({ viagens: [
      fim('manha', '2026-12-09T12:00:00Z'), viagem, fim('noite', '2026-12-10T01:20:00Z'), fim('tarde', '2026-12-09T18:00:00Z'),
    ] }))
    expect(lista.map((v) => v.id)).toEqual(['v1', 'noite', 'tarde', 'manha'])
  })
})

describe('recebimentos e caminhões no aparelho', () => {
  it('estorno pendente marca o recebimento; registro novo entra na lista, mais recentes primeiro', () => {
    const f = fila(
      { tipo: 'ESTORNAR_RECEBIMENTO', viagemId: 'v1', recebimentoId: 'r1', motivo: 'Duplicado' },
      { tipo: 'REGISTRAR_RECEBIMENTO', viagemId: 'v1', recebimentoId: 'r2', valor: '10.00', data: '2026-12-01',
        forma: 'DINHEIRO', descricao: null },
    )
    const l = recebimentosComFila('v1', [recebimento('r1', '3000.00')], f)
    expect(l.map((r) => [r.id, r.estornado, r.pendente])).toEqual([['r1', true, true], ['r2', false, true]])
  })

  it('caminhão: alteração e desativação pendentes; desativar espera os fins de viagem na fila', () => {
    const f = fila(
      { tipo: 'FINALIZAR_VIAGEM', viagemId: 'v1', km: 101_000, data: '2026-12-08', justificativa: 'Ligou da estrada' },
      { tipo: 'ALTERAR_CAMINHAO', caminhaoId: 'c1', campos: { ano: { base: '2021', novo: '2020' } } },
      { tipo: 'DESATIVAR_CAMINHAO', caminhaoId: 'c1' },
    )
    const [c] = caminhoesComFila([caminhao], f)
    expect(c).toMatchObject({ ano: 2020, ativo: false, pendente: true })
    expect(f[2].dependeDe).toEqual([f[0].id, f[1].id])
    expect(f[0].dados).toMatchObject({ justificativa: 'Ligou da estrada' })
  })
})

describe('campos alterados', () => {
  it('manda só o que mudou, com a base que estava na tela', () => {
    const antes = camposDaViagem(viagem)
    const r = camposAlterados(antes, { ...antes, carga: null, valorFrete: '9100.00', motoristaId: 'm1' })
    expect(r).toEqual({ carga: { base: 'Soja', novo: null }, valorFrete: { base: '9000.00', novo: '9100.00' } })
  })
})
