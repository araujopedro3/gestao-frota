/** Cidades já usadas pela frota (origem e destino), da mais frequente para a menos. */
export function cidadesUsadas(viagens: { origem: string; destino: string }[]): string[] {
  const vezes = new Map<string, number>()
  viagens.forEach((v) => [v.origem, v.destino].forEach((c) => vezes.set(c, (vezes.get(c) ?? 0) + 1)))
  return [...vezes.entries()].sort((a, b) => b[1] - a[1]).map(([c]) => c)
}

/** Sem acento e em minúsculas: "São Paulo" e "sao paulo" viram a mesma chave de busca. */
export function semAcento(texto: string): string {
  return texto.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim()
}

/** A lista normalizada uma vez só (5.571 nomes), e não a cada tecla. */
const normalizadas = new WeakMap<string[], string[]>()

function chaves(municipios: string[]): string[] {
  let r = normalizadas.get(municipios)
  if (!r) {
    r = municipios.map(semAcento)
    normalizadas.set(municipios, r)
  }
  return r
}

/**
 * Até {@code limite} sugestões para o que foi digitado. Ordem: cidades da frota que começam com o texto; depois
 * o município com o nome EXATO ("sao paulo" → São Paulo/SP antes de São Paulo das Missões/RS); depois os que
 * começam com o texto, dos nomes mais curtos para os mais longos; por fim os que só contêm o texto.
 * Com menos de 2 letras, só as da frota.
 */
export function sugerirCidades(digitado: string, daFrota: string[], municipios: string[], limite = 8): string[] {
  const q = semAcento(digitado)
  const r: string[] = []
  const adicionar = (c: string) => { if (r.length < limite && !r.includes(c)) r.push(c) }
  daFrota.filter((c) => q === '' || semAcento(c).startsWith(q)).forEach(adicionar)
  if (q.length < 2) return r
  const k = chaves(municipios)
  const comeca: number[] = []
  const contem: number[] = []
  k.forEach((c, i) => { if (c.startsWith(q)) comeca.push(i); else if (c.includes(q)) contem.push(i) })
  const exato = (i: number) => (k[i].slice(0, k[i].lastIndexOf('/')) === q ? 0 : 1)
  comeca.sort((a, b) => exato(a) - exato(b) || k[a].length - k[b].length)
  comeca.forEach((i) => adicionar(municipios[i]))
  contem.forEach((i) => adicionar(municipios[i]))
  return r
}
