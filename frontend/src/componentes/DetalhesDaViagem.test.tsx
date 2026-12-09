// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import { DetalhesNaFicha } from './DetalhesDaViagem.tsx'

const d = { coletaLocal: 'Armazém Comigo', coletaEndereco: 'BR-060, km 388', coletaInfo: null, entregaLocal: 'Terminal XYZ',
  entregaEndereco: null, entregaInfo: 'Janela das 6h às 14h', dataPrevistaEntrega: '2026-12-20' }

describe('detalhes na ficha (10.3)', () => {
  afterEach(cleanup)

  it('motorista: coleta, entrega e data prevista, sem valores', () => {
    render(<DetalhesNaFicha d={d} />)
    expect(screen.getByText('Armazém Comigo')).toBeTruthy()
    expect(screen.getByText('Janela das 6h às 14h')).toBeTruthy()
    expect(screen.getByText('20/12/2026')).toBeTruthy()
    expect(screen.queryByText(/Valores da carga/)).toBeNull()
  })

  it('gestor: também os valores da carga', () => {
    render(<DetalhesNaFicha d={d} valores={{ valorCarga: '350000.00', outrosValores: '1200.50',
      outrosValoresDescricao: 'Seguro' }} />)
    expect(screen.getByText('Valores da carga')).toBeTruthy()
    expect(screen.getByText(/Valor da carga: R\$\s350\.000,00/)).toBeTruthy()
    expect(screen.getByText(/Outros valores: R\$\s1\.200,50 \(Seguro\)/)).toBeTruthy()
  })

  it('viagem antiga, sem detalhes: não mostra nada', () => {
    const { container } = render(<DetalhesNaFicha d={{}} valores={{}} />)
    expect(container.textContent).toBe('')
  })
})
