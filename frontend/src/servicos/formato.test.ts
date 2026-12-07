import { describe, expect, it } from 'vitest'
import { formatarData, formatarDataHora, formatarMoeda } from './formato.ts'

const semEspacoEspecial = (s: string) => s.replace(/ /g, ' ')

describe('formatarMoeda', () => {
  it('formata em reais com separadores brasileiros', () => {
    expect(semEspacoEspecial(formatarMoeda('1234.5'))).toBe('R$ 1.234,50')
    expect(semEspacoEspecial(formatarMoeda('0.01'))).toBe('R$ 0,01')
  })
  it('recusa texto que não é decimal', () => {
    expect(() => formatarMoeda('1,50')).toThrow()
  })
})

describe('formatarData', () => {
  it('data civil não muda de dia por causa do fuso', () => {
    expect(formatarData('2026-01-01')).toBe('01/01/2026')
  })
  it('instante UTC é exibido no horário de São Paulo', () => {
    // 02:00 UTC de 02/01 ainda é 01/01 em São Paulo (UTC-3).
    expect(formatarData('2026-01-02T02:00:00Z')).toBe('01/01/2026')
    expect(formatarDataHora('2026-01-02T02:00:00Z')).toBe('01/01/2026, 23:00')
  })
})
