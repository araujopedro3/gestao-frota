import type { BancoDoUsuario, OperacaoNaFila } from './banco.ts'

/**
 * Operações offline (docs/SINCRONIZACAO.md §3). O aparelho não manda "o estado novo da viagem"; manda a INTENÇÃO
 * ("iniciar com KM 81.000 em 08/12"), e o servidor revalida tudo contra o estado dele.
 */
export type TipoOperacao = 'INICIAR_VIAGEM' | 'FINALIZAR_VIAGEM' | 'REGISTRAR_DESPESA' | 'CORRIGIR_DESPESA'
  | 'CANCELAR_DESPESA'
  // Só do gestor (Fase 6): o servidor confere o papel em cada uma.
  | 'CRIAR_VIAGEM' | 'ALTERAR_VIAGEM' | 'CANCELAR_VIAGEM' | 'ACEITAR_DIVERGENCIA_KM' | 'REGISTRAR_RECEBIMENTO'
  | 'ESTORNAR_RECEBIMENTO' | 'CRIAR_CAMINHAO' | 'ALTERAR_CAMINHAO' | 'DESATIVAR_CAMINHAO' | 'REATIVAR_CAMINHAO'

export type Entidade = 'VIAGEM' | 'DESPESA' | 'RECEBIMENTO' | 'CAMINHAO' | 'REGISTRO_KM'

export interface Operacao {
  id: string
  usuarioId: string
  dispositivoId: string
  tipo: TipoOperacao
  entidade: Entidade
  entidadeId: string
  dependeDe: string[]
  criadoEmDispositivo: string
  versaoFormato: 1
  dados: Record<string, unknown>
}

export type Situacao = 'ACEITA' | 'REJEITADA' | 'CONFLITO' | 'ADIADA'

export interface ResultadoOperacao {
  id: string
  situacao: Situacao
  repetida?: boolean
  avisos?: string[]
  codigo?: string
  mensagem?: string
  sugestao?: string
  /** CONFLITO: os conflitos abertos para o gestor e os campos que foram aplicados mesmo assim. */
  conflitos?: string[]
  aplicados?: string[]
}

/** Campo alterado com o valor que a pessoa VIU (base) e o novo: o servidor combina por campo (§6.1). */
export type Campos = Record<string, { base: string | null; novo: string | null }>

/** Campos de uma viagem nova, no formato da API (frete "12000.00"). */
export interface DadosNovaViagem {
  motoristaId: string
  caminhaoId: string
  cliente: string
  origem: string
  destino: string
  carga: string | null
  pesoKg: string | null
  observacoes: string | null
  valorFrete: string
  /** Fase 10 (V8): coleta, entrega, data prevista e valores da carga, todos opcionais. */
  coletaLocal?: string | null
  coletaEndereco?: string | null
  coletaInfo?: string | null
  entregaLocal?: string | null
  entregaEndereco?: string | null
  entregaInfo?: string | null
  dataPrevistaEntrega?: string | null
  valorCarga?: string | null
  outrosValores?: string | null
  outrosValoresDescricao?: string | null
}

/** O que a tela pede; o resto (IDs, autor, dependências) é preenchido aqui. justificativa: só o gestor manda. */
export type Pedido =
  | { tipo: 'INICIAR_VIAGEM'; viagemId: string; km: number; data: string; justificativa?: string }
  | { tipo: 'FINALIZAR_VIAGEM'; viagemId: string; km: number; data: string; justificativa?: string; observacao?: string }
  | { tipo: 'REGISTRAR_DESPESA'; viagemId: string; despesaId?: string; categoria: string; valor: string
      litros: string | null; data: string; descricao: string | null; justificativa?: string | null
      /** Só o gestor, só em multa. */
      responsavelId?: string | null }
  | { tipo: 'CORRIGIR_DESPESA'; viagemId: string; despesaId: string; campos: Campos; justificativa?: string | null }
  | { tipo: 'CANCELAR_DESPESA'; viagemId: string; despesaId: string; motivo: string }
  | { tipo: 'CRIAR_VIAGEM'; viagemId: string; dados: DadosNovaViagem }
  | { tipo: 'ALTERAR_VIAGEM'; viagemId: string; campos: Campos; justificativa: string | null }
  | { tipo: 'CANCELAR_VIAGEM'; viagemId: string; motivo: string }
  | { tipo: 'ACEITAR_DIVERGENCIA_KM'; viagemId: string; registroId: string; justificativa: string }
  | { tipo: 'REGISTRAR_RECEBIMENTO'; viagemId: string; recebimentoId?: string; valor: string; data: string
      forma: string; descricao: string | null }
  | { tipo: 'ESTORNAR_RECEBIMENTO'; viagemId: string; recebimentoId: string; motivo: string }
  | { tipo: 'CRIAR_CAMINHAO'; caminhaoId: string; placa: string; modelo: string; ano: string; capacidadeKg: string
      kmAtual: number | null }
  | { tipo: 'ALTERAR_CAMINHAO'; caminhaoId: string; campos: Campos }
  | { tipo: 'DESATIVAR_CAMINHAO' | 'REATIVAR_CAMINHAO'; caminhaoId: string }

