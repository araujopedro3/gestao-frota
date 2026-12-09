import type { BancoDoUsuario, OperacaoNaFila } from './banco.ts'

/**
 * Operações offline (docs/SINCRONIZACAO.md §3). O aparelho não manda "o estado novo da viagem"; manda a INTENÇÃO
 * ("iniciar com KM 81.000 em 08/12"), e o servidor revalida tudo contra o estado dele.
 */
export type TipoOperacao = 'INICIAR_VIAGEM' | 'FINALIZAR_VIAGEM' | 'REGISTRAR_DESPESA' | 'CORRIGIR_DESPESA'
  | 'CANCELAR_DESPESA'

export interface Operacao {
  id: string
  usuarioId: string
  dispositivoId: string
  tipo: TipoOperacao
  entidade: 'VIAGEM' | 'DESPESA'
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

/** O que a tela pede; o resto (IDs, autor, dependências) é preenchido aqui. */
export type Pedido =
  | { tipo: 'INICIAR_VIAGEM'; viagemId: string; km: number; data: string }
  | { tipo: 'FINALIZAR_VIAGEM'; viagemId: string; km: number; data: string }
  | { tipo: 'REGISTRAR_DESPESA'; viagemId: string; despesaId?: string; categoria: string; valor: string
      litros: string | null; data: string; descricao: string | null }
  | { tipo: 'CORRIGIR_DESPESA'; viagemId: string; despesaId: string
      campos: Record<string, { base: string | null; novo: string | null }> }
  | { tipo: 'CANCELAR_DESPESA'; viagemId: string; despesaId: string; motivo: string }

export interface Autor {
  usuarioId: string
  dispositivoId: string
}

/** Monta a operação SEM gravar: função pura, testada à parte. */
export function montar(pedido: Pedido, autor: Autor, filaAtual: OperacaoNaFila[],
                       agora = new Date(), novoId: () => string = () => crypto.randomUUID()): OperacaoNaFila {
  const base = {
    id: novoId(), usuarioId: autor.usuarioId, dispositivoId: autor.dispositivoId, criadoEmDispositivo: agora.toISOString(),
    versaoFormato: 1 as const, viagemId: pedido.viagemId, tentativas: 0,
  }
  switch (pedido.tipo) {
    case 'INICIAR_VIAGEM':
      return { ...base, tipo: pedido.tipo, entidade: 'VIAGEM', entidadeId: pedido.viagemId, dependeDe: [],
        dados: { kmInicial: pedido.km, dataSaida: pedido.data } }
    case 'FINALIZAR_VIAGEM':
      // Só finaliza depois de TUDO que foi feito nesta viagem ter chegado: início, despesas, correções.
      return { ...base, tipo: pedido.tipo, entidade: 'VIAGEM', entidadeId: pedido.viagemId,
        dependeDe: filaAtual.filter((o) => o.viagemId === pedido.viagemId).map((o) => o.id),
        dados: { kmFinal: pedido.km, dataChegada: pedido.data } }
    case 'REGISTRAR_DESPESA':
      // A despesa só existe com a viagem em andamento: espera o início, se ele ainda não foi enviado.
      return { ...base, tipo: pedido.tipo, entidade: 'DESPESA', entidadeId: pedido.despesaId ?? novoId(),
        dependeDe: filaAtual.filter((o) => o.tipo === 'INICIAR_VIAGEM' && o.entidadeId === pedido.viagemId)
          .map((o) => o.id),
        dados: { viagemId: pedido.viagemId, categoria: pedido.categoria, valor: pedido.valor, litros: pedido.litros,
          data: pedido.data, descricao: pedido.descricao } }
    case 'CORRIGIR_DESPESA':
    case 'CANCELAR_DESPESA':
      // Depois do lançamento e das correções anteriores da MESMA despesa.
      return { ...base, tipo: pedido.tipo, entidade: 'DESPESA', entidadeId: pedido.despesaId,
        dependeDe: filaAtual.filter((o) => o.entidadeId === pedido.despesaId).map((o) => o.id),
        dados: pedido.tipo === 'CANCELAR_DESPESA' ? { motivo: pedido.motivo } : { campos: pedido.campos } }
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
}
