/**
 * Painel do gestor (Fase 7, D-038): os números vêm prontos do servidor (GET /api/gestor/painel). Aqui só há
 * o que é da tela: atalhos de período, escala dos eixos e nomes. Dinheiro continua em texto decimal; a conversão
 * para número (Number) existe SÓ para posicionar as barras em pixels, nunca para conta que vire valor exibido.
 */

export interface Resultado {
  viagens: number
  frete: string
  despesas: string
  lucro: string
  margemPercentual: string | null
  km: number
  fretePorKm: string | null
  custoPorKm: string | null
  consumoKmPorLitro: string | null
}

export interface Grupo { id: string; nome: string; detalhe: string | null; resultado: Resultado }

export interface Painel {
  de: string
  ate: string
  resultado: Resultado
  caixa: { recebimentos: string; despesasPagas: string; saldo: string }
  aReceberGeral: string
  emAndamento: { viagens: number; frete: string }
  planejadas: { viagens: number; frete: string }
  mensal: { mes: string; frete: string; despesas: string; lucro: string }[]
  porCategoria: { categoria: string; total: string }[]
  porCaminhao: Grupo[]
  porMotorista: Grupo[]
  viagens: {
    id: string; dataChegada: string; origem: string; destino: string; placa: string; motorista: string
    frete: string; despesas: string; lucro: string; recebido: string; km: number | null
  }[]
}

export type Atalho = 'este-mes' | 'mes-passado' | 'seis-meses' | 'este-ano' | 'personalizado'

export const NOME_ATALHO: Record<Atalho, string> = {
  'este-mes': 'Este mês', 'mes-passado': 'Mês passado', 'seis-meses': 'Últimos 6 meses', 'este-ano': 'Este ano',
  personalizado: 'Outro período',
}

const dois = (n: number) => String(n).padStart(2, '0')

function ultimoDia(ano: number, mes: number): number {
  return new Date(Date.UTC(ano, mes, 0)).getUTCDate()     // dia 0 do mês seguinte = último dia deste
}

/** Mês deslocado: (2026, 1) com −1 → (2025, 12). */
function deslocar(ano: number, mes: number, delta: number): [number, number] {
  const t = ano * 12 + (mes - 1) + delta
  return [Math.floor(t / 12), (t % 12) + 1]
}

/** Período de um atalho, a partir de hoje (aaaa-mm-dd, em São Paulo). "Personalizado" não tem período próprio. */
export function periodoDoAtalho(atalho: Exclude<Atalho, 'personalizado'>, hoje: string): { de: string; ate: string } {
  const [ano, mes] = hoje.split('-').map(Number)
  switch (atalho) {
    case 'este-mes':
      return { de: `${ano}-${dois(mes)}-01`, ate: hoje }
    case 'mes-passado': {
      const [a, m] = deslocar(ano, mes, -1)
      return { de: `${a}-${dois(m)}-01`, ate: `${a}-${dois(m)}-${dois(ultimoDia(a, m))}` }
    }
    case 'seis-meses': {
      const [a, m] = deslocar(ano, mes, -5)
      return { de: `${a}-${dois(m)}-01`, ate: hoje }
    }
    case 'este-ano':
      return { de: `${ano}-01-01`, ate: hoje }
  }
}

const MESES = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez']

/** "2026-11" → "nov/26". */
export function nomeDoMes(aaaaMm: string): string {
  const [a, m] = aaaaMm.split('-')
  return `${MESES[Number(m) - 1]}/${a.slice(2)}`
}

/**
 * Marcas do eixo em números "redondos" (1, 2 ou 5 × 10ⁿ), no máximo `marcas` intervalos, cobrindo o maior valor.
 * Ex.: maior 13.400 → [0, 5.000, 10.000, 15.000].
 */
export function escala(maior: number, marcas = 4): number[] {
  if (!(maior > 0)) return [0]
  const bruto = maior / marcas
  const potencia = 10 ** Math.floor(Math.log10(bruto))
  const passo = [1, 2, 5, 10].map((f) => f * potencia).find((p) => p >= bruto) ?? 10 * potencia
  const r = [0]
  while (r[r.length - 1] < maior) r.push(r[r.length - 1] + passo)
  return r
}

const compacto = new Intl.NumberFormat('pt-BR', { notation: 'compact', maximumFractionDigits: 1 })

/** Rótulo de eixo: 15000 → "R$ 15 mil". Só para marcas do eixo; valores exatos usam formatarMoeda. */
export function moedaCompacta(n: number): string {
  return `R$ ${compacto.format(n)}`
}
