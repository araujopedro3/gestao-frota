import Dexie, { type EntityTable } from 'dexie'
import type { Papel } from '../sessao/tipos.ts'
import type { UsuarioResumo } from '../paginas/Usuarios.tsx'
import type { Caminhao, Despesa, Recebimento, ViagemMotorista } from '../servicos/operacao.ts'
import type { Operacao, ResultadoOperacao } from './operacoes.ts'
import type { AnexoNaFila } from './anexosNaFila.ts'

/**
 * Dados guardados no aparelho (docs/SINCRONIZACAO.md §2).
 *
 * Um banco POR USUÁRIO ({@code frota-u-<id>}): se dois motoristas usam o mesmo celular, um nunca vê a fila nem as
 * viagens do outro, e sair da conta não mistura nada. O banco {@code frota-global} guarda só os perfis (nome e
 * papel) para abrir o aplicativo sem internet; nenhum dado de negócio nem segredo.
 */

/** Histórico como o motorista recebe: tipo do evento e hora. O gestor recebe também quem fez e os detalhes. */
export interface EventoLocal {
  id: string
  viagemId: string
  evento: string
  ocorridoEm: string
  detalhes?: Record<string, unknown> | null
  usuario?: { id: string; nome: string }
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
  /**
   * papel: de quem são os dados guardados. Se a pessoa for promovida, o aparelho baixa tudo de novo.
   * recarga: marca de "já baixou tudo de novo" depois de uma correção que exigiu isso (ver sincronizacao.ts).
   * anexosAtivos: última resposta do servidor sobre os anexos estarem ligados ('true'/'false'), para saber, sem
   * internet, se o botão de anexar deve aparecer (10.8b).
   */
  chave: 'cursor' | 'ultimaSincronizacao' | 'papel' | 'recarga' | 'anexosAtivos'
  valor: string
}

export class BancoDoUsuario extends Dexie {
  /**
   * Viagens no formato do papel: ViagemMotorista para o motorista, ViagemGestor para o gestor (cada banco é de
   * UMA pessoa, com UM papel; a troca de papel apaga e baixa de novo). O gestor lê por {@code viagensDoGestor}.
   */
  viagens!: EntityTable<ViagemMotorista, 'id'>
  despesas!: EntityTable<Despesa, 'id'>
  historico!: EntityTable<EventoLocal, 'id'>
  fila!: EntityTable<OperacaoNaFila, 'ordem'>
  confirmadas!: EntityTable<Confirmada, 'id'>
  pendencias!: EntityTable<Pendencia, 'id'>
  meta!: EntityTable<Meta, 'chave'>
  /** Só no aparelho do gestor (Fase 6). */
  recebimentos!: EntityTable<Recebimento, 'id'>
  caminhoes!: EntityTable<Caminhao, 'id'>
  usuarios!: EntityTable<UsuarioResumo, 'id'>
  /** Fotos e PDFs esperando envio (10.8b). Como a fila, não existem no servidor: nunca são apagados sozinhos. */
  anexosNaFila!: EntityTable<AnexoNaFila, 'id'>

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
    // Fase 6: o gestor guarda a frota inteira. Só tabelas novas: a fila e o resto continuam como estavam.
    this.version(2).stores({
      recebimentos: 'id, viagemId',
      caminhoes: 'id',
      usuarios: 'id',
    })
    // 10.8b: anexos tirados sem sinal (ou ainda não enviados). Só uma tabela nova; o resto continua como estava.
    this.version(3).stores({
      anexosNaFila: 'id, viagemId, criadoEm, situacao',
    })
    // Outra aba apagou este banco (o gestor saiu, D-043): esta conexão fecha SEM reabrir sozinha. O padrão do Dexie
    // reabriria no próximo acesso e recriaria o banco vazio, que então podia ser preenchido com a sessão de outra
    // pessoa (correção da 10.5). O Dexie chama os ouvintes do último para o primeiro; devolver false impede o
    // tratamento padrão (que fecharia permitindo reabrir). Atualização de versão segue o padrão.
    this.on('versionchange', (ev) => {
      if (ev.newVersion) return
      this.close({ disableAutoOpen: true })
      abertos.delete(this.usuarioId)
      if (typeof window !== 'undefined') {
        window.dispatchEvent(new CustomEvent(EVENTO_BANCO_APAGADO, { detail: this.usuarioId }))
      }
      return false
    })
  }

  /** As tabelas que vêm do servidor (podem ser apagadas e baixadas de novo, ao contrário da fila). */
  tabelasDoServidor() {
    return [this.viagens, this.despesas, this.historico, this.recebimentos, this.caminhoes, this.usuarios]
  }
}

/** Avisa a interface desta aba que outra aba apagou o banco de {@code detail} (a pessoa saiu da conta lá). */
export const EVENTO_BANCO_APAGADO = 'frota:banco-apagado'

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

/** O perfil para abrir sem internet: a última pessoa (motorista ou gestor) que não saiu da conta. */
export async function perfilParaAbrirOffline(): Promise<PerfilLocal | null> {
  const todos = await bancoGlobal().perfis.orderBy('ultimoAcesso').reverse().toArray()
  return todos.find((p) => p.conectado) ?? null
}

/**
 * Gestor tocou em "Sair" (D-043): os dados da frota (fretes, recebimentos, lucro) saem deste aparelho, desde que
 * nada esteja esperando envio nem recusado (incluindo os anexos da fila, 10.8b). Com algo pendente, NADA é
 * apagado: a fila é enviada quando ele entrar de novo. Devolve true se apagou.
 *
 * O banco é fechado sem reabertura automática antes de ser apagado: uma sincronização que ainda esteja terminando
 * falha em vez de recriar o banco vazio por baixo.
 */
export async function apagarDadosSeNadaPendente(usuarioId: string): Promise<boolean> {
  const banco = bancoDo(usuarioId)
  const [fila, pendencias, anexos] = await Promise.all([banco.fila.count(), banco.pendencias.count(),
    banco.anexosNaFila.count()])
  if (fila > 0 || pendencias > 0 || anexos > 0) return false
  abertos.delete(usuarioId)
  banco.close({ disableAutoOpen: true })
  await Dexie.delete(banco.name)
  await bancoGlobal().perfis.delete(usuarioId)
  return true
}
