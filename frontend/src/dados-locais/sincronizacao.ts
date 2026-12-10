import { ApiErro, api } from '../servicos/api.ts'
import type { UsuarioResumo } from '../paginas/Usuarios.tsx'
import type { Caminhao, Despesa, Recebimento, ViagemMotorista } from '../servicos/operacao.ts'
import type { BancoDoUsuario, EventoLocal } from './banco.ts'
import { paraEnvio, type Operacao, type ResultadoOperacao } from './operacoes.ts'

/**
 * Um ciclo de sincronização (docs/SINCRONIZACAO.md §5): primeiro ENVIA a fila, depois RECEBE o que mudou.
 * Nessa ordem, o pull já traz o resultado das operações que acabaram de ser aceitas.
 */
export type Chamada = <T>(metodo: 'GET' | 'POST', caminho: string, corpo?: unknown, limiteMs?: number) => Promise<T>

/** O Render gratuito pode levar mais de 30 s para acordar; a sincronização espera até 90 s. */
export const LIMITE_MS = 90_000
const TAMANHO_DO_LOTE = 100
/** O servidor recusa lotes acima de 256 KB (413); 200 KB deixa folga para o resto do JSON. */
const BYTES_DO_LOTE = 200 * 1024

/**
 * Pega do começo da lista o maior lote que cabe em 100 operações e 200 KB, sem mudar a ordem. Sempre leva pelo
 * menos uma operação: uma sozinha nunca chega perto do limite (os textos têm no máximo 1.000 caracteres).
 */
export function loteQueCabe<T>(itens: T[], comoEnviado: (item: T) => unknown): T[] {
  const lote: T[] = []
  let bytes = 0
  for (const item of itens) {
    const tamanho = new TextEncoder().encode(JSON.stringify(comoEnviado(item))).length + 1
    if (lote.length > 0 && (lote.length >= TAMANHO_DO_LOTE || bytes + tamanho > BYTES_DO_LOTE)) break
    lote.push(item)
    bytes += tamanho
  }
  return lote
}
const DIAS_DE_CONFIRMADAS = 7

interface Alteracao {
  entidade: 'VIAGEM' | 'DESPESA' | 'HISTORICO_VIAGEM' | 'USUARIO' | 'RECEBIMENTO' | 'CAMINHAO'
  id: string
  tipo: 'ATUALIZADA' | 'REMOVIDA'
  dados?: unknown
}

interface Pagina {
  cursor: string
  temMais: boolean
  alteracoes: Alteracao[]
  /** Para quem o servidor montou a página (desde a correção da 10.5). */
  usuarioId?: string
}

/**
 * Sobe quando uma correção exige que os aparelhos baixem tudo de novo. 10.5.1: abas que dividiam o cookie podiam
 * gravar os dados de uma pessoa no banco de outra (viagens no formato errado, caminhões faltando). Na primeira
 * rodada, os dados vindos do servidor são apagados e baixados de novo; a fila fica.
 * 09/12/2026: as viagens ganharam {@code encerradaEm} (ordem das listas). O motorista não apaga o aparelho
 * ao sair (D-043), e viagem que não muda não volta pelo cursor: sem a recarga, as antigas ficariam sem o campo.
 * 09/12/2026 (D-060): limpeza única dos dados de teste no servidor. Exclusão não passa pelo cursor; a recarga tira
 * dos aparelhos as viagens e o caminhão de teste.
 */
const RECARGA = '2026-12-09-limpeza-testes'

export interface Relatorio {
  enviadas: number
  recusadas: number
  adiadas: number
  recebidas: number
  /** Avisos que o servidor devolveu, por operação (ex.: KM_DIVERGENTE no início da viagem). */
  avisos: Record<string, string[]>
  perfil?: { id: string; nome: string }
}

