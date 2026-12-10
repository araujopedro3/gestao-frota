/**
 * Tipos das respostas de caminhões, viagens e financeiro (docs/API.md §3–§5). Dinheiro, peso e litros chegam
 * como TEXTO decimal. O tipo do motorista é outro, sem nenhum campo financeiro: o servidor nem os envia.
 */

export type StatusViagem = 'PLANEJADA' | 'EM_ANDAMENTO' | 'CONCLUIDA' | 'CANCELADA'

export const NOME_STATUS: Record<StatusViagem, string> = {
  PLANEJADA: 'Planejada', EM_ANDAMENTO: 'Em andamento', CONCLUIDA: 'Concluída', CANCELADA: 'Cancelada',
}

export const COR_STATUS: Record<StatusViagem, string> = {
  PLANEJADA: 'bg-azul-suave text-placa',
  EM_ANDAMENTO: 'bg-faixa text-tinta',
  CONCLUIDA: 'bg-verde-suave text-verde',
  CANCELADA: 'bg-concreto text-asfalto-suave',
}

export interface Caminhao {
  id: string
  versao: number
  placa: string
  modelo: string
  ano: number
  capacidadeKg: string
  ativo: boolean
  ultimaKmConhecida: number | null
}

import type { DetalhesNaViagem, ValoresNaViagem } from './detalhesViagem.ts'

/** Fase 10 (V8): o gestor recebe os detalhes e os valores da carga; o motorista, só os detalhes. */
export interface ViagemGestor extends DetalhesNaViagem, ValoresNaViagem {
  id: string
  versao: number
  status: StatusViagem
  motorista: { id: string; nome: string }
  caminhao: { id: string; placa: string; modelo: string; ultimaKm?: number | null }
  cliente: string | null
  origem: string
  destino: string
  carga: string | null
  pesoKg: string | null
  kmInicial: number | null
  kmFinal: number | null
  dataSaida: string | null
  dataChegada: string | null
  valorFrete: string
  totalDespesas: string
  totalRecebido: string
  observacoes: string | null
  motivoCancelamento: string | null
  alertas: { id: string; kmInformado: number; kmEsperado: number | null; diferenca: number | null }[]
  /** Fase 10: o que quem finalizou escreveu. Dados antigos do aparelho podem não ter o campo. */
  observacoesFinalizacao?: string | null
  /** Momento em que terminou (finalizada ou cancelada), pelo relógio do servidor. Dados antigos podem não ter. */
  encerradaEm?: string | null
}

export interface ViagemMotorista extends DetalhesNaViagem {
  id: string
  versao: number
  status: StatusViagem
  /** ultimaKm: último KM conhecido do painel, só como referência (dados antigos do aparelho podem não ter). */
  caminhao: { placa: string; modelo: string; ultimaKm?: number | null }
  cliente: string | null
  origem: string
  destino: string
  carga: string | null
  pesoKg: string | null
  kmInicial: number | null
  kmFinal: number | null
  dataSaida: string | null
  dataChegada: string | null
  observacoes: string | null
  /** Fase 10: o que quem finalizou escreveu. Dados antigos do aparelho podem não ter o campo. */
  observacoesFinalizacao?: string | null
  /** Momento em que terminou (finalizada ou cancelada), pelo relógio do servidor. Dados antigos podem não ter. */
  encerradaEm?: string | null
}

/** Resposta das ações: a viagem atualizada e os avisos que não impediram a operação. */
export interface Acao<V> {
  viagem: V
  avisos: string[]
}

export type Categoria = 'COMBUSTIVEL' | 'PEDAGIO' | 'ALIMENTACAO' | 'HOSPEDAGEM' | 'MANUTENCAO' | 'TROCA_PECAS' | 'REPARO'
  | 'CHAPA' | 'MULTA' | 'OUTROS'

export const NOME_CATEGORIA: Record<Categoria, string> = {
  COMBUSTIVEL: 'Combustível', PEDAGIO: 'Pedágio', ALIMENTACAO: 'Alimentação', HOSPEDAGEM: 'Hospedagem',
  MANUTENCAO: 'Manutenção', TROCA_PECAS: 'Troca de peças', REPARO: 'Reparos', CHAPA: 'Chapa (carga e descarga)',
  MULTA: 'Multa', OUTROS: 'Outros',
}

