import type { UsuarioResumo } from '../paginas/Usuarios.tsx'
import { somar } from '../servicos/financas.ts'
import type { Caminhao, Despesa, Recebimento, ViagemGestor } from '../servicos/operacao.ts'
import type { BancoDoUsuario, OperacaoNaFila } from './banco.ts'
import type { Campos, DadosNovaViagem } from './operacoes.ts'
import { despesasComFila, textoOuNulo } from './visao.ts'

/**
 * A frota como o gestor vê no aparelho (Fase 6): último estado vindo do servidor + operações ainda na fila, na
 * ordem em que foram feitas. Mesma ideia de visao.ts (motorista), com as operações do gestor. Funções puras.
 *
 * Os totais da viagem (despesas, recebido) são SOMADOS AQUI a partir das despesas e recebimentos guardados, e não
 * lidos da viagem: a viagem só chega de novo pelo pull quando ELA muda, e um pedágio lançado pelo motorista não
 * muda a viagem. Somar aqui mantém o resultado certo e já inclui o que está na fila.
 */
export type ViagemGestorLocal = ViagemGestor & { pendente: boolean }
export type RecebimentoLocal = Recebimento & { pendente: boolean }
export type CaminhaoLocal = Caminhao & { pendente: boolean }

export interface Frota {
  viagens: ViagemGestor[]
  despesas: Despesa[]
  recebimentos: Recebimento[]
  caminhoes: Caminhao[]
  usuarios: UsuarioResumo[]
  fila: OperacaoNaFila[]
}

/** Lê do banco local tudo o que as telas do gestor combinam. Cada banco tem UM papel: aqui, o de gestor. */
export async function lerFrota(banco: BancoDoUsuario): Promise<Frota> {
  const [viagens, despesas, recebimentos, caminhoes, usuarios, fila] = await Promise.all([
    banco.viagens.toArray() as unknown as Promise<ViagemGestor[]>, banco.despesas.toArray(),
    banco.recebimentos.toArray(), banco.caminhoes.toArray(), banco.usuarios.toArray(), banco.fila.orderBy('ordem').toArray(),
  ])
  return { viagens, despesas, recebimentos, caminhoes, usuarios, fila }
}

// ------------------------------------------------------------------ caminhões

export function caminhoesComFila(doServidor: Caminhao[], fila: OperacaoNaFila[]): CaminhaoLocal[] {
  const porId = new Map<string, CaminhaoLocal>(doServidor.map((c) => [c.id, { ...c, pendente: false }]))
  for (const op of fila) {
    if (op.entidade !== 'CAMINHAO') continue
    const atual = porId.get(op.entidadeId)
    const d = op.dados
    if (op.tipo === 'CRIAR_CAMINHAO' && !atual) {
      porId.set(op.entidadeId, { id: op.entidadeId, versao: 0, placa: String(d.placa).toUpperCase().replace(/[^A-Z0-9]/g, ''),
        modelo: String(d.modelo), ano: Number(d.ano), capacidadeKg: String(d.capacidadeKg), ativo: true,
        ultimaKmConhecida: d.kmAtual == null ? null : Number(d.kmAtual), pendente: true })
    } else if (op.tipo === 'ALTERAR_CAMINHAO' && atual) {
      const mudado: CaminhaoLocal = { ...atual, pendente: true }
      for (const [nome, c] of Object.entries(d.campos as Campos)) {
        ;(mudado as unknown as Record<string, unknown>)[nome] = nome === 'ano' ? Number(c.novo) : c.novo
      }
      porId.set(op.entidadeId, mudado)
    } else if ((op.tipo === 'DESATIVAR_CAMINHAO' || op.tipo === 'REATIVAR_CAMINHAO') && atual) {
      porId.set(op.entidadeId, { ...atual, ativo: op.tipo === 'REATIVAR_CAMINHAO', pendente: true })
    }
  }
  // Ativos primeiro, depois pela placa: é por ela que todo mundo procura.
  return [...porId.values()].sort((a, b) => Number(b.ativo) - Number(a.ativo) || a.placa.localeCompare(b.placa))
}

// ------------------------------------------------------------------ recebimentos