export async function sincronizar(banco: BancoDoUsuario, chamar: Chamada = api, papel?: string): Promise<Relatorio> {
  const r: Relatorio = { enviadas: 0, recusadas: 0, adiadas: 0, recebidas: 0, avisos: {} }
  if (papel) await conferirPapel(banco, papel)
  const recarregar = (await banco.meta.get('recarga'))?.valor !== RECARGA
  await enviarFila(banco, chamar, r)
  try {
    await receber(banco, chamar, r, recarregar)
  } catch (e) {
    if (!(e instanceof ApiErro) || e.status !== 410) throw e
    // 410: o cursor não serve mais. Se o banco do servidor foi restaurado de um backup, as operações dos últimos
    // dias podem ter se perdido lá: reenvia as confirmadas (o servidor reconhece as que ainda tem) antes de
    // baixar tudo de novo.
    if (e.codigo === 'EPOCA_ALTERADA') {
      await reenviarConfirmadas(banco, chamar, r)
    }
    await apagarDadosDoServidor(banco)
    await receber(banco, chamar, r, recarregar)
  }
  const limite = new Date(Date.now() - DIAS_DE_CONFIRMADAS * 86_400_000).toISOString()
  await banco.confirmadas.where('confirmadaEm').below(limite).delete()
  await banco.meta.put({ chave: 'ultimaSincronizacao', valor: new Date().toISOString() })
  return r
}

/**
 * Os dados guardados são de UM papel (a viagem do motorista não tem frete; a do gestor tem). Se a pessoa foi
 * promovida, apaga o que veio do servidor e baixa de novo no formato novo. A fila fica: ela não se baixa de novo.
 */
async function conferirPapel(banco: BancoDoUsuario, papel: string): Promise<void> {
  const guardado = (await banco.meta.get('papel'))?.valor
  if (guardado === papel) return
  if (guardado) await apagarDadosDoServidor(banco)
  await banco.meta.put({ chave: 'papel', valor: papel })
}

async function apagarDadosDoServidor(banco: BancoDoUsuario): Promise<void> {
  await banco.transaction('rw', [...banco.tabelasDoServidor(), banco.meta], async () => {
    await Promise.all([...banco.tabelasDoServidor().map((t) => t.clear()), banco.meta.delete('cursor')])
  })
}

// ------------------------------------------------------------------ envio

async function enviarFila(banco: BancoDoUsuario, chamar: Chamada, r: Relatorio): Promise<void> {
  // Lotes até a fila acabar. As ADIADAS ficam para a próxima rodada: se um lote só tiver adiadas, para aqui.
  const jaTentadas = new Set<string>()
  for (;;) {
    const lote = loteQueCabe((await banco.fila.orderBy('ordem').toArray()).filter((o) => !jaTentadas.has(o.id)),
      paraEnvio)
    if (lote.length === 0) return
    const resposta = await chamar<{ resultados: ResultadoOperacao[] }>('POST', '/sync/push',
      { operacoes: lote.map(paraEnvio) }, LIMITE_MS)
    const porId = new Map(resposta.resultados.map((x) => [x.id, x]))
    const agora = new Date().toISOString()
    await banco.transaction('rw', [banco.fila, banco.confirmadas, banco.pendencias], async () => {
      for (const op of lote) {
        jaTentadas.add(op.id)
        const res = porId.get(op.id)
        if (!res || res.situacao === 'ADIADA') {
          r.adiadas++
          await banco.fila.update(op.ordem!, { tentativas: op.tentativas + 1 })
          continue
        }
        await banco.fila.delete(op.ordem!)
        if (res.situacao === 'ACEITA' || res.situacao === 'CONFLITO') {
          // CONFLITO não é recusa: o servidor guardou a operação, aplicou o que não estava em disputa e deixou o
          // resto para o gestor decidir. Para quem enviou, não há nada a corrigir; só o aviso.
          r.enviadas++
          const avisos = [...(res.avisos ?? []), ...(res.situacao === 'CONFLITO' ? ['CONFLITO'] : [])]
          if (avisos.length) r.avisos[op.id] = avisos
          await banco.confirmadas.put({ id: op.id, operacao: paraEnvio(op), resultado: res, confirmadaEm: agora })
        } else {
          r.recusadas++
          await banco.pendencias.put({ id: op.id, operacao: op, resultado: res, recebidaEm: agora })
        }
      }
    })
  }
}

