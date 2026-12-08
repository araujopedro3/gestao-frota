import { describe, expect, it } from 'vitest'
import { dadosDoAparelho, plataformaDe } from './aparelho.ts'

class MemoriaFalsa implements Pick<Storage, 'getItem' | 'setItem'> {
  private dados = new Map<string, string>()
  getItem(k: string) { return this.dados.get(k) ?? null }
  setItem(k: string, v: string) { this.dados.set(k, v) }
}

describe('identificação do aparelho', () => {
  it('reconhece a plataforma pelo navegador', () => {
    expect(plataformaDe('Mozilla/5.0 (Linux; Android 14; SM-A146M) Chrome/131')).toBe('ANDROID')
    expect(plataformaDe('Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X)')).toBe('IOS')
    expect(plataformaDe('Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131')).toBe('DESKTOP')
  })

  it('sorteia o identificador uma vez e reaproveita depois', () => {
    const memoria = new MemoriaFalsa() as unknown as Storage
    const ua = 'Mozilla/5.0 (Linux; Android 14) Chrome/131'
    const primeiro = dadosDoAparelho(memoria, ua)
    expect(primeiro.identificador).toMatch(/^[0-9a-f-]{36}$/)
    expect(dadosDoAparelho(memoria, ua).identificador).toBe(primeiro.identificador)
    expect(primeiro.nome).toBe('Android (Chrome)')
  })
})
