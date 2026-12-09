import { describe, expect, it } from 'vitest'
import { avisoDoBackup, type EstadoBackup } from './backup.ts'

const ok: EstadoBackup = {
  situacao: 'OK',
  ultimoSucessoEm: '2026-12-09T05:03:00Z',
  ultimaExecucao: { em: '2026-12-09T05:03:00Z', sucesso: true, etapa: null },
  ultimoTesteRestauracao: { em: '2026-12-01T06:00:00Z', sucesso: true, etapa: null },
}

describe('faixa de aviso do backup', () => {
  it('não aparece quando o backup e o teste de restauração estão em dia', () => {
    expect(avisoDoBackup(ok)).toBeNull()
  })

  it('avisa quando o backup nunca rodou', () => {
    expect(avisoDoBackup({ ...ok, situacao: 'NUNCA', ultimoSucessoEm: null, ultimaExecucao: null })?.titulo)
      .toBe('Os dados ainda não têm cópia de segurança automática.')
  })

  it('mostra a etapa que falhou em português e o último sucesso no horário de Brasília', () => {
    const a = avisoDoBackup({
      ...ok, situacao: 'FALHOU', ultimoSucessoEm: '2026-12-08T05:03:00Z',
      ultimaExecucao: { em: '2026-12-09T05:02:00Z', sucesso: false, etapa: 'envio' },
    })
    expect(a?.titulo).toBe('O último backup falhou em 09/12/2026, 02:02 (envio ao Google Drive).')
    expect(a?.detalhe).toContain('Último backup bem-sucedido: 08/12/2026, 02:03.')
  })

  it('avisa o atraso de mais de 36 horas', () => {
    expect(avisoDoBackup({ ...ok, situacao: 'ATRASADO' })?.titulo)
      .toBe('O backup automático não roda há mais de 36 horas.')
  })

  it('avisa quando o teste mensal de restauração falhou, mesmo com o backup em dia', () => {
    const a = avisoDoBackup({
      ...ok, ultimoTesteRestauracao: { em: '2026-12-01T06:00:00Z', sucesso: false, etapa: 'teste-restauracao' },
    })
    expect(a?.titulo).toBe('O teste de restauração de 01/12/2026, 03:00 falhou.')
  })
})
