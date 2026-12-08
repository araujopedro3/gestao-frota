/**
 * Identificação deste aparelho para o servidor (docs/MODELO-DADOS.md, tabela dispositivos).
 * O identificador é um UUID sorteado na primeira abertura: não é IMEI, número de série nem nada do hardware.
 */
export type Plataforma = 'ANDROID' | 'IOS' | 'DESKTOP' | 'OUTRA'

export interface DadosAparelho {
  identificador: string
  nome: string
  plataforma: Plataforma
}

const CHAVE = 'frota.aparelho'

export function plataformaDe(userAgent: string): Plataforma {
  if (/android/i.test(userAgent)) return 'ANDROID'
  if (/iphone|ipad|ipod/i.test(userAgent)) return 'IOS'
  if (/windows|macintosh|linux|cros/i.test(userAgent)) return 'DESKTOP'
  return 'OUTRA'
}

function navegadorDe(userAgent: string): string {
  if (/edg\//i.test(userAgent)) return 'Edge'
  if (/samsungbrowser/i.test(userAgent)) return 'Samsung Internet'
  if (/chrome|crios/i.test(userAgent)) return 'Chrome'
  if (/firefox|fxios/i.test(userAgent)) return 'Firefox'
  if (/safari/i.test(userAgent)) return 'Safari'
  return 'Navegador'
}

const NOMES: Record<Plataforma, string> = { ANDROID: 'Android', IOS: 'iPhone', DESKTOP: 'Computador', OUTRA: 'Aparelho' }

export function dadosDoAparelho(armazenamento: Storage = localStorage, userAgent = navigator.userAgent): DadosAparelho {
  let identificador = armazenamento.getItem(CHAVE)
  if (!identificador) {
    identificador = crypto.randomUUID()
    armazenamento.setItem(CHAVE, identificador)
  }
  const plataforma = plataformaDe(userAgent)
  return { identificador, plataforma, nome: `${NOMES[plataforma]} (${navegadorDe(userAgent)})` }
}
