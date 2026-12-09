import { describe, expect, it } from 'vitest'
import { centavos, indicadores } from './financas.ts'
import casos from './casos-indicadores.json'

describe('fórmulas da viagem (BigInt)', () => {
  it('reproduz o exemplo da especificação', () => {
    // frete 10.000; despesas 3.600; 1.250 km; 25 t; 600 L
    expect(indicadores('10000.00', '3600.00', 1250, '25000.00', '600')).toEqual({
      lucro: '6400.00',
      margemPercentual: '64.00',
      fretePorKm: '8.00',
      custoPorKm: '2.88',
      fretePorTonelada: '400.00',
      consumoKmPorLitro: '2.08',
    })
  })

  it('é exato onde ponto flutuante erra', () => {
    expect(indicadores('0.30', '0.10', null, null, null).lucro).toBe('0.20')
    expect(0.3 - 0.1).not.toBe(0.2)
  })

  it('arredonda meio-para-cima só no resultado, inclusive com prejuízo', () => {
    expect(indicadores('0.03', '0.00', 2, null, null).fretePorKm).toBe('0.02')     // 0,015 → 0,02
    expect(indicadores('100.00', '200.00', null, null, null)).toMatchObject({ lucro: '-100.00', margemPercentual: '-100.00' })
  })

  it('sem km, peso ou frete, os indicadores ficam vazios em vez de dividir por zero', () => {
    expect(indicadores('0.00', '50.00', null, null, null)).toMatchObject({
      margemPercentual: null, fretePorKm: null, fretePorTonelada: null, consumoKmPorLitro: null,
    })
  })

  it('recusa valor fora do formato da API', () => {
    expect(() => centavos('10,00')).toThrow()
    expect(centavos('1234.5')).toBe(123450n)
  })
})

describe('casos compartilhados com o servidor (D-013/D-038)', () => {
  for (const c of casos.casos) {
    it(c.nome, () => {
      const r = indicadores(c.frete, c.despesas, c.km, null, c.litros)
      const { fretePorTonelada: _semPeso, ...comuns } = r
      expect(comuns).toEqual(c.esperado)
    })
  }
})