export function recebimentosComFila(viagemId: string, doServidor: Recebimento[],
                                    fila: OperacaoNaFila[]): RecebimentoLocal[] {
  const porId = new Map<string, RecebimentoLocal>()
  doServidor.filter((r) => r.viagemId === viagemId).forEach((r) => porId.set(r.id, { ...r, pendente: false }))
  for (const op of fila) {
    if (op.viagemId !== viagemId || op.entidade !== 'RECEBIMENTO') continue
    const atual = porId.get(op.entidadeId)
    const d = op.dados
    if (op.tipo === 'REGISTRAR_RECEBIMENTO' && !atual) {
      porId.set(op.entidadeId, { id: op.entidadeId, viagemId, valor: String(d.valor), data: String(d.data),
        forma: d.forma as Recebimento['forma'], descricao: (d.descricao as string | null) ?? null, estornado: false,
        motivoEstorno: null, pendente: true })
    } else if (op.tipo === 'ESTORNAR_RECEBIMENTO' && atual && !atual.estornado) {
      porId.set(op.entidadeId, { ...atual, estornado: true, motivoEstorno: String(d.motivo), pendente: true })
    }
  }
  return [...porId.values()].sort((a, b) => Number(b.pendente) - Number(a.pendente) || b.data.localeCompare(a.data))
}

// ------------------------------------------------------------------ viagens

/** Todas as viagens do gestor, com a fila aplicada e os totais somados no aparelho. Mais recentes primeiro. */
export function viagensDoGestor(f: Frota): ViagemGestorLocal[] {
  const caminhoes = new Map(caminhoesComFila(f.caminhoes, f.fila).map((c) => [c.id, c]))
  const nomes = new Map(f.usuarios.map((u) => [u.id, u.nome]))
  const caminhaoDaViagem = (id: string, antigo?: ViagemGestor['caminhao']): ViagemGestor['caminhao'] => {
    const c = caminhoes.get(id)
    return c ? { id, placa: c.placa, modelo: c.modelo, ultimaKm: c.ultimaKmConhecida } : (antigo ?? { id, placa: '?', modelo: '' })
  }
  const porId = new Map<string, ViagemGestorLocal>(f.viagens.map((v) => [v.id, { ...v, pendente: false }]))
  const novas: string[] = []

  for (const op of f.fila) {
    if (op.tipo === 'CRIAR_VIAGEM' && !porId.has(op.entidadeId)) {
      const d = op.dados as unknown as DadosNovaViagem
      porId.set(op.entidadeId, { ...detalhesDe(d), id: op.entidadeId, versao: 0, status: 'PLANEJADA',
        motorista: { id: d.motoristaId, nome: nomes.get(d.motoristaId) ?? 'Motorista' },
        caminhao: caminhaoDaViagem(d.caminhaoId), cliente: d.cliente, origem: d.origem, destino: d.destino,
        carga: d.carga, pesoKg: d.pesoKg, kmInicial: null, kmFinal: null, dataSaida: null, dataChegada: null,
        valorFrete: d.valorFrete, totalDespesas: '0.00', totalRecebido: '0.00', observacoes: d.observacoes,
        motivoCancelamento: null, alertas: [], pendente: true })
      novas.push(op.entidadeId)
      continue
    }
    if (op.tipo === 'ACEITAR_DIVERGENCIA_KM') {
      const v = porId.get(op.viagemId)
      if (v) porId.set(v.id, { ...v, alertas: v.alertas.filter((a) => a.id !== op.entidadeId), pendente: true })
      continue
    }
    if (op.entidade !== 'VIAGEM') continue
    const v = porId.get(op.entidadeId)
    if (!v) continue
    const d = op.dados
    if (op.tipo === 'INICIAR_VIAGEM' && v.status === 'PLANEJADA') {
      porId.set(v.id, { ...v, status: 'EM_ANDAMENTO', kmInicial: Number(d.kmInicial), dataSaida: String(d.dataSaida),
        pendente: true })
    } else if (op.tipo === 'FINALIZAR_VIAGEM' && v.status === 'EM_ANDAMENTO') {
      porId.set(v.id, { ...v, status: 'CONCLUIDA', kmFinal: Number(d.kmFinal), dataChegada: String(d.dataChegada),
        observacoesFinalizacao: textoOuNulo(d.observacao), pendente: true })
    } else if (op.tipo === 'CANCELAR_VIAGEM' && v.status !== 'CANCELADA' && v.status !== 'CONCLUIDA') {
      porId.set(v.id, { ...v, status: 'CANCELADA', motivoCancelamento: String(d.motivo), pendente: true })
    } else if (op.tipo === 'ALTERAR_VIAGEM') {
      const mudada: ViagemGestorLocal = { ...v, pendente: true }
      for (const [nome, c] of Object.entries(d.campos as Campos)) {
        if (nome === 'motoristaId' && c.novo) mudada.motorista = { id: c.novo, nome: nomes.get(c.novo) ?? 'Motorista' }
        else if (nome === 'caminhaoId' && c.novo) mudada.caminhao = caminhaoDaViagem(c.novo, v.caminhao)
        else if (nome === 'kmInicial' || nome === 'kmFinal') mudada[nome] = c.novo === null ? null : Number(c.novo)
        else (mudada as unknown as Record<string, unknown>)[nome] = c.novo
      }
      // Corrigir o KM fecha os alertas da viagem (como na rota online).
      if ('kmInicial' in (d.campos as Campos) || 'kmFinal' in (d.campos as Campos)) mudada.alertas = []
      porId.set(v.id, mudada)
    }
  }

  return [...porId.values()].map((v) => {
    const despesas = despesasComFila(v.id, f.despesas, f.fila).filter((x) => !x.cancelada).map((x) => x.valor)
    const recebidos = recebimentosComFila(v.id, f.recebimentos, f.fila).filter((x) => !x.estornado).map((x) => x.valor)
    return { ...v, totalDespesas: somar(despesas, 2), totalRecebido: somar(recebidos, 2) }
  }).sort((a, b) => Number(novas.includes(b.id)) - Number(novas.includes(a.id))
    || (b.dataSaida ?? '9999').localeCompare(a.dataSaida ?? '9999'))
}

