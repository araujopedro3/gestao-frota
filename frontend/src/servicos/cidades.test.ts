import { describe, expect, it } from 'vitest'
import municipios from '../dados/municipios.json'
import { sugerirCidades } from './cidades.ts'

const lista = municipios as string[]

describe('sugestões de cidade', () => {
  it('a lista do IBGE tem todos os municípios no formato Cidade/UF', () => {
    expect(lista.length).toBeGreaterThan(5500)
    expect(lista.every((c) => /^.+\/[A-Z]{2}$/.test(c))).toBe(true)
  })

  it('ignora acentos e maiúsculas', () => {
    expect(sugerirCidades('sao paulo', [], lista)[0]).toBe('São Paulo/SP')
    expect(sugerirCidades('PARANAGUA', [], lista)).toContain('Paranaguá/PR')
  })

  it('cidades que a frota já usou vêm primeiro', () => {
    const r = sugerirCidades('rio', ['Rio Verde/GO'], lista)
    expect(r[0]).toBe('Rio Verde/GO')
    expect(r).toHaveLength(8)
    expect(new Set(r).size).toBe(8)
  })

  it('com menos de 2 letras, só as da frota (a lista inteira seria barulho)', () => {
    expect(sugerirCidades('s', ['Santos/SP', 'Rio Verde/GO'], lista)).toEqual(['Santos/SP'])
    expect(sugerirCidades('', ['Santos/SP'], lista)).toEqual(['Santos/SP'])
  })

  it('também acha pelo meio do nome', () => {
    expect(sugerirCidades('verde/go', [], lista)).toContain('Rio Verde/GO')
  })
})
