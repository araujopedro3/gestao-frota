// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { ViagemMotorista } from '../servicos/operacao.ts'
import ViagemDoMotorista from './ViagemDoMotorista.tsx'

const chamadas: { metodo: string; caminho: string; corpo?: unknown }[] = []
let viagem: ViagemMotorista

vi.mock('../servicos/api.ts', () => ({
  api: vi.fn(async (metodo: string, caminho: string, corpo?: unknown) => {
    chamadas.push({ metodo, caminho, corpo })
    if (metodo === 'POST' && caminho.endsWith('/iniciar')) {
      viagem = { ...viagem, status: 'EM_ANDAMENTO', kmInicial: 100050 }
      return { viagem, avisos: ['KM_DIVERGENTE'] }
    }
    if (caminho.endsWith('/despesas') || caminho.endsWith('/historico')) return []
    return viagem
  }),
}))

function montar() {
  render(
    <MemoryRouter initialEntries={['/minhas-viagens/v1']}>
      <Routes><Route path="/minhas-viagens/:id" element={<ViagemDoMotorista />} /></Routes>
    </MemoryRouter>,
  )
}

describe('viagem do motorista', () => {
  afterEach(() => { cleanup(); chamadas.length = 0 })

  it('inicia com o KM digitado (com ponto de milhar) e mostra o aviso de KM sem bloquear', async () => {
    viagem = {
      id: 'v1', versao: 0, status: 'PLANEJADA', caminhao: { placa: 'ABC1D23', modelo: 'Scania R450' },
      cliente: 'Cooperativa', origem: 'Rio Verde/GO', destino: 'Santos/SP', carga: 'Soja', pesoKg: '24000.00',
      kmInicial: null, kmFinal: null, dataSaida: null, dataChegada: null, observacoes: null,
    }
    montar()
    fireEvent.change(await screen.findByLabelText('KM do painel agora'), { target: { value: '100.050' } })
    fireEvent.click(screen.getByRole('button', { name: 'Iniciar viagem' }))

    expect(await screen.findByText(/diferente do último KM conhecido/)).toBeTruthy()
    const inicio = chamadas.find((c) => c.caminho === '/motorista/viagens/v1/iniciar')
    expect(inicio?.corpo).toMatchObject({ kmInicial: 100050 })
    // Depois de iniciar, a tela passa a oferecer a finalização e o lançamento de despesas.
    expect(await screen.findByRole('button', { name: 'Finalizar viagem' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Lançar despesa' })).toBeTruthy()
    // Nada de dinheiro do frete na tela do motorista.
    expect(document.body.textContent).not.toMatch(/frete|lucro|R\$/i)
  })
})
