import type { Despesa, ViagemMotorista } from '../servicos/operacao.ts'
import type { EventoLocal, OperacaoNaFila } from './banco.ts'

/**
 * O que a tela mostra = último estado vindo do servidor + operações ainda na fila, aplicadas na ordem em que a
 * pessoa as fez (docs/SINCRONIZACAO.md §5). Tudo que depende da fila ganha {@code pendente: true}, e a tela
 * mostra o selo "aguardando envio". Funções puras: não leem banco nem rede.
 */
export type ViagemLocal = ViagemMotorista & { pendente: boolean }
export type DespesaLocal = Despesa & { pendente: boolean }
export type EventoNaTela = EventoLocal & { pendente: boolean }

/** Campo opcional da operação: texto, ou null se não veio. */
export const textoOuNulo = (x: unknown): string | null => (typeof x === 'string' && x ? x : null)

export function viagemComFila(v: ViagemMotorista, fila: OperacaoNaFila[]): ViagemLocal {
  let r: ViagemLocal = { ...v, pendente: false }
  for (const op of fila) {
    if (op.entidadeId !== v.id) continue
    if (op.tipo === 'INICIAR_VIAGEM' && r.status === 'PLANEJADA') {
      r = { ...r, status: 'EM_ANDAMENTO', kmInicial: Number(op.dados.kmInicial),
        dataSaida: String(op.dados.dataSaida), pendente: true }
    } else if (op.tipo === 'FINALIZAR_VIAGEM' && r.status === 'EM_ANDAMENTO') {
      r = { ...r, status: 'CONCLUIDA', kmFinal: Number(op.dados.kmFinal),
        dataChegada: String(op.dados.dataChegada), observacoesFinalizacao: textoOuNulo(op.dados.observacao),
        pendente: true }
    }
  }
  return r
}

export function despesasComFila(viagemId: string, doServidor: Despesa[], fila: OperacaoNaFila[]): DespesaLocal[] {
  const porId = new Map<string, DespesaLocal>()
  doServidor.filter((d) => d.viagemId === viagemId).forEach((d) => porId.set(d.id, { ...d, pendente: false }))
  for (const op of fila) {
    if (op.viagemId !== viagemId || op.entidade !== 'DESPESA') continue
    const atual = porId.get(op.entidadeId)
    if (op.tipo === 'REGISTRAR_DESPESA' && !atual) {
      const d = op.dados
      porId.set(op.entidadeId, {
        id: op.entidadeId, versao: 0, viagemId, categoria: d.categoria as Despesa['categoria'], valor: String(d.valor),
        litros: (d.litros as string | null) ?? null, data: String(d.data), descricao: (d.descricao as string | null) ?? null,
        cancelada: false, motivoCancelamento: null, responsavelId: (d.responsavelId as string | undefined) ?? null,
        pendente: true,
      })
    } else if (op.tipo === 'CORRIGIR_DESPESA' && atual) {
      const campos = op.dados.campos as Record<string, { novo: string | null }>
      const mudado: DespesaLocal = { ...atual, pendente: true }
      for (const [nome, c] of Object.entries(campos)) {
        ;(mudado as unknown as Record<string, unknown>)[nome] = c.novo
      }
      porId.set(op.entidadeId, mudado)
    } else if (op.tipo === 'CANCELAR_DESPESA' && atual && !atual.cancelada) {
      porId.set(op.entidadeId, { ...atual, cancelada: true, motivoCancelamento: String(op.dados.motivo), pendente: true })
    }
  }
  // Mais recentes primeiro, como na lista online; as pendentes (lançadas agora) no topo.
  return [...porId.values()].sort((a, b) => Number(b.pendente) - Number(a.pendente) || b.data.localeCompare(a.data))
}

export function historicoComFila(viagemId: string, doServidor: EventoLocal[], fila: OperacaoNaFila[]): EventoNaTela[] {
  const eventos: EventoNaTela[] = doServidor.filter((h) => h.viagemId === viagemId).map((h) => ({ ...h, pendente: false }))
  for (const op of fila) {
    if (op.entidadeId !== viagemId) continue
    const evento = ({ INICIAR_VIAGEM: 'INICIADA', FINALIZAR_VIAGEM: 'FINALIZADA', CRIAR_VIAGEM: 'CRIADA',
      CANCELAR_VIAGEM: 'CANCELADA' } as Record<string, string>)[op.tipo]
    if (evento) {
      eventos.push({ id: op.id, viagemId, evento, ocorridoEm: op.criadoEmDispositivo, pendente: true,
        detalhes: typeof op.dados.motivo === 'string' ? { motivo: op.dados.motivo }
          : typeof op.dados.justificativa === 'string' ? { justificativa: op.dados.justificativa } : null })
    }
  }
  return eventos.sort((a, b) => a.ocorridoEm.localeCompare(b.ocorridoEm))
}

/** Atuais = planejadas e em andamento; o resto vai para "Anteriores". */
export function ehAtual(v: ViagemMotorista): boolean {
  return v.status === 'PLANEJADA' || v.status === 'EM_ANDAMENTO'
}
