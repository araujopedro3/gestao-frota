// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { MemoryRouter, Route, Routes } from 'react-router'
import { ApiErro } from '../servicos/api.ts'
import { Contexto, type Sessao } from '../sessao/contexto.ts'
import Entrar from './Entrar.tsx'

function montar(entrar: Sessao['entrar']) {
  const sessao: Sessao = { verificando: false, usuario: null, aviso: null, entrar, sair: async () => {} }
  render(
    <Contexto.Provider value={sessao}>
      <MemoryRouter initialEntries={['/entrar']}>
        <Routes>
          <Route path="/entrar" element={<Entrar />} />
          <Route path="/aguardando" element={<p>tela de aguardando</p>} />
          <Route path="/" element={<p>tela inicial</p>} />
        </Routes>
      </MemoryRouter>
    </Contexto.Provider>,
  )
  fireEvent.change(screen.getByLabelText('E-mail'), { target: { value: 'ana@x.com' } })
  fireEvent.change(screen.getByLabelText('Senha'), { target: { value: 'senha-123' } })
  fireEvent.click(screen.getByRole('button', { name: 'Entrar' }))
}

describe('tela Entrar', () => {
  beforeEach(() => localStorage.clear())
  afterEach(cleanup)

  it('mostra a mensagem do servidor quando a senha está errada', async () => {
    montar(vi.fn().mockRejectedValue(new ApiErro(401, 'CREDENCIAIS_INVALIDAS', 'E-mail ou senha inválidos.')))
    expect(await screen.findByRole('alert')).toHaveProperty('textContent', 'E-mail ou senha inválidos.')
  })

  it('leva para "aguardando aprovação" quando a conta ainda não foi aprovada', async () => {
    montar(vi.fn().mockRejectedValue(new ApiErro(403, 'AGUARDANDO_APROVACAO', 'Aguarda aprovação.')))
    expect(await screen.findByText('tela de aguardando')).toBeTruthy()
  })

  it('entra e vai para a tela inicial', async () => {
    const entrar = vi.fn().mockResolvedValue(undefined)
    montar(entrar)
    expect(await screen.findByText('tela inicial')).toBeTruthy()
    expect(entrar).toHaveBeenCalledWith('ana@x.com', 'senha-123')
  })
})
