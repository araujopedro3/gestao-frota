import { formatarDecimal } from './formato.ts'
import { paraDecimalDaApi } from './operacao.ts'

/**
 * Fase 10, etapa 10.3: coleta e entrega detalhadas, data prevista de entrega e os valores da carga.
 * O motorista vê os detalhes; os valores da carga só existem para o gestor (o servidor nem os manda ao motorista).
 */
export interface DetalhesNaViagem {
  coletaLocal?: string | null
  coletaEndereco?: string | null
  coletaInfo?: string | null
  entregaLocal?: string | null
  entregaEndereco?: string | null
  entregaInfo?: string | null
  dataPrevistaEntrega?: string | null
}

export interface ValoresNaViagem {
  valorCarga?: string | null
  outrosValores?: string | null
  outrosValoresDescricao?: string | null
}

/** O que está digitado no formulário (texto da tela: "350.000,00"). */
export type FormDetalhes = Record<keyof DetalhesNaViagem | keyof ValoresNaViagem, string>

const TEXTOS = ['coletaLocal', 'coletaEndereco', 'coletaInfo', 'entregaLocal', 'entregaEndereco', 'entregaInfo',
  'outrosValoresDescricao'] as const

export function detalhesIniciais(v?: DetalhesNaViagem & ValoresNaViagem): FormDetalhes {
  const dinheiro = (x?: string | null) => (x ? formatarDecimal(x, 2) : '')
  return {
    coletaLocal: v?.coletaLocal ?? '', coletaEndereco: v?.coletaEndereco ?? '', coletaInfo: v?.coletaInfo ?? '',
    entregaLocal: v?.entregaLocal ?? '', entregaEndereco: v?.entregaEndereco ?? '', entregaInfo: v?.entregaInfo ?? '',
    dataPrevistaEntrega: v?.dataPrevistaEntrega ?? '', valorCarga: dinheiro(v?.valorCarga),
    outrosValores: dinheiro(v?.outrosValores), outrosValoresDescricao: v?.outrosValoresDescricao ?? '',
  }
}

/** Formulário → formato da API (vazio vira null). Devolve o erro em texto se algum valor estiver mal digitado. */
export function detalhesParaApi(f: FormDetalhes): { campos: Record<string, string | null> } | { erro: string } {
  const campos: Record<string, string | null> = {}
  for (const nome of TEXTOS) campos[nome] = f[nome].trim() || null
  campos.dataPrevistaEntrega = f.dataPrevistaEntrega || null
  for (const [nome, rotulo] of [['valorCarga', 'Valor da carga'], ['outrosValores', 'Outros valores']] as const) {
    const digitado = f[nome].trim()
    const valor = digitado ? paraDecimalDaApi(digitado) : null
    if (digitado && !valor) return { erro: `${rotulo}: informe em reais, por exemplo 350.000,00.` }
    campos[nome] = valor
  }
  return { campos }
}
