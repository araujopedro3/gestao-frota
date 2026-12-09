import { describe, expect, it } from 'vitest'
import { conviteDispensado, dispensarConvite, formatarBytes, situacaoDeInstalacao } from './instalacao.ts'

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 Version/18.2 Mobile Safari/604.1'
const ANDROID = 'Mozilla/5.0 (Linux; Android 15; SM-A556E) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36'

class Memoria implements Storage {
  private m = new Map<string, string>()
  get length() { return this.m.size }
  clear() { this.m.clear() }
  getItem(k: string) { return this.m.get(k) ?? null }
  key(i: number) { return [...this.m.keys()][i] ?? null }
  removeItem(k: string) { this.m.delete(k) }
  setItem(k: string, v: string) { this.m.set(k, v) }
}

describe('convite de instalação', () => {
  it('não oferece nada a quem já abriu pelo ícone da tela inicial', () => {
    expect(situacaoDeInstalacao({ instalado: true, temPedido: true, userAgent: ANDROID })).toBe('INSTALADO')
    expect(situacaoDeInstalacao({ instalado: true, temPedido: false, userAgent: IPHONE })).toBe('INSTALADO')
  })

  it('oferece o botão quando o navegador permite (Android, Chrome no computador)', () => {
    expect(situacaoDeInstalacao({ instalado: false, temPedido: true, userAgent: ANDROID })).toBe('PODE_INSTALAR')
  })

  it('no iPhone, sem o evento do navegador, mostra os passos do Safari', () => {
    expect(situacaoDeInstalacao({ instalado: false, temPedido: false, userAgent: IPHONE })).toBe('IPHONE_SEM_INSTALAR')
  })

  it('Android sem o evento (ex.: Firefox ou já recusado) não mostra convite', () => {
    expect(situacaoDeInstalacao({ instalado: false, temPedido: false, userAgent: ANDROID })).toBe('NADA_A_FAZER')
  })

  it('"Agora não" esconde o convite por 30 dias', () => {
    const s = new Memoria()
    const hoje = Date.parse('2026-12-09T12:00:00Z')
    expect(conviteDispensado(hoje, s)).toBe(false)
    dispensarConvite(hoje, s)
    expect(conviteDispensado(hoje + 29 * 86_400_000, s)).toBe(true)
    expect(conviteDispensado(hoje + 31 * 86_400_000, s)).toBe(false)
  })

  it('mostra o espaço usado em unidades legíveis', () => {
    expect(formatarBytes(300)).toBe('1 KB')
    expect(formatarBytes(250 * 1024)).toBe('250 KB')
    expect(formatarBytes(3.46 * 1024 * 1024)).toBe('3,5 MB')
    expect(formatarBytes(2 * 1024 * 1024 * 1024)).toBe('2,0 GB')
  })
})
