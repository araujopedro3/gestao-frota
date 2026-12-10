// @vitest-environment jsdom
import 'fake-indexeddb/auto'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'
import { fecharTodos } from '../dados-locais/banco.ts'
import { ProvedorDeSincronizacao } from '../dados-locais/ProvedorDeSincronizacao.tsx'
import type { Chamada } from '../dados-locais/sincronizacao.ts'
import type { ViagemGestor, ViagemMotorista } from '../servicos/operacao.ts'
import MinhasViagens from './MinhasViagens.tsx'
import Viagens from './Viagens.tsx'

const doMotorista = (id: string, origem: string, destino: string, placa: string): ViagemMotorista => ({
  id, versao: 0, status: 'PLANEJADA', caminhao: { placa, modelo: 'Scania' }, cliente: null, origem, destino,
  carga: 'Soja', pesoKg: null, kmInicial: null, kmFinal: null, dataSaida: null, dataChegada: null, observacoes: null,
})

const doGestor = (id: string, destino: string, motorista: string): ViagemGestor => ({
  ...doMotorista(id, 'Rio Verde/GO', destino, 'ABC1D23'), caminhao: { id: 'c1', placa: 'ABC1D23', modelo: 'Scania' },
  motorista: { id: `m-${id}`, nome: motorista }, valorFrete: '9000.00', totalDespesas: '0.00', totalRecebido: '0.00',
  motivoCancelamento: null, alertas: [],
})

/** Servidor falso: o pull devolve as viagens dadas (a primeira rodada do aparelho baixa tudo). */
function servidor(viagens: unknown[]): Chamada {
  return (async <T,>(metodo: string, caminho: string): Promise<T> => {
    if (metodo === 'POST' && caminho === '/sync/push') return { resultados: [] } as T
    if (caminho.startsWith('/sync/pull')) {
      return { cursor: 'c', temMais: false, alteracoes: viagens.map((v) => ({ entidade: 'VIAGEM',
        id: (v as { id: string }).id, tipo: 'ATUALIZADA', dados: v })) } as T
    }
    return [] as T
  }) as Chamada
}

let n = 0

describe('busca de viagens nas telas', () => {
  afterEach(() => { cleanup(); fecharTodos() })

  it('motorista: filtra pela cidade sem acento e pela placa sem hífen; avisa quando não acha', async () => {
    const usuario = { id: `motorista-busca-${Date.now()}-${++n}`, nome: 'Zé', papel: 'MOTORISTA' as const }
    render(
      <ProvedorDeSincronizacao usuario={usuario} chamar={servidor([
        doMotorista('v1', 'Santos/SP', 'Penha/SC', 'ABC-1234'), doMotorista('v2', 'São Paulo/SP', 'Curitiba/PR', 'XYZ9876')])}>
        <MemoryRouter><MinhasViagens /></MemoryRouter>
      </ProvedorDeSincronizacao>,
    )
    await screen.findByText('Santos/SP → Penha/SC')
    const campo = screen.getByLabelText('Buscar viagem')

    fireEvent.change(campo, { target: { value: 'sao paulo' } })
    await waitFor(() => expect(screen.queryByText('Santos/SP → Penha/SC')).toBeNull())
    expect(screen.getByText('São Paulo/SP → Curitiba/PR')).toBeTruthy()

    fireEvent.change(campo, { target: { value: 'abc1234' } })
    await screen.findByText('Santos/SP → Penha/SC')
    expect(screen.queryByText('São Paulo/SP → Curitiba/PR')).toBeNull()

    fireEvent.change(campo, { target: { value: 'manaus' } })
    await screen.findByText('Nenhuma viagem encontrada para "manaus".')
  })

  it('gestor: encontra pelo nome do motorista, junto com o filtro de situação', async () => {
    const usuario = { id: `gestor-busca-${Date.now()}-${++n}`, nome: 'Ana', papel: 'GESTOR' as const }
    render(
      <ProvedorDeSincronizacao usuario={usuario} chamar={servidor([
        doGestor('g1', 'Santos/SP', 'José da Silva'), doGestor('g2', 'Paranaguá/PR', 'Maria Souza')])}>
        <MemoryRouter><Viagens /></MemoryRouter>
      </ProvedorDeSincronizacao>,
    )
    await screen.findByText('Rio Verde/GO → Santos/SP')
    fireEvent.change(screen.getByLabelText('Buscar viagem'), { target: { value: 'jose' } })
    await waitFor(() => expect(screen.queryByText('Rio Verde/GO → Paranaguá/PR')).toBeNull())
    expect(screen.getByText('Rio Verde/GO → Santos/SP')).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Concluídas' }))
    await screen.findByText('Nenhuma viagem encontrada para "jose".')
  })
})