/** Valor de cada campo da viagem como texto, no formato da API: a "base" das alterações por campo. */
/** Campos da V8 de uma viagem nova da fila (ausente = null, como no servidor). */
function detalhesDe(d: DadosNovaViagem) {
  return {
    coletaLocal: d.coletaLocal ?? null, coletaEndereco: d.coletaEndereco ?? null, coletaInfo: d.coletaInfo ?? null,
    entregaLocal: d.entregaLocal ?? null, entregaEndereco: d.entregaEndereco ?? null, entregaInfo: d.entregaInfo ?? null,
    dataPrevistaEntrega: d.dataPrevistaEntrega ?? null, valorCarga: d.valorCarga ?? null,
    outrosValores: d.outrosValores ?? null, outrosValoresDescricao: d.outrosValoresDescricao ?? null,
  }
}

export function camposDaViagem(v: ViagemGestor): Record<string, string | null> {
  return {
    coletaLocal: v.coletaLocal ?? null, coletaEndereco: v.coletaEndereco ?? null, coletaInfo: v.coletaInfo ?? null,
    entregaLocal: v.entregaLocal ?? null, entregaEndereco: v.entregaEndereco ?? null, entregaInfo: v.entregaInfo ?? null,
    dataPrevistaEntrega: v.dataPrevistaEntrega ?? null, valorCarga: v.valorCarga ?? null,
    outrosValores: v.outrosValores ?? null, outrosValoresDescricao: v.outrosValoresDescricao ?? null,
    cliente: v.cliente, origem: v.origem, destino: v.destino, carga: v.carga, pesoKg: v.pesoKg,
    observacoes: v.observacoes, valorFrete: v.valorFrete, motoristaId: v.motorista.id, caminhaoId: v.caminhao.id,
    dataSaida: v.dataSaida, dataChegada: v.dataChegada,
    kmInicial: v.kmInicial === null ? null : String(v.kmInicial), kmFinal: v.kmFinal === null ? null : String(v.kmFinal),
  }
}

/** Só os campos que mudaram, com a base que a pessoa viu. Vazio = nada a enviar. */
export function camposAlterados(antes: Record<string, string | null>, depois: Record<string, string | null>): Campos {
  const r: Campos = {}
  for (const [nome, novo] of Object.entries(depois)) {
    const base = antes[nome] ?? null
    if ((novo ?? null) !== base) r[nome] = { base, novo: novo ?? null }
  }
  return r
}
