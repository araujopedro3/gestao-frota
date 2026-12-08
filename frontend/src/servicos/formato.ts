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
  return `R$ ${formatarDecimal(valor, 2)}`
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
