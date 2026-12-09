/**
 * Fórmulas da ficha da viagem (D-025), com inteiros exatos (BigInt). Nunca `Number` para dinheiro:
 * 0.1 + 0.2 !== 0.3 em ponto flutuante. Arredondamento meio-para-cima, só no resultado exibido.
 */

/** "1234.5" → 123450n (centavos). Aceita só o texto decimal que a API envia. */
export function centavos(texto: string): bigint {
  const m = /^(-?)(\d+)(?:\.(\d{1,2}))?$/.exec(texto)
  if (!m) throw new Error(`Valor monetário inválido: ${texto}`)
  const v = BigInt(m[2]) * 100n + BigInt((m[3] ?? '').padEnd(2, '0') || '0')
  return m[1] ? -v : v
}

/** Escala genérica: "480.5" com 3 casas → 480500n. */
function escalar(texto: string, casas: number): bigint {
  const m = /^(\d+)(?:\.(\d+))?$/.exec(texto)
  if (!m) throw new Error(`Número inválido: ${texto}`)
  const frac = (m[2] ?? '').padEnd(casas, '0')
  if (frac.length > casas) throw new Error(`Casas demais: ${texto}`)
  return BigInt(m[1]) * 10n ** BigInt(casas) + BigInt(frac || '0')
}

/** n / d arredondado meio-para-cima (afastando do zero). */
function dividir(n: bigint, d: bigint): bigint {
  if (d === 0n) throw new Error('Divisão por zero')
  const negativo = (n < 0n) !== (d < 0n)
  const a = n < 0n ? -n : n
  const b = d < 0n ? -d : d
  const q = (a * 2n + b) / (2n * b)
  return negativo ? -q : q
}

/** Inteiro em unidades de 10^-casas → texto decimal ("640000", 2 → "6400.00"). */
function texto(v: bigint, casas: number): string {
  const neg = v < 0n
  const s = (neg ? -v : v).toString().padStart(casas + 1, '0')
  const r = casas ? `${s.slice(0, -casas)}.${s.slice(-casas)}` : s
  return neg ? `-${r}` : r
}

export interface Indicadores {
  lucro: string
  margemPercentual: string | null
  fretePorKm: string | null
  custoPorKm: string | null
  fretePorTonelada: string | null
  consumoKmPorLitro: string | null
}

/**
 * @param km quilômetros rodados (nulo se a viagem não terminou)
 * @param pesoKg texto decimal; @param litros total de combustível com litros informados
 */
export function indicadores(frete: string, despesas: string, km: number | null, pesoKg: string | null,
  litros: string | null): Indicadores {
  const f = centavos(frete)
  const d = centavos(despesas)
  const lucro = f - d
  const k = km && km > 0 ? BigInt(km) : null
  const pesoGramas = pesoKg ? escalar(pesoKg, 3) : null       // kg com 3 casas = gramas
  const litrosMl = litros ? escalar(litros, 3) : null
  return {
    lucro: texto(lucro, 2),
    // margem % com 2 casas: lucro/frete × 100 × 100 (centésimos de ponto percentual)
    margemPercentual: f > 0n ? texto(dividir(lucro * 10000n, f), 2) : null,
    fretePorKm: k ? texto(dividir(f, k), 2) : null,
    custoPorKm: k ? texto(dividir(d, k), 2) : null,
    // frete por tonelada: centavos ÷ (gramas / 1.000.000)
    fretePorTonelada: pesoGramas && pesoGramas > 0n ? texto(dividir(f * 1_000_000n, pesoGramas), 2) : null,
    // km/L com 2 casas: km × 100 ÷ (ml / 1000)
    consumoKmPorLitro: k && litrosMl && litrosMl > 0n ? texto(dividir(k * 100n * 1000n, litrosMl), 2) : null,
  }
}

/**
 * Consumo médio da viagem em texto (Fase 10, etapa 10.4), igual para motorista e gestor. Sem litros ou sem o KM
 * final, NÃO estima: diz por que não dá para calcular.
 */
export function consumoDaViagem(v: { status: string; kmInicial: number | null; kmFinal: number | null },
  despesas: { categoria: string; litros: string | null; cancelada: boolean }[]): string {
  if (v.kmInicial === null || v.kmFinal === null) {
    return v.status === 'CANCELADA' ? 'Não é possível calcular: a viagem não foi concluída'
      : 'Calculado ao finalizar a viagem'
  }
  const litros = despesas.filter((d) => !d.cancelada && d.categoria === 'COMBUSTIVEL' && d.litros).map((d) => d.litros!)
  if (litros.length === 0) return 'Não é possível calcular: nenhum abastecimento com litros'
  const km = v.kmFinal - v.kmInicial
  if (km <= 0) return 'Não é possível calcular: nenhum KM rodado'
  const consumo = indicadores('0', '0', km, null, somar(litros, 3)).consumoKmPorLitro
  return consumo ? `${consumo.replace('.', ',')} km/L` : 'Não é possível calcular: litros zerados'
}

/** Soma textos decimais com até `casas` casas, sem ponto flutuante (ex.: litros das notas de combustível). */
export function somar(textos: string[], casas: number): string {
  return texto(textos.reduce((t, x) => t + escalar(x, casas), 0n), casas)
}
