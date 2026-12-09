// @vitest-environment jsdom
import 'fake-indexeddb/auto'
import { cleanup, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { afterEach, describe, expect, it } from 'vitest'
import { bancoDo, fecharTodos } from '../dados-locais/banco.ts'
import { ProvedorDeSincronizacao } from '../dados-locais/ProvedorDeSincronizacao.tsx'
import type { Chamada } from '../dados-locais/sincronizacao.ts'
import { ApiErro } from '../servicos/api.ts'
import type { Despesa, ViagemMotorista } from '../servicos/operacao.ts'
import { Contexto, type Sessao } from '../sessao/contexto.ts'
import { ComprovanteDoMotorista, FolhaDoComprovante } from './Comprovante.tsx'

const concluida: ViagemMotorista = {
  id: 'v1', versao: 3, status: 'CONCLUIDA', caminhao: { placa: 'ABC1D23', modelo: 'Scania R450' },
  cliente: 'Cooperativa', origem: 'Rio Verde/GO', destino: 'Santos/SP', carga: 'Soja', pesoKg: '24000.00',
  kmInicial: 100000, kmFinal: 101000, dataSaida: '2026-12-01', dataChegada: '2026-12-03', observacoes: null,
  observacoesFinalizacao: 'Descarga demorou',
}

const despesa = (id: string, extra: Partial<Despesa>): Despesa => ({
  id, versao: 0, viagemId: 'v1', categoria: 'PEDAGIO', valor: '100.00', litros: null, data: '2026-12-02',
  descricao: null, cancelada: false, motivoCancelamento: null, ...extra,
})

const semRede: Chamada = async () => { throw new ApiErro(0, 'SEM_CONEXAO', 'Sem conexão') }

afterEach(() => { cleanup(); fecharTodos() })

describe('comprovante da viagem (10.6)', () => {
  it('via do motorista: dados, despesas com total e consumo, sem nada financeiro restrito, sem internet', async () => {
    const usuario = { id: `motorista-${Date.now()}`, nome: 'Zé', papel: 'MOTORISTA' as const }
    const banco = bancoDo(usuario.id)
    await banco.viagens.put(concluida)
    await banco.despesas.bulkPut([
      despesa('d1', { categoria: 'COMBUSTIVEL', valor: '1500.00', litros: '400.000' }),
      despesa('d2', { valor: '80.00', lancadaPorVoce: false } as Partial<Despesa>),
      despesa('d3', { valor: '999.99', cancelada: true, motivoCancelamento: 'Lançada duas vezes' }),
    ])
    const sessao = { usuario, verificando: false, aviso: null } as unknown as Sessao
    render(
      <Contexto.Provider value={sessao}>
        <ProvedorDeSincronizacao usuario={usuario} chamar={semRede}>
          <MemoryRouter initialEntries={['/minhas-viagens/v1/comprovante']}>
            <Routes><Route path="/minhas-viagens/:id/comprovante" element={<ComprovanteDoMotorista />} /></Routes>
          </MemoryRouter>
        </ProvedorDeSincronizacao>
      </Contexto.Provider>,
    )
    expect(await screen.findByText(/Via do motorista/)).toBeTruthy()
    const folha = screen.getByRole('article', { name: 'Comprovante da viagem' }).textContent ?? ''
    expect(folha).toContain('Rio Verde/GO → Santos/SP')
    expect(folha).toContain('ABC1D23 · Scania R450 · Zé')
    expect(folha).toContain('2,50 km/L')
    expect(folha).toMatch(/Total: R\$\s?1\.580,00/)                 // a cancelada fica fora do total
    expect(folha).toContain('Cancelada: Lançada duas vezes')
    expect(folha).toContain('Descarga demorou')
    for (const proibido of ['Frete', 'Lucro', 'Prejuízo', 'Margem', 'Recebimentos', 'Recebido', 'A receber']) {
      expect(folha).not.toContain(proibido)
    }
    expect(screen.queryByRole('button', { name: /Planilha/ })).toBeNull()
    expect(screen.getByRole('button', { name: 'Imprimir ou salvar em PDF' })).toBeTruthy()
  })

  it('via do gestor: resultado, recebimentos e histórico, com o botão da planilha', () => {
    render(
      <MemoryRouter>
        <FolhaDoComprovante voltar="/viagens/v1" versao="Via do gestor" viagemId="v1"
          anexos={{ situacao: 'OK', erro: null, recarregar: async () => undefined, lista: { ativo: true, anexos: [
            { id: 'a1', alvo: 'DESPESA', alvoId: 'd1', tipo: 'image/jpeg', tamanhoBytes: 1, nomeOriginal: 'cupom.jpg',
              enviadoEm: '2026-12-03T12:00:00Z', enviadoPorVoce: true },
            { id: 'a2', alvo: 'RECEBIMENTO', alvoId: 'r1', tipo: 'application/pdf', tamanhoBytes: 1,
              nomeOriginal: 'pix.pdf', enviadoEm: '2026-12-04T12:00:00Z', enviadoPorVoce: true },
          ] }, ativo: true, anexar: async () => undefined, descartar: async () => undefined,
          naFila: [
            { id: 'f1', alvo: 'DESPESA', alvoId: 'd1', viagemId: 'v1', nome: 'pedagio.jpg', tipo: 'image/jpeg', tamanho: 1,
              bytes: new ArrayBuffer(1), criadoEm: '2026-12-03T13:00:00Z', situacao: 'ESPERANDO', erro: null, tentativas: 0 },
            { id: 'f2', alvo: 'DESPESA', alvoId: 'd1', viagemId: 'v1', nome: 'recusada.jpg', tipo: 'image/jpeg', tamanho: 1,
              bytes: new ArrayBuffer(1), criadoEm: '2026-12-03T13:00:00Z', situacao: 'RECUSADO', erro: 'x', tentativas: 1 },
          ] }}
          dados={{ ...concluida, placa: 'ABC1D23', modelo: 'Scania R450', motorista: 'Zé' }}
          despesas={[{ ...despesa('d1', { valor: '3600.00' }), pendente: false }]}
          financeiro={{
            valores: { valorCarga: '350000.00' }, frete: '10000.00', despesas: '3600.00', recebido: '6000.00',
            recebimentos: [{ id: 'r1', viagemId: 'v1', valor: '6000.00', data: '2026-12-04', forma: 'PIX',
              descricao: null, estornado: false, motivoEstorno: null, pendente: false }],
            historico: [{ id: 'h1', evento: 'Viagem finalizada', quem: 'Zé', quando: '2026-12-03T18:00:00Z', pendente: false }],
          }} />
      </MemoryRouter>,
    )
    const folha = screen.getByRole('article', { name: 'Comprovante da viagem' }).textContent ?? ''
    expect(folha).toMatch(/Lucro\s*R\$\s?6\.400,00/)
    expect(folha).toContain('64,00%')
    expect(folha).toMatch(/A receber\s*R\$\s?4\.000,00/)
    expect(folha).toContain('Pix')
    expect(folha).toContain('Viagem finalizada, Zé')
    expect(folha).toMatch(/Valor da carga: R\$\s?350\.000,00/)
    // O guardado no aparelho aparece marcado; o recusado não entra no comprovante.
    expect(folha).toContain('Anexos: cupom.jpg, pedagio.jpg (aguardando envio)')
    expect(folha).not.toContain('recusada.jpg')
    expect(folha).toContain('Anexo: pix.pdf')
    expect(screen.getByRole('button', { name: 'Planilha da viagem (Excel)' })).toBeTruthy()
  })
})
