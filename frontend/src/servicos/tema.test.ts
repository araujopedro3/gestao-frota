// @vitest-environment jsdom
import { beforeEach, describe, expect, it } from 'vitest'
import { aplicarTema, aplicarTemaDaEntrada, temaDoPapel, temaGuardado } from './tema.ts'

describe('tema por papel (10.5)', () => {
  beforeEach(() => { localStorage.clear(); delete document.documentElement.dataset.tema })

  it('motorista usa o claro; gestor (e quem ainda não entrou) o escuro', () => {
    expect(temaDoPapel('MOTORISTA')).toBe('claro')
    expect(temaDoPapel('GESTOR')).toBe('escuro')
    expect(temaDoPapel(undefined)).toBe('escuro')
  })

  it('aplica no <html> e lembra no aparelho', () => {
    expect(temaGuardado()).toBe('escuro')
    aplicarTema('claro')
    expect(document.documentElement.dataset.tema).toBe('claro')
    expect(temaGuardado()).toBe('claro')
  })

  it('telas sem login usam o escuro, sem esquecer o tema de quem usou o aparelho', () => {
    aplicarTema('claro')
    aplicarTemaDaEntrada()
    expect(document.documentElement.dataset.tema).toBe('escuro')
    expect(temaGuardado()).toBe('claro')
  })
})
