import { describe, expect, it } from 'vitest'
import { paraDecimalDaApi } from './operacao.ts'

describe('paraDecimalDaApi', () => {
  it('entende o jeito brasileiro de digitar valores', () => {
    expect(paraDecimalDaApi('10.000,00')).toBe('10000.00')
    expect(paraDecimalDaApi('R$ 1.234,5')).toBe('1234.50')
    expect(paraDecimalDaApi('10.000')).toBe('10000.00')
    expect(paraDecimalDaApi('85,4')).toBe('85.40')
    expect(paraDecimalDaApi('1234.50')).toBe('1234.50')
    expect(paraDecimalDaApi('0300')).toBe('300.00')
  })
  it('respeita o número de casas e recusa o que não é número', () => {
    expect(paraDecimalDaApi('1,005')).toBeNull()
    expect(paraDecimalDaApi('480,5', 3)).toBe('480.500')
    expect(paraDecimalDaApi('abc')).toBeNull()
    expect(paraDecimalDaApi('')).toBeNull()
    expect(paraDecimalDaApi('-5')).toBeNull()
  })
})
