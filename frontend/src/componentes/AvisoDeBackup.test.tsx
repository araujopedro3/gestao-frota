// @vitest-environment jsdom
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'

const api = vi.hoisted(() => vi.fn())
vi.mock('../servicos/api.ts', () => ({ api }))

import { AvisoDeBackup } from './AvisoDeBackup.tsx'

describe('faixa do backup na tela do gestor', () => {
  afterEach(() => { cleanup(); api.mockReset() })

  it('mostra a faixa quando o último backup falhou', async () => {
    api.mockResolvedValue({
      situacao: 'FALHOU', ultimoSucessoEm: '2026-12-08T05:03:00Z',
      ultimaExecucao: { em: '2026-12-09T05:02:00Z', sucesso: false, etapa: 'envio' }, ultimoTesteRestauracao: null,
    })
    render(<AvisoDeBackup />)
    expect((await screen.findByRole('alert')).textContent).toContain('O último backup falhou em 09/12/2026, 02:02')
    expect(api).toHaveBeenCalledWith('GET', '/gestor/backup')
  })

  it('não mostra nada com o backup em dia', async () => {
    api.mockResolvedValue({
      situacao: 'OK', ultimoSucessoEm: '2026-12-09T05:03:00Z',
      ultimaExecucao: { em: '2026-12-09T05:03:00Z', sucesso: true, etapa: null }, ultimoTesteRestauracao: null,
    })
    render(<AvisoDeBackup />)
    await waitFor(() => expect(api).toHaveBeenCalled())
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('sem conexão, não mostra nada (não dá para saber a situação)', async () => {
    api.mockRejectedValue(new TypeError('Failed to fetch'))
    render(<AvisoDeBackup />)
    await waitFor(() => expect(api).toHaveBeenCalled())
    expect(screen.queryByRole('alert')).toBeNull()
  })
})
