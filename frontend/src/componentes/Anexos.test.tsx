// @vitest-environment jsdom
import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it } from 'vitest'
import type { Anexo } from '../servicos/anexos.ts'
import { AnexosDoLancamento, AvisoDosAnexos } from './Anexos.tsx'
import type { AnexosDaViagem } from './useAnexosDaViagem.ts'

afterEach(cleanup)

const anexo = (id: string, alvoId: string, nome: string, enviadoPorVoce = true): Anexo => ({
  id, alvo: 'DESPESA', alvoId, tipo: nome.endsWith('.pdf') ? 'application/pdf' : 'image/jpeg', tamanhoBytes: 300_000,
  nomeOriginal: nome, enviadoEm: '2026-12-09T15:00:00Z', enviadoPorVoce,
})

const estado = (ativo: boolean, anexos: Anexo[], situacao: AnexosDaViagem['situacao'] = 'OK'): AnexosDaViagem => ({
  situacao, lista: situacao === 'OK' ? { ativo, anexos } : null, erro: null, recarregar: async () => undefined,
})

describe('AnexosDoLancamento', () => {
  it('mostra só os anexos do lançamento, com o botão de anexar e o de remover só onde pode', () => {
    const a = estado(true, [anexo('a1', 'd1', 'cupom.jpg'), anexo('a2', 'd1', 'nota.pdf', false), anexo('a3', 'd2', 'outro.jpg')])
    render(<AnexosDoLancamento anexos={a} alvo="DESPESA" alvoId="d1" podeAnexar podeRemover={(x) => x.enviadoPorVoce} />)
    expect(screen.getByText('cupom.jpg')).toBeTruthy()
    expect(screen.getByText('nota.pdf')).toBeTruthy()
    expect(screen.queryByText('outro.jpg')).toBeNull()
    expect(screen.getByText('Ver foto')).toBeTruthy()
    expect(screen.getByText('Carregar PDF')).toBeTruthy()
    expect(screen.getAllByText('Remover anexo')).toHaveLength(1)
    expect(screen.getByText('Anexar foto ou PDF')).toBeTruthy()
  })

  it('na despesa de outra pessoa só vê; lançamento ainda no aparelho explica a espera', () => {
    const a = estado(true, [anexo('a1', 'd1', 'cupom.jpg', false)])
    const { rerender } = render(<AnexosDoLancamento anexos={a} alvo="DESPESA" alvoId="d1" podeAnexar={false}
      podeRemover={() => false} />)
    expect(screen.getByText('cupom.jpg')).toBeTruthy()
    expect(screen.queryByText('Anexar foto ou PDF')).toBeNull()
    expect(screen.queryByText('Remover anexo')).toBeNull()
    rerender(<AnexosDoLancamento anexos={estado(true, [])} alvo="DESPESA" alvoId="d9" podeAnexar pendente
      podeRemover={() => true} />)
    expect(screen.queryByText('Anexar foto ou PDF')).toBeNull()
    expect(screen.getByText(/espere este lançamento ser enviado/)).toBeTruthy()
  })

  it('desligado no servidor ou sem internet: nada por linha e um aviso só', () => {
    const { container } = render(<AnexosDoLancamento anexos={estado(false, [])} alvo="DESPESA" alvoId="d1" podeAnexar
      podeRemover={() => true} />)
    expect(container.textContent).toBe('')
    render(<AvisoDosAnexos anexos={estado(false, [])} />)
    expect(screen.getByText(/ainda não foram configurados/)).toBeTruthy()
    cleanup()
    render(<AvisoDosAnexos anexos={estado(true, [], 'SEM_INTERNET')} />)
    expect(screen.getByText(/aparecem com internet/)).toBeTruthy()
  })
})