export interface Autor {
  usuarioId: string
  dispositivoId: string
}

/** Monta a operação SEM gravar: função pura, testada à parte. */
export function montar(pedido: Pedido, autor: Autor, filaAtual: OperacaoNaFila[],
                       agora = new Date(), novoId: () => string = () => crypto.randomUUID()): OperacaoNaFila {
  const base = {
    id: novoId(), usuarioId: autor.usuarioId, dispositivoId: autor.dispositivoId, criadoEmDispositivo: agora.toISOString(),
    versaoFormato: 1 as const, viagemId: 'viagemId' in pedido ? pedido.viagemId : '', tentativas: 0,
  }
  /** IDs das operações na fila que satisfazem o filtro (as que precisam chegar antes desta). */
  const antes = (filtro: (o: OperacaoNaFila) => boolean) => filaAtual.filter(filtro).map((o) => o.id)
  /** Tudo o que ainda está na fila sobre a própria viagem (criação, início, alterações). */
  const daViagem = (viagemId: string) => (o: OperacaoNaFila) => o.entidade === 'VIAGEM' && o.entidadeId === viagemId
  const comJustificativa = (dados: Record<string, unknown>, j?: string | null) => (j ? { ...dados, justificativa: j } : dados)
  switch (pedido.tipo) {
    case 'INICIAR_VIAGEM':
      return { ...base, tipo: pedido.tipo, entidade: 'VIAGEM', entidadeId: pedido.viagemId,
        dependeDe: antes(daViagem(pedido.viagemId)),
        dados: comJustificativa({ kmInicial: pedido.km, dataSaida: pedido.data }, pedido.justificativa) }
    case 'FINALIZAR_VIAGEM':
      // Só finaliza depois de TUDO que foi feito nesta viagem ter chegado: início, despesas, correções.
      return { ...base, tipo: pedido.tipo, entidade: 'VIAGEM', entidadeId: pedido.viagemId,
        dependeDe: antes((o) => o.viagemId === pedido.viagemId),
        dados: comJustificativa({ kmFinal: pedido.km, dataChegada: pedido.data,
          ...(pedido.observacao?.trim() ? { observacao: pedido.observacao.trim() } : {}) }, pedido.justificativa) }
    case 'REGISTRAR_DESPESA':
      // A despesa só existe com a viagem em andamento: espera a criação e o início, se ainda não foram enviados.
      return { ...base, tipo: pedido.tipo, entidade: 'DESPESA', entidadeId: pedido.despesaId ?? novoId(),
        dependeDe: antes((o) => (o.tipo === 'INICIAR_VIAGEM' || o.tipo === 'CRIAR_VIAGEM')
          && o.entidadeId === pedido.viagemId),
        dados: comJustificativa({ viagemId: pedido.viagemId, categoria: pedido.categoria, valor: pedido.valor,
          litros: pedido.litros, data: pedido.data, descricao: pedido.descricao,
          ...(pedido.responsavelId ? { responsavelId: pedido.responsavelId } : {}) }, pedido.justificativa) }
    case 'CRIAR_VIAGEM':
      // Um caminhão cadastrado offline precisa chegar antes da viagem que o usa.
      return { ...base, tipo: pedido.tipo, entidade: 'VIAGEM', entidadeId: pedido.viagemId,
        dependeDe: antes((o) => o.entidade === 'CAMINHAO' && o.entidadeId === pedido.dados.caminhaoId),
        dados: { ...pedido.dados } }
    case 'ALTERAR_VIAGEM': {
      const caminhao = pedido.campos.caminhaoId?.novo
      return { ...base, tipo: pedido.tipo, entidade: 'VIAGEM', entidadeId: pedido.viagemId,
        dependeDe: antes((o) => daViagem(pedido.viagemId)(o) || (o.entidade === 'CAMINHAO' && o.entidadeId === caminhao)),
        dados: comJustificativa({ campos: pedido.campos }, pedido.justificativa) }
    }
    case 'CANCELAR_VIAGEM':
      return { ...base, tipo: pedido.tipo, entidade: 'VIAGEM', entidadeId: pedido.viagemId,
        dependeDe: antes((o) => o.viagemId === pedido.viagemId), dados: { motivo: pedido.motivo } }
    case 'ACEITAR_DIVERGENCIA_KM':
      return { ...base, tipo: pedido.tipo, entidade: 'REGISTRO_KM', entidadeId: pedido.registroId,
        dependeDe: [], dados: { justificativa: pedido.justificativa } }
    case 'REGISTRAR_RECEBIMENTO':
      // Depois da criação e das mudanças de frete ainda na fila (o recebido não pode passar do frete).
      return { ...base, tipo: pedido.tipo, entidade: 'RECEBIMENTO', entidadeId: pedido.recebimentoId ?? novoId(),
        dependeDe: antes(daViagem(pedido.viagemId)),
        dados: { viagemId: pedido.viagemId, valor: pedido.valor, data: pedido.data, forma: pedido.forma,
          descricao: pedido.descricao } }
    case 'ESTORNAR_RECEBIMENTO':
      return { ...base, tipo: pedido.tipo, entidade: 'RECEBIMENTO', entidadeId: pedido.recebimentoId,
        dependeDe: antes((o) => o.entidadeId === pedido.recebimentoId), dados: { motivo: pedido.motivo } }
    case 'CRIAR_CAMINHAO':
      return { ...base, tipo: pedido.tipo, entidade: 'CAMINHAO', entidadeId: pedido.caminhaoId, dependeDe: [],
        dados: { placa: pedido.placa, modelo: pedido.modelo, ano: pedido.ano, capacidadeKg: pedido.capacidadeKg,
          kmAtual: pedido.kmAtual } }
    case 'ALTERAR_CAMINHAO':
    case 'DESATIVAR_CAMINHAO':
    case 'REATIVAR_CAMINHAO':
      return { ...base, tipo: pedido.tipo, entidade: 'CAMINHAO', entidadeId: pedido.caminhaoId,
        // Desativar espera o fim das viagens que usam o caminhão e ainda estão na fila (C5).
        dependeDe: antes((o) => o.entidadeId === pedido.caminhaoId
          || (pedido.tipo === 'DESATIVAR_CAMINHAO' && o.tipo === 'FINALIZAR_VIAGEM')),
        dados: pedido.tipo === 'ALTERAR_CAMINHAO' ? { campos: pedido.campos } : {} }
    case 'CORRIGIR_DESPESA':
    case 'CANCELAR_DESPESA':
      // Depois do lançamento e das correções anteriores da MESMA despesa.
      return { ...base, tipo: pedido.tipo, entidade: 'DESPESA', entidadeId: pedido.despesaId,
        dependeDe: filaAtual.filter((o) => o.entidadeId === pedido.despesaId).map((o) => o.id),
        dados: pedido.tipo === 'CANCELAR_DESPESA' ? { motivo: pedido.motivo }
          : comJustificativa({ campos: pedido.campos }, pedido.justificativa) }
  }
}

