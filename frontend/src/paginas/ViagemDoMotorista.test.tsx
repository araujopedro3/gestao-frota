// @vitest-environment jsdom
import 'fake-indexeddb/auto'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'
import { bancoDo, fecharTodos } from '../dados-locais/banco.ts'
import type { Operacao } from '../dados-locais/operacoes.ts'
import { ProvedorDeSincronizacao } from '../dados-locais/ProvedorDeSincronizacao.tsx'
import type { Chamada } from '../dados-locais/sincronizacao.ts'
import { ApiErro } from '../servicos/api.ts'
import type { ViagemMotorista } from '../servicos/operacao.ts'
import ViagemDoMotorista from './ViagemDoMotorista.tsx'

const planejada: ViagemMotorista = {
  id: 'v1', versao: 0, status: 'PLANEJADA', caminhao: { placa: 'ABC1D23', modelo: 'Scania R450', ultimaKm: 99870 },
  cliente: 'Cooperativa', origem: 'Rio Verde/GO', destino: 'Santos/SP', carga: 'Soja', pesoKg: '24000.00',
  kmInicial: null, kmFinal: null, dataSaida: null, dataChegada: null, observacoes: null,
}

let n = 0

async function montar(chamar: Chamada, viagem: ViagemMotorista = planejada) {
  const usuario = { id: `motorista-${Date.now()}-${++n}`, nome: 'Zé', papel: 'MOTORISTA' as const }
  await bancoDo(usuario.id).viagens.put(viagem)
  render(
    <ProvedorDeSincronizacao usuario={usuario} chamar={chamar}>
      <MemoryRouter initialEntries={['/minhas-viagens/v1']}>
        <Routes><Route path="/minhas-viagens/:id" element={<ViagemDoMotorista />} /></Routes>
      </MemoryRouter>
    </ProvedorDeSincronizacao>,
  )
  return bancoDo(usuario.id)
}

