import { formatarData } from '../servicos/formato.ts'

/**
 * Busca de viagens no aparelho (melhoria pedida pelo dono em 09/12/2026): filtra a lista que já está guardada, então
 * funciona sem internet e responde enquanto a pessoa digita. Não muda o que cada papel recebe do servidor: o
 * motorista busca só nas viagens dele, e a viagem dele nem tem o nome do motorista.
 */
export interface ViagemBuscavel {
  id: string
  origem: string
  destino: string
  cliente: string | null
  carga: string | null
  caminhao: { placa: string }
  dataSaida: string | null
  dataChegada: string | null
  /** Só na viagem do gestor. */
  motorista?: { nome: string }
}

/** Minúsculas e sem acento: "São Paulo" vira "sao paulo". */
function normalizar(texto: string): string {
  return texto.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase()
}

/** Só letras e números: "ABC-1D23" vira "abc1d23" e "09/12" vira "0912" (placa com ou sem hífen, data com ou sem barra). */
function compactar(texto: string): string {
  return normalizar(texto).replace(/[^a-z0-9]/g, '')
}

function textosDa(v: ViagemBuscavel): string[] {
  return [v.origem, v.destino, v.cliente, v.carga, v.caminhao.placa, v.motorista?.nome,
    v.dataSaida && formatarData(v.dataSaida), v.dataChegada && formatarData(v.dataChegada)]
    .filter((t): t is string => Boolean(t))
}

/**
 * Viagens que contêm TODAS as palavras digitadas, cada uma em qualquer campo. Texto vazio devolve a lista inteira.
 * A ordem da lista recebida é mantida.
 */
export function buscarViagens<V extends ViagemBuscavel>(viagens: V[], texto: string): V[] {
  const palavras = normalizar(texto).split(/\s+/).filter(Boolean)
  if (palavras.length === 0) return viagens
  return viagens.filter((v) => {
    const textos = textosDa(v)
    const normais = textos.map(normalizar)
    const compactos = textos.map(compactar)
    return palavras.every((p) => {
      const pCompacta = compactar(p)
      return normais.some((t) => t.includes(p)) || (pCompacta !== '' && compactos.some((t) => t.includes(pCompacta)))
    })
  })
}