/** Grava na fila. Uma operação criada NUNCA é alterada depois: corrigir é sempre uma operação nova. */
export async function enfileirar(banco: BancoDoUsuario, pedido: Pedido, autor: Autor): Promise<OperacaoNaFila> {
  return banco.transaction('rw', banco.fila, async () => {
    const op = montar(pedido, autor, await banco.fila.toArray())
    await banco.fila.add(op)
    return op
  })
}

/** O que vai para o servidor: só os campos do formato, sem os de controle local. */
export function paraEnvio(op: OperacaoNaFila | Operacao): Operacao {
  const { id, usuarioId, dispositivoId, tipo, entidade, entidadeId, dependeDe, criadoEmDispositivo, versaoFormato,
    dados } = op
  return { id, usuarioId, dispositivoId, tipo, entidade, entidadeId, dependeDe, criadoEmDispositivo, versaoFormato,
    dados }
}

/** Descrição curta para a lista de pendências ("Despesa de R$ 87,30", "Finalizar viagem"). */
export const NOME_OPERACAO: Record<TipoOperacao, string> = {
  INICIAR_VIAGEM: 'Início da viagem',
  FINALIZAR_VIAGEM: 'Fim da viagem',
  REGISTRAR_DESPESA: 'Despesa lançada',
  CORRIGIR_DESPESA: 'Correção de despesa',
  CANCELAR_DESPESA: 'Cancelamento de despesa',
  CRIAR_VIAGEM: 'Viagem criada',
  ALTERAR_VIAGEM: 'Alteração da viagem',
  CANCELAR_VIAGEM: 'Cancelamento da viagem',
  ACEITAR_DIVERGENCIA_KM: 'Divergência de KM aceita',
  REGISTRAR_RECEBIMENTO: 'Recebimento registrado',
  ESTORNAR_RECEBIMENTO: 'Estorno de recebimento',
  CRIAR_CAMINHAO: 'Caminhão cadastrado',
  ALTERAR_CAMINHAO: 'Alteração do caminhão',
  DESATIVAR_CAMINHAO: 'Caminhão desativado',
  REATIVAR_CAMINHAO: 'Caminhão reativado',
}
