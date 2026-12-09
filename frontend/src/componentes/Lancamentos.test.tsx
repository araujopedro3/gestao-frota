// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { FormDespesa, ListaDespesas, type Pessoa } from './Lancamentos.tsx'
import type { Despesa } from '../servicos/operacao.ts'

const pessoas: Pessoa[] = [
  { id: 'u-ze', nome: 'Zé', ativo: true },
  { id: 'u-ex', nome: 'Antigo', ativo: false },
  { id: 'u-ana', nome: 'Ana', ativo: true },
]

const multa: Despesa = {
  id: 'd1', versao: 0, viagemId: 'v1', categoria: 'MULTA', valor: '195.23', litros: null, data: '2026-12-09',
  descricao: null, cancelada: false, motivoCancelamento: null, responsavelId: null,
}

describe('despesas: categorias novas e responsável pela multa (10.2)', () => {
  afterEach(cleanup)

  it('oferece Troca de peças e Reparos', () => {
    render(<FormDespesa aoSalvar={vi.fn()} aoConcluir={vi.fn()} aoFechar={vi.fn()} />)
    const tipos = screen.getAllByRole('option').map((o) => o.textContent)
    expect(tipos).toContain('Troca de peças')
    expect(tipos).toContain('Reparos')
  })

  it('o gestor escolhe o responsável só em multa, com os ativos primeiro', async () => {
    const aoSalvar = vi.fn().mockResolvedValue([])
    render(<FormDespesa aoSalvar={aoSalvar} aoConcluir={vi.fn()} aoFechar={vi.fn()} pessoas={pessoas} />)
    expect(screen.queryByLabelText('Responsável pela multa')).toBeNull()

    fireEvent.change(screen.getByLabelText('Tipo'), { target: { value: 'MULTA' } })
    const campo = screen.getByLabelText('Responsável pela multa')
    expect([...campo.querySelectorAll('option')].map((o) => o.textContent))
      .toEqual(['A definir', 'Ana', 'Zé', 'Antigo (desativado)'])

    fireEvent.change(campo, { target: { value: 'u-ze' } })
    fireEvent.change(screen.getByLabelText('Valor (R$)'), { target: { value: '195,23' } })
    fireEvent.click(screen.getByRole('button', { name: 'Lançar despesa' }))
    await vi.waitFor(() => expect(aoSalvar).toHaveBeenCalled())
    expect(aoSalvar.mock.calls[0][0]).toMatchObject({ categoria: 'MULTA', valor: '195.23', responsavelId: 'u-ze' })
  })

  it('o motorista não vê o campo de responsável', () => {
    render(<FormDespesa aoSalvar={vi.fn()} aoConcluir={vi.fn()} aoFechar={vi.fn()} />)
    fireEvent.change(screen.getByLabelText('Tipo'), { target: { value: 'MULTA' } })
    expect(screen.queryByLabelText('Responsável pela multa')).toBeNull()
  })

  it('o gestor define o responsável de uma multa já lançada, com justificativa se a viagem acabou', async () => {
    const aoDefinir = vi.fn().mockResolvedValue([])
    render(<ListaDespesas despesas={[multa]} aoMudar={vi.fn()} podeCancelar={() => false}
      responsavel={() => 'Responsável: a definir'}
      definirResponsavel={{ pessoas, pedirJustificativa: true, aoDefinir }} />)
    expect(screen.getByText('Responsável: a definir')).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: 'Definir responsável' }))
    fireEvent.change(screen.getByLabelText('Responsável pela multa'), { target: { value: 'u-ana' } })
    fireEvent.change(screen.getByLabelText('Justificativa'), { target: { value: 'Auto de infração chegou' } })
    fireEvent.click(screen.getByRole('button', { name: 'Salvar responsável' }))
    await vi.waitFor(() => expect(aoDefinir).toHaveBeenCalledWith(multa, 'u-ana', 'Auto de infração chegou'))
  })
})
