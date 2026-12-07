/**
 * Formatação para exibição (pt-BR, R$, dd/mm/aaaa, America/Sao_Paulo).
 * Os valores monetários chegam da API como TEXTO decimal (ex.: "1234.50") para não perder precisão;
 * cálculos financeiros são feitos no servidor, nunca aqui.
 */
const ZONA = 'America/Sao_Paulo'

const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })
const data = new Intl.DateTimeFormat('pt-BR', { timeZone: ZONA, day: '2-digit', month: '2-digit', year: 'numeric' })
const dataHora = new Intl.DateTimeFormat('pt-BR', { timeZone: ZONA, day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit' })

/** "1234.5" → "R$ 1.234,50". Usado só para exibir. */
export function formatarMoeda(valor: string): string {
  if (!/^-?\d+(\.\d+)?$/.test(valor)) throw new Error(`Valor monetário inválido: ${valor}`)
  return moeda.format(Number(valor))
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
