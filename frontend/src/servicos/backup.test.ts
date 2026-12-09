import { describe, expect, it } from 'vitest'
import { avisoDoBackup, avisoDoEspaco, type EstadoBackup } from './backup.ts'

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

describe('aviso de espaço no banco (Fase 9)', () => {
  const mb = 1024 * 1024
  it('fica quieto abaixo de 70%', () => {
    expect(avisoDoEspaco({ situacao: 'OK', usadoBytes: 80 * mb, limiteBytes: 1024 * mb, percentual: 7 })).toBeNull()
  })
  it('avisa com o percentual e os MB', () => {
    expect(avisoDoEspaco({ situacao: 'ATENCAO', usadoBytes: 750 * mb, limiteBytes: 1024 * mb, percentual: 73 }))
      .toEqual({ titulo: 'O banco de dados está enchendo',
        detalhe: '73% usado (750 MB de 1.024 MB). Planeje o arquivamento ou a mudança de plano.' })
    expect(avisoDoEspaco({ situacao: 'CRITICO', usadoBytes: 950 * mb, limiteBytes: 1024 * mb, percentual: 92 })?.titulo)
      .toBe('O banco de dados está quase cheio')
  })
})
