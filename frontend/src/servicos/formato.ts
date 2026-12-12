/**
 * Formatação para exibição (pt-BR, R$, dd/mm/aaaa, America/Sao_Paulo).
 * Os valores monetários chegam da API como TEXTO decimal (ex.: "1234.50") para não perder precisão;
 * cálculos financeiros são feitos no servidor, nunca aqui.
 */
const ZONA = 'America/Sao_Paulo'

const data = new Intl.DateTimeFormat('pt-BR', { timeZone: ZONA, day: '2-digit', month: '2-digit', year: 'numeric' })
const dataHora = new Intl.DateTimeFormat('pt-BR', { timeZone: ZONA, day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' })

/**
 * "1234.5" → "R$ 1.234,50". Trabalha só com o texto, sem converter para número: nem na exibição o valor passa
 * por ponto flutuante. Mais de 2 casas é arredondado meio-para-cima (ex.: indicadores calculados).
 */
export function formatarMoeda(valor: string): string {
  const t = formatarDecimal(valor, 2)
  // Negativo com o sinal antes do símbolo, como se escreve no Brasil: "-R$ 2.300,00" (prejuízo no painel).
  return t.startsWith('-') ? `-R$ ${t.slice(1)}` : `R$ ${t}`
}

/** "2.08" → "2,08"; "25000" → "25.000". Separadores brasileiros, a partir do texto decimal. */
export function formatarDecimal(valor: string, casas: number): string {
  const m = /^(-?)(\d+)(?:\.(\d+))?$/.exec(valor)
  if (!m) throw new Error(`Valor decimal inválido: ${valor}`)
  let inteiro = BigInt(m[2])
  let frac = (m[3] ?? '').padEnd(casas, '0')
  if (frac.length > casas) {
    let base = BigInt(frac.slice(0, casas) || '0')
    if (Number(frac[casas]) >= 5) base += 1n
    if (base >= 10n ** BigInt(casas)) { inteiro += 1n; base -= 10n ** BigInt(casas) }
    frac = casas ? base.toString().padStart(casas, '0') : ''
  }
  const agrupado = inteiro.toString().replace(/\B(?=(\d{3})+(?!\d))/g, '.')
  const negativo = m[1] && (inteiro > 0n || /[1-9]/.test(frac))
  return `${negativo ? '-' : ''}${agrupado}${casas ? `,${frac}` : ''}`
}

/** Data ISO (instante ou "aaaa-mm-dd") → "dd/mm/aaaa" no fuso de São Paulo. */
export function formatarData(iso: string): string {
  // "aaaa-mm-dd" é uma data civil, sem fuso: não pode "voltar um dia" ao converter.
  const civil = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso)
  if (civil) return `${civil[3]}/${civil[2]}/${civil[1]}`
  return data.format(new Date(iso))
}

export function formatarDataHora(iso: string): string {
  return dataHora.format(new Date(iso))
}

/**
 * Formata ENQUANTO a pessoa digita, no jeito brasileiro: ponto separando milhares e vírgula antes dos decimais.
 * Ex.: "100050" → "100.050" (KM, casas = 0); "125040" → "125.040" e "1250,4" → "1.250,4" (R$, casas = 2).
 * Não arredonda nem completa casas: só organiza o que foi digitado. A conversão para a API continua sendo
 * paraDecimalDaApi, que já entende "1.250,40".
 */
export function formatarDigitado(texto: string, casas: number): string {
  const t = texto.replace(/[^\d,]/g, '')
  const virgula = casas > 0 ? t.indexOf(',') : -1
  const inteiro = (virgula >= 0 ? t.slice(0, virgula) : t.replace(/,/g, '')).replace(/^0+(?=\d)/, '')
  const agrupado = inteiro.replace(/\B(?=(\d{3})+(?!\d))/g, '.')
  if (virgula < 0) return agrupado
  return `${agrupado || '0'},${t.slice(virgula + 1).replace(/,/g, '').slice(0, casas)}`
}

/** Quantos caracteres "de verdade" (dígitos e vírgula) há antes da posição do cursor: o que o cursor precisa manter. */
export function significativosAntes(texto: string, posicao: number): number {
  return texto.slice(0, posicao).replace(/[^\d,]/g, '').length
}

/** Posição no texto formatado depois de {@code n} caracteres significativos (para recolocar o cursor). */
export function posicaoDepois(formatado: string, n: number): number {
  if (n === 0) return 0
  let vistos = 0
  for (let i = 0; i < formatado.length; i++) {
    if (/[\d,]/.test(formatado[i]) && ++vistos === n) return i + 1
  }
  return formatado.length
}

/**
 * Onde está a vírgula decimal do KM digitado, ou -1. O hodômetro marca décimos ("256.836,5"), e o teclado do
 * celular pode ter só ponto ou só vírgula. Regra: o ÚLTIMO separador ("," ou ".") é decimal se tiver no máximo
 * 1 dígito depois dele; com 2 ou mais, todos os separadores são de milhar ("257.502", "257,502").
 */
function separadorDecimalDoKm(t: string): number {
  const ultimo = Math.max(t.lastIndexOf(','), t.lastIndexOf('.'))
  return ultimo >= 0 && t.length - ultimo - 1 <= 1 ? ultimo : -1
}

/**
 * Formata o KM ENQUANTO a pessoa digita: "256836.5", "256836,5" e "256,836.5" viram "256.836,5". A casa decimal
 * aparece na tela para a pessoa ver que foi entendida, mas não é gravada (ver lerKm).
 */
export function formatarKmDigitado(texto: string): string {
  const t = texto.replace(/[^\d.,]/g, '')
  const sep = separadorDecimalDoKm(t)
  const inteiro = (sep >= 0 ? t.slice(0, sep) : t).replace(/\D/g, '').replace(/^0+(?=\d)/, '')
  const agrupado = inteiro.replace(/\B(?=(\d{3})+(?!\d))/g, '.')
  return sep >= 0 ? `${agrupado || '0'},${t.slice(sep + 1)}` : agrupado
}

/** KM digitado → número inteiro de quilômetros; a casa decimal é descartada ("256.836,5" → 256836). Vazio: null. */
export function lerKm(texto: string): number | null {
  const inteiro = formatarKmDigitado(texto).split(',')[0].replace(/\./g, '')
  return inteiro === '' ? null : Number(inteiro)
}

/** Se o KM digitado tem casa decimal (para avisar que ela não vai ser gravada). */
export function kmComDecimal(texto: string): boolean {
  return formatarKmDigitado(texto).includes(',')
}

/** Como significativosAntes, mas o separador decimal do KM conta mesmo se foi digitado como ponto. */
export function significativosAntesKm(texto: string, posicao: number): number {
  const t = texto.replace(/[^\d.,]/g, '')
  const sep = separadorDecimalDoKm(t)
  const antes = texto.slice(0, posicao).replace(/[^\d.,]/g, '')
  return antes.replace(/\D/g, '').length + (sep >= 0 && sep < antes.length ? 1 : 0)
}

/** Texto em cinza dentro do campo de KM: o último KM conhecido, só como base para a pessoa conferir. */
export function referenciaKm(km: number | null | undefined): string | undefined {
  return km == null ? undefined : formatarDigitado(String(km), 0)
}
