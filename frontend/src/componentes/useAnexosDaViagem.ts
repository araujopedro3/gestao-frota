import { useCallback, useEffect, useState } from 'react'
import { useSincronizacao } from '../dados-locais/contexto.ts'
import { listarAnexos, type ListaDeAnexos } from '../servicos/anexos.ts'

export interface AnexosDaViagem {
  situacao: 'CARREGANDO' | 'OK' | 'SEM_INTERNET' | 'ERRO'
  lista: ListaDeAnexos | null
  erro: string | null
  recarregar: () => Promise<void>
}

/** Os anexos visíveis da viagem, lidos do servidor (só com internet, etapa 10.8a). */
export function useAnexosDaViagem(viagemId: string): AnexosDaViagem {
  const { estado: { online } } = useSincronizacao()
  const [lido, setLido] = useState<{ viagemId: string; lista: ListaDeAnexos | null; erro: string | null } | null>(null)
  const [rodada, setRodada] = useState(0)
  // Depois de anexar ou remover: lê de novo e espera a resposta (a tela só sai do "Enviando…" com a lista nova).
  const recarregar = useCallback(async () => {
    try {
      setLido({ viagemId, lista: await listarAnexos(viagemId), erro: null })
    } catch {
      setRodada((r) => r + 1)
    }
  }, [viagemId])
  useEffect(() => {
    if (!online) return
    let atual = true
    listarAnexos(viagemId)
      .then((lista) => { if (atual) setLido({ viagemId, lista, erro: null }) })
      .catch((e: unknown) => {
        if (atual) setLido({ viagemId, lista: null, erro: e instanceof Error ? e.message : 'Não foi possível ler os anexos.' })
      })
    return () => { atual = false }
  }, [online, viagemId, rodada])
  if (!online) return { situacao: 'SEM_INTERNET', lista: null, erro: null, recarregar }
  if (!lido || lido.viagemId !== viagemId) return { situacao: 'CARREGANDO', lista: null, erro: null, recarregar }
  return { situacao: lido.erro ? 'ERRO' : 'OK', lista: lido.lista, erro: lido.erro, recarregar }
}
