import { ApiErro } from '../servicos/api.ts'
import { enviarArquivo, nomeDoEnvio, prepararArquivo, TAMANHO_MAXIMO, type Alvo } from '../servicos/anexos.ts'
import type { BancoDoUsuario } from './banco.ts'

/**
 * Fila de anexos do aparelho (etapa 10.8b, D-058).
 *
 * Todo anexo passa por aqui, com ou sem internet: a foto é reduzida, gravada no aparelho com um ID gerado aqui e só
 * depois enviada. Assim:
 * - a foto do cupom tirada no posto sem sinal não se perde: sobe quando a conexão voltar;
 * - o reenvio usa sempre o mesmo ID, e o servidor não duplica o anexo se a resposta anterior se perdeu;
 * - a foto de uma despesa lançada sem sinal espera a própria despesa chegar ao servidor.
 *
 * Os bytes ficam como ArrayBuffer (e não Blob): versões antigas do Safari tinham defeitos ao guardar Blob no
 * IndexedDB.
 */
export interface AnexoNaFila {
  id: string
  alvo: Alvo
  alvoId: string
  viagemId: string
  nome: string
  tipo: string
  tamanho: number
  bytes: ArrayBuffer
  criadoEm: string
  /** ESPERANDO: será enviado. RECUSADO: o servidor recusou de vez; fica até a pessoa descartar. */
  situacao: 'ESPERANDO' | 'RECUSADO'
  erro: string | null
  tentativas: number
}

/** Fotos esperando envio por pessoa neste aparelho (cerca de 6 MB com fotos de 300 KB). */
export const LIMITE_DA_FILA = 20
export const MAXIMO_POR_LANCAMENTO = 10

export class AnexoNaoGuardado extends Error {}

/**
 * Prepara e grava o arquivo na fila. {@code jaNoServidor} é quantos anexos o lançamento já tem no servidor (quando
 * se sabe; sem internet, 0: o servidor confere o limite de novo no envio).
 */
export async function guardarAnexo(banco: BancoDoUsuario, pedido: {
  alvo: Alvo; alvoId: string; viagemId: string; arquivo: File; jaNoServidor: number
}, agora: () => Date = () => new Date()): Promise<AnexoNaFila> {
  const pronto = await prepararArquivo(pedido.arquivo)
  if (pronto.size > TAMANHO_MAXIMO) throw new AnexoNaoGuardado('O arquivo passa de 5 MB. Envie uma foto ou um PDF menor.')
  const anexo: AnexoNaFila = {
    id: crypto.randomUUID(),
    alvo: pedido.alvo,
    alvoId: pedido.alvoId,
    viagemId: pedido.viagemId,
    nome: nomeDoEnvio(pedido.arquivo.name, pronto),
    tipo: pronto.type || pedido.arquivo.type || 'application/octet-stream',
    tamanho: pronto.size,
    bytes: await lerBytes(pronto),
    criadoEm: agora().toISOString(),
    situacao: 'ESPERANDO',
    erro: null,
    tentativas: 0,
  }
  // Contagem e gravação na mesma transação: dois toques seguidos não passam do limite.
  await banco.transaction('rw', banco.anexosNaFila, async () => {
    const todos = await banco.anexosNaFila.toArray()
    const esperando = todos.filter((a) => a.situacao === 'ESPERANDO')
    if (esperando.length >= LIMITE_DA_FILA) {
      throw new AnexoNaoGuardado(`Já há ${LIMITE_DA_FILA} arquivos esperando envio neste aparelho. Conecte-se à `
        + 'internet para enviá-los antes de anexar outro.')
    }
    const doLancamento = esperando.filter((a) => a.alvoId === pedido.alvoId).length
    if (pedido.jaNoServidor + doLancamento >= MAXIMO_POR_LANCAMENTO) {
      throw new AnexoNaoGuardado(`Este lançamento já tem ${MAXIMO_POR_LANCAMENTO} anexos. Remova um para enviar outro.`)
    }
    await banco.anexosNaFila.add(anexo)
  })
  return anexo
}

