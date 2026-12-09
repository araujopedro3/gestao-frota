import { describe, expect, it } from 'vitest'
import { centavos, consumoDaViagem, indicadores } from './financas.ts'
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

describe('consumo médio da viagem (10.4)', () => {
  const comb = (litros: string | null, cancelada = false) => ({ categoria: 'COMBUSTIVEL', litros, cancelada })
  const concluida = { status: 'CONCLUIDA', kmInicial: 100_000, kmFinal: 101_250 }

  it('soma os litros de todos os abastecimentos válidos, inclusive os do gestor', () => {
    // 1.250 km ÷ 500 L = 2,50 km/L (o cancelado e o pedágio não entram)
    expect(consumoDaViagem(concluida, [comb('300.000'), comb('200'), comb('999', true),
      { categoria: 'PEDAGIO', litros: null, cancelada: false }])).toBe('2,50 km/L')
  })

  it('não estima: diz por que não dá para calcular', () => {
    expect(consumoDaViagem(concluida, [comb(null)])).toBe('Não é possível calcular: nenhum abastecimento com litros')
    expect(consumoDaViagem({ status: 'EM_ANDAMENTO', kmInicial: 100_000, kmFinal: null }, [comb('100')]))
      .toBe('Calculado ao finalizar a viagem')
    expect(consumoDaViagem({ status: 'CANCELADA', kmInicial: 100_000, kmFinal: null }, []))
      .toBe('Não é possível calcular: a viagem não foi concluída')
    expect(consumoDaViagem({ status: 'CONCLUIDA', kmInicial: 5, kmFinal: 5 }, [comb('10')]))
      .toBe('Não é possível calcular: nenhum KM rodado')
  })
})
