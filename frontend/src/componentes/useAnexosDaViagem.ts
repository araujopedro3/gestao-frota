import { useCallback, useEffect, useState } from 'react'
import { descartarAnexo, guardarAnexo, type AnexoNaFila } from '../dados-locais/anexosNaFila.ts'
import { useLocal, useSincronizacao } from '../dados-locais/contexto.ts'
import { listarAnexos, type Alvo, type ListaDeAnexos } from '../servicos/anexos.ts'

export interface AnexosDaViagem {
  /** Situação da lista do SERVIDOR (os anexos já enviados só aparecem com internet). */
  situacao: 'CARREGANDO' | 'OK' | 'SEM_INTERNET' | 'ERRO'
  lista: ListaDeAnexos | null
  erro: string | null
  recarregar: () => Promise<void>
  /** Anexos desta viagem guardados no aparelho, esperando envio ou recusados (10.8b). */
  naFila: AnexoNaFila[]
  /**
   * Os anexos estão ligados no servidor? Com internet, a resposta de agora; sem internet, a última que este
   * aparelho recebeu (null: nunca soube, e o botão de anexar não aparece).
   */
  ativo: boolean | null
  /** Guarda no aparelho e tenta enviar. Erro (limite, tamanho) vem como exceção com a mensagem para a pessoa. */
  anexar: (alvo: Alvo, alvoId: string, arquivo: File) => Promise<void>
  descartar: (id: string) => Promise<void>
}

/** Os anexos da viagem: os do servidor (com internet) mais os que estão na fila deste aparelho. */
export function useAnexosDaViagem(viagemId: string): AnexosDaViagem {
  const { banco, estado: { online, anexosPendentes }, enviarAnexos } = useSincronizacao()
  const [lido, setLido] = useState<{ viagemId: string; lista: ListaDeAnexos | null; erro: string | null } | null>(null)
  const [rodada, setRodada] = useState(0)
  const naFila = useLocal(() => banco.anexosNaFila.where('viagemId').equals(viagemId).sortBy('criadoEm'),
    [banco, viagemId])
  const ativoGuardado = useLocal(async () => (await banco.meta.get('anexosAtivos'))?.valor ?? null, [banco])

  const guardarLista = useCallback(async (lista: ListaDeAnexos) => {
    setLido({ viagemId, lista, erro: null })
    await banco.meta.put({ chave: 'anexosAtivos', valor: String(lista.ativo) }).catch(() => undefined)
  }, [banco, viagemId])

  // Depois de remover: lê de novo e espera a resposta (a tela só sai do "Removendo…" com a lista nova).
  const recarregar = useCallback(async () => {
    try {
      await guardarLista(await listarAnexos(viagemId))
    } catch {
      setRodada((r) => r + 1)
    }
  }, [guardarLista, viagemId])

  // Lê de novo quando a fila do aparelho muda de tamanho: um anexo que saiu da fila agora está no servidor.
  useEffect(() => {
    if (!online) return
    let atual = true
    listarAnexos(viagemId)
      .then((lista) => { if (atual) void guardarLista(lista) })
      .catch((e: unknown) => {
        if (atual) setLido({ viagemId, lista: null, erro: e instanceof Error ? e.message : 'Não foi possível ler os anexos.' })
      })
    return () => { atual = false }
  }, [online, viagemId, rodada, anexosPendentes, guardarLista])

  const situacao: AnexosDaViagem['situacao'] = !online ? 'SEM_INTERNET'
    : !lido || lido.viagemId !== viagemId ? 'CARREGANDO' : lido.erro ? 'ERRO' : 'OK'
  const lista = situacao === 'OK' ? lido?.lista ?? null : null
  const ativo = lista ? lista.ativo : ativoGuardado === null || ativoGuardado === undefined ? null : ativoGuardado === 'true'

  const anexar = useCallback(async (alvo: Alvo, alvoId: string, arquivo: File) => {
    const jaNoServidor = (lista?.anexos ?? []).filter((a) => a.alvoId === alvoId).length
    await guardarAnexo(banco, { alvo, alvoId, viagemId, arquivo, jaNoServidor })
    enviarAnexos()
  }, [banco, enviarAnexos, lista, viagemId])

  const descartar = useCallback((id: string) => descartarAnexo(banco, id), [banco])

  return { situacao, lista, erro: situacao === 'ERRO' ? lido?.erro ?? null : null, recarregar,
    naFila: naFila ?? [], ativo, anexar, descartar }
}