describe('viagem do motorista', () => {
  afterEach(() => { cleanup(); fecharTodos() })

  it('online: inicia com o KM digitado (com ponto de milhar) e mostra o aviso de KM sem bloquear', async () => {
    const enviados: Operacao[] = []
    let noServidor = planejada
    const chamar: Chamada = async <T,>(metodo: string, caminho: string, corpo?: unknown): Promise<T> => {
      if (metodo === 'POST' && caminho === '/sync/push') {
        const ops = (corpo as { operacoes: Operacao[] }).operacoes
        enviados.push(...ops)
        noServidor = { ...noServidor, status: 'EM_ANDAMENTO', kmInicial: 100050, dataSaida: '2026-12-08' }
        return { resultados: ops.map((o) => ({ id: o.id, situacao: 'ACEITA', avisos: ['KM_DIVERGENTE'] })) } as T
      }
      return { cursor: 'c', temMais: false,
        alteracoes: [{ entidade: 'VIAGEM', id: 'v1', tipo: 'ATUALIZADA', dados: noServidor }] } as T
    }
    await montar(chamar)

    fireEvent.change(await screen.findByLabelText('KM do painel agora'), { target: { value: '100.050' } })
    fireEvent.click(screen.getByRole('button', { name: 'Iniciar viagem' }))

    expect(await screen.findByText(/diferente do último KM conhecido/)).toBeTruthy()
    expect(enviados[0]).toMatchObject({ tipo: 'INICIAR_VIAGEM', entidadeId: 'v1', dados: { kmInicial: 100050 } })
    // Depois de iniciar, a tela passa a oferecer a finalização e o lançamento de despesas.
    expect(await screen.findByRole('button', { name: 'Finalizar viagem' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Lançar despesa' })).toBeTruthy()
    expect(screen.queryByText('Aguardando envio')).toBeNull()
    // Nada de dinheiro do frete na tela do motorista.
    expect(document.body.textContent).not.toMatch(/frete|lucro|R\$/i)
  })

  it('sem conexão: inicia e lança despesa na hora, guardado no aparelho com o selo de pendente', async () => {
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    const banco = await montar(chamar)

    fireEvent.change(await screen.findByLabelText('KM do painel agora'), { target: { value: '100050' } })
    fireEvent.click(screen.getByRole('button', { name: 'Iniciar viagem' }))
    expect(await screen.findByText(/Guardado neste aparelho/)).toBeTruthy()
    expect(await screen.findByRole('button', { name: 'Finalizar viagem' })).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Lançar despesa' }))
    fireEvent.change(screen.getByLabelText('Valor (R$)'), { target: { value: '87,30' } })
    fireEvent.click(screen.getAllByRole('button', { name: 'Lançar despesa' }).at(-1)!)

    await waitFor(async () => expect(await banco.fila.count()).toBe(2))
    const [inicio, despesa] = await banco.fila.orderBy('ordem').toArray()
    expect(despesa).toMatchObject({ tipo: 'REGISTRAR_DESPESA', dependeDe: [inicio.id], dados: { valor: '87.30' } })
    await waitFor(() => expect(screen.getAllByText('Aguardando envio').length).toBeGreaterThanOrEqual(2))
  })

  it('mostra em cinza o último KM do caminhão e põe os pontos de milhar enquanto digita', async () => {
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    await montar(chamar)
    const campo = await screen.findByLabelText('KM do painel agora') as HTMLInputElement
    expect(campo.placeholder).toBe('99.870')
    expect(campo.value).toBe('')
    fireEvent.change(campo, { target: { value: '100050' } })
    expect(campo.value).toBe('100.050')
  })

  it('KM com a casa decimal do painel (vírgula ou ponto) grava só a parte inteira, e não 10 vezes mais', async () => {
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    const banco = await montar(chamar)
    const campo = await screen.findByLabelText('KM do painel agora') as HTMLInputElement
    expect(campo.inputMode).toBe('decimal')
    fireEvent.change(campo, { target: { value: '100050.5' } })
    expect(campo.value).toBe('100.050,5')
    expect(screen.getByText(/Vai ficar registrado 100\.050 km/)).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Iniciar viagem' }))
    await waitFor(async () => expect(await banco.fila.count()).toBe(1))
    const [inicio] = await banco.fila.toArray()
    expect(inicio).toMatchObject({ tipo: 'INICIAR_VIAGEM', dados: { kmInicial: 100050 } })
  })

  it('KM de chegada menor que o da saída é barrado no aparelho', async () => {
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    const banco = await montar(chamar)
    await banco.viagens.put({ ...planejada, status: 'EM_ANDAMENTO', kmInicial: 100000, dataSaida: '2026-12-08' })

    fireEvent.change(await screen.findByLabelText('KM do painel na chegada'), { target: { value: '99000' } })
    fireEvent.click(screen.getByRole('button', { name: 'Finalizar viagem' }))
    expect(await screen.findByText(/não pode ser menor que o da saída/)).toBeTruthy()
    expect(await banco.fila.count()).toBe(0)
  })

  it('data de chegada depois de hoje é barrada no aparelho (a previsão tem campo próprio)', async () => {
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    const banco = await montar(chamar)
    await banco.viagens.put({ ...planejada, status: 'EM_ANDAMENTO', kmInicial: 100000, dataSaida: '2026-12-08' })

    fireEvent.change(await screen.findByLabelText('KM do painel na chegada'), { target: { value: '100500' } })
    fireEvent.change(screen.getByLabelText('Data de chegada'), { target: { value: '2999-01-01' } })
    fireEvent.submit(screen.getByRole('button', { name: 'Finalizar viagem' }).closest('form')!)
    expect(await screen.findByText(/não pode ser depois de hoje/)).toBeTruthy()
    expect(await banco.fila.count()).toBe(0)
  })

  it('finalizar (10.1): lembra o que foi lançado, abre a despesa sem perder o KM e leva a observação na fila', async () => {
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    const emAndamento: ViagemMotorista = { ...planejada, status: 'EM_ANDAMENTO', kmInicial: 100000, dataSaida: '2026-12-08' }
    const banco = await montar(chamar, emAndamento)

    fireEvent.change(await screen.findByLabelText('KM do painel na chegada'), { target: { value: '100.900' } })
    expect(screen.getByRole('note', { name: 'Antes de finalizar' }).textContent).toContain('Nenhuma despesa lançada')

    fireEvent.click(screen.getByRole('button', { name: 'Lançar o que faltou' }))
    fireEvent.change(screen.getByLabelText('Valor (R$)'), { target: { value: '87,30' } })
    fireEvent.click(screen.getAllByRole('button', { name: 'Lançar despesa' }).at(-1)!)
    await waitFor(() => expect(screen.getByRole('note', { name: 'Antes de finalizar' }).textContent)
      .toContain('A viagem tem 1 despesa'))
    expect((screen.getByLabelText('KM do painel na chegada') as HTMLInputElement).value).toBe('100.900')

    fireEvent.change(screen.getByLabelText('Observações da chegada'), { target: { value: 'Descarga atrasou 2 h.' } })
    fireEvent.click(screen.getByRole('button', { name: 'Finalizar viagem' }))

    await waitFor(async () => expect(await banco.fila.count()).toBe(2))
    const fim = (await banco.fila.orderBy('ordem').toArray())[1]
    expect(fim).toMatchObject({ tipo: 'FINALIZAR_VIAGEM',
      dados: { kmFinal: 100900, observacao: 'Descarga atrasou 2 h.' } })
    expect(await screen.findByText('Descarga atrasou 2 h.')).toBeTruthy()
  })

  it('despesas da viagem (10.4): as do gestor marcadas e sem cancelar, total e consumo médio', async () => {
    const chamar: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }
    const concluidaHoje: ViagemMotorista = { ...planejada, status: 'EM_ANDAMENTO', kmInicial: 100000,
      dataSaida: '2026-12-08' }
    const usuarioBanco = await montar(chamar, concluidaHoje)
    const base = { viagemId: 'v1', data: '2026-12-08', descricao: null, cancelada: false, motivoCancelamento: null }
    await usuarioBanco.despesas.bulkPut([
      { ...base, id: 'd1', versao: 0, categoria: 'COMBUSTIVEL', valor: '1200.00', litros: '400.000', lancadaPorVoce: true },
      { ...base, id: 'd2', versao: 0, categoria: 'MANUTENCAO', valor: '350.50', litros: null, lancadaPorVoce: false },
      { ...base, id: 'd3', versao: 0, categoria: 'PEDAGIO', valor: '99.00', litros: null, lancadaPorVoce: false,
        cancelada: true, motivoCancelamento: 'Lançada duas vezes' },
    ])

    expect(await screen.findByText('Despesas da viagem')).toBeTruthy()
    expect(await screen.findByText('R$ 1.550,50', { exact: false })).toBeTruthy()
    expect(screen.getAllByText('Lançada pelo gestor')).toHaveLength(2)
    expect(screen.getByText('Cancelada: Lançada duas vezes')).toBeTruthy()
    // Só a despesa dele (d1) tem o botão de cancelar.
    expect(screen.getAllByRole('button', { name: 'Cancelar despesa' })).toHaveLength(1)
    expect(screen.getByText('Calculado ao finalizar a viagem')).toBeTruthy()
  })
})
