import { describe, expect, it } from 'vitest'
import {
  formatarData, formatarDataHora, formatarDecimal, formatarDigitado, formatarKmDigitado, formatarMoeda, kmComDecimal, lerKm,
  posicaoDepois, significativosAntes, significativosAntesKm,
} from './formato.ts'
import { paraDecimalDaApi } from './operacao.ts'

const semEspacoEspecial = (s: string) => s.replace(/ /g, ' ')

describe('formatarMoeda', () => {
  it('formata em reais com separadores brasileiros', () => {
    expect(semEspacoEspecial(formatarMoeda('1234.5'))).toBe('R$ 1.234,50')
    expect(semEspacoEspecial(formatarMoeda('0.01'))).toBe('R$ 0,01')
  })
  it('não perde centavos em valores grandes nem negativos', () => {
    expect(formatarMoeda('9999999999999.99')).toBe('R$ 9.999.999.999.999,99')
    expect(formatarMoeda('-100.00')).toBe('-R$ 100,00')
    expect(formatarDecimal('2.085', 2)).toBe('2,09')
    expect(formatarDecimal('25000.00', 0)).toBe('25.000')
    expect(formatarDecimal('9.995', 2)).toBe('10,00')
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

describe('formatarDigitado (enquanto a pessoa digita)', () => {
  it('KM: só pontos de milhar, sem decimais', () => {
    expect(formatarDigitado('100050', 0)).toBe('100.050')
    expect(formatarDigitado('1.0005', 0)).toBe('10.005')
    expect(formatarDigitado('100,5', 0)).toBe('1.005')
    expect(formatarDigitado('', 0)).toBe('')
  })
  it('dinheiro: vírgula decimal, no máximo 2 casas, sem completar zeros', () => {
    expect(formatarDigitado('125040', 2)).toBe('125.040')
    expect(formatarDigitado('1250,4', 2)).toBe('1.250,4')
    expect(formatarDigitado('1250,456', 2)).toBe('1.250,45')
    expect(formatarDigitado(',5', 2)).toBe('0,5')
    expect(formatarDigitado('R$ 007,50', 2)).toBe('7,50')
    expect(formatarDigitado('1,2,3', 2)).toBe('1,23')
  })
  it('litros com 3 casas e o resultado continua sendo entendido pela conversão da API', () => {
    expect(formatarDigitado('4805,125', 3)).toBe('4.805,125')
    expect(paraDecimalDaApi(formatarDigitado('4805,125', 3), 3)).toBe('4805.125')
    expect(paraDecimalDaApi(formatarDigitado('1000000', 2))).toBe('1000000.00')
  })
  it('o cursor fica depois do mesmo dígito, mesmo com pontos novos no meio', () => {
    // Digitando "5" no fim de "1.000": o texto vira "10.005" e o cursor vai para o fim.
    const bruto = '1.0005'
    const n = significativosAntes(bruto, bruto.length)
    expect(posicaoDepois(formatarDigitado(bruto, 0), n)).toBe(6)
    // Cursor logo depois do primeiro "1" de "10.005".
    expect(posicaoDepois('10.005', 1)).toBe(1)
    expect(posicaoDepois('10.005', 3)).toBe(4)
  })
})

describe('KM do hodômetro: aceita vírgula e ponto, e a casa decimal é descartada', () => {
  it('o 0,5 do painel não vira mais um dígito do KM (o erro dos "milhares")', () => {
    // Antes: "256836,5" virava 2.568.365 km (10 vezes mais).
    for (const t of ['256836,5', '256836.5', '256.836,5', '256,836.5', '256.836.5']) {
      expect(formatarKmDigitado(t)).toBe('256.836,5')
      expect(lerKm(t)).toBe(256836)
      expect(kmComDecimal(t)).toBe(true)
    }
  })
  it('sem casa decimal, o ponto e a vírgula com 3 dígitos depois são separador de milhar', () => {
    expect(formatarKmDigitado('257502')).toBe('257.502')
    expect(lerKm('257.502')).toBe(257502)
    expect(lerKm('257,502')).toBe(257502)
    expect(kmComDecimal('257.502')).toBe(false)
  })
  it('enquanto digita: o separador recém-digitado fica esperando a casa decimal', () => {
    expect(formatarKmDigitado('256836.')).toBe('256.836,')
    expect(formatarKmDigitado('256836,')).toBe('256.836,')
    // Quem digita o ponto de milhar à mão: "256." parece decimal, mas vira milhar quando chegam mais dígitos.
    expect(formatarKmDigitado('256.')).toBe('256,')
    expect(formatarKmDigitado('256,83')).toBe('25.683')
    expect(formatarKmDigitado('256,836')).toBe('256.836')
    // Só um dígito decimal: o hodômetro marca décimos.
    expect(formatarKmDigitado('256.836,55')).toBe('25.683.655')
  })
  it('o texto já formatado continua sendo lido igual (o campo reformata a cada tecla)', () => {
    expect(formatarKmDigitado(formatarKmDigitado('256836,5'))).toBe('256.836,5')
    expect(formatarKmDigitado(formatarKmDigitado('1000'))).toBe('1.000')
  })
  it('vazio e zeros à esquerda', () => {
    expect(lerKm('')).toBeNull()
    expect(formatarKmDigitado('')).toBe('')
    expect(formatarKmDigitado('007')).toBe('7')
    expect(lerKm(',5')).toBe(0)
  })
  it('o cursor conta o separador decimal mesmo quando ele foi digitado como ponto', () => {
    // "256836.5" com o cursor no fim → "256.836,5": 8 caracteres significativos (7 dígitos + vírgula).
    expect(significativosAntesKm('256836.5', 8)).toBe(8)
    expect(posicaoDepois('256.836,5', 8)).toBe(9)
    // Ponto de milhar não conta.
    expect(significativosAntesKm('256.836', 7)).toBe(6)
  })
})
