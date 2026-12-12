import { describe, expect, it } from 'vitest'
import { exibirValor, valorParaApi } from './decisoes.ts'

describe('valores na tela de decisões', () => {
  it('mostra cada campo no formato brasileiro', () => {
    expect(exibirValor('valorFrete', '12000.00')).toMatch(/^R\$\s12\.000,00$/)
    expect(exibirValor('kmFinal', '100750')).toBe('100.750')
    expect(exibirValor('dataChegada', '2026-12-12')).toBe('12/12/2026')
    expect(exibirValor('categoria', 'COMBUSTIVEL')).toBe('Combustível')
    expect(exibirValor('observacoes', null)).toBe('(vazio)')
  })

  it('converte o valor digitado para o formato da API', () => {
    expect(valorParaApi('valorFrete', '12.500,5')).toBe('12500.50')
    expect(valorParaApi('kmFinal', '100.760')).toBe('100760')
    expect(valorParaApi('kmFinal', '256836,5')).toBe('256836')
    expect(valorParaApi('kmInicial', '256836.5')).toBe('256836')
    expect(valorParaApi('litros', '70,125')).toBe('70.125')
    expect(valorParaApi('valor', '1,234')).toBeNull()
    expect(valorParaApi('observacoes', '  Carga frágil ')).toBe('Carga frágil')
    expect(valorParaApi('descricao', '')).toBe('')
  })
})
