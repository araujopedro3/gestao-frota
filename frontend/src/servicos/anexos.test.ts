import { describe, expect, it } from 'vitest'
import { dimensoesReduzidas, formatarTamanho, nomeDoEnvio } from './anexos.ts'

describe('anexos', () => {
  it('reduz a foto pelo lado maior, sem aumentar', () => {
    expect(dimensoesReduzidas(4000, 3000)).toEqual({ largura: 1600, altura: 1200 })
    expect(dimensoesReduzidas(3024, 4032)).toEqual({ largura: 1200, altura: 1600 })
    expect(dimensoesReduzidas(800, 600)).toEqual({ largura: 800, altura: 600 })
  })

  it('a foto reduzida vai como .jpg; PDF e JPEG mantêm o nome', () => {
    const jpeg = new Blob(['x'], { type: 'image/jpeg' })
    expect(nomeDoEnvio('IMG_1234.HEIC', jpeg)).toBe('IMG_1234.jpg')
    expect(nomeDoEnvio('cupom.jpeg', jpeg)).toBe('cupom.jpeg')
    expect(nomeDoEnvio('nota.pdf', new Blob(['%PDF'], { type: 'application/pdf' }))).toBe('nota.pdf')
    expect(nomeDoEnvio('', jpeg)).toBe('foto.jpg')
  })

  it('tamanho legível', () => {
    expect(formatarTamanho(312_000)).toBe('305 KB')
    expect(formatarTamanho(200)).toBe('1 KB')
    expect(formatarTamanho(2_621_440)).toBe('2,5 MB')
  })
})
