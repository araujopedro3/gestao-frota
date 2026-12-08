import Dexie, { type EntityTable } from 'dexie'
import type { Papel } from '../sessao/tipos.ts'
import type { Despesa, ViagemMotorista } from '../servicos/operacao.ts'
import type { Operacao, ResultadoOperacao } from './operacoes.ts'

/**
 * Dados guardados no aparelho (docs/SINCRONIZACAO.md §2).
 *
 * Um banco POR USUÁRIO ({@code frota-u-<id>}): se dois motoristas usam o mesmo celular, um nunca vê a fila nem as
 * viagens do outro, e sair da conta não mistura nada. O banco {@code frota-global} guarda só os perfis (nome e
 * papel) para abrir o aplicativo sem internet; nenhum dado de negócio nem segredo.
 */

/** Histórico como o motorista recebe: tipo do evento e hora. */
export interface EventoLocal {
  id: string
  viagemId: string
  evento: string
  ocorridoEm: string
}

/** Operação esperando envio. {@code ordem} é a ordem em que a pessoa fez as coisas e nunca muda. */
export interface OperacaoNaFila extends Operacao {
  ordem?: number
  viagemId: string
  tentativas: number
}

/** Operação aceita pelo servidor, guardada por 7 dias para o caso de o banco do servidor ser restaurado (§4.4). */
export interface Confirmada {
  id: string
  operacao: Operacao
  resultado: ResultadoOperacao
  confirmadaEm: string
}

/** Operação recusada: fica aqui até o motorista corrigir ou descartar (§7). Nunca some sozinha. */
export interface Pendencia {
  id: string
  operacao: OperacaoNaFila
  resultado: ResultadoOperacao
  recebidaEm: string
}

export interface Meta {
  chave: 'cursor' | 'ultimaSincronizacao'
  valor: string
}

export class BancoDoUsuario extends Dexie {
  viagens!: EntityTable<ViagemMotorista, 'id'>
  despesas!: EntityTable<Despesa, 'id'>
  historico!: EntityTable<EventoLocal, 'id'>
  fila!: EntityTable<OperacaoNaFila, 'ordem'>
  confirmadas!: EntityTable<Confirmada, 'id'>
  pendencias!: EntityTable<Pendencia, 'id'>
  meta!: EntityTable<Meta, 'chave'>

  readonly usuarioId: string

  constructor(usuarioId: string) {
    super(`frota-u-${usuarioId}`)
    this.usuarioId = usuarioId
    // Mudanças de formato entram como version(2), version(3)… com upgrade() que preserva a fila: ela é a única
    // coisa que não pode ser baixada de novo do servidor.
    this.version(1).stores({
      viagens: 'id, status',
      despesas: 'id, viagemId',
      historico: 'id, viagemId',
      fila: '++ordem, &id, entidadeId, viagemId',
      confirmadas: 'id, confirmadaEm',
      pendencias: 'id, recebidaEm',
      meta: 'chave',
    })
  }
}

const abertos = new Map<string, BancoDoUsuario>()

export function bancoDo(usuarioId: string): BancoDoUsuario {
  let banco = abertos.get(usuarioId)
  if (!banco) {
    banco = new BancoDoUsuario(usuarioId)
    abertos.set(usuarioId, banco)
  }
  return banco
}

/** Só para testes: fecha e esquece os bancos abertos. */
export function fecharTodos(): void {
  abertos.forEach((b) => b.close())
  abertos.clear()
}

// ------------------------------------------------------------------ perfis locais

export interface PerfilLocal {
  id: string
  nome: string
  papel: Papel
  ultimoAcesso: string
  /** true enquanto a pessoa não tocou em "Sair": é o que permite abrir sem internet. */
  conectado: boolean
}

class BancoGlobal extends Dexie {
  perfis!: EntityTable<PerfilLocal, 'id'>

  constructor() {
    super('frota-global')
    this.version(1).stores({ perfis: 'id, ultimoAcesso' })
  }
}

let global: BancoGlobal | null = null

function bancoGlobal(): BancoGlobal {
  global ??= new BancoGlobal()
  return global
}

export async function lembrarPerfil(p: { id: string; nome: string; papel: Papel }): Promise<void> {
  // Só nome e papel: nada de e-mail, token ou dado de negócio fora do banco do próprio usuário.
  await bancoGlobal().perfis.put({ id: p.id, nome: p.nome, papel: p.papel, ultimoAcesso: new Date().toISOString(),
    conectado: true })
}

export async function esquecerConexao(id: string): Promise<void> {
  await bancoGlobal().perfis.update(id, { conectado: false })
}

/**
 * O perfil para abrir sem internet: o último MOTORISTA que não saiu da conta. O gestor trabalha online
 * nesta fase (o offline dele é da Fase 6).
 */
export async function perfilParaAbrirOffline(): Promise<PerfilLocal | null> {
  const todos = await bancoGlobal().perfis.orderBy('ultimoAcesso').reverse().toArray()
  return todos.find((p) => p.conectado && p.papel === 'MOTORISTA') ?? null
}
