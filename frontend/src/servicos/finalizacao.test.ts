import { describe, expect, it } from 'vitest'
import { lembreteDeFinalizacao } from './finalizacao.ts'

const d = (categoria: string, litros: string | null = null, cancelada = false) =>
  ({ categoria, litros, cancelada }) as Parameters<typeof lembreteDeFinalizacao>[0][number]

describe('lembrete antes de finalizar (10.1)', () => {
  it('sem nenhuma despesa, convida a lançar e avisa do consumo', () => {
    const l = lembreteDeFinalizacao([], 'motorista')
    expect(l.resumo).toContain('Nenhuma despesa lançada')
    expect(l.alertas).toHaveLength(1)
  })

  it('conta despesas e abastecimentos, soma os litros sem erro de arredondamento', () => {
    const l = lembreteDeFinalizacao([d('COMBUSTIVEL', '190.1'), d('COMBUSTIVEL', '189.9'), d('PEDAGIO'), d('PEDAGIO'),
      d('ALIMENTACAO')], 'motorista')
    expect(l.resumo).toBe('A viagem tem 5 despesas, 2 delas abastecimentos (380 L). Faltou alguma?')
    expect(l.alertas).toEqual([])
  })

  it('ignora as canceladas', () => {
    const l = lembreteDeFinalizacao([d('COMBUSTIVEL', '300'), d('PEDAGIO', null, true)], 'gestor')
    expect(l.resumo).toBe('Foi lançada 1 despesa, de abastecimento (300 L). Faltou alguma?')
  })

  it('mostra os litros com a casa decimal, sem arredondar 310,5 para 311', () => {
    expect(lembreteDeFinalizacao([d('COMBUSTIVEL', '310.5'), d('PEDAGIO')], 'motorista').resumo)
      .toBe('A viagem tem 2 despesas, 1 delas abastecimento (310,5 L). Faltou alguma?')
  })

  it('gestor no plural', () => {
    expect(lembreteDeFinalizacao([d('COMBUSTIVEL', '100'), d('COMBUSTIVEL', '50.5')], 'gestor').resumo)
      .toBe('Foram lançadas 2 despesas, todas de abastecimento (150,5 L). Faltou alguma?')
  })

  it('avisa quando não há abastecimento ou quando falta litro', () => {
    expect(lembreteDeFinalizacao([d('PEDAGIO')], 'motorista').alertas[0]).toContain('Nenhum abastecimento lançado')
    const l = lembreteDeFinalizacao([d('COMBUSTIVEL', '200'), d('COMBUSTIVEL', null), d('PEDAGIO')], 'motorista')
    expect(l.resumo).toBe('A viagem tem 3 despesas, 2 delas abastecimentos (200 L). Faltou alguma?')
    expect(l.alertas).toEqual(['1 abastecimento está sem os litros: o consumo não será calculado.'])
  })
})