export interface Despesa {
  id: string
  versao: number
  viagemId: string
  categoria: Categoria
  valor: string
  litros: string | null
  data: string
  descricao: string | null
  cancelada: boolean
  motivoCancelamento: string | null
  /**
   * Só em multa (Fase 10). O gestor recebe sempre; o motorista, só quando o responsável é ele mesmo (o servidor
   * apaga o campo nos outros casos).
   */
  responsavelId?: string | null
  /**
   * Só na visão do motorista (10.4, D-051): ele vê todas as despesas da viagem, e esta marca diz quais ele mesmo
   * lançou (as únicas que pode cancelar). Ausente = lançada neste aparelho e ainda não enviada, ou visão do gestor.
   */
  lancadaPorVoce?: boolean
}

export type Forma = 'PIX' | 'DINHEIRO' | 'TRANSFERENCIA' | 'BOLETO' | 'CHEQUE' | 'CARTAO' | 'OUTRO'

export const NOME_FORMA: Record<Forma, string> = {
  PIX: 'Pix', DINHEIRO: 'Dinheiro', TRANSFERENCIA: 'Transferência', BOLETO: 'Boleto', CHEQUE: 'Cheque',
  CARTAO: 'Cartão', OUTRO: 'Outro',
}

export interface Recebimento {
  id: string
  versao?: number
  viagemId: string
  valor: string
  data: string
  forma: Forma
  descricao: string | null
  estornado: boolean
  motivoEstorno: string | null
}

export interface ItemHistorico {
  id: string
  evento: string
  detalhes?: Record<string, unknown> | null
  usuario?: { id: string; nome: string }
  ocorridoEm: string
}

export const NOME_EVENTO: Record<string, string> = {
  CRIADA: 'Viagem criada', INICIADA: 'Viagem iniciada', FINALIZADA: 'Viagem finalizada',
  CANCELADA: 'Viagem cancelada', MOTORISTA_ALTERADO: 'Motorista trocado', CAMINHAO_ALTERADO: 'Caminhão trocado',
  KM_CORRIGIDO: 'KM corrigido', FRETE_ALTERADO: 'Frete alterado', DADOS_ALTERADOS: 'Dados alterados', AVISO: 'Aviso',
}

export interface LeituraKm {
  id: string
  caminhaoId: string
  placa: string
  viagemId: string | null
  tipo: 'INICIAL' | 'FINAL' | 'CORRECAO'
  km: number
  kmEsperado: number | null
  diferenca: number | null
  situacao: 'SEM_ALERTA' | 'ABERTO' | 'ACEITO' | 'CORRIGIDO' | null
  justificativa: string | null
  registradoPor: string
  registradoEm: string
}

/** Textos dos avisos que o servidor devolve junto com a ação (não bloqueiam nada). */
export const TEXTO_AVISO: Record<string, string> = {
  KM_DIVERGENTE: 'O KM informado é diferente do último KM conhecido do caminhão. O gestor vai conferir.',
  PESO_ACIMA_DA_CAPACIDADE: 'O peso da carga passa da capacidade cadastrada do caminhão.',
  DATA_FORA_DO_PERIODO: 'A data da despesa está fora do período da viagem.',
  GUARDADO_NO_APARELHO: 'Sem conexão agora: ficou guardado neste aparelho e será enviado sozinho quando a internet voltar.',
  CONFLITO: 'Outra pessoa mudou o mesmo dado enquanto você estava sem conexão. O gestor vai decidir qual valor fica.',
}

/** Hoje em São Paulo, no formato aaaa-mm-dd que o campo de data e a API usam. */
export function hojeIso(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Sao_Paulo' }).format(new Date())
}

/**
 * Converte o que a pessoa digitou ("1.234,50", "1234,5", "1234.50") para o texto decimal da API ("1234.50").
 * Devolve null se não for um número com no máximo `casas` casas decimais.
 */
export function paraDecimalDaApi(digitado: string, casas = 2): string | null {
  let t = digitado.trim().replace(/^R\$\s*/, '')
  if (t === '') return null
  if (t.includes(',')) t = t.replace(/\./g, '').replace(',', '.')
  // Sem vírgula, "10.000" ou "1.250.000" é separador de milhar (como se escreve no Brasil), não decimal.
  else if (/^\d{1,3}(\.\d{3})+$/.test(t)) t = t.replace(/\./g, '')
  const m = /^(\d+)(?:\.(\d+))?$/.exec(t)
  if (!m || (m[2] ?? '').length > casas) return null
  const inteiro = m[1].replace(/^0+(?=\d)/, '')
  return casas === 0 ? inteiro : `${inteiro}.${(m[2] ?? '').padEnd(casas, '0')}`
}