/** Blob.arrayBuffer não existe em navegadores antigos: FileReader como reserva. */
function lerBytes(b: Blob): Promise<ArrayBuffer> {
  if (typeof b.arrayBuffer === 'function') return b.arrayBuffer()
  return new Promise((ok, falha) => {
    const leitor = new FileReader()
    leitor.onload = () => ok(leitor.result as ArrayBuffer)
    leitor.onerror = () => falha(leitor.error ?? new Error('Não foi possível ler o arquivo.'))
    leitor.readAsArrayBuffer(b)
  })
}

export type EnviarDaFila = (a: AnexoNaFila) => Promise<unknown>

export const enviarDaFila: EnviarDaFila = (a) =>
  enviarArquivo(a.id, a.alvo, a.alvoId, new Blob([a.bytes], { type: a.tipo }), a.nome)

/**
 * Falha que passa sozinha: sem rede, sessão sendo renovada, servidor ou Drive fora do ar, ou anexos ainda não
 * ligados no servidor. O resto (tipo, tamanho, limite, lançamento cancelado ou de outra pessoa) é recusa definitiva.
 */
export function falhaPassageira(e: unknown): boolean {
  if (!(e instanceof ApiErro)) return true
  return e.status === 0 || e.status === 401 || e.status === 408 || e.status === 429 || e.status >= 500
    || e.codigo === 'ANEXOS_DESLIGADOS'
}

/** Lançamentos que o servidor ainda não conhece: estão na fila de operações ou foram recusados (pendência). */
async function lancamentosAindaNoAparelho(banco: BancoDoUsuario): Promise<Set<string>> {
  const [fila, pendencias] = await Promise.all([banco.fila.toArray(), banco.pendencias.toArray()])
  return new Set([...fila.map((o) => o.entidadeId), ...pendencias.map((p) => p.operacao.entidadeId)])
}

export interface ResultadoDoEnvio {
  enviados: number
  recusados: number
}

/**
 * Envia os anexos da fila, um por vez, na ordem em que foram tirados. Cada um é tentado no máximo uma vez por
 * rodada; sem rede, para na hora. Anexo novo gravado durante a rodada também entra.
 */
export async function enviarAnexosDaFila(banco: BancoDoUsuario, enviar: EnviarDaFila = enviarDaFila):
  Promise<ResultadoDoEnvio> {
  const r: ResultadoDoEnvio = { enviados: 0, recusados: 0 }
  const tentados = new Set<string>()
  for (;;) {
    const esperando = (await banco.anexosNaFila.orderBy('criadoEm').toArray())
      .filter((a) => a.situacao === 'ESPERANDO' && !tentados.has(a.id))
    if (esperando.length === 0) return r
    const bloqueados = await lancamentosAindaNoAparelho(banco)
    const proximo = esperando.find((a) => !bloqueados.has(a.alvoId))
    if (!proximo) return r
    tentados.add(proximo.id)
    try {
      await enviar(proximo)
      await banco.anexosNaFila.delete(proximo.id)
      r.enviados++
    } catch (e) {
      if (falhaPassageira(e)) {
        await banco.anexosNaFila.update(proximo.id, { tentativas: proximo.tentativas + 1 })
        if (e instanceof ApiErro && e.status === 0) return r
        continue
      }
      await banco.anexosNaFila.update(proximo.id, {
        situacao: 'RECUSADO', tentativas: proximo.tentativas + 1,
        erro: e instanceof Error ? e.message : 'O servidor recusou o arquivo.',
      })
      r.recusados++
    }
  }
}

/** A pessoa desistiu de um anexo recusado (ou ainda esperando). Só sai do aparelho por decisão dela. */
export async function descartarAnexo(banco: BancoDoUsuario, id: string): Promise<void> {
  await banco.anexosNaFila.delete(id)
}
