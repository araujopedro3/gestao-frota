import { formatarData, formatarDecimal, formatarMoeda, lerKm } from './formato.ts'
import { NOME_CATEGORIA, paraDecimalDaApi, type Categoria } from './operacao.ts'

/** Conflito aberto (API.md §7): base, valor do servidor quando surgiu, valor atual e proposta. */
export interface Conflito {
  id: string
  entidade: 'VIAGEM' | 'DESPESA'
  entidadeId: string
  viagemId: string
  viagem: string
  campo: string
  base: string | null
  servidor: string | null
  atual: string | null
  proposto: string | null
  propostoPor: string | null
  criadoEm: string
  servidorAlteradoPor: string | null
  servidorAlteradoEm: string | null
  contexto: string | null
}

/** Operação de motorista recusada pelo servidor, esperando o gestor (SINCRONIZACAO.md §7). */
export interface PendenciaDaFrota {
  id: string
  motorista: string
  tipo: string
  entidade: string
  entidadeId: string
  viagemId: string | null
  viagem: string | null
  codigo: string | null
  mensagem: string | null
  dados: Record<string, unknown> | null
  criadoEmDispositivo: string | null
  processadoEm: string
  podeLancar: boolean
}

export const NOME_CAMPO: Record<string, string> = {
  cliente: 'Cliente', origem: 'Origem', destino: 'Destino', carga: 'Carga', pesoKg: 'Peso (kg)',
  observacoes: 'Observações', valorFrete: 'Frete', motoristaId: 'Motorista', caminhaoId: 'Caminhão',
  dataSaida: 'Data de saída', dataChegada: 'Data de chegada', kmInicial: 'KM na saída', kmFinal: 'KM na chegada',
  categoria: 'Categoria', valor: 'Valor', litros: 'Litros', data: 'Data', descricao: 'Descrição',
  responsavelId: 'Responsável pela multa',
  coletaLocal: 'Local da coleta', coletaEndereco: 'Endereço da coleta', coletaInfo: 'Informações da coleta',
  entregaLocal: 'Local da entrega', entregaEndereco: 'Endereço da entrega', entregaInfo: 'Informações da entrega',
  dataPrevistaEntrega: 'Entrega prevista', valorCarga: 'Valor da carga', outrosValores: 'Outros valores',
  outrosValoresDescricao: 'Descrição dos outros valores',
}

export const NOME_OPERACAO: Record<string, string> = {
  INICIAR_VIAGEM: 'Início de viagem', FINALIZAR_VIAGEM: 'Fim de viagem', REGISTRAR_DESPESA: 'Despesa',
  CORRIGIR_DESPESA: 'Correção de despesa', CANCELAR_DESPESA: 'Cancelamento de despesa',
}

/** Como o campo é digitado na resolução manual: número com casas, data ou texto livre. */
export type TipoDeCampo = { tipo: 'numero'; casas: number; moeda: boolean } | { tipo: 'data' } | { tipo: 'texto' }

export function tipoDoCampo(campo: string): TipoDeCampo {
  switch (campo) {
    case 'valorFrete': case 'valor': case 'valorCarga': case 'outrosValores': return { tipo: 'numero', casas: 2, moeda: true }
    case 'pesoKg': return { tipo: 'numero', casas: 2, moeda: false }
    case 'litros': return { tipo: 'numero', casas: 3, moeda: false }
    case 'kmInicial': case 'kmFinal': return { tipo: 'numero', casas: 0, moeda: false }
    case 'dataSaida': case 'dataChegada': case 'data': case 'dataPrevistaEntrega': return { tipo: 'data' }
    default: return { tipo: 'texto' }
  }
}

/** Valor do campo para leitura: R$, milhar, dd/mm/aaaa, nome da categoria; vazio vira "(vazio)". */
export function exibirValor(campo: string, valor: string | null): string {
  if (valor === null || valor === '') return '(vazio)'
  const t = tipoDoCampo(campo)
  if (t.tipo === 'numero') return t.moeda ? formatarMoeda(valor) : formatarDecimal(valor, t.casas)
  if (t.tipo === 'data') return formatarData(valor)
  if (campo === 'categoria') return NOME_CATEGORIA[valor as Categoria] ?? valor
  return valor
}

/** O que a pessoa digitou → texto da API ("1.234,50" → "1234.50"). null = inválido; '' = deixar vazio. */
export function valorParaApi(campo: string, digitado: string): string | null {
  const t = tipoDoCampo(campo)
  if (digitado.trim() === '') return ''
  // KM aceita a casa decimal do hodômetro e grava só a parte inteira ("256.836,5" → "256836").
  if (campo === 'kmInicial' || campo === 'kmFinal') return String(lerKm(digitado) ?? '')
  if (t.tipo === 'numero') return paraDecimalDaApi(digitado, t.casas)
  return digitado.trim()
}
