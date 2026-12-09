// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { AnexoNaFila } from '../dados-locais/anexosNaFila.ts'
import type { Anexo } from '../servicos/anexos.ts'
import { AnexosDoLancamento, AvisoDosAnexos } from './Anexos.tsx'
import type { AnexosDaViagem } from './useAnexosDaViagem.ts'

afterEach(cleanup)

const anexo = (id: string, alvoId: string, nome: string, enviadoPorVoce = true): Anexo => ({
  id, alvo: 'DESPESA', alvoId, tipo: nome.endsWith('.pdf') ? 'application/pdf' : 'image/jpeg', tamanhoBytes: 300_000,
  nomeOriginal: nome, enviadoEm: '2026-12-09T15:00:00Z', enviadoPorVoce,
})

const estado = (ativo: boolean, anexos: Anexo[], situacao: AnexosDaViagem['situacao'] = 'OK',
                naFila: AnexoNaFila[] = []): AnexosDaViagem => ({
  situacao, lista: situacao === 'OK' ? { ativo, anexos } : null, erro: null, recarregar: async () => undefined,
  naFila, ativo, anexar: async () => undefined, descartar: async () => undefined,
})

const naFila = (id: string, alvoId: string, nome: string, situacao: AnexoNaFila['situacao'] = 'ESPERANDO',
                erro: string | null = null): AnexoNaFila => ({
  id, alvo: 'DESPESA', alvoId, viagemId: 'v1', nome, tipo: 'image/jpeg', tamanho: 32_000, bytes: new ArrayBuffer(4),
  criadoEm: '2026-12-09T15:00:00Z', situacao, erro, tentativas: 0,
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

  it('na despesa de outra pessoa só vê', () => {
    const a = estado(true, [anexo('a1', 'd1', 'cupom.jpg', false)])
    render(<AnexosDoLancamento anexos={a} alvo="DESPESA" alvoId="d1" podeAnexar={false} podeRemover={() => false} />)
    expect(screen.getByText('cupom.jpg')).toBeTruthy()
    expect(screen.queryByText('Anexar foto ou PDF')).toBeNull()
    expect(screen.queryByText('Remover anexo')).toBeNull()
  })

  it('sem internet e com o lançamento ainda no aparelho, dá para anexar: a foto fica guardada (10.8b)', async () => {
    const anexar = vi.fn(async () => undefined)
    const a = { ...estado(true, [], 'SEM_INTERNET', [naFila('f1', 'd9', 'cupom.jpg')]), anexar }
    render(<AnexosDoLancamento anexos={a} alvo="DESPESA" alvoId="d9" podeAnexar pendente podeRemover={() => true} />)
    expect(screen.getByText('cupom.jpg')).toBeTruthy()
    expect(screen.getByText(/Será enviado depois deste lançamento/)).toBeTruthy()
    const arquivo = new File(['x'], 'nota.pdf', { type: 'application/pdf' })
    fireEvent.change(screen.getByLabelText('Anexar foto ou PDF'), { target: { files: [arquivo] } })
    await waitFor(() => expect(anexar).toHaveBeenCalledWith('DESPESA', 'd9', arquivo))
  })

  it('recusado mostra o motivo e só sai quando a pessoa descarta', async () => {
    const descartar = vi.fn(async () => undefined)
    const a = { ...estado(true, [], 'OK', [naFila('f1', 'd1', 'foto.jpg', 'RECUSADO', 'Este lançamento não aceita anexos.')]),
      descartar }
    render(<AnexosDoLancamento anexos={a} alvo="DESPESA" alvoId="d1" podeAnexar podeRemover={() => true} />)
    expect(screen.getByText(/Não enviado: Este lançamento não aceita anexos/)).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Descartar' }))
    expect(descartar).not.toHaveBeenCalled()
    fireEvent.click(screen.getAllByRole('button', { name: 'Descartar' }).at(-1) as HTMLElement)
    expect(descartar).toHaveBeenCalledWith('f1')
  })

  it('o que já chegou ao servidor não aparece duas vezes; o limite de 10 conta a fila', () => {
    const doServidor = Array.from({ length: 9 }, (_, i) => anexo(`a${i}`, 'd1', `s${i}.jpg`))
    const a = estado(true, doServidor, 'OK', [naFila('a0', 'd1', 's0.jpg'), naFila('f1', 'd1', 'nova.jpg')])
    render(<AnexosDoLancamento anexos={a} alvo="DESPESA" alvoId="d1" podeAnexar podeRemover={() => false} />)
    expect(screen.getAllByText('s0.jpg')).toHaveLength(1)
    expect(screen.getByText('nova.jpg')).toBeTruthy()
    expect(screen.queryByText('Anexar foto ou PDF')).toBeNull()
  })

  it('sem internet e sem saber se os anexos estão ligados: nada de botão', () => {
    const a = { ...estado(true, [], 'SEM_INTERNET'), ativo: null }
    const { container } = render(<AnexosDoLancamento anexos={a} alvo="DESPESA" alvoId="d1" podeAnexar
      podeRemover={() => true} />)
    expect(container.textContent).toBe('')
  })

  it('desligado no servidor ou sem internet: nada por linha e um aviso só', () => {
    const { container } = render(<AnexosDoLancamento anexos={estado(false, [])} alvo="DESPESA" alvoId="d1" podeAnexar
      podeRemover={() => true} />)
    expect(container.textContent).toBe('')
    render(<AvisoDosAnexos anexos={estado(false, [])} />)
    expect(screen.getByText(/ainda não foram configurados/)).toBeTruthy()
    cleanup()
    render(<AvisoDosAnexos anexos={estado(true, [], 'SEM_INTERNET')} />)
    expect(screen.getByText(/Fotos novas ficam guardadas neste aparelho/)).toBeTruthy()
    cleanup()
    render(<AvisoDosAnexos anexos={estado(false, [], 'SEM_INTERNET')} />)
    expect(screen.getByText(/aparecem com internet/)).toBeTruthy()
  })
})
