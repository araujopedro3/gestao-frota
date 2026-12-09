import { describe, expect, it } from 'vitest'
import { deBase64Url, estadoDoNavegador } from './notificacoes.ts'

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1'
const ANDROID = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36'

describe('notificações (10.7)', () => {
  it('iPhone no Safari, sem instalar: pede para instalar primeiro (o Safari nem oferece o recurso)', () => {
    expect(estadoDoNavegador({ suporta: false, userAgent: IPHONE, instalado: false, permissao: 'default' }))
      .toBe('INSTALAR_PRIMEIRO')
  })

  it('iPhone instalado e Android seguem para o servidor; bloqueadas e sem suporte são ditas antes', () => {
    expect(estadoDoNavegador({ suporta: true, userAgent: IPHONE, instalado: true, permissao: 'default' })).toBeNull()
    expect(estadoDoNavegador({ suporta: true, userAgent: ANDROID, instalado: false, permissao: 'granted' })).toBeNull()
    expect(estadoDoNavegador({ suporta: true, userAgent: ANDROID, instalado: false, permissao: 'denied' })).toBe('BLOQUEADAS')
    expect(estadoDoNavegador({ suporta: false, userAgent: ANDROID, instalado: false, permissao: 'default' })).toBe('SEM_SUPORTE')
  })

  it('a chave pública do servidor (base64 de URL, sem "=") vira os 65 bytes que o navegador pede', () => {
    const chave = 'BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8'
    const bytes = deBase64Url(chave)
    expect(bytes).toHaveLength(65)
    expect(bytes[0]).toBe(4)
    expect(bytes[64]).toBe(0x0f)
  })
})