async function reenviarConfirmadas(banco: BancoDoUsuario, chamar: Chamada, r: Relatorio): Promise<void> {
  const confirmadas = await banco.confirmadas.orderBy('confirmadaEm').toArray()
  for (let i = 0; i < confirmadas.length;) {
    const lote: Operacao[] = loteQueCabe(confirmadas.slice(i), (c) => c.operacao).map((c) => c.operacao)
    i += lote.length
    const resposta = await chamar<{ resultados: ResultadoOperacao[] }>('POST', '/sync/push', { operacoes: lote },
      LIMITE_MS)
    for (const res of resposta.resultados) {
      if (res.situacao === 'REJEITADA') {
        const c = confirmadas.find((x) => x.id === res.id)!
        r.recusadas++
        await banco.pendencias.put({ id: res.id, resultado: res, recebidaEm: new Date().toISOString(),
          operacao: { ...c.operacao, viagemId: viagemDe(c.operacao), tentativas: 0 } })
      }
    }
  }
}

function viagemDe(op: Operacao): string {
  return op.entidade === 'VIAGEM' ? op.entidadeId : String(op.dados.viagemId ?? '')
}

// ------------------------------------------------------------------ recebimento

/**
 * {@code recarregar}: baixa do zero e troca os dados vindos do servidor na MESMA transação da primeira página. Sem
 * internet, nada é apagado (o motorista na estrada continua vendo as viagens dele).
 */
async function receber(banco: BancoDoUsuario, chamar: Chamada, r: Relatorio, recarregar = false): Promise<void> {
  let limpar = recarregar
  for (;;) {
    const cursor = limpar ? undefined : (await banco.meta.get('cursor'))?.valor
    const pagina = await chamar<Pagina>('GET', `/sync/pull${cursor ? `?cursor=${encodeURIComponent(cursor)}` : ''}`,
      undefined, LIMITE_MS)
    if (pagina.usuarioId && pagina.usuarioId !== banco.usuarioId) {
      // A sessão desta aba virou a de outra pessoa: nada é gravado (correção da 10.5).
      throw new Error('Os dados recebidos são de outra conta. Entre de novo neste aparelho.')
    }
    // Página e cursor na MESMA transação: se o aplicativo fechar no meio, a próxima rodada recomeça desta página.
    await banco.transaction('rw', [...banco.tabelasDoServidor(), banco.meta], async () => {
      if (limpar) {
        await Promise.all(banco.tabelasDoServidor().map((t) => t.clear()))
        await banco.meta.put({ chave: 'recarga', valor: RECARGA })
      }
      for (const a of pagina.alteracoes) {
        r.recebidas++
        await aplicar(banco, a, r)
      }
      await banco.meta.put({ chave: 'cursor', valor: pagina.cursor })
    })
    limpar = false
    if (!pagina.temMais) return
  }
}

async function aplicar(banco: BancoDoUsuario, a: Alteracao, r: Relatorio): Promise<void> {
  switch (a.entidade) {
    case 'VIAGEM':
      if (a.tipo === 'REMOVIDA') {
        // "Saiu da sua visão" (ex.: passada a outro motorista): some daqui com o que estava pendurado nela.
        await banco.viagens.delete(a.id)
        await banco.despesas.where('viagemId').equals(a.id).delete()
        await banco.historico.where('viagemId').equals(a.id).delete()
        await banco.recebimentos.where('viagemId').equals(a.id).delete()
      } else {
        await banco.viagens.put(a.dados as ViagemMotorista)
      }
      return
    case 'DESPESA':
      if (a.tipo === 'REMOVIDA') await banco.despesas.delete(a.id)
      else await banco.despesas.put(a.dados as Despesa)
      return
    case 'HISTORICO_VIAGEM':
      if (a.tipo === 'REMOVIDA') await banco.historico.delete(a.id)
      else await banco.historico.put(a.dados as EventoLocal)
      return
    case 'RECEBIMENTO':
      if (a.tipo === 'REMOVIDA') await banco.recebimentos.delete(a.id)
      else await banco.recebimentos.put(a.dados as Recebimento)
      return
    case 'CAMINHAO':
      if (a.tipo === 'REMOVIDA') await banco.caminhoes.delete(a.id)
      else await banco.caminhoes.put(a.dados as Caminhao)
      return
    case 'USUARIO':
      // O motorista recebe só o próprio cadastro; o gestor, o de todo mundo (para escolher motorista offline).
      if (a.tipo === 'REMOVIDA') {
        await banco.usuarios.delete(a.id)
        return
      }
      await banco.usuarios.put(a.dados as UsuarioResumo)
      if (a.id === banco.usuarioId) r.perfil = a.dados as { id: string; nome: string }
  }
}
